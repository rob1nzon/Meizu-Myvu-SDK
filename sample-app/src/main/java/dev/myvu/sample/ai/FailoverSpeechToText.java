package dev.myvu.sample.ai;

import java.io.IOException;

import dev.myvu.sdk.ai.SpeechToText;
import dev.myvu.sdk.util.SdkLog;

/** Uses the cloud recognizer after the local engine fails once. */
public final class FailoverSpeechToText implements SpeechToText {
    private final SpeechToText primary;
    private final SpeechToText fallback;
    private final Runnable onFallback;
    private volatile boolean primaryDisabled;

    public FailoverSpeechToText(SpeechToText primary, SpeechToText fallback,
                                Runnable onFallback) {
        this.primary = primary;
        this.fallback = fallback;
        this.onFallback = onFallback;
    }

    @Override public boolean isReady() {
        return (!primaryDisabled && primary.isReady()) || fallback.isReady();
    }

    @Override public String transcribe(byte[] pcm, int sampleRate, int channels)
            throws IOException {
        if (!primaryDisabled && primary.isReady()) {
            try {
                return primary.transcribe(pcm, sampleRate, channels);
            } catch (IOException | RuntimeException | LinkageError error) {
                primaryDisabled = true;
                SdkLog.warn("local STT failed; switching to cloud: " + error.getMessage());
                if (onFallback != null) onFallback.run();
                try {
                    return fallback.transcribe(pcm, sampleRate, channels);
                } catch (IOException fallbackError) {
                    fallbackError.addSuppressed(error);
                    throw fallbackError;
                }
            }
        }
        return fallback.transcribe(pcm, sampleRate, channels);
    }
}
