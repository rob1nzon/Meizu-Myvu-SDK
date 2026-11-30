package dev.myvu.sample;

import android.app.Notification;
import android.content.SharedPreferences;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import dev.myvu.sdk.ConnectionState;
import dev.myvu.sdk.MyvuClient;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** Opt-in, allowlisted notification forwarding. Never stores notification contents in logs. */
public class NotificationMirrorService extends NotificationListenerService {
    private static volatile ReplyTarget latest;
    private final Map<String, ReplyTarget> targets = new LinkedHashMap<>();
    public static dev.myvu.sample.ai.ReplyFlow.Target latestReply() { return latest; }

    private final class ReplyTarget implements dev.myvu.sample.ai.ReplyFlow.Target {
        final String pkg, title;
        final Notification.Action action;
        final android.app.RemoteInput input;
        volatile boolean active = true;
        final long created = android.os.SystemClock.elapsedRealtime();
        ReplyTarget(String pkg, String title, Notification.Action action, android.app.RemoteInput input) {
            this.pkg = pkg; this.title = title; this.action = action; this.input = input;
        }
        @Override public String label() { return title; }
        @Override public boolean valid() {
            SharedPreferences p = getSharedPreferences("push", MODE_PRIVATE);
            return active && android.os.SystemClock.elapsedRealtime() - created < 300000
                    && p.getBoolean("enabled", false)
                    && p.getStringSet("apps", Collections.emptySet()).contains(pkg);
        }
        @Override public synchronized void send(String text) throws Exception {
            if (!valid()) throw new IllegalStateException("Reply expired");
            if (android.os.Build.VERSION.SDK_INT >= 31 && action.isAuthenticationRequired()) {
                android.app.KeyguardManager km = getSystemService(android.app.KeyguardManager.class);
                if (km != null && km.isDeviceLocked()) throw new SecurityException("Unlock required");
            }
            active = false; // Never retry a possibly delivered PendingIntent automatically.
            android.os.Bundle results = new android.os.Bundle(); results.putCharSequence(input.getResultKey(), text);
            android.content.Intent fill = new android.content.Intent();
            android.app.RemoteInput.addResultsToIntent(new android.app.RemoteInput[]{input}, fill, results);
            if (android.os.Build.VERSION.SDK_INT >= 28) android.app.RemoteInput.setResultsSource(fill,
                    android.app.RemoteInput.SOURCE_FREE_FORM_INPUT);
            action.actionIntent.send(NotificationMirrorService.this, 0, fill);
        }
    }

    private void rememberReply(StatusBarNotification sbn, String title) {
        ReplyTarget old = targets.remove(sbn.getKey()); if (old != null) old.active = false;
        latest = null; // Never fall back to an older conversation if this push cannot be answered.
        Notification.Action[] actions = sbn.getNotification().actions;
        if (actions == null) return;
        for (Notification.Action action : actions) {
            if (action.actionIntent == null || action.getRemoteInputs() == null) continue;
            for (android.app.RemoteInput input : action.getRemoteInputs()) {
                if (!input.getAllowFreeFormInput()) continue;
                ReplyTarget target = new ReplyTarget(sbn.getPackageName(), title, action, input);
                targets.put(sbn.getKey(), target); latest = target;
                if (targets.size() > 100) {
                    ReplyTarget evicted = targets.remove(targets.keySet().iterator().next()); evicted.active = false;
                }
                return;
            }
        }
    }

    @Override public void onListenerDisconnected() {
        for (ReplyTarget t : targets.values()) t.active = false;
        targets.clear(); latest = null;
        super.onListenerDisconnected();
    }

    private final Map<String, String> recent = new LinkedHashMap<>();
    private final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
    private boolean navigationActive;
    private String navigationKey;
    private String navigationPackage;
    private int navigationGeneration;

    @Override public void onNotificationPosted(StatusBarNotification sbn) {
        if (sbn == null || sbn.getPackageName().equals(getPackageName())) return;
        SharedPreferences prefs = getSharedPreferences("push", MODE_PRIVATE);
        if (mirrorNavigation(sbn, prefs)) return;
        if (!prefs.getBoolean("enabled", false)
                || !prefs.getStringSet("apps", Collections.emptySet()).contains(sbn.getPackageName())) return;
        Notification n = sbn.getNotification();
        if (n == null || n.extras == null || (n.flags & (Notification.FLAG_ONGOING_EVENT
                | Notification.FLAG_GROUP_SUMMARY)) != 0) return;
        // Respect apps that mark notifications secret, even with explicit app opt-in.
        if (n.visibility == Notification.VISIBILITY_SECRET) return;
        MyvuClient client = MyvuService.client();
        if (client == null || client.state() != ConnectionState.READY) return;
        CharSequence title = n.extras.getCharSequence(Notification.EXTRA_TITLE);
        CharSequence text = n.extras.getCharSequence(Notification.EXTRA_BIG_TEXT);
        if (text == null) text = n.extras.getCharSequence(Notification.EXTRA_TEXT);
        if (text == null || text.length() == 0) return;
        String body = text.toString();
        String heading = title == null ? sbn.getPackageName() : title.toString();
        String fingerprint = heading + "\n" + body;
        if (fingerprint.equals(recent.get(sbn.getKey()))) return;
        recent.put(sbn.getKey(), fingerprint);
        if (recent.size() > 100) recent.remove(recent.keySet().iterator().next());
        client.showNotification(heading.substring(0, Math.min(120, heading.length())),
                body.substring(0, Math.min(500, body.length())));
        rememberReply(sbn, heading);
    }

