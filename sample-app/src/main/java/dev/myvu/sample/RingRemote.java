package dev.myvu.sample;

import android.bluetooth.*;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import dev.myvu.sdk.util.SdkLog;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

/** R08 touch-only remote. No firmware, health, binding or reset commands. */
// All GATT entry points are guarded by permitted(); service catches connection failures.
@android.annotation.SuppressLint("MissingPermission")
public final class RingRemote {
    public static final UUID SERVICE_UUID = UUID.fromString("6e40fff0-b5a3-f393-e0a9-e50e24dcca9e");
    private static final UUID WRITE = UUID.fromString("6e400002-b5a3-f393-e0a9-e50e24dcca9e");
    private static final UUID NOTIFY = UUID.fromString("6e400003-b5a3-f393-e0a9-e50e24dcca9e");
    private static final UUID CCCD = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");
    private final Handler main = new Handler(Looper.getMainLooper());
    public interface Listener {
        void onGesture(int gesture);
        void onReady();
        void onDisconnected();
    }
    private final Listener listener;
    private Context context;
    private boolean permitted() {
        return context != null && (android.os.Build.VERSION.SDK_INT < 31
                || context.checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT)
                == android.content.pm.PackageManager.PERMISSION_GRANTED);
    }
    private BluetoothGatt gatt;
    private BluetoothGattCharacteristic write;
    private long lastGesture;
    private int initStep;
    private boolean disablingGestures;
    private boolean disableWriteIssued;
    public RingRemote(Listener listener) { this.listener = listener; }

    /** Returns only already-paired R08/COLMI devices; no BLE scan is started. */
    public static List<BluetoothDevice> bondedRings(Context context) {
        if (android.os.Build.VERSION.SDK_INT >= 31
                && context.checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT)
                != android.content.pm.PackageManager.PERMISSION_GRANTED) return Collections.emptyList();
        BluetoothManager manager = (BluetoothManager) context.getSystemService(Context.BLUETOOTH_SERVICE);
        if (manager == null || manager.getAdapter() == null) return Collections.emptyList();
        List<BluetoothDevice> rings = new ArrayList<>();
        for (BluetoothDevice device : manager.getAdapter().getBondedDevices()) {
            String name = device.getName() == null ? "" : device.getName();
            String upper = name.toUpperCase(java.util.Locale.ROOT);
            boolean matchingService = false;
            android.os.ParcelUuid[] uuids = device.getUuids();
            if (uuids != null) for (android.os.ParcelUuid uuid : uuids) {
                if (SERVICE_UUID.equals(uuid.getUuid())) { matchingService = true; break; }
            }
            if (matchingService || upper.contains("R08") || upper.contains("COLMI")) rings.add(device);
        }
        rings.sort((a, b) -> {
            String an = a.getName() == null ? "" : a.getName();
            String bn = b.getName() == null ? "" : b.getName();
            return an.compareToIgnoreCase(bn);
        });
        return rings;
    }
    public void connect(Context ctx, String mac) {
        close();
        context = ctx.getApplicationContext();
        if (!permitted()) throw new SecurityException("Bluetooth connect permission required");
        BluetoothManager manager = (BluetoothManager) ctx.getSystemService(Context.BLUETOOTH_SERVICE);
        SdkLog.log("R08: connecting " + mac);
        gatt = manager.getAdapter().getRemoteDevice(mac).connectGatt(ctx, false, callback, BluetoothDevice.TRANSPORT_LE);
    }
    public void close() {
        main.removeCallbacksAndMessages(null);
        if (gatt != null) { try { gatt.disconnect(); gatt.close(); } catch (SecurityException ignored) {} gatt = null; }
        write = null;
        initStep = 0;
        disablingGestures = false;
        disableWriteIssued = false;
    }

    /** Disables the power-hungry touch IC, then closes GATT after the write or a safety timeout. */
    public void disableGesturesAndClose() {
        main.removeCallbacksAndMessages(null);
        BluetoothGatt source = gatt;
        if (!permitted() || source == null || write == null) {
            close();
            return;
        }
        disablingGestures = true;
        disableWriteIssued = false;
        initStep = 0;
        SdkLog.log("R08: disabling touch sensor before disconnect");
        // Normally there is no write in flight. If there is, its callback sends
        // TOUCH_DISABLE immediately; this fallback covers an idle GATT queue.
        main.postDelayed(() -> sendTouchDisable(source), 400);
        main.postDelayed(() -> {
            if (source == gatt) {
                SdkLog.warn("R08: touch-disable timeout; closing GATT");
                close();
            }
        }, 1200);
    }

    static byte[] frame(int... values) {
        if (values.length > 15) throw new IllegalArgumentException("R08 command is limited to 15 bytes");
        byte[] frame = new byte[16];
        for (int i = 0; i < values.length; i++) frame[i] = (byte) values[i];
        for (int i = 0; i < 15; i++) frame[15] += frame[i];
        return frame;
    }

    private void command(BluetoothGatt source, int... values) {
        if (!permitted() || source != gatt || write == null) return;
        write.setWriteType(BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT);
        write.setValue(frame(values));
        if (!source.writeCharacteristic(write)) fail(source, "write rejected");
    }

    private void sendTouchDisable(BluetoothGatt source) {
        if (!disablingGestures || disableWriteIssued || source != gatt) return;
        disableWriteIssued = true;
        command(source, 0x3b, 1, 0, 1, 0);
    }
    private void fail(BluetoothGatt source, String reason) {
        SdkLog.warn("R08: " + reason);
        main.post(() -> {
            if (source != gatt) return;
            close();
            listener.onDisconnected();
        });
    }
    private final BluetoothGattCallback callback = new BluetoothGattCallback() {
        @Override public void onConnectionStateChange(BluetoothGatt g, int status, int state) {
            if (!permitted() || g != gatt) return;
            SdkLog.log("R08: GATT status=" + status + " state=" + state);
            if (status == BluetoothGatt.GATT_SUCCESS && state == BluetoothProfile.STATE_CONNECTED) g.discoverServices();
            else if (state == BluetoothProfile.STATE_DISCONNECTED) main.post(() -> {
                if (g != gatt) return;
                close();
                listener.onDisconnected();
            });
        }
        @Override public void onServicesDiscovered(BluetoothGatt g, int status) {
            if (!permitted() || g != gatt) return;
            BluetoothGattService svc = g.getService(SERVICE_UUID);
            if (status != 0 || svc == null) { fail(g, "UART service missing"); return; }
            write = svc.getCharacteristic(WRITE);
            BluetoothGattCharacteristic notify = svc.getCharacteristic(NOTIFY);
            if (write == null || notify == null) { fail(g, "characteristics missing"); return; }
            BluetoothGattDescriptor descriptor = notify.getDescriptor(CCCD);
            if (descriptor == null || !g.setCharacteristicNotification(notify, true)) {
                fail(g, "could not enable notifications"); return;
            }
            descriptor.setValue(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
            g.writeDescriptor(descriptor);
        }
        @Override public void onDescriptorWrite(BluetoothGatt g, BluetoothGattDescriptor d, int status) {
            if (!permitted() || g != gatt || !CCCD.equals(d.getUuid())) return;
            if (status != 0) { fail(g, "subscribe failed " + status); return; }
            if (disablingGestures) {
                main.post(() -> sendTouchDisable(g));
                return;
            }
            initStep = 1;
            main.postDelayed(() -> command(g, 0x3b, 1, 0, 1, 1), 500);
        }
        @Override public void onCharacteristicWrite(BluetoothGatt g, BluetoothGattCharacteristic c, int status) {
            if (!permitted() || g != gatt) return;
            if (status != 0) { fail(g, "command failed " + status); return; }
            if (disablingGestures) {
                if (!disableWriteIssued) {
                    main.post(() -> sendTouchDisable(g));
                } else {
                    SdkLog.log("R08: touch sensor disabled");
                    close();
                }
                return;
            }
            if (initStep == 1) {
                initStep = 2;
                main.postDelayed(() -> command(g, 0x3b, 2, 0, 9, 1), 500);
            } else if (initStep == 2) {
                initStep = 0;
                SdkLog.log("R08: touch remote ready");
                main.post(listener::onReady);
            }
        }
        @Override public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic c) {
            if (!permitted() || g != gatt || !NOTIFY.equals(c.getUuid())) return;
            byte[] data = c.getValue();
            if (data == null || data.length != 16) return;
            int checksum = 0;
            for (int i = 0; i < 15; i++) checksum += data[i] & 255;
            if ((checksum & 255) != (data[15] & 255)) return;
            if ((data[0] & 255) != 0x73 || (data[1] & 255) != 0x2d) return;
            int gesture = data[2] & 255;
            main.post(() -> {
                if (!permitted() || g != gatt) return;
                long now = android.os.SystemClock.elapsedRealtime();
                if (now - lastGesture < 200) return;
                lastGesture = now;
                SdkLog.log("R08: gesture=" + gesture);
                listener.onGesture(gesture);
            });
        }
    };
}
