package dev.myvu.sample.ai;

import dev.myvu.sdk.ai.LanguageModel;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/** OpenAI-compatible chat-completions client for a self-hosted model. */
public class OpenAiLanguageModel implements LanguageModel {

    private static final int TIMEOUT_MS = 60000;
    private static final int MAX_TOKENS = 2048;
    private static final String DEFAULT_SYSTEM_PROMPT =
            "You are a voice assistant built into a pair of AR glasses. Answer in "
            + "one or two short sentences that sound natural read aloud. No markdown, "
            + "no lists, no code blocks, no emoji.";

    private final String endpoint;
    private final String model;
    private final String authorization;
    private final java.util.List<String[]> history = new java.util.ArrayList<>();
    public synchronized void clearHistory() { history.clear(); }
    public synchronized java.util.List<String[]> snapshotHistory() {
        java.util.List<String[]> copy = new java.util.ArrayList<>();
        for (String[] turn : history) copy.add(new String[]{turn[0], turn[1]});
        return copy;
    }
    public synchronized void restoreHistory(java.util.List<String[]> turns) {
        history.clear();
        if (turns != null) {
            for (String[] turn : turns) {
                if (turn != null && turn.length == 2 && turn[0] != null && turn[1] != null) {
                    history.add(new String[]{turn[0], turn[1]});
                }
            }
            while (history.size() > 6) history.remove(0);
        }
    }


    public OpenAiLanguageModel(String endpoint, String model, String authorization) {
        this.endpoint = clean(endpoint);
        this.model = clean(model);
        this.authorization = OpenAiAuth.header(authorization);
    }

    @Override
    public boolean isReady() {
        return !endpoint.isEmpty() && !model.isEmpty();
    }

    @Override
    public synchronized String reply(String question) throws IOException {
        if (!isReady()) throw new IOException("AI endpoint and model are required");

        String body;
        try {
            JSONArray messages = new JSONArray().put(new JSONObject()
                    .put("role", "system").put("content", DEFAULT_SYSTEM_PROMPT));
            for (String[] turn : history) {
                messages.put(new JSONObject().put("role", "user").put("content", turn[0]));
                messages.put(new JSONObject().put("role", "assistant").put("content", turn[1]));
            }
            messages.put(new JSONObject().put("role", "user").put("content", question));
            body = new JSONObject().put("model", model).put("max_tokens", MAX_TOKENS)
                    .put("stream", false).put("messages", messages).toString();
        } catch (org.json.JSONException e) {
            throw new IOException("could not build AI request: " + e.getMessage(), e);
        }

        HttpURLConnection conn = (HttpURLConnection) new URL(endpoint).openConnection();
        try {
            conn.setRequestMethod("POST");
            conn.setRequestProperty("Content-Type", "application/json");
            if (!authorization.isEmpty()) {
                conn.setRequestProperty("Authorization", authorization);
            }
            conn.setConnectTimeout(TIMEOUT_MS);
            conn.setReadTimeout(TIMEOUT_MS);
            conn.setDoOutput(true);

            try (OutputStream out = conn.getOutputStream()) {
                out.write(body.getBytes(StandardCharsets.UTF_8));
            }

            int status = conn.getResponseCode();
            String response = readAll(status >= 400 ? conn.getErrorStream() : conn.getInputStream());
            if (status >= 400) {
                throw new IOException("AI endpoint returned " + status + ": " + extractError(response));
            }
            String answer = extractText(response);
            history.add(new String[]{question, answer});
            while (history.size() > 6) history.remove(0);
            while (history.size() > 1 && historyChars() > 18000) history.remove(0);
            return answer;
        } finally {
            conn.disconnect();
        }
    }

    private int historyChars() {
        int count = 0; for (String[] turn : history) count += turn[0].length() + turn[1].length(); return count;
    }

    private static String extractText(String response) throws IOException {
        try {
            JSONObject message = new JSONObject(response)
                    .getJSONArray("choices")
                    .getJSONObject(0)
                    .getJSONObject("message");
            String text = message.optString("content").trim();
            if (text.isEmpty()) throw new IOException("AI endpoint returned an empty answer");
            return text;
        } catch (org.json.JSONException e) {
            throw new IOException("unparseable AI response: " + e.getMessage(), e);
        }
    }

    private static String extractError(String response) {
        try {
            Object error = new JSONObject(response).opt("error");
            if (error instanceof JSONObject) {
                return ((JSONObject) error).optString("message", response);
            }
            if (error != null) return String.valueOf(error);
        } catch (org.json.JSONException ignored) {
            // Fall through to the bounded raw body.
        }
        return response.substring(0, Math.min(200, response.length()));
    }

    private static String readAll(InputStream in) throws IOException {
        if (in == null) return "";
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }

    private static String clean(String value) {
        return value == null ? "" : value.trim();
    }
}
