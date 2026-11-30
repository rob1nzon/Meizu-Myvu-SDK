package dev.myvu.sample.ai;

import android.util.Base64;

import java.nio.charset.StandardCharsets;

/** Normalizes a token, user:password pair, or a complete Authorization value. */
final class OpenAiAuth {

    private OpenAiAuth() {}

    static String header(String value) {
        String auth = value == null ? "" : value.trim();
        if (auth.isEmpty()) return "";
        if (auth.regionMatches(true, 0, "Basic ", 0, 6)
                || auth.regionMatches(true, 0, "Bearer ", 0, 7)) {
            return auth;
        }
        if (auth.contains(":")) {
            return "Basic " + Base64.encodeToString(
                    auth.getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP);
        }
        return "Bearer " + auth;
    }
}
