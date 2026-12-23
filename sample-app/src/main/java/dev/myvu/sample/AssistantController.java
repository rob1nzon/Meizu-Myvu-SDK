package dev.myvu.sample;

import android.content.Context;
import android.content.SharedPreferences;

import dev.myvu.sample.ai.LocalGigaSpeech;
import dev.myvu.sample.ai.FailoverSpeechToText;
import dev.myvu.sample.ai.OfflineCommands;
import dev.myvu.sample.ai.OpenAiLanguageModel;
import dev.myvu.sample.ai.OpenAiSpeechToText;
import dev.myvu.sdk.ConnectionState;
import dev.myvu.sdk.MyvuClient;
import dev.myvu.sdk.ai.AiSession;
import dev.myvu.sdk.ai.SpeechToText;
import dev.myvu.sdk.util.SdkLog;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Owns the always-on voice assistant for the foreground service. */
final class AssistantController {
    static final String PREFS = "ai_credentials";
    static final String PREF_STT_ENDPOINT = "stt_endpoint";
    static final String PREF_STT_MODEL = "stt_model";
    static final String PREF_LLM_ENDPOINT = "llm_endpoint";
    static final String PREF_LLM_MODEL = "llm_model";
    static final String PREF_LLM_AUTH = "llm_authorization";
    static final String PREF_HERMES_ENDPOINT = "hermes_endpoint";
    static final String PREF_HERMES_MODEL = "hermes_model";
    static final String PREF_HERMES_AUTH = "hermes_authorization";
    static final String PREF_VOICE_HERMES = "voice_hermes";
    static final String DEFAULT_HERMES_ENDPOINT = "https://hermes.rob1nzon.ru/api/v1/chat/completions";
    static final String DEFAULT_HERMES_MODEL = "hermes-agent";
    static final String DEFAULT_LLM_ENDPOINT = "https://ai.rob1nzon.ru/v1/chat/completions";
    static final String DEFAULT_LLM_MODEL = "oxcoder";
    static final String DEFAULT_STT_ENDPOINT = "https://ai.rob1nzon.ru/v1/audio/transcriptions";
    static final String DEFAULT_STT_MODEL = "gigaam-rnnt";

    private final Context context;
    private final MyvuClient client;
    private AiSession session;
    private OpenAiLanguageModel llm;
    private boolean currentHermes;
    private String status = "ждёт очки";
    private final ExecutorService hermesExecutor = Executors.newSingleThreadExecutor();
    private final Deque<String> hermesQueue = new ArrayDeque<>();
    private final Object hermesLock = new Object();
    private boolean hermesBusy;
    private boolean hermesPending;
    private OpenAiLanguageModel hermesLlm;
    private List<String[]> savedHistory;

    AssistantController(Context context, MyvuClient client) {
        this.context = context.getApplicationContext();
        this.client = client;
    }

    synchronized void attachWhenReady() {
        attach(readHermesFlag());
    }

    synchronized void attachForced(boolean hermes) {
        attach(hermes);
    }

    private boolean readHermesFlag() {
        try {
            return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .getBoolean(PREF_VOICE_HERMES, false);
        } catch (RuntimeException e) {
            return false;
        }
    }

    private void attach(boolean hermes) {
        if (client.state() != ConnectionState.READY) {
            status = "ждёт очки";
            return;
        }
        if (session != null && currentHermes == hermes) return;
        if (session != null) detach();
        try {
            SharedPreferences p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            String auth = value(p, hermes ? PREF_HERMES_AUTH : PREF_LLM_AUTH, "");
            LocalGigaSpeech local = new LocalGigaSpeech(context);
            SpeechToText cloud = new OpenAiSpeechToText(
                    value(p, PREF_STT_ENDPOINT, DEFAULT_STT_ENDPOINT),
                    value(p, PREF_STT_MODEL, DEFAULT_STT_MODEL),
                    value(p, PREF_LLM_AUTH, ""));
            SpeechToText stt;
            String mode;
            if (local.isReady()) {
                stt = new FailoverSpeechToText(local, cloud, () -> {
                    synchronized (AssistantController.this) {
                        status = "локальные команды + AI · облачное распознавание"
                                + " (локальное отключено после ошибки)";
                    }
                });
                mode = hermes
                        ? "Hermes · локальное распознавание"
                        : "локальные команды + AI · локальное распознавание";
            } else {
                stt = cloud;
                mode = hermes
                        ? "Hermes · облачное распознавание"
                        : "локальные команды + AI · облачное распознавание";
            }
            llm = new OpenAiLanguageModel(
                    value(p, hermes ? PREF_HERMES_ENDPOINT : PREF_LLM_ENDPOINT,
                            hermes ? DEFAULT_HERMES_ENDPOINT : DEFAULT_LLM_ENDPOINT),
                    value(p, hermes ? PREF_HERMES_MODEL : PREF_LLM_MODEL,
                            hermes ? DEFAULT_HERMES_MODEL : DEFAULT_LLM_MODEL), auth);
            session = new AiSession(context, client, stt,
                    new OfflineCommands(context, client, llm), null);
            session.attach();
            currentHermes = hermes;
            status = mode;
            SdkLog.log("assistant: started automatically; " + mode);
        } catch (RuntimeException e) {
            status = "ошибка запуска";
            SdkLog.error("assistant: auto-start failed", e);
        }
    }

