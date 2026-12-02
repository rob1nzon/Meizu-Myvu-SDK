package dev.myvu.sample;

import android.Manifest;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.text.method.ScrollingMovementMethod;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.FileProvider;

import dev.myvu.sample.ai.OpenAiLanguageModel;
import dev.myvu.sample.ai.OpenAiSpeechToText;
import dev.myvu.sdk.ConnectionState;
import dev.myvu.sdk.MyvuClient;
import dev.myvu.sdk.ai.AiSession;
import dev.myvu.sdk.util.SdkLog;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * A minimal single-screen control panel demonstrating the MYVU SDK.
 *
 * Everything is built in code to keep the sample self-contained. It starts a
 * {@link MyvuService} that owns the {@link MyvuClient}, then drives the common
 * features (teleprompter, settings, trackpad) and shows the SDK's live log.
 */
public class MainActivity extends AppCompatActivity implements LogRingBuffer.Listener {

    private static final LogRingBuffer LOG = new LogRingBuffer();
    private static final String AI_PREFS = "ai_credentials";
    private static final String PREF_STT_ENDPOINT = "stt_endpoint";
    private static final String PREF_STT_MODEL = "stt_model";
    private static final String PREF_LLM_ENDPOINT = "llm_endpoint";
    private static final String PREF_LLM_MODEL = "llm_model";
    private static final String PREF_LLM_AUTH = "llm_authorization";
    private static final String DEFAULT_LLM_ENDPOINT =
            "https://ai.rob1nzon.ru/v1/chat/completions";
    private static final String DEFAULT_LLM_MODEL = "oxcoder";
    private static final String DEFAULT_STT_ENDPOINT =
            "https://ai.rob1nzon.ru/v1/audio/transcriptions";
    private static final String DEFAULT_STT_MODEL = "gigaam-rnnt";

    static {
        // Route the SDK's diagnostics into our on-screen pane.
        SdkLog.setLogger(LOG);
    }

    private TextView statusView;
    private TextView logView;
    private ScrollView logScroll;
    private AiSession ai;
    private OpenAiLanguageModel activeLlm;
    private boolean autoDialogue;

