package com.example.bhaicontroller;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.*;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.view.*;
import android.widget.*;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;

public class MainActivity extends Activity {
    private static final int FINGERS = 5;
    private BluetoothAdapter adapter;
    private BluetoothHidDevice hid;
    private BluetoothDevice host;
    private TextView status;
    private ImageView screenshot;
    private int rotation = 0;
    private final int[] pointer = {-1, -1, -1, -1, -1};
    private final int[] px = new int[FINGERS], py = new int[FINGERS];

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundResource(R.drawable.bg_theme);

        screenshot = new ImageView(this);
        screenshot.setScaleType(ImageView.ScaleType.FIT_XY);
        root.addView(screenshot);

        View pad = new View(this);
        pad.setOnTouchListener((v, e) -> { onPad(v, e); return true; });
        root.addView(pad);

        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(12, 12, 12, 12);
        bar.addView(button("Visible", () -> startActivity(
                new Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE))));
        bar.addView(button("Connect", this::chooseDevice));
        bar.addView(button("Photo", () -> {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("image/*");
            startActivityForResult(i, 2);
        }));
        bar.addView(button("Rotate", () -> {
            rotation = (rotation + 1) % 4;
            status.setText("Rotation " + rotation * 90);
        }));
        status = new TextView(this);
        status.setTextColor(0xFF00F2FE);
        status.setTextSize(14);
        status.setPadding(16, 0, 8, 0);
        bar.addView(status);

        root.addView(bar, new FrameLayout.LayoutParams(
                -2, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL));
        setContentView(root);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        if (Build.VERSION.SDK_INT >= 31 && !hasBtPermissions()) {
            requestPermissions(new String[]{
                    Manifest.permission.BLUETOOTH_CONNECT,
                    Manifest.permission.BLUETOOTH_ADVERTISE
            }, 1);
        } else {
            startBluetooth();
        }
    }

    private boolean hasBtPermissions() {
        if (Build.VERSION.SDK_INT < 31) return true;
        return checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)
                == PackageManager.PERMISSION_GRANTED
                && checkSelfPermission(Manifest.permission.BLUETOOTH_ADVERTISE)
                == PackageManager.PERMISSION_GRANTED;
    }

    private Button button(String text, Runnable action) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextColor(0xFFFFFFFF);
        b.setAllCaps(false);
        b.setBackgroundResource(R.drawable.btn_style);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.setMargins(8, 8, 8, 8);
        b.setLayoutParams(lp);
        b.setOnClickListener(v -> {
            try {
                action.run();
            } catch (Exception ex) {
                status.setText(ex.getMessage() != null ? ex.getMessage() : "Error");
            }
        });
        return b;
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        if (results.length == 0) {
            status.setText("Bluetooth permission needed");
            return;
        }
        for (int r : results) {
            if (r != PackageManager.PERMISSION_GRANTED) {
                status.setText("Bluetooth permission needed");
                return;
            }
        }
        startBluetooth();
    }

    @Override
    protected void onActivityResult(int code, int result, Intent data) {
        if (code == 2 && result == RESULT_OK && data != null) {
            screenshot.setImageURI(data.getData());
        }
    }

    private void startBluetooth() {
        if (!hasBtPermissions()) {
            status.setText("Bluetooth permission needed");
            return;
        }
        adapter = BluetoothAdapter.getDefaultAdapter();
        if (adapter == null || !adapter.isEnabled()) {
            status.setText("Turn on Bluetooth, reopen app");
            return;
        }
        boolean ok = adapter.getProfileProxy(this, new BluetoothProfile.ServiceListener() {
            public void onServiceConnected(int profile, BluetoothProfile proxy) {
                hid = (BluetoothHidDevice) proxy;
                if (!hasBtPermissions()) return;
                hid.registerApp(
                        new BluetoothHidDeviceAppSdpSettings(
                                "Bhai Controller", "Touch controller",
                                "Example", (byte) 0x00, descriptor()),
                        null, null, getMainExecutor(), callback);
            }
            public void onServiceDisconnected(int profile) {
                hid = null;
                host = null;
            }
        }, BluetoothProfile.HID_DEVICE);
        if (!ok) status.setText("This phone does not support HID");
    }

    private final BluetoothHidDevice.Callback callback = new BluetoothHidDevice.Callback() {
        @Override
        public void onAppStatusChanged(BluetoothDevice device, boolean registered) {
            status.setText(registered ? "Ready" : "Not ready");
        }
        @Override
        public void onConnectionStateChanged(BluetoothDevice device, int state) {
            host = state == BluetoothProfile.STATE_CONNECTED ? device : null;
            status.setText(host != null ? "Connected" : "Not connected");
        }
        @Override
        public void onGetReport(BluetoothDevice device, byte type, byte id, int size) {
            if (hid == null || !hasBtPermissions()) return;
            if (type == BluetoothHidDevice.REPORT_TYPE_FEATURE && id == 2) {
                hid.replyReport(device, type, id, new byte[]{FINGERS});
            } else {
                hid.reportError(device, BluetoothHidDevice.ERROR_RSP_INVALID_RPT_ID);
            }
        }
    };

    private void chooseDevice() {
        if (!hasBtPermissions()) {
            status.setText("Bluetooth permission needed");
            return;
        }
        if (adapter == null || !adapter.isEnabled()) {
            status.setText("Turn on Bluetooth, reopen app");
            return;
        }
        ArrayList<BluetoothDevice> list = new ArrayList<>(adapter.getBondedDevices());
        if (list.isEmpty()) {
            status.setText("Pair game phone first");
            return;
        }
        String[] names = new String[list.size()];
        for (int i = 0; i < names.length; i++) {
            String n = list.get(i).getName();
            names[i] = (n != null && !n.isEmpty()) ? n : list.get(i).getAddress();
        }
        new AlertDialog.Builder(this)
                .setTitle("Game phone")
                .setItems(names, (d, i) -> {
                    if (hid != null && hasBtPermissions()) {
                        hid.connect(list.get(i));
                    } else {
                        status.setText("HID not ready");
                    }
                }).show();
    }

    private void onPad(View v, MotionEvent e) {
        if (v.getWidth() == 0 || v.getHeight() == 0) return;
        int action = e.getActionMasked();
        boolean lift = action == MotionEvent.ACTION_UP
                || action == MotionEvent.ACTION_POINTER_UP
                || action == MotionEvent.ACTION_CANCEL;
        if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN) {
            int id = e.getPointerId(e.getActionIndex());
            for (int s = 0; s < FINGERS; s++) {
                if (pointer[s] == -1) { pointer[s] = id; break; }
            }
        }
        for (int s = 0; s < FINGERS; s++) {
            if (pointer[s] == -1) continue;
            int i = e.findPointerIndex(pointer[s]);
            if (i < 0) continue;
            float x = Math.max(0, Math.min(1, e.getX(i) / v.getWidth()));
            float y = Math.max(0, Math.min(1, e.getY(i) / v.getHeight()));
            float rx = x, ry = y;
            if (rotation == 1) { rx = 1 - y; ry = x; }
            if (rotation == 2) { rx = 1 - x; ry = 1 - y; }
            if (rotation == 3) { rx = y; ry = 1 - x; }
            px[s] = (int) (rx * 32767);
            py[s] = (int) (ry * 32767);
        }
        int lifted = lift ? e.getPointerId(e.getActionIndex()) : -1;
        send(lifted, action == MotionEvent.ACTION_CANCEL);
        for (int s = 0; s < FINGERS; s++) {
            if (action == MotionEvent.ACTION_CANCEL || (lift && pointer[s] == lifted)) {
                pointer[s] = -1;
            }
        }
    }

    private void send(int lifted, boolean cancel) {
        if (hid == null || host == null || !hasBtPermissions()) return;
        byte[] r = new byte[FINGERS * 6 + 1];
        int n = 0;
        for (int s = 0; s < FINGERS; s++) {
            if (pointer[s] == -1) continue;
            int o = n++ * 6;
            r[o] = (byte) (cancel || pointer[s] == lifted ? 0 : 0x03);
            r[o + 1] = (byte) s;
            r[o + 2] = (byte) px[s];
            r[o + 3] = (byte) (px[s] >> 8);
            r[o + 4] = (byte) py[s];
            r[o + 5] = (byte) (py[s] >> 8);
        }
        r[FINGERS * 6] = (byte) n;
        hid.sendReport(host, 1, r);
    }

    private static void put(ByteArrayOutputStream out, int... bytes) {
        for (int b : bytes) out.write(b);
    }

    private static byte[] descriptor() {
        ByteArrayOutputStream d = new ByteArrayOutputStream();
        put(d, 0x05, 0x0D, 0x09, 0x04, 0xA1, 0x01, 0x85, 0x01);
        for (int i = 0; i < FINGERS; i++) {
            put(d, 0x05, 0x0D, 0x09, 0x22, 0xA1, 0x02);
            put(d, 0x09, 0x42, 0x09, 0x32, 0x15, 0x00, 0x25, 0x01, 0x75, 0x01, 0x95, 0x02, 0x81, 0x02);
            put(d, 0x95, 0x06, 0x81, 0x03);
            put(d, 0x09, 0x51, 0x75, 0x08, 0x95, 0x01, 0x25, 0x0F, 0x81, 0x02);
            put(d, 0x05, 0x01, 0x26, 0xFF, 0x7F, 0x75, 0x10, 0x09, 0x30, 0x81, 0x02, 0x09, 0x31, 0x81, 0x02);
            put(d, 0xC0);
        }
        put(d, 0x05, 0x0D, 0x09, 0x54, 0x25, FINGERS, 0x75, 0x08, 0x95, 0x01, 0x81, 0x02);
        put(d, 0x85, 0x02, 0x09, 0x55, 0x25, FINGERS, 0xB1, 0x02);
        put(d, 0xC0);
        return d.toByteArray();
    }

    @Override
    protected void onDestroy() {
        if (hid != null) {
            try {
                if (hasBtPermissions()) hid.unregisterApp();
            } catch (SecurityException ignored) {}
            if (adapter != null) adapter.closeProfileProxy(BluetoothProfile.HID_DEVICE, hid);
        }
        super.onDestroy();
    }
}
