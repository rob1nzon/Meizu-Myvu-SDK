package dev.myvu.sample;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.IBinder;
import android.os.Handler;
import android.os.Looper;

import dev.myvu.sdk.ConnectionState;
import dev.myvu.sdk.MyvuClient;
import dev.myvu.sdk.MyvuConfig;

/**
 * Reference foreground-service pattern for keeping a glasses connection alive.
 *
 * The SDK deliberately does not ship a service: foreground-service types,
 * notification channels and Doze policy are app-level decisions. This shows one
 * correct way to host a long-lived {@link MyvuClient} -- copy and adapt it.
 *
 * The single client is exposed statically so a UI (and the notification mirror)
 * can reach it without binding.
 */
public class MyvuService extends Service {

    public static final String ACTION_START = "dev.myvu.sample.START";
    public static final String ACTION_STOP = "dev.myvu.sample.STOP";
    public static final String ACTION_RECONNECT = "dev.myvu.sample.RECONNECT";
    public static final String ACTION_AI_REFRESH = "dev.myvu.sample.AI_REFRESH";
    public static final String ACTION_AI_VOICE = "dev.myvu.sample.AI_VOICE";
    public static final String ACTION_AI_STOP = "dev.myvu.sample.AI_STOP";
    public static final String ACTION_AI_CLEAR = "dev.myvu.sample.AI_CLEAR";
    public static final String ACTION_HERMES_RESET = "dev.myvu.sample.HERMES_RESET";
    public static final String ACTION_SHOPPING_OPEN = "dev.myvu.sample.SHOPPING_OPEN";
    public static final String ACTION_SHOPPING_CLOSE = "dev.myvu.sample.SHOPPING_CLOSE";
    public static final String EXTRA_SHOPPING_TEXT = "shopping_text";
    public static final String EXTRA_MAC = "mac";
    public static final String EXTRA_RING_NAME = "ring_name";
    public static final String RING_PREFS = "ring_remote";
    public static final String PREF_RING_MAC = "mac";
    public static final String PREF_RING_NAME = "name";
    public static final String PREF_RING_ENABLED = "enabled";
    public static final String SHOPPING_PREFS = "shopping_list";
    public static final String PREF_SHOPPING_TEXT = "text";
    public static final String PREF_SHOPPING_ACTIVE = "active";
    private static final String SHOPPING_TITLE = "Покупки";

    private static final String CHANNEL_ID = "myvu-connection";
    private static final int NOTIF_ID = 1;

    private static volatile MyvuClient client;
    private static volatile AssistantController assistant;
    private RingRemote ring;
    private final Handler ringHandler = new Handler(Looper.getMainLooper());
    private static final long DOUBLE_CLICK_WINDOW_MS = 600;
    private boolean ringDoubleClickPending;
    private final Runnable ringSingleTapFallback = new Runnable() {
        @Override public void run() {
            ringDoubleClickPending = false;
            if (client == null || client.state() != ConnectionState.READY) return;
            client.trackpadStart();
            client.trackpadClick();
            client.trackpadStop();
        }
    };
    private final Handler shoppingHandler = new Handler(Looper.getMainLooper());
    private String ringMac;
    private String ringName;
    private int ringReconnectAttempt;
    private ShoppingList shoppingList = ShoppingList.parse("");
    private boolean shoppingActive;
    private dev.myvu.sdk.weather.WeatherSync weather;
    public static final String ACTION_WEATHER = "dev.myvu.sample.WEATHER";

    private void configureWeather() {
        if (weather != null) { weather.detach(); weather.shutdown(); weather = null; }
        String place = getSharedPreferences("weather", MODE_PRIVATE).getString("place", "");
        if (place == null || place.trim().isEmpty() || client == null) return;
        weather = new dev.myvu.sdk.weather.WeatherSync(client,
                new dev.myvu.sdk.weather.PlaceWeatherLocation(place.trim()));
        weather.attach();
        dev.myvu.sdk.util.SdkLog.log("weather: synchronization configured for " + place);
    }
    public static volatile Runnable ringAiTrigger;
    public static final String ACTION_RING = "dev.myvu.sample.RING";
    public static final String ACTION_RING_STOP = "dev.myvu.sample.RING_STOP";

