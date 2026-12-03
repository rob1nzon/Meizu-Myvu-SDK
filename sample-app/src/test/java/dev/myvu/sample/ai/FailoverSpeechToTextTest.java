package dev.myvu.sample.ai;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.Test;

import dev.myvu.sdk.ai.SpeechToText;

public class FailoverSpeechToTextTest {
    @Test public void switchesPermanentlyAfterPrimaryFailure() throws Exception {
        AtomicInteger primaryCalls = new AtomicInteger();
        AtomicInteger fallbackCalls = new AtomicInteger();
        AtomicInteger notifications = new AtomicInteger();
        SpeechToText primary = recognizer(primaryCalls, true, "local");
        SpeechToText fallback = recognizer(fallbackCalls, false, "cloud");
        FailoverSpeechToText stt = new FailoverSpeechToText(
                primary, fallback, notifications::incrementAndGet);

        assertEquals("cloud", stt.transcribe(new byte[2], 16000, 1));
        assertEquals("cloud", stt.transcribe(new byte[2], 16000, 1));
        assertEquals(1, primaryCalls.get());
        assertEquals(2, fallbackCalls.get());
        assertEquals(1, notifications.get());
        assertTrue(stt.isReady());
    }

    @Test public void keepsPrimaryWhenItWorks() throws Exception {
        AtomicInteger primaryCalls = new AtomicInteger();
        AtomicInteger fallbackCalls = new AtomicInteger();
        FailoverSpeechToText stt = new FailoverSpeechToText(
                recognizer(primaryCalls, false, "local"),
                recognizer(fallbackCalls, false, "cloud"), null);

        assertEquals("local", stt.transcribe(new byte[2], 16000, 1));
        assertEquals(1, primaryCalls.get());
        assertEquals(0, fallbackCalls.get());
    }

    private static SpeechToText recognizer(AtomicInteger calls, boolean fail, String value) {
        return new SpeechToText() {
            @Override public boolean isReady() { return true; }
            @Override public String transcribe(byte[] pcm, int sampleRate, int channels)
                    throws IOException {
                calls.incrementAndGet();
                if (fail) throw new IOException("broken JNI");
                return value;
            }
        };
    }
}
