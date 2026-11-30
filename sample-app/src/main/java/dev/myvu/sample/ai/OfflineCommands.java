package dev.myvu.sample.ai;

import dev.myvu.sdk.MyvuClient;
import dev.myvu.sdk.ConnectionState;
import dev.myvu.sdk.ai.LanguageModel;
import android.os.Handler;
import android.os.Looper;
import java.util.Locale;

/** Local commands and confirmed replies run first; other speech goes to the configured AI. */
public final class OfflineCommands implements LanguageModel {
    private final MyvuClient client;
    private final android.content.Context context;
    private final LanguageModel fallback;
    private final ReplyFlow replies = new ReplyFlow(dev.myvu.sample.NotificationMirrorService::latestReply,
            android.os.SystemClock::elapsedRealtime);
    public OfflineCommands(android.content.Context context, MyvuClient client, LanguageModel fallback) {
        this.context = context.getApplicationContext(); this.client = client; this.fallback = fallback;
    }
    @Override public boolean isReady() { return true; }
    @Override public String reply(String question) throws java.io.IOException {
        String replyResult = replies.handle(question);
        if (replyResult != null) return replyResult;
        String text = question.toLowerCase(Locale.ROOT).replace('ё', 'е').replaceAll("[^а-яa-z0-9 ]", "").trim().replaceAll(" +", " ");
        Runnable action; String response;
        switch (text) {
            case "новый диалог":
                if (fallback instanceof OpenAiLanguageModel) ((OpenAiLanguageModel) fallback).clearHistory();
                return "История диалога очищена";
            case "ярче": case "яркость максимум": action = () -> client.setBrightness(10); response = "Максимальная яркость"; break;
            case "темнее": case "яркость минимум": action = () -> client.setBrightness(2); response = "Минимальная яркость"; break;
            case "тише": action = () -> client.setVolume(3); response = "Тихая громкость"; break;
            case "громче": action = () -> client.setVolume(10); response = "Громкость десять"; break;
            case "следующая": case "вниз": action = () -> { client.trackpadStart(); client.trackpadSwipe(20,100,100,100,200,0,600); }; response = "Вниз"; break;
            case "предыдущая": case "вверх": action = () -> { client.trackpadStart(); client.trackpadSwipe(19,100,100,100,0,0,-600); }; response = "Вверх"; break;
            case "нажать": case "выбрать": action = () -> { client.trackpadStart(); client.trackpadClick(); }; response = "Нажато"; break;
            case "синхронизировать время": action = () -> client.syncTime(); response = "Время обновлено"; break;
            case "включить музыку": case "включи музыку":
                action = () -> {
                    android.media.AudioManager audio = (android.media.AudioManager) context.getSystemService(android.content.Context.AUDIO_SERVICE);
                    if (audio != null) {
                        audio.dispatchMediaKeyEvent(new android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_MEDIA_PLAY));
                        audio.dispatchMediaKeyEvent(new android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, android.view.KeyEvent.KEYCODE_MEDIA_PLAY));
                    }
                }; response = "Команда воспроизведения передана плееру"; break;
            default:
                try { return fallback.reply(question); }
                catch (java.io.IOException e) { return "AI сейчас недоступен. Локальные команды продолжают работать"; }
        }
        if (client.state() != ConnectionState.READY) return "Очки не подключены";
        new Handler(Looper.getMainLooper()).post(action);
        return response;
    }
}