    /** The active client, or null when the service is not running. */
    public static MyvuClient client() {
        return client;
    }

    public static String assistantStatus() {
        AssistantController current = assistant;
        return current == null ? "запускается" : current.status();
    }

    @Override
    public void onCreate() {
        super.onCreate();
        restoreShoppingList();
        if (client == null) {
            client = new MyvuClient(this, MyvuConfig.builder().build());
            assistant = new AssistantController(this, client);
            ringAiTrigger = () -> {
                AssistantController current = assistant;
                if (current != null) current.requestVoiceStart();
            };
            configureWeather();
            client.addListener(new MyvuClient.Listener() {
                @Override
                public void onConnectionStateChanged(ConnectionState state) {
                    updateNotification(state.name());
                    if (state == ConnectionState.READY && assistant != null) {
                        assistant.attachWhenReady();
                    }
                    if (state == ConnectionState.READY && shoppingActive) {
                        openShoppingListOnGlasses();
                    }
                    syncRingWithGlasses(state);
                }
            });
        }
        restoreRing();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent != null ? intent.getAction() : ACTION_START;
        if (ACTION_STOP.equals(action)) {
            if (client != null) client.disconnect();
            stopForeground(true);
            stopSelf();
            return START_NOT_STICKY;
        }

        // Every action can cold-start this foreground service. Promote it before
        // returning from lightweight actions such as AI_STOP or RING_STOP.
        String notificationState = client == null ? "Starting..." : client.state().name();
        startForeground(NOTIF_ID, buildNotification(notificationState));

        if (ACTION_WEATHER.equals(action)) {
            configureWeather();
            return START_STICKY;
        }
        if (ACTION_AI_REFRESH.equals(action)) {
            if (assistant != null) assistant.reload();
            return START_STICKY;
        }
        if (ACTION_AI_VOICE.equals(action)) {
            if (assistant != null) assistant.requestVoiceStart();
            return START_STICKY;
        }
        if (ACTION_AI_STOP.equals(action)) {
            if (assistant != null) assistant.stopListening();
            return START_STICKY;
        }
        if (ACTION_AI_CLEAR.equals(action)) {
            if (assistant != null) assistant.clearHistory();
            return START_STICKY;
        }
        if (ACTION_HERMES_RESET.equals(action)) {
            if (assistant != null) assistant.resetHermes();
            return START_STICKY;
        }
        if (ACTION_SHOPPING_OPEN.equals(action)) {
            String text = intent == null ? null : intent.getStringExtra(EXTRA_SHOPPING_TEXT);
            if (text != null) shoppingList = ShoppingList.parse(text);
            if (shoppingList.isEmpty()) {
                dev.myvu.sdk.util.SdkLog.warn("shopping: empty list ignored");
                return START_STICKY;
            }
            shoppingActive = true;
            saveShoppingList();
            if (client != null && client.state() == ConnectionState.READY) {
                openShoppingListOnGlasses();
            } else {
                dev.myvu.sdk.util.SdkLog.log("shopping: saved; waiting for glasses");
            }
            return START_STICKY;
        }
        if (ACTION_SHOPPING_CLOSE.equals(action)) {
            shoppingActive = false;
            saveShoppingList();
            if (client != null && client.state() == ConnectionState.READY) {
                client.trackpadStart();
                client.trackpadDoubleClick();
                client.trackpadStop();
            }
            dev.myvu.sdk.util.SdkLog.log("shopping: ring control disabled");
            return START_STICKY;
        }
        if (ACTION_RECONNECT.equals(action)) {
            updateNotification("Reconnecting...");
            client.disconnect();
            new Handler(Looper.getMainLooper()).postDelayed(client::connectAutoSearch, 500);
            return START_STICKY;
        }
        if (ACTION_RING_STOP.equals(action)) {
            getSharedPreferences(RING_PREFS, MODE_PRIVATE).edit().putBoolean(PREF_RING_ENABLED, false).apply();
            ringHandler.removeCallbacksAndMessages(null);
            if (ring != null) {
                RingRemote current = ring;
                ring = null;
                current.disableGesturesAndClose();
            }
            dev.myvu.sdk.util.SdkLog.log("R08: auto-connect disabled");
            return START_STICKY;
        }
        if (ACTION_RING.equals(action)) {
            updateNotification("Ring remote");
            String mac = intent.getStringExtra(EXTRA_MAC);
            if (mac == null) mac = getSharedPreferences(RING_PREFS, MODE_PRIVATE)
                    .getString(PREF_RING_MAC, null);
            String name = intent.getStringExtra(EXTRA_RING_NAME);
            if (name == null) name = getSharedPreferences(RING_PREFS, MODE_PRIVATE)
                    .getString(PREF_RING_NAME, "R08");
            getSharedPreferences(RING_PREFS, MODE_PRIVATE).edit()
                    .putString(PREF_RING_MAC, mac)
                    .putString(PREF_RING_NAME, name)
                    .putBoolean(PREF_RING_ENABLED, true).apply();
            ringMac = mac;
            ringName = name;
            if (client != null && client.state() == ConnectionState.READY) {
                connectRing(mac, name);
            } else {
                suspendRingUntilGlassesReady();
                dev.myvu.sdk.util.SdkLog.log("R08: saved; waiting for glasses");
            }
            return START_STICKY;
        }
        updateNotification("Connecting...");
        String mac = intent != null ? intent.getStringExtra(EXTRA_MAC) : null;
        if (client.state() == ConnectionState.IDLE || client.state() == ConnectionState.FAILED) {
            if (mac != null) client.connect(mac); else client.connectAutoSearch();
        }
        // START_STICKY: the OS restarts us after being killed, and onCreate
        // rebuilds the client. The connection re-establishes on next start.
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        ringHandler.removeCallbacksAndMessages(null);
        shoppingHandler.removeCallbacksAndMessages(null);
        if (ring != null) {
            RingRemote current = ring;
            ring = null;
            current.disableGesturesAndClose();
        }
        if (weather != null) { weather.detach(); weather.shutdown(); weather = null; }
        if (assistant != null) { assistant.shutdown(); assistant = null; }
        ringAiTrigger = null;
        if (client != null) {
            client.shutdown();
            client = null;
        }
        super.onDestroy();
    }

