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

/** Owns the always-on voice assistant for the foreground service. */
final class AssistantController {
    static final String PREFS = "ai_credentials";
    static final String PREF_STT_ENDPOINT = "stt_endpoint";
    static final String PREF_STT_MODEL = "stt_model";
    static final String PREF_LLM_ENDPOINT = "llm_endpoint";
    static final String PREF_LLM_MODEL = "llm_model";
    static final String PREF_LLM_AUTH = "llm_authorization";
    static final String DEFAULT_LLM_ENDPOINT = "https://ai.rob1nzon.ru/v1/chat/completions";
    static final String DEFAULT_LLM_MODEL = "oxcoder";
    static final String DEFAULT_STT_ENDPOINT = "https://ai.rob1nzon.ru/v1/audio/transcriptions";
    static final String DEFAULT_STT_MODEL = "gigaam-rnnt";

    private final Context context;
    private final MyvuClient client;
    private AiSession session;
    private OpenAiLanguageModel llm;
    private String status = "ждёт очки";

    AssistantController(Context context, MyvuClient client) {
        this.context = context.getApplicationContext();
        this.client = client;
    }

    synchronized void attachWhenReady() {
        if (client.state() != ConnectionState.READY) {
            status = "ждёт очки";
            return;
        }
        if (session != null) return;
        try {
            SharedPreferences p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            String auth = value(p, PREF_LLM_AUTH, "");
            LocalGigaSpeech local = new LocalGigaSpeech(context);
            SpeechToText cloud = new OpenAiSpeechToText(
                    value(p, PREF_STT_ENDPOINT, DEFAULT_STT_ENDPOINT),
                    value(p, PREF_STT_MODEL, DEFAULT_STT_MODEL), auth);
            SpeechToText stt;
            String mode;
            if (local.isReady()) {
                stt = new FailoverSpeechToText(local, cloud, () -> {
                    synchronized (AssistantController.this) {
                        status = "локальные команды + AI · облачное распознавание"
                                + " (локальное отключено после ошибки)";
                    }
                });
                mode = "локальные команды + AI · локальное распознавание";
            } else {
                stt = cloud;
                mode = "локальные команды + AI · облачное распознавание";
            }
            llm = new OpenAiLanguageModel(
                    value(p, PREF_LLM_ENDPOINT, DEFAULT_LLM_ENDPOINT),
                    value(p, PREF_LLM_MODEL, DEFAULT_LLM_MODEL), auth);
            session = new AiSession(context, client, stt,
                    new OfflineCommands(context, client, llm), null);
            session.attach();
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
        attachWhenReady();
        if (session == null) {
            SdkLog.warn("assistant: unavailable until glasses are ready");
            return;
        }
        session.requestVoiceStart();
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
    }

    private static String value(SharedPreferences prefs, String key, String fallback) {
        String value = prefs.getString(key, fallback);
        return value == null ? fallback : value.trim();
    }
}
