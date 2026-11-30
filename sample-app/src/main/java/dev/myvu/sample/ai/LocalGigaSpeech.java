package dev.myvu.sample.ai;

import android.content.Context;
import dev.myvu.sdk.ai.SpeechToText;
import dev.myvu.sdk.util.SdkLog;
import com.k2fsa.sherpa.onnx.*;
import java.io.*;
import java.net.*;
import java.security.MessageDigest;

/** Explicit opt-in model provisioning; audio is never uploaded. */
public final class LocalGigaSpeech implements SpeechToText {
    private static final String BASE = "https://huggingface.co/Smirnov75/GigaAM-v3-sherpa-onnx/resolve/6888903da215c7735f51101d939f3bfa679fb2b8/";
    private static final String MODEL = "gigaam_v3_e2e_ctc_int8.onnx";
    private static final String TOKENS = "gigaam_v3_e2e_ctc_tokens.txt";
    private final File dir;
    public LocalGigaSpeech(Context context) { dir = new File(context.getFilesDir(), "gigaam-v3"); }
    @Override public boolean isReady() {
        return new File(dir, MODEL).length() == 319869121 && new File(dir, TOKENS).length() == 2006;
    }
    public void download(java.util.function.IntConsumer progress) throws Exception {
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("Cannot create model directory");
        fetch(MODEL, "0aacb41f70f0f5aaac4b45dd430337b9e16b180f22c72af04db8516e7609c3c0", 319869121, progress);
        fetch(TOKENS, "f8eb9b115e2748db9c40a5897cae11dd0678cc0b40fd7e25f8c43b3bf28715e4", 2006, n -> {});
    }
    private void fetch(String name, String hash, long size, java.util.function.IntConsumer progress) throws Exception {
        File target = new File(dir, name);
        if (target.isFile() && target.length() == size && digest(target).equals(hash)) return;
        File temp = new File(dir, name + ".part");
        HttpURLConnection conn = (HttpURLConnection) new URL(BASE + name).openConnection();
        conn.setConnectTimeout(30000); conn.setReadTimeout(60000);
        try {
            if (conn.getResponseCode() != 200) throw new IOException("Model download HTTP " + conn.getResponseCode());
            try (InputStream in = conn.getInputStream(); OutputStream out = new FileOutputStream(temp)) {
                byte[] buf = new byte[65536]; long total = 0; int n; int last = -1;
                while ((n = in.read(buf)) != -1) {
                    total += n; if (total > size) throw new IOException("Unexpected model size");
                    out.write(buf, 0, n);
                    int percent = (int) (100 * total / size);
                    if (percent != last) { last = percent; progress.accept(percent); }
                }
            }
            if (temp.length() != size || !digest(temp).equals(hash)) throw new IOException("Model checksum mismatch");
            if (!temp.renameTo(target)) throw new IOException("Cannot install model");
        } finally { conn.disconnect(); if (temp.exists()) temp.delete(); }
    }
    private String digest(File f) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        try (InputStream in = new FileInputStream(f)) { byte[] b = new byte[65536]; int n; while ((n = in.read(b)) != -1) md.update(b, 0, n); }
        StringBuilder out = new StringBuilder(); for (byte b : md.digest()) out.append(String.format("%02x", b & 255)); return out.toString();
    }
    @Override public synchronized String transcribe(byte[] pcm, int sampleRate, int channels) throws IOException {
        if (!isReady()) throw new IOException("Download GigaAM first");
        if (channels < 1 || sampleRate < 8000) throw new IOException("Invalid PCM format");
        OfflineRecognizer recognizer = null;
        OfflineStream stream = null;
        long start = android.os.SystemClock.elapsedRealtime();
        try {
            OfflineNemoEncDecCtcModelConfig nemo = new OfflineNemoEncDecCtcModelConfig();
            nemo.setModel(new File(dir, MODEL).getAbsolutePath());
            OfflineModelConfig model = new OfflineModelConfig();
            model.setNemo(nemo); model.setTokens(new File(dir, TOKENS).getAbsolutePath());
            model.setNumThreads(2); model.setProvider("cpu");
            OfflineRecognizerConfig config = new OfflineRecognizerConfig(); config.setModelConfig(model);
            recognizer = new OfflineRecognizer(null, config);
            stream = recognizer.createStream();
            float[] samples = new float[pcm.length / (2 * channels)];
            for (int i = 0; i < samples.length; i++) {
                float sum = 0;
                for (int c = 0; c < channels; c++) { int k = (i * channels + c) * 2; sum += (short)((pcm[k] & 255) | (pcm[k + 1] << 8)) / 32768f; }
                samples[i] = sum / channels;
            }
            stream.acceptWaveform(samples, sampleRate); recognizer.decode(stream);
            String result = recognizer.getResult(stream).getText();
            SdkLog.log("offline STT: elapsed_ms=" + (android.os.SystemClock.elapsedRealtime() - start));
            return result;
        } catch (RuntimeException | LinkageError e) { throw new IOException("Local GigaAM failed: " + e.getMessage(), e); }
        finally { if (stream != null) stream.release(); if (recognizer != null) recognizer.release(); }
    }
}