    private void restoreRing() {
        android.content.SharedPreferences prefs = getSharedPreferences(RING_PREFS, MODE_PRIVATE);
        if (prefs.contains(PREF_RING_ENABLED) && !prefs.getBoolean(PREF_RING_ENABLED, false)) return;
        String mac = prefs.getString(PREF_RING_MAC, null);
        String name = prefs.getString(PREF_RING_NAME, "R08");
        if (mac != null && !mac.trim().isEmpty()) {
            ringMac = mac;
            ringName = name;
            connectRingWhenGlassesReady();
            return;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                && checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT)
                != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            dev.myvu.sdk.util.SdkLog.log("R08: waiting for Bluetooth permission");
            return;
        }
        java.util.List<android.bluetooth.BluetoothDevice> paired = RingRemote.bondedRings(this);
        if (paired.size() != 1) {
            dev.myvu.sdk.util.SdkLog.log("R08: paired candidates=" + paired.size()
                    + (paired.isEmpty() ? "; select one in the app" : "; choose one in the app"));
            return;
        }
        android.bluetooth.BluetoothDevice device = paired.get(0);
        try {
            mac = device.getAddress();
            String deviceName = device.getName();
            name = deviceName == null ? "R08" : deviceName;
        } catch (SecurityException e) {
            dev.myvu.sdk.util.SdkLog.warn("R08: Bluetooth permission was revoked");
            return;
        }
        prefs.edit().putString(PREF_RING_MAC, mac).putString(PREF_RING_NAME, name)
                .putBoolean(PREF_RING_ENABLED, true).apply();
        dev.myvu.sdk.util.SdkLog.log("R08: using already-paired " + name + " · " + mac);
        ringMac = mac;
        ringName = name;
        connectRingWhenGlassesReady();
    }

    private void connectRing(String mac, String name) {
        if (mac == null || mac.trim().isEmpty()) {
            dev.myvu.sdk.util.SdkLog.warn("R08: no saved device; choose a ring in the app");
            return;
        }
        if (client == null || client.state() != ConnectionState.READY) {
            ringMac = mac;
            ringName = name;
            dev.myvu.sdk.util.SdkLog.log("R08: glasses are not ready; connection deferred");
            return;
        }
        ringHandler.removeCallbacksAndMessages(null);
        if (ring != null) ring.close();
        ringMac = mac;
        ringName = name == null || name.trim().isEmpty() ? "R08" : name.trim();
        final RingRemote[] holder = new RingRemote[1];
        final RingRemote remote = new RingRemote(new RingRemote.Listener() {
            @Override public void onGesture(int gesture) { handleRingGesture(gesture); }
            @Override public void onReady() {
                if (ring != holder[0]) return;
                ringReconnectAttempt = 0;
                getSharedPreferences(RING_PREFS, MODE_PRIVATE).edit()
                        .putString(PREF_RING_MAC, ringMac)
                        .putString(PREF_RING_NAME, ringName)
                        .putBoolean(PREF_RING_ENABLED, true).apply();
                dev.myvu.sdk.util.SdkLog.log("R08: saved " + ringName + " · " + ringMac);
            }
            @Override public void onDisconnected() {
                if (ring != holder[0]) return;
                ring = null;
                scheduleRingReconnect();
            }
        });
        holder[0] = remote;
        ring = remote;
        try { remote.connect(this, ringMac); }
        catch (Exception e) {
            ring = null;
            dev.myvu.sdk.util.SdkLog.error("R08: connection failed", e);
            scheduleRingReconnect();
        }
    }

    private void scheduleRingReconnect() {
        if (!getSharedPreferences(RING_PREFS, MODE_PRIVATE).getBoolean(PREF_RING_ENABLED, true)) return;
        if (client == null || client.state() != ConnectionState.READY) return;
        long[] delays = {2000, 5000, 10000, 30000};
        long delay = delays[Math.min(ringReconnectAttempt++, delays.length - 1)];
        dev.myvu.sdk.util.SdkLog.log("R08: reconnect in " + delay / 1000 + "s");
        ringHandler.postDelayed(() -> connectRing(ringMac, ringName), delay);
    }

    private void syncRingWithGlasses(ConnectionState state) {
        if (state == ConnectionState.READY) {
            connectRingWhenGlassesReady();
        } else {
            suspendRingUntilGlassesReady();
        }
    }

    private void connectRingWhenGlassesReady() {
        if (client == null || client.state() != ConnectionState.READY || ring != null) return;
        android.content.SharedPreferences prefs = getSharedPreferences(RING_PREFS, MODE_PRIVATE);
        if (prefs.contains(PREF_RING_ENABLED) && !prefs.getBoolean(PREF_RING_ENABLED, false)) return;
        if (ringMac == null || ringMac.trim().isEmpty()) return;
        connectRing(ringMac, ringName);
    }

    private void suspendRingUntilGlassesReady() {
        ringHandler.removeCallbacksAndMessages(null);
        ringReconnectAttempt = 0;
        if (ring == null) return;
        RingRemote current = ring;
        ring = null;
        current.disableGesturesAndClose();
        dev.myvu.sdk.util.SdkLog.log("R08: gestures and touch sensor disabled until glasses reconnect");
    }

    private void restoreShoppingList() {
        android.content.SharedPreferences prefs = getSharedPreferences(SHOPPING_PREFS, MODE_PRIVATE);
        shoppingList = ShoppingList.parse(prefs.getString(PREF_SHOPPING_TEXT, ""));
        shoppingActive = prefs.getBoolean(PREF_SHOPPING_ACTIVE, false) && !shoppingList.isEmpty();
    }

    private void saveShoppingList() {
        getSharedPreferences(SHOPPING_PREFS, MODE_PRIVATE).edit()
                .putString(PREF_SHOPPING_TEXT, shoppingList.editorText())
                .putBoolean(PREF_SHOPPING_ACTIVE, shoppingActive)
                .apply();
    }

    private void openShoppingListOnGlasses() {
        if (!shoppingActive || shoppingList.isEmpty() || client == null
                || client.state() != ConnectionState.READY) return;
        client.openTeleprompter(shoppingList.glassesText(), SHOPPING_TITLE);
        shoppingHandler.removeCallbacksAndMessages(null);
        shoppingHandler.postDelayed(() -> {
            if (shoppingActive && client != null && client.state() == ConnectionState.READY) {
                client.teleprompterHighlight(shoppingList.selected(), SHOPPING_TITLE);
            }
        }, 850);
        dev.myvu.sdk.util.SdkLog.log("shopping: opened; " + shoppingList.status());
    }

    private void handleRingGesture(int gesture) {
        if (client == null || client.state() != ConnectionState.READY) return;
        if (gesture == 4) {
            Runnable trigger = ringAiTrigger;
            if (trigger != null) trigger.run();
            else dev.myvu.sdk.util.SdkLog.warn("R08: enable AI in the app first");
            return;
        }
        if (shoppingActive && !shoppingList.isEmpty()) {
            if (gesture == 1 || gesture == 2) {
                shoppingList.move(gesture == 1 ? -1 : 1);
                client.teleprompterHighlight(shoppingList.selected(), SHOPPING_TITLE);
            }
            return;
        }
        if (gesture == 3) {
            if (ringDoubleClickPending) {
                ringDoubleClickPending = false;
                ringHandler.removeCallbacks(ringSingleTapFallback);
                client.trackpadStart();
                client.trackpadDoubleClick();
                client.trackpadStop();
                return;
            }
            ringDoubleClickPending = true;
            ringHandler.removeCallbacks(ringSingleTapFallback);
            ringHandler.postDelayed(ringSingleTapFallback, DOUBLE_CLICK_WINDOW_MS);
            return;
        }
        if (gesture == 1 || gesture == 2) {
            client.trackpadStart();
            client.trackpadSwipe(
                    gesture == 1 ? 19 : 20, 100, 100, 100,
                    gesture == 1 ? 0 : 200, 0, gesture == 1 ? -600 : 600);
            client.trackpadStop();
        }
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    // --------------------------------------------------------- notification

    private void updateNotification(String text) {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm != null) nm.notify(NOTIF_ID, buildNotification(text));
    }

    private Notification buildNotification(String text) {
        ensureChannel();
        return new Notification.Builder(this, CHANNEL_ID)
                .setContentTitle("MYVU glasses")
                .setContentText(text)
                .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
                .setOngoing(true)
                .build();
    }

    private void ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return;
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm == null || nm.getNotificationChannel(CHANNEL_ID) != null) return;
        nm.createNotificationChannel(new NotificationChannel(
                CHANNEL_ID, "Glasses connection", NotificationManager.IMPORTANCE_LOW));
    }

    // ------------------------------------------------------------- helpers

    public static void start(Context ctx, String mac) {
        Intent i = new Intent(ctx, MyvuService.class).setAction(ACTION_START);
        if (mac != null) i.putExtra(EXTRA_MAC, mac);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            ctx.startForegroundService(i);
        } else {
            ctx.startService(i);
        }
    }

    public static void stop(Context ctx) {
        ctx.startService(new Intent(ctx, MyvuService.class).setAction(ACTION_STOP));
    }
}