    private boolean mirrorNavigation(StatusBarNotification sbn, SharedPreferences prefs) {
        String pkg = sbn.getPackageName();
        boolean supported = pkg.equals("com.google.android.apps.maps")
                || pkg.equals("ru.yandex.yandexmaps") || pkg.equals("ru.yandex.yandexnavi")
                || pkg.equals("ru.dublgis.dgismobile");
        if (!supported || !prefs.getBoolean("navigation", false)) return false;
        Notification n = sbn.getNotification();
        if (n == null || n.extras == null || n.visibility == Notification.VISIBILITY_SECRET
                || (n.flags & Notification.FLAG_GROUP_SUMMARY) != 0) return true;
        // Existing navigation is usually an ongoing notification.
        if (!Notification.CATEGORY_NAVIGATION.equals(n.category)
                && (n.flags & Notification.FLAG_ONGOING_EVENT) == 0) return false;
        MyvuClient client = MyvuService.client();
        if (client == null || client.state() != ConnectionState.READY) return true;
        String title = value(n.extras.getCharSequence(Notification.EXTRA_TITLE));
        CharSequence big = n.extras.getCharSequence(Notification.EXTRA_BIG_TEXT);
        String body = value(big == null ? n.extras.getCharSequence(Notification.EXTRA_TEXT) : big);
        String sub = value(n.extras.getCharSequence(Notification.EXTRA_SUB_TEXT));
        if (!sub.isEmpty() && !body.contains(sub)) body += " · " + sub;
        if (title.isEmpty() && body.isEmpty()) return true;
        String content = title + "\n" + body + "\n" + sub;
        String key = "navigation:" + sbn.getKey();
        if (content.equals(recent.get(key))) return true;
        NavigationNotificationParser.Frame frame = NavigationNotificationParser.parse(title, body, sub);
        try {
            boolean starting = !navigationActive || !pkg.equals(navigationPackage);
            if (navigationActive && !pkg.equals(navigationPackage)) stopNavigation(client);
            if (starting) {
                client.sendAction(dev.myvu.sdk.nav.NavCommands.buildStart(
                                frame.icon, frame.remainingDistanceM, frame.remainingDistanceM,
                                frame.remainingSeconds, frame.instruction, frame.nextTurnDistanceM,
                                "0", 0, 1, 0, 0, 0, false, false),
                        dev.myvu.sdk.nav.NavCommands.LAUNCH_TARGET_PKG,
                        dev.myvu.sdk.nav.NavCommands.SOURCE_PKG);
            } else {
                client.sendAction(dev.myvu.sdk.nav.NavCommands.buildNaviInfo(
                                frame.icon, frame.remainingDistanceM, frame.remainingDistanceM,
                                frame.remainingSeconds, frame.instruction, frame.nextTurnDistanceM,
                                "0", 0, 1, 0, 0),
                        dev.myvu.sdk.nav.NavCommands.FRAME_TARGET_PKG,
                        dev.myvu.sdk.nav.NavCommands.SOURCE_PKG);
            }
            navigationActive = true;
            navigationKey = sbn.getKey();
            navigationPackage = pkg;
            navigationGeneration++;
            recent.put(key, content);
            if (recent.size() > 100) recent.remove(recent.keySet().iterator().next());
            // Navigation is never a Quick Reply target; preserve the last actual message target.
            dev.myvu.sdk.util.SdkLog.log("navigation HUD: " + (starting ? "started" : "updated")
                    + " from " + pkg + ", ic=" + frame.icon + ", next="
                    + frame.nextTurnDistanceM + "m");
        } catch (Exception e) {
            dev.myvu.sdk.util.SdkLog.error("navigation HUD update failed", e);
        }
        return true;
    }

    private void stopNavigation(MyvuClient client) {
        if (!navigationActive) return;
        try {
            if (client != null && client.state() == ConnectionState.READY) {
                client.sendAction(dev.myvu.sdk.nav.NavCommands.buildStop(),
                        dev.myvu.sdk.nav.NavCommands.FRAME_TARGET_PKG,
                        dev.myvu.sdk.nav.NavCommands.SOURCE_PKG);
            }
        } catch (Exception e) {
            dev.myvu.sdk.util.SdkLog.error("navigation HUD stop failed", e);
        }
        navigationActive = false;
        navigationKey = null;
        navigationPackage = null;
    }

    private String value(CharSequence text) { return text == null ? "" : text.toString().trim(); }

    @Override public void onNotificationRemoved(StatusBarNotification sbn) {
        if (sbn != null) {
            recent.remove(sbn.getKey());
            recent.remove("navigation:" + sbn.getKey());
            ReplyTarget t = targets.remove(sbn.getKey()); if (t != null) t.active = false;
            if (latest == t) latest = null;
            if (sbn.getKey().equals(navigationKey)) {
                final int removedGeneration = navigationGeneration;
                // Maps may briefly remove/repost the same notification while updating it.
                main.postDelayed(() -> {
                    if (removedGeneration == navigationGeneration) stopNavigation(MyvuService.client());
                }, 1500);
            }
        }
    }
}
