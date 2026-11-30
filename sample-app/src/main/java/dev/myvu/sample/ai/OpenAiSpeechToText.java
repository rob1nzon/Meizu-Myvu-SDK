package dev.myvu.sample.ai;

import dev.myvu.sdk.ai.OpusStream;
import dev.myvu.sdk.ai.SpeechToText;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/** OpenAI-compatible audio-transcriptions client for a self-hosted recognizer. */
public class OpenAiSpeechToText implements SpeechToText {

    private static final String BOUNDARY = "----myvuclientboundary";
    private static final int TIMEOUT_MS = 60000;
    private static final int MIN_PCM_BYTES = 16000;

    private final String endpoint;
    private final String model;
    private final String authorization;

    public OpenAiSpeechToText(String endpoint, String model, String authorization) {
        this.endpoint = clean(endpoint);
        this.model = clean(model);
        this.authorization = OpenAiAuth.header(authorization);
    }

    @Override
    public boolean isReady() {
        return !endpoint.isEmpty() && !model.isEmpty();
    }

    @Override
    public String transcribe(byte[] pcm, int sampleRate, int channels) throws IOException {
        if (!isReady()) throw new IOException("STT endpoint and model are required");
        if (pcm.length < MIN_PCM_BYTES) return "";

        byte[] wav = OpusStream.toWav(pcm, sampleRate, channels);
        HttpURLConnection conn = (HttpURLConnection) new URL(endpoint).openConnection();
        try {
            conn.setRequestMethod("POST");
            if (!authorization.isEmpty()) {
                conn.setRequestProperty("Authorization", authorization);
            }
            conn.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + BOUNDARY);
            conn.setConnectTimeout(TIMEOUT_MS);
            conn.setReadTimeout(TIMEOUT_MS);
            conn.setDoOutput(true);

            try (DataOutputStream out = new DataOutputStream(conn.getOutputStream())) {
                writeFilePart(out, "file", "speech.wav", "audio/wav", wav);
                writeTextPart(out, "model", model);
                writeTextPart(out, "response_format", "json");
                out.writeBytes("--" + BOUNDARY + "--\r\n");
            }

            int status = conn.getResponseCode();
            String body = readAll(status >= 400 ? conn.getErrorStream() : conn.getInputStream());
            if (status >= 400) {
                throw new IOException("STT endpoint returned " + status + ": "
                        + body.substring(0, Math.min(200, body.length())));
            }
            return new JSONObject(body).optString("text", "").trim();
        } catch (org.json.JSONException e) {
            throw new IOException("unparseable STT response: " + e.getMessage(), e);
        } finally {
            conn.disconnect();
        }
    }

    private static void writeFilePart(DataOutputStream out, String name, String filename,
                                      String contentType, byte[] data) throws IOException {
        out.writeBytes("--" + BOUNDARY + "\r\n");
        out.writeBytes("Content-Disposition: form-data; name=\"" + name
                + "\"; filename=\"" + filename + "\"\r\n");
        out.writeBytes("Content-Type: " + contentType + "\r\n\r\n");
        out.write(data);
        out.writeBytes("\r\n");
    }

    private static void writeTextPart(DataOutputStream out, String name, String value)
            throws IOException {
        out.writeBytes("--" + BOUNDARY + "\r\n");
        out.writeBytes("Content-Disposition: form-data; name=\"" + name + "\"\r\n\r\n");
        out.write(value.getBytes(StandardCharsets.UTF_8));
        out.writeBytes("\r\n");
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