    private final MyvuClient.Listener stateListener = new MyvuClient.Listener() {
        @Override
        public void onConnectionStateChanged(ConnectionState state) {
            runOnUiThread(() -> statusView.setText("Status: " + state));
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(buildUi());
        requestPermissions();
    }

    @Override
    protected void onStart() {
        super.onStart();
        LOG.addListener(this);
        for (String line : LOG.history()) appendLine(line);
        MyvuClient client = MyvuService.client();
        if (client != null) client.addListener(stateListener);
    }

    @Override
    protected void onStop() {
        LOG.removeListener(this);
        MyvuClient client = MyvuService.client();
        if (client != null) client.removeListener(stateListener);
        super.onStop();
    }

    // --------------------------------------------------------------- UI

    private View buildUi() {
        ScrollView page = new ScrollView(this);
        page.setBackgroundColor(0xff0c1220);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(20), dp(32), dp(20), dp(24));
        page.addView(root);
        heading(root, "MYVU  /  CONNECT", 28);
        heading(root, "Твой мир. Перед глазами.", 14);
        statusView = heading(root, "●  IDLE", 18);
        section(root, "01   ОЧКИ");
        root.addView(button("Подключить очки", v -> {
            MyvuService.start(this, null);
            appendLine(">> starting connection");
        }));
        root.addView(button("Отключить", v -> MyvuService.stop(this)));
        section(root, "02   УВЕДОМЛЕНИЯ");
        root.addView(button("Доступ к уведомлениям", v -> startActivity(
                new Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))));
        android.widget.Switch mirror = new android.widget.Switch(this);
        mirror.setText("Передавать выбранные уведомления");
        mirror.setTextColor(0xffe6edf7);
        mirror.setPadding(dp(8), dp(12), dp(8), dp(12));
        mirror.setChecked(getSharedPreferences("push", MODE_PRIVATE).getBoolean("enabled", false));
        mirror.setOnCheckedChangeListener((view, checked) -> getSharedPreferences("push", MODE_PRIVATE)
                .edit().putBoolean("enabled", checked).apply());
        root.addView(mirror);
        root.addView(button("Выбрать приложения", v -> selectNotificationApps()));
        android.widget.Switch navigation = new android.widget.Switch(this);
        navigation.setText("Навигация · Яндекс / Google / 2ГИС"); navigation.setTextColor(0xffe6edf7);
        navigation.setChecked(getSharedPreferences("push", MODE_PRIVATE).getBoolean("navigation", false));
        navigation.setOnCheckedChangeListener((view, enabled) -> getSharedPreferences("push", MODE_PRIVATE)
                .edit().putBoolean("navigation", enabled).apply());
        root.addView(navigation);
        root.addView(button("Проверить стрелки HUD · стоя на месте", v -> calibrateArrows()));
        root.addView(button("Тест на очках", v -> withClient(c ->
                c.showNotification("MYVU Connect", "Уведомления перед глазами"))));
        section(root, "КОЛЬЦО · COLMI R08");
        android.content.SharedPreferences ringPrefs = getSharedPreferences(MyvuService.RING_PREFS, MODE_PRIVATE);
        String savedRingMac = ringPrefs.getString(MyvuService.PREF_RING_MAC, null);
        String savedRingName = ringPrefs.getString(MyvuService.PREF_RING_NAME, "R08");
        if (savedRingMac != null) root.addView(button("Подключить " + savedRingName,
                v -> connectSelectedRing(savedRingMac, savedRingName)));
        root.addView(button(savedRingMac == null ? "Подключить сопряжённое R08" : "Выбрать другое сопряжённое R08",
                v -> selectPairedRing()));
        root.addView(button("Найти новое кольцо", v -> scanRing()));
        android.widget.Switch ringAuto = new android.widget.Switch(this);
        ringAuto.setText("Автоподключение кольца"); ringAuto.setTextColor(0xffe6edf7);
        ringAuto.setChecked(ringPrefs.getBoolean(MyvuService.PREF_RING_ENABLED, false));
        ringAuto.setOnCheckedChangeListener((view, enabled) -> {
            if (enabled && savedRingMac != null) connectSelectedRing(savedRingMac, savedRingName);
            else if (enabled) { view.setChecked(false); selectPairedRing(); }
            else startService(new Intent(this, MyvuService.class).setAction(MyvuService.ACTION_RING_STOP));
        });
        root.addView(ringAuto);
        section(root, "03   АССИСТЕНТ");
        root.addView(button("Настроить AI и распознавание", v -> showAiKeyDialog()));
        root.addView(button("Включить AI", v -> enableAi()));
        android.widget.Switch auto = new android.widget.Switch(this);
        auto.setText("Автодиалог · экспериментально"); auto.setTextColor(0xffe6edf7);
        auto.setOnCheckedChangeListener((view, enabled) -> {
            autoDialogue = enabled;
            if (ai != null) ai.setSpokenFollowUpTurns(enabled);
            Toast.makeText(this, enabled ? "После ответа микрофон включится снова. Стоп — кнопкой ниже" : "Автодиалог выключен", Toast.LENGTH_LONG).show();
        });
        root.addView(auto);
        root.addView(button("Говорить · микрофон очков", v -> {
            if (ai != null) ai.requestVoiceStart(); else Toast.makeText(this, "Сначала включи AI / локальный режим", Toast.LENGTH_SHORT).show();
        }));
        root.addView(button("Стоп · завершить прослушивание", v -> { if (ai != null) ai.stop(); }));
        root.addView(button("Новый диалог · очистить историю", v -> {
            if (ai != null) ai.stop();
            if (activeLlm != null) MODEL_WORKER.execute(() -> { activeLlm.clearHistory(); runOnUiThread(() -> appendLine("AI: history cleared")); });
        }));
        root.addView(button("Переводчик · текст → язык", v -> translateText()));
        root.addView(button("Скачать GigaAM v3 · 305 МБ", v -> downloadGiga()));
        root.addView(button("Локальные команды + AI", v -> enableOffline()));
        section(root, "ПОГОДА");
        root.addView(button("Город / обновить погоду", v -> configureWeather()));
        section(root, "04   УПРАВЛЕНИЕ");
        root.addView(button("Суфлёр", v -> withClient(c -> c.openTeleprompter(
                "Добро пожаловать в MYVU Connect!", "MYVU"))));
        root.addView(button("Яркость · максимум", v -> withClient(c -> c.setBrightness(10))));
        root.addView(button("Яркость · минимум", v -> withClient(c -> c.setBrightness(2))));
        root.addView(button("Синхронизировать время", v -> withClient(c -> c.syncTime())));
        section(root, "05   ДИАГНОСТИКА");
        root.addView(button("Отправить логи", v -> exportLogs()));
        logView = new TextView(this);
        logView.setTextColor(0xff91a4bf);
        logView.setTextSize(11);
        logView.setTypeface(android.graphics.Typeface.MONOSPACE);
        logScroll = new ScrollView(this);
        logScroll.addView(logView);
        root.addView(logScroll, new LinearLayout.LayoutParams(-1, dp(180)));
        return page;
    }

    private TextView heading(LinearLayout root, String text, int size) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextColor(0xffe6edf7);
        view.setTextSize(size);
        view.setPadding(0, dp(6), 0, dp(8));
        root.addView(view);
        return view;
    }

    private void section(LinearLayout root, String text) {
        TextView view = heading(root, text, 12);
        view.setTextColor(0xff54dfc5);
        view.setPadding(0, dp(24), 0, dp(10));
        view.setLetterSpacing(0.12f);
    }

    private Button button(String text, View.OnClickListener onClick) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextColor(0xffe6edf7);
        b.setTextSize(15);
        b.setAllCaps(false);
        b.setGravity(Gravity.CENTER_VERTICAL | Gravity.LEFT);
        b.setPadding(dp(18), dp(10), dp(18), dp(10));
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setColor(0xff19253a);
        bg.setCornerRadius(dp(16));
        b.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(54));
        lp.bottomMargin = dp(8);
        b.setLayoutParams(lp);
        b.setOnClickListener(onClick);
        return b;
    }

    private final android.os.Handler ringHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private android.bluetooth.le.BluetoothLeScanner ringScanner;
    private android.bluetooth.le.ScanCallback ringScan;

    private void configureWeather() {
        EditText place = textField("Город или широта,долгота",
                getSharedPreferences("weather", MODE_PRIVATE).getString("place", ""));
        new AlertDialog.Builder(this).setTitle("Погода на очках")
                .setMessage("Укажи город, например Moscow, или координаты. Геолокация не нужна. "
                        + "Обновление при подключении и каждые 30 минут. Пустое поле отключает синхронизацию.")
                .setView(place).setNegativeButton("Отмена", null)
                .setPositiveButton("Сохранить / обновить", (d, which) -> {
                    String value = place.getText().toString().trim();
                    getSharedPreferences("weather", MODE_PRIVATE).edit().putString("place", value).apply();
                    if (MyvuService.client() != null) {
                        androidx.core.content.ContextCompat.startForegroundService(this,
                                new Intent(this, MyvuService.class).setAction(MyvuService.ACTION_WEATHER));
                    }
                    appendLine(value.isEmpty() ? "weather: disabled" : "weather: city saved; connect glasses to sync");
                }).show();
    }

    private void connectSelectedRing(String mac, String name) {
        stopRingScan();
        SdkLog.log("R08: selected paired/discovered device " + mac);
        try {
            Intent intent = new Intent(this, MyvuService.class).setAction(MyvuService.ACTION_RING)
                    .putExtra(MyvuService.EXTRA_MAC, mac)
                    .putExtra(MyvuService.EXTRA_RING_NAME, name);
            androidx.core.content.ContextCompat.startForegroundService(this, intent);
            Toast.makeText(this, "Подключаем кольцо; результат — в логе ниже", Toast.LENGTH_LONG).show();
        } catch (RuntimeException e) {
            SdkLog.error("R08: service start failed", e);
            Toast.makeText(this, "Не удалось запустить подключение: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void selectPairedRing() {
        if (Build.VERSION.SDK_INT >= 31 && checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)
                != PackageManager.PERMISSION_GRANTED) { requestPermissions(); return; }
        try {
            java.util.List<android.bluetooth.BluetoothDevice> devices = RingRemote.bondedRings(this);
            if (devices.isEmpty()) {
                new AlertDialog.Builder(this).setTitle("Сопряжённое R08 не найдено")
                        .setMessage("Сначала сопряги кольцо в системных настройках Bluetooth. BLE-поиск нужен только для нового кольца.")
                        .setNegativeButton("Закрыть", null)
                        .setPositiveButton("Найти новое", (d, which) -> scanRing()).show();
                return;
            }
            if (devices.size() == 1) {
                android.bluetooth.BluetoothDevice device = devices.get(0);
                connectSelectedRing(device.getAddress(), device.getName() == null ? "R08" : device.getName());
                return;
            }
            CharSequence[] labels = new CharSequence[devices.size()];
            for (int i = 0; i < devices.size(); i++) {
                android.bluetooth.BluetoothDevice device = devices.get(i);
                labels[i] = (device.getName() == null ? "R08" : device.getName()) + " · " + device.getAddress();
            }
            new AlertDialog.Builder(this).setTitle("Сопряжённые кольца")
                    .setItems(labels, (dialog, index) -> {
                        android.bluetooth.BluetoothDevice device = devices.get(index);
                        connectSelectedRing(device.getAddress(), device.getName() == null ? "R08" : device.getName());
                    }).setNegativeButton("Закрыть", null).show();
        } catch (SecurityException e) {
            SdkLog.error("R08: paired device access denied", e);
            requestPermissions();
        }
    }

    private void stopRingScan() {
        ringHandler.removeCallbacksAndMessages(null);
        if (ringScanner != null && ringScan != null) {
            try { ringScanner.stopScan(ringScan); } catch (SecurityException ignored) {}
        }
        ringScan = null;
    }

    @android.annotation.SuppressLint("MissingPermission")
    private void scanRing() {
        stopRingScan();
        if (Build.VERSION.SDK_INT >= 31 && (checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN)
                != PackageManager.PERMISSION_GRANTED || checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)
                != PackageManager.PERMISSION_GRANTED)) { requestPermissions(); return; }
        if (Build.VERSION.SDK_INT < 31 && checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION}, 2); return;
        }
        android.bluetooth.BluetoothManager manager = (android.bluetooth.BluetoothManager)
                getSystemService(BLUETOOTH_SERVICE);
        if (manager.getAdapter() == null || !manager.getAdapter().isEnabled()) {
            Toast.makeText(this, "Включи Bluetooth", Toast.LENGTH_SHORT).show(); return;
        }
        ringScanner = manager.getAdapter().getBluetoothLeScanner();
        java.util.List<String> addresses = new java.util.ArrayList<>();
        java.util.List<String> names = new java.util.ArrayList<>();
        android.widget.ArrayAdapter<String> rows = new android.widget.ArrayAdapter<>(this,
                android.R.layout.simple_list_item_1);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("BLE · поиск 30 секунд")
                .setAdapter(rows, (d, index) -> {
                    stopRingScan();
                    connectSelectedRing(addresses.get(index), names.get(index));
                }).setNegativeButton("Закрыть", null).create();
        ringScan = new android.bluetooth.le.ScanCallback() {
            @Override public void onScanResult(int type, android.bluetooth.le.ScanResult result) {
                String name = result.getScanRecord() == null ? null : result.getScanRecord().getDeviceName();
                if (name == null) {
                    try { name = result.getDevice().getName(); } catch (SecurityException ignored) {}
                }
                boolean advertisedService = result.getScanRecord() != null
                        && result.getScanRecord().getServiceUuids() != null
                        && result.getScanRecord().getServiceUuids().contains(
                                new android.os.ParcelUuid(RingRemote.SERVICE_UUID));
                String upperName = name == null ? "" : name.toUpperCase(java.util.Locale.ROOT);
                if (!advertisedService && !upperName.contains("R08") && !upperName.contains("COLMI")) return;
                String mac = result.getDevice().getAddress();
                String label = (name == null ? "Без имени" : name) + " · " + mac
                        + " · " + result.getRssi() + " dBm";
                int index = addresses.indexOf(mac);
                if (index < 0) {
                    addresses.add(mac); names.add(name == null ? "R08" : name); rows.add(label);
                    SdkLog.log("R08 scan: " + label);
                } else if (name != null && !label.equals(rows.getItem(index))) {
                    rows.remove(rows.getItem(index)); rows.insert(label, index);
                }
            }
            @Override public void onScanFailed(int code) {
                SdkLog.warn("R08 scan failed: " + code);
                dialog.setTitle("Ошибка BLE-поиска: " + code);
                stopRingScan();
            }
        };
        dialog.setOnDismissListener(d -> stopRingScan());
        dialog.show();
        try {
            SdkLog.log("R08 scan: starting low-latency scan");
            ringScanner.startScan(null, new android.bluetooth.le.ScanSettings.Builder()
                    .setScanMode(android.bluetooth.le.ScanSettings.SCAN_MODE_LOW_LATENCY).build(), ringScan);
        }
        catch (SecurityException e) { dialog.dismiss(); requestPermissions(); return; }
        ringHandler.postDelayed(() -> {
            SdkLog.log("R08 scan: finished, devices=" + addresses.size());
            stopRingScan();
            dialog.setTitle(addresses.isEmpty() ? "R08 не найден" : "Выбери кольцо R08");
        }, 30000);
    }

    @Override protected void onDestroy() {
        stopRingScan();
        MyvuService.ringAiTrigger = null;
        if (ai != null) { ai.detach(); ai.stop(); }
        super.onDestroy();
    }

    private void selectNotificationApps() {
        Intent launch = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        java.util.List<android.content.pm.ResolveInfo> apps = getPackageManager().queryIntentActivities(launch, 0);
        java.util.TreeMap<String, String> choices = new java.util.TreeMap<>();
        for (android.content.pm.ResolveInfo app : apps) {
            String pkg = app.activityInfo.packageName;
            if (!pkg.equals(getPackageName())) choices.put(pkg, app.loadLabel(getPackageManager()).toString());
        }
        java.util.List<String> packages = new java.util.ArrayList<>(choices.keySet());
        CharSequence[] labels = new CharSequence[packages.size()];
        boolean[] selected = new boolean[packages.size()];
        java.util.Set<String> saved = getSharedPreferences("push", MODE_PRIVATE)
                .getStringSet("apps", java.util.Collections.emptySet());
        for (int i = 0; i < packages.size(); i++) {
            labels[i] = choices.get(packages.get(i));
            selected[i] = saved.contains(packages.get(i));
        }
        new AlertDialog.Builder(this).setTitle("Уведомления на очках")
                .setMultiChoiceItems(labels, selected, (d, i, checked) -> selected[i] = checked)
                .setNegativeButton("Отмена", null)
                .setPositiveButton("Сохранить", (d, which) -> {
                    java.util.Set<String> allowed = new java.util.HashSet<>();
                    for (int i = 0; i < packages.size(); i++) if (selected[i]) allowed.add(packages.get(i));
                    getSharedPreferences("push", MODE_PRIVATE).edit().putStringSet("apps", allowed).apply();
                }).show();
    }

    // ------------------------------------------------------------ actions

    private void withClient(ClientAction action) {
        MyvuClient client = MyvuService.client();
        if (client == null || client.state() != ConnectionState.READY) {
            Toast.makeText(this, "Not connected yet", Toast.LENGTH_SHORT).show();
            return;
        }
        action.run(client);
    }

    private interface ClientAction {
        void run(MyvuClient client);
    }

    private void enableAi() {
        MyvuClient client = MyvuService.client();
        if (client == null || client.state() != ConnectionState.READY) {
            Toast.makeText(this, "Connect first", Toast.LENGTH_SHORT).show();
            return;
        }
        if (ai != null) {
            Toast.makeText(this, "AI already enabled", Toast.LENGTH_SHORT).show();
            return;
        }
        String sttEndpoint = preference(PREF_STT_ENDPOINT, DEFAULT_STT_ENDPOINT);
        String sttModel = preference(PREF_STT_MODEL, DEFAULT_STT_MODEL);
        String endpoint = preference(PREF_LLM_ENDPOINT, DEFAULT_LLM_ENDPOINT);
        String model = preference(PREF_LLM_MODEL, DEFAULT_LLM_MODEL);
        String authorization = preference(PREF_LLM_AUTH, "");
        OpenAiSpeechToText stt = new OpenAiSpeechToText(
                sttEndpoint, sttModel, authorization);
        OpenAiLanguageModel llm = new OpenAiLanguageModel(endpoint, model, authorization);
        if (!stt.isReady() || !llm.isReady()) {
            appendLine("!! configure STT and AI endpoints first");
            showAiKeyDialog();
            return;
        }
        activeLlm = llm;
        ai = new AiSession(this, client, stt, llm, null);
        ai.setSpokenFollowUpTurns(autoDialogue);
        ai.attach();
        MyvuService.ringAiTrigger = () -> { if (ai != null) ai.requestVoiceStart(); };
        appendLine(">> AI assistant attached (press the glasses' AI button)");
    }

    private static final java.util.concurrent.ExecutorService MODEL_WORKER = java.util.concurrent.Executors.newSingleThreadExecutor();
    private static volatile boolean downloadingModel;
    private void downloadGiga() {
        if (downloadingModel) { Toast.makeText(this, "Загрузка уже идёт", Toast.LENGTH_SHORT).show(); return; }
        new AlertDialog.Builder(this).setTitle("GigaAM v3 INT8")
                .setMessage("Загрузить около 305 МБ с Hugging Face? Нужен интернет только для загрузки. Держи приложение открытым; лучше Wi-Fi. Аудио на сервер не отправляется.")
                .setNegativeButton("Отмена", null).setPositiveButton("Скачать", (d, w) -> {
                    downloadingModel = true;
                    MODEL_WORKER.execute(() -> {
                        try {
                            dev.myvu.sample.ai.LocalGigaSpeech stt = new dev.myvu.sample.ai.LocalGigaSpeech(getApplicationContext());
                            stt.download(percent -> { if (percent % 10 == 0) runOnUiThread(() -> appendLine("GigaAM download: " + percent + "%")); });
                            runOnUiThread(() -> appendLine("GigaAM: SHA-256 проверен, модель готова"));
                        } catch (Exception e) { runOnUiThread(() -> appendLine("GigaAM download failed: " + e.getMessage())); }
                        finally { downloadingModel = false; }
                    });
                }).show();
    }
    private void enableOffline() {
        MyvuClient client = MyvuService.client();
        if (client == null || client.state() != ConnectionState.READY) {
            Toast.makeText(this, "Сначала подключи очки", Toast.LENGTH_SHORT).show(); return;
        }
        dev.myvu.sample.ai.LocalGigaSpeech stt = new dev.myvu.sample.ai.LocalGigaSpeech(this);
        if (!stt.isReady()) { downloadGiga(); return; }
        if (ai != null) { ai.detach(); ai.stop(); }
        activeLlm = new OpenAiLanguageModel(preference(PREF_LLM_ENDPOINT, DEFAULT_LLM_ENDPOINT),
                preference(PREF_LLM_MODEL, DEFAULT_LLM_MODEL), preference(PREF_LLM_AUTH, ""));
        ai = new AiSession(this, client, stt, new dev.myvu.sample.ai.OfflineCommands(this, client, activeLlm), null);
        ai.setSpokenFollowUpTurns(autoDialogue);
        ai.attach();
        MyvuService.ringAiTrigger = () -> { if (ai != null) ai.requestVoiceStart(); };
        appendLine("OFFLINE: ярче / темнее / громче / тише / следующая / предыдущая / выбрать / синхронизировать время");
        appendLine("LOCAL + AI: команды локально; остальные фразы отправляются в AI. Ответить → текст → отправить/отмена, каждую фразу — новым нажатием AI.");
    }

    private void calibrateArrows() {
        final MyvuClient client = MyvuService.client();
        if (client == null || client.state() != ConnectionState.READY) {
            Toast.makeText(this, "Сначала подключи очки", Toast.LENGTH_SHORT).show(); return;
        }
        String[] options = {"Тест SDK: налево · код 3", "Тест SDK: направо · код 2", "Закрыть HUD"};
        new AlertDialog.Builder(this).setTitle("Только на месте · тест, не маршрут")
                .setItems(options, (dialog, index) -> {
                    try {
                        if (index == 2) client.sendAction(dev.myvu.sdk.nav.NavCommands.buildStop(),
                                dev.myvu.sdk.nav.NavCommands.FRAME_TARGET_PKG, dev.myvu.sdk.nav.NavCommands.SOURCE_PKG);
                        else {
                            int code = index == 0 ? 3 : 2;
                            String label = index == 0 ? "ТЕСТ НАЛЕВО" : "ТЕСТ НАПРАВО";
                            client.sendAction(dev.myvu.sdk.nav.NavCommands.buildStart(code,0,0,0,label,20,"",0,0,0,0,0,false,false),
                                    dev.myvu.sdk.nav.NavCommands.LAUNCH_TARGET_PKG, dev.myvu.sdk.nav.NavCommands.SOURCE_PKG);
                            client.connectionHandler().postDelayed(() -> {
                                try { client.sendAction(dev.myvu.sdk.nav.NavCommands.buildNaviInfo(code,0,0,0,label,20,"",0,0,0,0),
                                        dev.myvu.sdk.nav.NavCommands.FRAME_TARGET_PKG, dev.myvu.sdk.nav.NavCommands.SOURCE_PKG); }
                                catch (Exception e) { SdkLog.warn("HUD calibration update failed"); }
                            }, 1500);
                            client.connectionHandler().postDelayed(() -> {
                                try { client.sendAction(dev.myvu.sdk.nav.NavCommands.buildStop(),
                                        dev.myvu.sdk.nav.NavCommands.FRAME_TARGET_PKG, dev.myvu.sdk.nav.NavCommands.SOURCE_PKG); }
                                catch (Exception ignored) {}
                            }, 15000);
                        }
                    } catch (Exception e) { appendLine("HUD test failed: " + e.getMessage()); }
                }).setNegativeButton("Отмена", null).show();
    }

    private void translateText() {
        EditText language = textField("На какой язык", "English");
        EditText input = textField("Текст для перевода", ""); input.setSingleLine(false);
        LinearLayout fields = new LinearLayout(this); fields.setOrientation(LinearLayout.VERTICAL);
        fields.setPadding(dp(20), dp(8), dp(20), dp(8)); fields.addView(language); fields.addView(input);
        new AlertDialog.Builder(this).setTitle("Перевод через твой AI")
                .setMessage("Текст отправляется в настроенный AI. Нужен интернет; результат появится на телефоне и подключённых очках.")
                .setView(fields).setNegativeButton("Отмена", null).setPositiveButton("Перевести", (d, w) -> {
                    String text = input.getText().toString().trim(); String lang = language.getText().toString().trim();
                    if (text.isEmpty() || lang.isEmpty()) return;
                    MODEL_WORKER.execute(() -> {
                        try {
                            OpenAiLanguageModel translator = new OpenAiLanguageModel(
                                    preference(PREF_LLM_ENDPOINT, DEFAULT_LLM_ENDPOINT), preference(PREF_LLM_MODEL, DEFAULT_LLM_MODEL), preference(PREF_LLM_AUTH, ""));
                            String result = translator.reply("Translate the following text into " + lang
                                    + ". Output only the translation, without explanations:\n" + text);
                            runOnUiThread(() -> {
                                new AlertDialog.Builder(this).setTitle("Перевод").setMessage(result).setPositiveButton("OK", null).show();
                                MyvuClient client = MyvuService.client();
                                if (client != null && client.state() == ConnectionState.READY)
                                    client.openTeleprompter(result, "Перевод");
                            });
                        } catch (Exception e) { runOnUiThread(() -> Toast.makeText(this, "Перевод недоступен: " + e.getMessage(), Toast.LENGTH_LONG).show()); }
                    });
                }).show();
    }

    private String preference(String key, String fallback) {
        String value = getSharedPreferences(AI_PREFS, MODE_PRIVATE).getString(key, fallback);
        return value == null ? fallback : value.trim();
    }

    private void showAiKeyDialog() {
        SharedPreferences prefs = getSharedPreferences(AI_PREFS, MODE_PRIVATE);
        boolean hasAuth = !preference(PREF_LLM_AUTH, "").isEmpty();

        LinearLayout fields = new LinearLayout(this);
        fields.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(20);
        fields.setPadding(pad, dp(8), pad, 0);

        EditText sttEndpoint = textField("STT audio-transcriptions URL",
                preference(PREF_STT_ENDPOINT, DEFAULT_STT_ENDPOINT));
        EditText sttModel = textField("STT model",
                preference(PREF_STT_MODEL, DEFAULT_STT_MODEL));
        EditText endpoint = textField("AI chat-completions URL",
                preference(PREF_LLM_ENDPOINT, DEFAULT_LLM_ENDPOINT));
        EditText model = textField("AI model", preference(PREF_LLM_MODEL, DEFAULT_LLM_MODEL));
        EditText auth = secretField("AI auth: token or user:password"
                + (hasAuth ? " (saved)" : ""));
        fields.addView(sttEndpoint);
        fields.addView(sttModel);
        fields.addView(endpoint);
        fields.addView(model);
        fields.addView(auth);

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("AI API keys")
                .setMessage("GigaAM transcribes the glasses' audio; your model answers it. "
                        + "The same auth protects both endpoints. Leave saved auth blank to keep it.")
                .setView(fields)
                .setNegativeButton("Cancel", null)
                .setNeutralButton("Clear", null)
                .setPositiveButton("Save", null)
                .create();

        dialog.setOnShowListener(ignored -> {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                String sttEndpointValue = sttEndpoint.getText().toString().trim();
                String sttModelValue = sttModel.getText().toString().trim();
                String endpointValue = endpoint.getText().toString().trim();
                String modelValue = model.getText().toString().trim();
                String authValue = auth.getText().toString().trim();
                SharedPreferences.Editor edit = prefs.edit();
                if (!sttEndpointValue.isEmpty()) edit.putString(PREF_STT_ENDPOINT, sttEndpointValue);
                if (!sttModelValue.isEmpty()) edit.putString(PREF_STT_MODEL, sttModelValue);
                if (!endpointValue.isEmpty()) edit.putString(PREF_LLM_ENDPOINT, endpointValue);
                if (!modelValue.isEmpty()) edit.putString(PREF_LLM_MODEL, modelValue);
                if (!authValue.isEmpty()) edit.putString(PREF_LLM_AUTH, authValue);
                edit.apply();
                boolean ready = !preference(PREF_STT_ENDPOINT, DEFAULT_STT_ENDPOINT).isEmpty()
                        && !preference(PREF_STT_MODEL, DEFAULT_STT_MODEL).isEmpty()
                        && !preference(PREF_LLM_ENDPOINT, DEFAULT_LLM_ENDPOINT).isEmpty()
                        && !preference(PREF_LLM_MODEL, DEFAULT_LLM_MODEL).isEmpty();
                Toast.makeText(this, ready ? "AI keys saved" : "Both keys are required",
                        Toast.LENGTH_SHORT).show();
                if (ready) dialog.dismiss();
            });
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> {
                prefs.edit().clear().apply();
                Toast.makeText(this, "AI keys cleared", Toast.LENGTH_SHORT).show();
                dialog.dismiss();
            });
        });
        dialog.show();
    }

    private EditText secretField(String hint) {
        EditText field = new EditText(this);
        field.setHint(hint);
        field.setSingleLine(true);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        return field;
    }

    private EditText textField(String hint, String value) {
        EditText field = new EditText(this);
        field.setHint(hint);
        field.setText(value);
        field.setSingleLine(true);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        return field;
    }

    private void exportLogs() {
        try {
            File dir = new File(getCacheDir(), "logs");
            if (!dir.exists() && !dir.mkdirs()) {
                throw new IllegalStateException("could not create log directory");
            }
            String stamp = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date());
            File file = new File(dir, "myvu-diagnostics-" + stamp + ".txt");
            try (OutputStreamWriter out = new OutputStreamWriter(
                    new FileOutputStream(file), StandardCharsets.UTF_8)) {
                out.write("MYVU Sample diagnostics\n");
                out.write("appVersion=" + BuildConfig.VERSION_NAME + " (" + BuildConfig.VERSION_CODE + ")\n");
                out.write("device=" + Build.MANUFACTURER + " " + Build.MODEL + "\n");
                out.write("android=" + Build.VERSION.RELEASE + " sdk=" + Build.VERSION.SDK_INT + "\n");
                MyvuClient client = MyvuService.client();
                out.write("connectionState=" + (client == null ? "NO_CLIENT" : client.state()) + "\n");
                out.write("bluetoothConnectPermission=" + permissionState(Manifest.permission.BLUETOOTH_CONNECT) + "\n");
                out.write("bluetoothScanPermission=" + permissionState(Manifest.permission.BLUETOOTH_SCAN) + "\n");
                out.write("sttEndpoint=" + preference(PREF_STT_ENDPOINT, DEFAULT_STT_ENDPOINT) + "\n");
                out.write("sttModel=" + preference(PREF_STT_MODEL, DEFAULT_STT_MODEL) + "\n");
                out.write("llmEndpoint=" + preference(PREF_LLM_ENDPOINT, DEFAULT_LLM_ENDPOINT) + "\n");
                out.write("llmModel=" + preference(PREF_LLM_MODEL, DEFAULT_LLM_MODEL) + "\n");
                out.write("llmAuthConfigured=" + !preference(PREF_LLM_AUTH, "").isEmpty() + "\n");
                out.write("\n--- SDK log (includes TRACE) ---\n");
                for (String line : LOG.exportHistory()) out.write(line + "\n");
            }

            android.net.Uri uri = FileProvider.getUriForFile(
                    this, BuildConfig.APPLICATION_ID + ".fileprovider", file);
            Intent share = new Intent(Intent.ACTION_SEND)
                    .setType("text/plain")
                    .putExtra(Intent.EXTRA_SUBJECT, "MYVU diagnostics")
                    .putExtra(Intent.EXTRA_STREAM, uri)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(share, "Send MYVU diagnostics"));
        } catch (Exception e) {
            appendLine("!! log export failed: " + e.getMessage());
            Toast.makeText(this, "Log export failed: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private String permissionState(String permission) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return "not-required";
        return checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
                ? "granted" : "denied";
    }

    // --------------------------------------------------------- permissions

    private void requestPermissions() {
        java.util.ArrayList<String> needed = new java.util.ArrayList<>();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            addIfMissing(needed, Manifest.permission.BLUETOOTH_CONNECT);
            addIfMissing(needed, Manifest.permission.BLUETOOTH_SCAN);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            addIfMissing(needed, Manifest.permission.POST_NOTIFICATIONS);
        }
        if (!needed.isEmpty()) {
            requestPermissions(needed.toArray(new String[0]), 1);
        }
    }

    private void addIfMissing(List<String> out, String permission) {
        if (checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED) {
            out.add(permission);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions,
                                           @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        for (int r : grantResults) {
            if (r != PackageManager.PERMISSION_GRANTED) {
                Toast.makeText(this, "Bluetooth permissions are required",
                        Toast.LENGTH_LONG).show();
                return;
            }
        }
    }

    // --------------------------------------------------------------- log

    @Override
    public void onLine(String line) {
        appendLine(line);
    }

    private void appendLine(String line) {
        logView.append(line + "\n");
        logScroll.post(() -> logScroll.fullScroll(View.FOCUS_DOWN));
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