    synchronized void reload() {
        detach();
        attachWhenReady();
    }

    synchronized void requestVoiceStart() {
        boolean hermes = readHermesFlag();
        if (session == null || currentHermes != hermes) {
            detach();
            attach(hermes);
        }
        if (session == null) {
            SdkLog.warn("assistant: unavailable until glasses are ready");
            return;
        }
        if (hermes) {
            session.setAsyncTranscript(this::onHermesTranscript);
        }
        session.requestVoiceStart();
    }

    private void onHermesTranscript(String text) {
        if (text == null || text.trim().isEmpty()) return;
        synchronized (hermesLock) {
            hermesQueue.add(text.trim());
            if (!hermesBusy) {
                hermesBusy = true;
                hermesPending = false;
                hermesExecutor.execute(this::drainHermesQueue);
            }
        }
        SdkLog.log("hermes: queued request");
    }

    private void drainHermesQueue() {
        while (true) {
            String next;
            synchronized (hermesLock) {
                next = hermesQueue.poll();
                if (next == null) {
                    hermesBusy = false;
                    return;
                }
            }
            handleHermesRequest(next);
        }
    }

    private void handleHermesRequest(String question) {
        OpenAiLanguageModel model;
        synchronized (this) {
            if (hermesLlm == null) {
                try {
                    SharedPreferences p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
                    hermesLlm = new OpenAiLanguageModel(
                            value(p, PREF_HERMES_ENDPOINT, DEFAULT_HERMES_ENDPOINT),
                            value(p, PREF_HERMES_MODEL, DEFAULT_HERMES_MODEL),
                            value(p, PREF_HERMES_AUTH, ""));
                } catch (RuntimeException e) {
                    hermesLlm = null;
                }
            }
            if (hermesLlm != null && savedHistory != null) {
                hermesLlm.restoreHistory(savedHistory);
                savedHistory = null;
            }
            model = hermesLlm;
        }
        if (model == null || !model.isReady()) {
            showHermesAnswer("Hermes недоступен");
            return;
        }
        try {
            String answer = model.reply(question);
            synchronized (this) { savedHistory = model.snapshotHistory(); }
            showHermesAnswer(answer);
        } catch (Exception e) {
            SdkLog.error("hermes request failed", e);
            showHermesAnswer("Hermes недоступен");
        }
    }

    private void showHermesAnswer(String text) {
        String display = text == null ? "" : text.trim();
        if (display.isEmpty()) display = "Hermes недоступен";
        if (display.length() > 500) display = display.substring(0, 500);
        try {
            if (client.state() == ConnectionState.READY) {
                client.openTeleprompter(display, "Hermes");
            }
        } catch (RuntimeException e) {
            SdkLog.error("hermes teleprompter failed", e);
        }
    }

    synchronized void resetHermes() {
        synchronized (hermesLock) { hermesQueue.clear(); }
        if (hermesLlm != null) hermesLlm.clearHistory();
        savedHistory = null;
        showHermesAnswer("Новая сессия Hermes");
        SdkLog.log("hermes: session reset");
    }

    synchronized void stopListening() {
        if (session != null) session.stop();
    }

    synchronized void clearHistory() {
        if (llm != null) llm.clearHistory();
        SdkLog.log("assistant: dialogue history cleared");
    }

    synchronized String status() {
        return status;
    }

    synchronized void shutdown() {
        detach();
        status = "выключен";
    }

    private void detach() {
        if (session != null) {
            session.stop();
            session.detach();
            session = null;
        }
        llm = null;
        // hermesLlm is kept across normal AI re-attach so its history survives.
    }

    private static String value(SharedPreferences prefs, String key, String fallback) {
        String value = prefs.getString(key, fallback);
        return value == null ? fallback : value.trim();
    }
}
