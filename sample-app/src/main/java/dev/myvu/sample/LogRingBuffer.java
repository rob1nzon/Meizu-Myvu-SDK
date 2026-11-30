package dev.myvu.sample;

import android.os.Handler;
import android.os.Looper;

import dev.myvu.sdk.util.MyvuLogger;

import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Date;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * A {@link MyvuLogger} that keeps a rolling on-screen log and forwards lines to
 * attached listeners on the main thread.
 *
 * Installed via {@code SdkLog.setLogger(...)} so the sample can show the SDK's
 * connection narration in a text pane.
 */
public class LogRingBuffer implements MyvuLogger {

    public interface Listener {
        void onLine(String line);
    }

    private static final int CAPACITY = 1000;
    private static final int EXPORT_CAPACITY = 5000;

    private final Deque<String> buffer = new ArrayDeque<>(CAPACITY);
    private final Deque<String> exportBuffer = new ArrayDeque<>(EXPORT_CAPACITY);
    private final CopyOnWriteArrayList<Listener> listeners = new CopyOnWriteArrayList<>();
    private final SimpleDateFormat stamp = new SimpleDateFormat("HH:mm:ss.SSS", Locale.US);
    private final Handler main = new Handler(Looper.getMainLooper());

    @Override
    public void log(Level level, String message, Throwable error) {
        String prefix = level == Level.TRACE ? ".. "
                : level == Level.WARN || level == Level.ERROR ? "!! " : "";
        String detail = error != null
                ? message + ": " + error.getClass().getSimpleName() + ": " + error.getMessage()
                : message;
        String line = stamp.format(new Date()) + "  " + prefix + detail;
        synchronized (exportBuffer) {
            if (exportBuffer.size() >= EXPORT_CAPACITY) exportBuffer.removeFirst();
            exportBuffer.addLast(line);
        }
        if (level != Level.TRACE) emit(line); // keep the on-screen pane readable
    }

    private void emit(final String line) {
        synchronized (buffer) {
            if (buffer.size() >= CAPACITY) buffer.removeFirst();
            buffer.addLast(line);
        }
        if (listeners.isEmpty()) return;
        main.post(new Runnable() {
            @Override
            public void run() {
                for (Listener l : listeners) l.onLine(line);
            }
        });
    }

    public List<String> history() {
        synchronized (buffer) {
            return new ArrayList<>(buffer);
        }
    }

    /** Full diagnostic history, including verbose TRACE lines hidden from the pane. */
    public List<String> exportHistory() {
        synchronized (exportBuffer) {
            return new ArrayList<>(exportBuffer);
        }
    }

    public void addListener(Listener l) {
        listeners.addIfAbsent(l);
    }

    public void removeListener(Listener l) {
        listeners.remove(l);
    }
}
