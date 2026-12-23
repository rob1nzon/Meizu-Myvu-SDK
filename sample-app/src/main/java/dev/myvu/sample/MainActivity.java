package dev.myvu.sample;

import android.Manifest;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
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

import dev.myvu.sdk.ConnectionState;
import dev.myvu.sdk.MyvuClient;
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
    static {
        // Route the SDK's diagnostics into our on-screen pane.
        SdkLog.setLogger(LOG);
    }

    private TextView statusView;
    private TextView assistantView;
    private TextView ringStatusView;
    private Button ringButton;
    private Button shoppingButton;
    private com.google.android.material.materialswitch.MaterialSwitch hermesSwitch;
    private TextView logView;
    private ScrollView logScroll;
    private final android.os.Handler uiHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable statusRefresh = new Runnable() {
        @Override public void run() {
            refreshDashboard();
            uiHandler.postDelayed(this, 1000);
        }
    };

    private final MyvuClient.Listener stateListener = new MyvuClient.Listener() {
        @Override
        public void onConnectionStateChanged(ConnectionState state) {
            runOnUiThread(() -> updateConnectionState(state));
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setStatusBarColor(0xff080d18);
        getWindow().setNavigationBarColor(0xff080d18);
        setContentView(buildUi());
        requestPermissions();
    }

    @Override
    protected void onStart() {
        super.onStart();
        LOG.addListener(this);
        logView.setText("");
        for (String line : LOG.history()) appendLine(line);
        MyvuClient client = MyvuService.client();
        if (client != null) {
            client.addListener(stateListener);
            updateConnectionState(client.state());
        } else {
            updateConnectionState(ConnectionState.IDLE);
        }
        refreshDashboard();
        uiHandler.post(statusRefresh);
    }

    @Override
    protected void onStop() {
        LOG.removeListener(this);
        uiHandler.removeCallbacks(statusRefresh);
        MyvuClient client = MyvuService.client();
        if (client != null) client.removeListener(stateListener);
        super.onStop();
    }

    // --------------------------------------------------------------- UI

    private View buildUi() {
        ScrollView page = new ScrollView(this);
        page.setFillViewport(true);
        page.setClipToPadding(false);
        page.setBackgroundColor(0xff080d18);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(20), dp(28), dp(20), dp(36));
        page.addView(root);
        TextView brand = heading(root, "MYVU CONNECT", 13);
        brand.setTextColor(0xff63e6cb);
        brand.setLetterSpacing(0.18f);
        TextView title = heading(root, "Очки, которые просто работают", 29);
        title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        TextView subtitle = heading(root, "Навигация, уведомления, голос и кольцо — в одном месте.", 14);
        subtitle.setTextColor(0xff91a4bf);
        subtitle.setPadding(0, 0, 0, dp(18));

        LinearLayout statusCard = card(root);
        statusView = label(statusCard, "Подключение запускается", 20, 0xfff4f7fb);
        statusView.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        assistantView = label(statusCard, "AI · запускается", 13, 0xffaebcd0);
        ringStatusView = label(statusCard, "Кольцо · не выбрано", 13, 0xffaebcd0);

        section(root, "БЫСТРОЕ ДЕЙСТВИЕ");
        root.addView(primaryButton("Говорить сейчас", v -> serviceAction(MyvuService.ACTION_AI_VOICE)));
        root.addView(button("Переподключить очки", v -> serviceAction(MyvuService.ACTION_RECONNECT)));

        section(root, "НА ОЧКАХ");
        LinearLayout features = card(root);
        com.google.android.material.materialswitch.MaterialSwitch mirror = switchRow(
                "Уведомления", "Показывать выбранные приложения");
        mirror.setChecked(getSharedPreferences("push", MODE_PRIVATE).getBoolean("enabled", false));
        mirror.setOnCheckedChangeListener((view, checked) -> getSharedPreferences("push", MODE_PRIVATE)
                .edit().putBoolean("enabled", checked).apply());
        features.addView(mirror);
        divider(features);
        com.google.android.material.materialswitch.MaterialSwitch navigation = switchRow(
                "Навигация", "Яндекс, Google и 2ГИС");
        navigation.setChecked(getSharedPreferences("push", MODE_PRIVATE).getBoolean("navigation", false));
        navigation.setOnCheckedChangeListener((view, enabled) -> getSharedPreferences("push", MODE_PRIVATE)
                .edit().putBoolean("navigation", enabled).apply());
        features.addView(navigation);
        divider(features);
        hermesSwitch = switchRow("Hermes", "Долгое нажатие кольца — Hermes вместо обычного AI");
        hermesSwitch.setChecked(getSharedPreferences(AssistantController.PREFS, MODE_PRIVATE)
                .getBoolean(AssistantController.PREF_VOICE_HERMES, false));
        hermesSwitch.setOnCheckedChangeListener((view, enabled) -> {
            getSharedPreferences(AssistantController.PREFS, MODE_PRIVATE)
                    .edit().putBoolean(AssistantController.PREF_VOICE_HERMES, enabled).apply();
            serviceAction(MyvuService.ACTION_AI_REFRESH);
        });
        features.addView(hermesSwitch);
        root.addView(button("Новая сессия Hermes", v -> serviceAction(MyvuService.ACTION_HERMES_RESET)));

        shoppingButton = button("Список покупок", v -> showShoppingListDialog());
        root.addView(shoppingButton);

        section(root, "КОЛЬЦО");
        ringButton = button("Подключить кольцо", v -> showRingMenu());
        root.addView(ringButton);

        section(root, "НАСТРОЙКИ");
        root.addView(button("AI и распознавание", v -> showAiKeyDialog()));
        root.addView(button("Приложения для уведомлений", v -> selectNotificationApps()));
        root.addView(button("Доступ к уведомлениям", v -> startActivity(
                new Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))));
        root.addView(button("Погода", v -> configureWeather()));

        section(root, "ДИАГНОСТИКА");
        root.addView(button("Отправить логи", v -> exportLogs()));
        logView = new TextView(this);
        logView.setTextColor(0xff91a4bf);
        logView.setTextSize(11);
        logView.setTypeface(android.graphics.Typeface.MONOSPACE);
        logView.setPadding(dp(12), dp(10), dp(12), dp(10));
        logScroll = new ScrollView(this);
        logScroll.setBackground(rounded(0xff101a2b, 14));
        logScroll.addView(logView);
        logScroll.setVisibility(View.GONE);
        root.addView(logScroll, new LinearLayout.LayoutParams(-1, dp(160)));
        root.addView(button("Показать технический лог", v -> {
            boolean show = logScroll.getVisibility() != View.VISIBLE;
            logScroll.setVisibility(show ? View.VISIBLE : View.GONE);
            ((Button) v).setText(show ? "Скрыть технический лог" : "Показать технический лог");
        }));
        return page;
    }

    private void refreshDashboard() {
        if (assistantView != null) assistantView.setText("AI · " + MyvuService.assistantStatus());
        SharedPreferences prefs = getSharedPreferences(MyvuService.RING_PREFS, MODE_PRIVATE);
        String mac = prefs.getString(MyvuService.PREF_RING_MAC, null);
        String name = prefs.getString(MyvuService.PREF_RING_NAME, "R08");
        boolean enabled = !prefs.contains(MyvuService.PREF_RING_ENABLED)
                || prefs.getBoolean(MyvuService.PREF_RING_ENABLED, true);
        if (ringStatusView != null) {
            ringStatusView.setText(mac == null ? "Кольцо · не выбрано"
                    : "Кольцо · " + name + (enabled ? " · автоматически" : " · выключено"));
        }
        if (ringButton != null) ringButton.setText(mac == null ? "Подключить кольцо" : name + " · настроить");
        if (shoppingButton != null) {
            SharedPreferences shopping = getSharedPreferences(MyvuService.SHOPPING_PREFS, MODE_PRIVATE);
            ShoppingList list = ShoppingList.parse(shopping.getString(MyvuService.PREF_SHOPPING_TEXT, ""));
            boolean active = shopping.getBoolean(MyvuService.PREF_SHOPPING_ACTIVE, false) && !list.isEmpty();
            shoppingButton.setText(list.isEmpty() ? "Список покупок"
                    : "Список покупок" + (active ? " · на очках" : " · сохранён"));
        }
    }

    private void updateConnectionState(ConnectionState state) {
        if (statusView == null) return;
        String text;
        int color;
        switch (state) {
            case READY: text = "●  Очки подключены"; color = 0xff63e6cb; break;
            case FAILED: text = "●  Не удалось подключиться"; color = 0xffff7b86; break;
            case BONDING: text = "●  Сопряжение с очками"; color = 0xffffc857; break;
            case CONNECTING: case PAIRING: case SESSION:
                text = "●  Подключаем очки…"; color = 0xffffc857; break;
            default: text = "●  Очки не подключены"; color = 0xff91a4bf;
        }
        statusView.setText(text);
        statusView.setTextColor(color);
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

    private LinearLayout card(LinearLayout root) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(18), dp(16), dp(18), dp(16));
        card.setBackground(rounded(0xff121d2f, 20));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = dp(4);
        root.addView(card, lp);
        return card;
    }

    private TextView label(LinearLayout root, String text, int size, int color) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextSize(size);
        view.setTextColor(color);
        view.setPadding(0, dp(3), 0, dp(3));
        root.addView(view);
        return view;
    }

    private com.google.android.material.materialswitch.MaterialSwitch switchRow(String title, String subtitle) {
        com.google.android.material.materialswitch.MaterialSwitch view =
                new com.google.android.material.materialswitch.MaterialSwitch(this);
        view.setText(title + "\n" + subtitle);
        view.setTextColor(0xffeaf0f8);
        view.setTextSize(15);
        view.setGravity(Gravity.CENTER_VERTICAL);
        view.setPadding(0, dp(7), 0, dp(7));
        view.setMinHeight(dp(58));
        view.setSwitchPadding(dp(16));
        return view;
    }

    private void divider(LinearLayout root) {
        View line = new View(this);
        line.setBackgroundColor(0xff26344a);
        root.addView(line, new LinearLayout.LayoutParams(-1, dp(1)));
    }

    private android.graphics.drawable.GradientDrawable rounded(int color, int radius) {
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setColor(color);
        bg.setCornerRadius(dp(radius));
        return bg;
    }

    private Button button(String text, View.OnClickListener onClick) {
        com.google.android.material.button.MaterialButton b =
                new com.google.android.material.button.MaterialButton(this);
        b.setText(text);
        b.setTextColor(0xffe6edf7);
        b.setTextSize(15);
        b.setAllCaps(false);
        b.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        b.setPadding(dp(18), dp(10), dp(18), dp(10));
        b.setCornerRadius(dp(16));
        b.setBackgroundTintList(ColorStateList.valueOf(0xff17243a));
        b.setRippleColor(ColorStateList.valueOf(0xff31536a));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(54));
        lp.bottomMargin = dp(8);
        b.setLayoutParams(lp);
        b.setOnClickListener(onClick);
        return b;
    }

    private Button primaryButton(String text, View.OnClickListener onClick) {
        com.google.android.material.button.MaterialButton b =
                (com.google.android.material.button.MaterialButton) button(text, onClick);
        b.setTextColor(0xff06130f);
        b.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        b.setBackgroundTintList(ColorStateList.valueOf(0xff63e6cb));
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
        if (manager == null || manager.getAdapter() == null || !manager.getAdapter().isEnabled()) {
            Toast.makeText(this, "Включи Bluetooth", Toast.LENGTH_SHORT).show(); return;
        }
        ringScanner = manager.getAdapter().getBluetoothLeScanner();
        if (ringScanner == null) {
            Toast.makeText(this, "BLE-поиск сейчас недоступен", Toast.LENGTH_SHORT).show(); return;
        }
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

    private void serviceAction(String action) {
        androidx.core.content.ContextCompat.startForegroundService(this,
                new Intent(this, MyvuService.class).setAction(action));
    }

    private void showShoppingListDialog() {
        SharedPreferences prefs = getSharedPreferences(MyvuService.SHOPPING_PREFS, MODE_PRIVATE);
        ShoppingList saved = ShoppingList.parse(prefs.getString(MyvuService.PREF_SHOPPING_TEXT, ""));
        boolean active = prefs.getBoolean(MyvuService.PREF_SHOPPING_ACTIVE, false) && !saved.isEmpty();

        EditText input = new EditText(this);
        input.setHint("Молоко\nХлеб\nЯблоки");
        input.setText(saved.editorText());
        input.setTextColor(0xffe6edf7);
        input.setHintTextColor(0xff71839d);
        input.setGravity(Gravity.TOP | Gravity.START);
        input.setMinLines(7);
        input.setMaxLines(14);
        input.setPadding(dp(18), dp(14), dp(18), dp(14));
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);

        AlertDialog.Builder builder = new AlertDialog.Builder(this)
                .setTitle("Список покупок")
                .setMessage("Каждая строка — товар. Свайп кольцом выбирает, удержание запускает AI.")
                .setView(input)
                .setNegativeButton("Отмена", null)
                .setPositiveButton("Показать на очках", null);
        if (active) builder.setNeutralButton("Закрыть на очках", null);
        AlertDialog dialog = builder.create();
        dialog.setOnShowListener(ignored -> {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                ShoppingList list = ShoppingList.parse(input.getText().toString());
                if (list.isEmpty()) {
                    input.setError("Добавь хотя бы один товар");
                    return;
                }
                Intent intent = new Intent(this, MyvuService.class)
                        .setAction(MyvuService.ACTION_SHOPPING_OPEN)
                        .putExtra(MyvuService.EXTRA_SHOPPING_TEXT, list.editorText());
                androidx.core.content.ContextCompat.startForegroundService(this, intent);
                MyvuClient client = MyvuService.client();
                Toast.makeText(this, client != null && client.state() == ConnectionState.READY
                        ? "Список открыт на очках"
                        : "Список сохранён; откроется после подключения", Toast.LENGTH_SHORT).show();
                dialog.dismiss();
                refreshDashboard();
            });
            if (active) dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> {
                serviceAction(MyvuService.ACTION_SHOPPING_CLOSE);
                Toast.makeText(this, "Режим покупок закрыт", Toast.LENGTH_SHORT).show();
                dialog.dismiss();
                refreshDashboard();
            });
        });
        dialog.show();
    }

    private void showRingMenu() {
        SharedPreferences prefs = getSharedPreferences(MyvuService.RING_PREFS, MODE_PRIVATE);
        String savedMac = prefs.getString(MyvuService.PREF_RING_MAC, null);
        String savedName = prefs.getString(MyvuService.PREF_RING_NAME, "R08");
        java.util.ArrayList<String> actions = new java.util.ArrayList<>();
        if (savedMac != null) actions.add("Переподключить " + savedName);
        actions.add("Выбрать сопряжённое R08");
        actions.add("Найти новое кольцо");
        if (savedMac != null) actions.add("Отключить автоподключение");
        new AlertDialog.Builder(this).setTitle("Кольцо · COLMI R08")
                .setItems(actions.toArray(new String[0]), (dialog, index) -> {
                    String selected = actions.get(index);
                    if (selected.startsWith("Переподключить")) {
                        connectSelectedRing(savedMac, savedName);
                    } else if (selected.startsWith("Выбрать")) {
                        selectPairedRing();
                    } else if (selected.startsWith("Найти")) {
                        scanRing();
                    } else {
                        serviceAction(MyvuService.ACTION_RING_STOP);
                        Toast.makeText(this, "Автоподключение кольца выключено", Toast.LENGTH_SHORT).show();
                        refreshDashboard();
                    }
                }).setNegativeButton("Закрыть", null).show();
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
                            runOnUiThread(() -> {
                                appendLine("GigaAM: SHA-256 проверен, модель готова");
                                serviceAction(MyvuService.ACTION_AI_REFRESH);
                            });
                        } catch (Exception e) { runOnUiThread(() -> appendLine("GigaAM download failed: " + e.getMessage())); }
                        finally { downloadingModel = false; }
                    });
                }).show();
    }
    private String preference(String key, String fallback) {
        String value = getSharedPreferences(AssistantController.PREFS, MODE_PRIVATE)
                .getString(key, fallback);
        return value == null ? fallback : value.trim();
    }

    private void showAiKeyDialog() {
        SharedPreferences prefs = getSharedPreferences(AssistantController.PREFS, MODE_PRIVATE);
        boolean hasAuth = !preference(AssistantController.PREF_LLM_AUTH, "").isEmpty();

        LinearLayout fields = new LinearLayout(this);
        fields.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(20);
        fields.setPadding(pad, dp(8), pad, 0);

        EditText sttEndpoint = textField("STT audio-transcriptions URL",
                preference(AssistantController.PREF_STT_ENDPOINT, AssistantController.DEFAULT_STT_ENDPOINT));
        EditText sttModel = textField("STT model",
                preference(AssistantController.PREF_STT_MODEL, AssistantController.DEFAULT_STT_MODEL));
        EditText endpoint = textField("AI chat-completions URL",
                preference(AssistantController.PREF_LLM_ENDPOINT, AssistantController.DEFAULT_LLM_ENDPOINT));
        EditText model = textField("AI model", preference(
                AssistantController.PREF_LLM_MODEL, AssistantController.DEFAULT_LLM_MODEL));
        EditText auth = secretField("AI auth: token or user:password"
                + (hasAuth ? " (saved)" : ""));
        fields.addView(sttEndpoint);
        fields.addView(sttModel);
        fields.addView(endpoint);
        fields.addView(model);
        fields.addView(auth);
        EditText hermesAuth = secretField("Hermes API key (separate from AI above)");
        fields.addView(hermesAuth);

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("AI API keys")
                .setMessage("GigaAM transcribes the glasses' audio; your model answers it. "
                        + "The same auth protects both endpoints. Leave saved auth blank to keep it.")
                .setView(fields)
                .setNegativeButton("Cancel", null)
                .setNeutralButton("Локальная речь", null)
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
                if (!sttEndpointValue.isEmpty()) edit.putString(AssistantController.PREF_STT_ENDPOINT, sttEndpointValue);
                if (!sttModelValue.isEmpty()) edit.putString(AssistantController.PREF_STT_MODEL, sttModelValue);
                if (!endpointValue.isEmpty()) edit.putString(AssistantController.PREF_LLM_ENDPOINT, endpointValue);
                if (!modelValue.isEmpty()) edit.putString(AssistantController.PREF_LLM_MODEL, modelValue);
                if (!authValue.isEmpty()) edit.putString(AssistantController.PREF_LLM_AUTH, authValue);
                String hermesAuthValue = hermesAuth.getText().toString().trim();
                if (!hermesAuthValue.isEmpty()) {
                    edit.putString(AssistantController.PREF_HERMES_AUTH, hermesAuthValue);
                }
                edit.apply();
                boolean ready = !preference(AssistantController.PREF_STT_ENDPOINT, AssistantController.DEFAULT_STT_ENDPOINT).isEmpty()
                        && !preference(AssistantController.PREF_STT_MODEL, AssistantController.DEFAULT_STT_MODEL).isEmpty()
                        && !preference(AssistantController.PREF_LLM_ENDPOINT, AssistantController.DEFAULT_LLM_ENDPOINT).isEmpty()
                        && !preference(AssistantController.PREF_LLM_MODEL, AssistantController.DEFAULT_LLM_MODEL).isEmpty();
                Toast.makeText(this, ready ? "AI keys saved" : "Both keys are required",
                        Toast.LENGTH_SHORT).show();
                if (ready) {
                    serviceAction(MyvuService.ACTION_AI_REFRESH);
                    dialog.dismiss();
                }
            });
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> {
                dialog.dismiss();
                downloadGiga();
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
                out.write("assistantStatus=" + MyvuService.assistantStatus() + "\n");
                out.write("sttEndpoint=" + preference(AssistantController.PREF_STT_ENDPOINT, AssistantController.DEFAULT_STT_ENDPOINT) + "\n");
                out.write("sttModel=" + preference(AssistantController.PREF_STT_MODEL, AssistantController.DEFAULT_STT_MODEL) + "\n");
                out.write("llmEndpoint=" + preference(AssistantController.PREF_LLM_ENDPOINT, AssistantController.DEFAULT_LLM_ENDPOINT) + "\n");
                out.write("llmModel=" + preference(AssistantController.PREF_LLM_MODEL, AssistantController.DEFAULT_LLM_MODEL) + "\n");
                out.write("llmAuthConfigured=" + !preference(AssistantController.PREF_LLM_AUTH, "").isEmpty() + "\n");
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
        } else {
            MyvuService.start(this, null);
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
        if (requestCode == 2) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) scanRing();
            else Toast.makeText(this, "Для BLE-поиска нужен доступ к местоположению",
                    Toast.LENGTH_LONG).show();
            return;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                && (checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
                || checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) != PackageManager.PERMISSION_GRANTED)) {
            Toast.makeText(this, "Без разрешения Bluetooth очки не подключить",
                    Toast.LENGTH_LONG).show();
            return;
        }
        // Notification permission is optional. A denial must not prevent the
        // glasses connection and used to leave the whole app inert on Android 13+.
        MyvuService.start(this, null);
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
