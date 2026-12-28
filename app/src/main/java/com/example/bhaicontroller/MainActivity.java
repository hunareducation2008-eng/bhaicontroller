package com.example.bhaicontroller;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.*;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.view.*;
import android.widget.*;
import java.util.ArrayList;

public class MainActivity extends Activity {
    // Gamepad state
    private int buttonsMask = 0; // 16 buttons bitmask
    private int hatState = 0x0F; // 0x0F = neutral, 0=U, 2=R, 4=D, 6=L
    private int joyX = 0, joyY = 0; // -127..127

    // Button bits
    private static final int BTN_A = 1;
    private static final int BTN_B = 1 << 1;
    private static final int BTN_X = 1 << 2;
    private static final int BTN_Y = 1 << 3;
    private static final int BTN_L1 = 1 << 4;
    private static final int BTN_R1 = 1 << 5;
    private static final int BTN_L2 = 1 << 6;
    private static final int BTN_R2 = 1 << 7;
    private static final int BTN_SELECT = 1 << 8;
    private static final int BTN_START = 1 << 9;

    // Bluetooth HID
    private BluetoothAdapter adapter;
    private BluetoothHidDevice hid;
    private BluetoothDevice host;
    private TextView statusText;
    private ImageView bgImage;
    private Vibrator vibrator;
    private boolean hidRegistered = false;

    private static final int REQ_PERMS = 10;
    private static final int REQ_ENABLE_BT = 11;
    private static final int REQ_PHOTO = 12;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        vibrator = (Vibrator) getSystemService(Context.VIBRATOR_SERVICE);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        hideSystemBars();

        setContentView(buildControllerUI());
        requestAllPermissionsAndStart();
    }

    private void hideSystemBars() {
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) hideSystemBars();
    }

    private View buildControllerUI() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundResource(R.drawable.bg_theme);

        // Optional gallery wallpaper/screenshot
        bgImage = new ImageView(this);
        bgImage.setScaleType(ImageView.ScaleType.CENTER_CROP);
        bgImage.setAlpha(0.45f);
        root.addView(bgImage, new FrameLayout.LayoutParams(-1, -1));

        // Main vertical container
        LinearLayout main = new LinearLayout(this);
        main.setOrientation(LinearLayout.VERTICAL);
        main.setPadding(dp(12), dp(8), dp(12), dp(8));

        // --- TOP STATUS & BLUETOOTH BAR ---
        LinearLayout topBar = new LinearLayout(this);
        topBar.setGravity(Gravity.CENTER_VERTICAL);

        statusText = new TextView(this);
        statusText.setText("● Starting...");
        statusText.setTextColor(Color.parseColor("#FECA57"));
        statusText.setTextSize(13);
        statusText.setPadding(dp(8), 0, dp(12), 0);
        topBar.addView(statusText, new LinearLayout.LayoutParams(0, -2, 1f));

        topBar.addView(topBtn("BT ON", this::enableBluetooth));
        topBar.addView(topBtn("Visible", this::makeVisible));
        topBar.addView(topBtn("Connect", this::chooseDevice));
        topBar.addView(topBtn("Disconnect", this::disconnectHost));
        topBar.addView(topBtn("Photo", this::pickPhoto));
        main.addView(topBar, new LinearLayout.LayoutParams(-1, -2));

        // --- SHOULDER TRIGGERS ROW (L1/L2  &  R1/R2) ---
        LinearLayout shoulderRow = new LinearLayout(this);
        shoulderRow.setGravity(Gravity.CENTER_VERTICAL);
        shoulderRow.setPadding(dp(8), dp(6), dp(8), dp(4));

        LinearLayout leftTriggers = new LinearLayout(this);
        leftTriggers.addView(triggerBtn("L2", BTN_L2, "#4834D4"));
        leftTriggers.addView(triggerBtn("L1", BTN_L1, "#686DE0"));
        shoulderRow.addView(leftTriggers, new LinearLayout.LayoutParams(0, -2, 1f));

        LinearLayout centerBtns = new LinearLayout(this);
        centerBtns.setGravity(Gravity.CENTER);
        centerBtns.addView(pillBtn("SELECT", BTN_SELECT));
        centerBtns.addView(pillBtn("START", BTN_START));
        shoulderRow.addView(centerBtns, new LinearLayout.LayoutParams(-2, -2));

        LinearLayout rightTriggers = new LinearLayout(this);
        rightTriggers.setGravity(Gravity.END);
        rightTriggers.addView(triggerBtn("R1", BTN_R1, "#686DE0"));
        rightTriggers.addView(triggerBtn("R2", BTN_R2, "#4834D4"));
        shoulderRow.addView(rightTriggers, new LinearLayout.LayoutParams(0, -2, 1f));

        main.addView(shoulderRow, new LinearLayout.LayoutParams(-1, -2));

        // --- MAIN CONTROLS ROW (Left Joystick + D-Pad | Right ABXY) ---
        LinearLayout controls = new LinearLayout(this);
        controls.setGravity(Gravity.CENTER_VERTICAL);

        // Left: Joystick
        FrameLayout leftZone = new FrameLayout(this);
        JoystickView joystick = new JoystickView(this, (x, y) -> {
            joyX = x;
            joyY = y;
            sendReport();
        });
        FrameLayout.LayoutParams joyLp = new FrameLayout.LayoutParams(dp(180), dp(180), Gravity.CENTER);
        leftZone.addView(joystick, joyLp);
        controls.addView(leftZone, new LinearLayout.LayoutParams(0, -1, 1.15f));

        // Center-Bottom: D-Pad
        controls.addView(buildDpad(), new LinearLayout.LayoutParams(dp(140), dp(140)));

        // Right: ABXY Diamond
        controls.addView(buildAbxy(), new LinearLayout.LayoutParams(0, -1, 1.15f));

        main.addView(controls, new LinearLayout.LayoutParams(-1, 0, 1f));

        root.addView(main, new FrameLayout.LayoutParams(-1, -1));
        return root;
    }

    private View buildDpad() {
        GridLayout g = new GridLayout(this);
        g.setRowCount(3);
        g.setColumnCount(3);
        int sz = dp(44);
        int[] hats = {-1, 0, -1, 6, -1, 2, -1, 4, -1};
        String[] labels = {"", "▲", "", "◀", "", "▶", "", "▼", ""};
        for (int i = 0; i < 9; i++) {
            if (hats[i] == -1) {
                View space = new View(this);
                g.addView(space, new GridLayout.LayoutParams(
                        new ViewGroup.LayoutParams(sz, sz)));
            } else {
                final int hatVal = hats[i];
                TextView b = new TextView(this);
                b.setText(labels[i]);
                b.setTextColor(Color.WHITE);
                b.setTextSize(16);
                b.setGravity(Gravity.CENTER);
                b.setBackground(roundDrawable("#2C2C54", "#00F2FE", 12));
                b.setOnTouchListener((v, e) -> {
                    int a = e.getActionMasked();
                    if (a == MotionEvent.ACTION_DOWN) {
                        hatState = hatVal;
                        v.setAlpha(0.65f);
                        vibrate();
                        sendReport();
                    } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
                        if (hatState == hatVal) hatState = 0x0F;
                        v.setAlpha(1f);
                        sendReport();
                    }
                    return true;
                });
                GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
                lp.width = sz;
                lp.height = sz;
                lp.setMargins(dp(1), dp(1), dp(1), dp(1));
                g.addView(b, lp);
            }
        }
        return g;
    }

    private View buildAbxy() {
        FrameLayout f = new FrameLayout(this);
        int sz = dp(64);
        int offset = dp(58);

        FrameLayout.LayoutParams yLp = new FrameLayout.LayoutParams(sz, sz, Gravity.CENTER);
        yLp.bottomMargin = offset * 2;
        f.addView(roundActionBtn("Y", BTN_Y, "#FECA57"), yLp);

        FrameLayout.LayoutParams aLp = new FrameLayout.LayoutParams(sz, sz, Gravity.CENTER);
        aLp.topMargin = offset * 2;
        f.addView(roundActionBtn("A", BTN_A, "#1DD1A1"), aLp);

        FrameLayout.LayoutParams xLp = new FrameLayout.LayoutParams(sz, sz, Gravity.CENTER);
        xLp.rightMargin = offset * 2;
        f.addView(roundActionBtn("X", BTN_X, "#00D2D3"), xLp);

        FrameLayout.LayoutParams bLp = new FrameLayout.LayoutParams(sz, sz, Gravity.CENTER);
        bLp.leftMargin = offset * 2;
        f.addView(roundActionBtn("B", BTN_B, "#FF2E63"), bLp);

        return f;
    }

    private TextView roundActionBtn(String label, int bit, String strokeHex) {
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextColor(Color.WHITE);
        tv.setTextSize(20);
        tv.setGravity(Gravity.CENTER);
        tv.setBackground(roundDrawable("#221C4A", strokeHex, 999));
        attachHoldListener(tv, bit);
        return tv;
    }

    private TextView triggerBtn(String label, int bit, String bgHex) {
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextColor(Color.WHITE);
        tv.setTextSize(14);
        tv.setGravity(Gravity.CENTER);
        tv.setBackground(roundDrawable(bgHex, "#00F2FE", 16));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(72), dp(38));
        lp.setMargins(dp(6), 0, dp(6), 0);
        tv.setLayoutParams(lp);
        attachHoldListener(tv, bit);
        return tv;
    }

    private TextView pillBtn(String label, int bit) {
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextColor(Color.WHITE);
        tv.setTextSize(11);
        tv.setGravity(Gravity.CENTER);
        tv.setBackground(roundDrawable("#1E1B3A", "#A29BFE", 999));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(74), dp(30));
        lp.setMargins(dp(8), 0, dp(8), 0);
        tv.setLayoutParams(lp);
        attachHoldListener(tv, bit);
        return tv;
    }

    private Button topBtn(String label, Runnable action) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextColor(Color.WHITE);
        b.setTextSize(11);
        b.setAllCaps(false);
        b.setBackgroundResource(R.drawable.btn_style);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, dp(36));
        lp.setMargins(dp(4), 0, dp(4), 0);
        b.setLayoutParams(lp);
        b.setPadding(dp(10), 0, dp(10), 0);
        b.setOnClickListener(v -> {
            vibrate();
            try {
                action.run();
            } catch (Exception ex) {
                setStatus("● " + (ex.getMessage() != null ? ex.getMessage() : "Error"), "#FF6B6B");
            }
        });
        return b;
    }

    private void attachHoldListener(View v, int bit) {
        v.setOnTouchListener((view, e) -> {
            int a = e.getActionMasked();
            if (a == MotionEvent.ACTION_DOWN) {
                buttonsMask |= bit;
                view.setScaleX(0.92f);
                view.setScaleY(0.92f);
                view.setAlpha(0.75f);
                vibrate();
                sendReport();
            } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
                buttonsMask &= ~bit;
                view.setScaleX(1f);
                view.setScaleY(1f);
                view.setAlpha(1f);
                sendReport();
            }
            return true;
        });
    }

    private GradientDrawable roundDrawable(String fillHex, String strokeHex, int radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(Color.parseColor(fillHex));
        d.setStroke(dp(2), Color.parseColor(strokeHex));
        d.setCornerRadius(dp(radiusDp));
        return d;
    }

    private void vibrate() {
        try {
            if (vibrator != null && vibrator.hasVibrator()) {
                vibrator.vibrate(VibrationEffect.createOneShot(18, VibrationEffect.DEFAULT_AMPLITUDE));
            }
        } catch (Exception ignored) {}
    }

    private int dp(int val) {
        return Math.round(val * getResources().getDisplayMetrics().density);
    }

    private void setStatus(String msg, String hexColor) {
        runOnUiThread(() -> {
            statusText.setText(msg);
            statusText.setTextColor(Color.parseColor(hexColor));
        });
    }

    // --- PERMISSIONS & BLUETOOTH ---
    private boolean hasBtPermissions() {
        if (Build.VERSION.SDK_INT >= 31) {
            return checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
                    && checkSelfPermission(Manifest.permission.BLUETOOTH_ADVERTISE) == PackageManager.PERMISSION_GRANTED
                    && checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED;
        }
        return checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    private void requestAllPermissionsAndStart() {
        if (hasBtPermissions()) {
            startBluetooth();
            return;
        }
        if (Build.VERSION.SDK_INT >= 31) {
            requestPermissions(new String[]{
                    Manifest.permission.BLUETOOTH_CONNECT,
                    Manifest.permission.BLUETOOTH_ADVERTISE,
                    Manifest.permission.BLUETOOTH_SCAN
            }, REQ_PERMS);
        } else {
            requestPermissions(new String[]{
                    Manifest.permission.ACCESS_FINE_LOCATION
            }, REQ_PERMS);
        }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        if (code == REQ_PERMS) {
            for (int r : results) {
                if (r != PackageManager.PERMISSION_GRANTED) {
                    setStatus("● Allow Bluetooth permission", "#FF6B6B");
                    return;
                }
            }
            startBluetooth();
        }
    }

    private void enableBluetooth() {
        if (!hasBtPermissions()) {
            requestAllPermissionsAndStart();
            return;
        }
        adapter = BluetoothAdapter.getDefaultAdapter();
        if (adapter == null) {
            setStatus("● No Bluetooth hardware", "#FF6B6B");
            return;
        }
        if (!adapter.isEnabled()) {
            startActivityForResult(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE), REQ_ENABLE_BT);
        } else {
            startBluetooth();
        }
    }

    private void makeVisible() {
        if (!hasBtPermissions()) {
            requestAllPermissionsAndStart();
            return;
        }
        Intent i = new Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE);
        i.putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 300);
        startActivity(i);
    }

    private void pickPhoto() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("image/*");
        startActivityForResult(i, REQ_PHOTO);
    }

    @Override
    protected void onActivityResult(int code, int result, Intent data) {
        if (code == REQ_PHOTO && result == RESULT_OK && data != null) {
            bgImage.setImageURI(data.getData());
        } else if (code == REQ_ENABLE_BT && result == RESULT_OK) {
            startBluetooth();
        }
    }

    private void startBluetooth() {
        if (!hasBtPermissions()) {
            setStatus("● Allow Bluetooth permission", "#FF6B6B");
            return;
        }
        adapter = BluetoothAdapter.getDefaultAdapter();
        if (adapter == null) {
            setStatus("● No Bluetooth", "#FF6B6B");
            return;
        }
        if (!adapter.isEnabled()) {
            setStatus("● Tap BT ON", "#FECA57");
            return;
        }
        if (hid != null && hidRegistered) {
            setStatus(host != null ? "● Connected" : "● Ready (Tap Connect)",
                    host != null ? "#1DD1A1" : "#00F2FE");
            return;
        }
        boolean ok = adapter.getProfileProxy(this, new BluetoothProfile.ServiceListener() {
            @Override
            public void onServiceConnected(int profile, BluetoothProfile proxy) {
                hid = (BluetoothHidDevice) proxy;
                if (!hasBtPermissions()) return;
                BluetoothHidDeviceAppSdpSettings sdp = new BluetoothHidDeviceAppSdpSettings(
                        "Bhai Controller",
                        "Bluetooth Gamepad",
                        "Bhai",
                                               (byte) 0x08,
                    
                        gamepadDescriptor());
                try {
                    hid.registerApp(sdp, null, null, getMainExecutor(), callback);
                } catch (SecurityException e) {
                    setStatus("● Permission denied", "#FF6B6B");
                }
            }
            @Override
            public void onServiceDisconnected(int profile) {
                hid = null;
                host = null;
                hidRegistered = false;
                setStatus("● HID disconnected", "#FF6B6B");
            }
        }, BluetoothProfile.HID_DEVICE);
        if (!ok) {
            setStatus("● Phone does not support HID", "#FF6B6B");
        }
    }

    private final BluetoothHidDevice.Callback callback = new BluetoothHidDevice.Callback() {
        @Override
        public void onAppStatusChanged(BluetoothDevice device, boolean registered) {
            hidRegistered = registered;
            if (registered) {
                setStatus("● Ready (Tap Connect)", "#00F2FE");
            } else {
                setStatus("● HID Not Ready", "#FF6B6B");
            }
        }
        @Override
        public void onConnectionStateChanged(BluetoothDevice device, int state) {
            if (state == BluetoothProfile.STATE_CONNECTED) {
                host = device;
                String name = "Device";
                try {
                    if (hasBtPermissions() && device.getName() != null) name = device.getName();
                } catch (SecurityException ignored) {}
                setStatus("● Connected: " + name, "#1DD1A1");
            } else if (state == BluetoothProfile.STATE_CONNECTING) {
                setStatus("● Connecting...", "#FECA57");
            } else {
                host = null;
                setStatus("● Disconnected", "#FF6B6B");
            }
        }
    };

    private void chooseDevice() {
        if (!hasBtPermissions()) {
            requestAllPermissionsAndStart();
            return;
        }
        if (adapter == null || !adapter.isEnabled()) {
            enableBluetooth();
            return;
        }
        if (hid == null || !hidRegistered) {
            startBluetooth();
            setStatus("● Wait, HID starting...", "#FECA57");
            return;
        }
        ArrayList<BluetoothDevice> list = new ArrayList<>(adapter.getBondedDevices());
        if (list.isEmpty()) {
            new AlertDialog.Builder(this)
                    .setTitle("Pair Game Phone")
                    .setMessage("1. Tap Visible\n2. Open Bluetooth on your Game Phone and pair with this phone\n3. Come back and tap Connect.")
                    .setPositiveButton("Visible", (d, w) -> makeVisible())
                    .setNegativeButton("Close", null)
                    .show();
            return;
        }
        String[] names = new String[list.size()];
        for (int i = 0; i < names.length; i++) {
            String n = list.get(i).getName();
                    names[i] = (n != null && !n.isEmpty()) ? n : list.get(i).getAddress();
        }
        new AlertDialog.Builder(this)
                .setTitle("Select Game Phone")
                .setItems(names, (d, i) -> {
                    if (hid != null && hasBtPermissions()) {
                        try {
                            hid.connect(list.get(i));
                            setStatus("● Connecting...", "#FECA57");
                        } catch (SecurityException e) {
                            setStatus("● Permission error", "#FF6B6B");
                        }
                    }
                }).show();
    }

    private void disconnectHost() {
        if (hid != null && host != null && hasBtPermissions()) {
            try {
                hid.disconnect(host);
            } catch (SecurityException ignored) {}
        }
    }

    private void sendReport() {
        if (hid == null || host == null || !hasBtPermissions()) return;
        byte[] report = new byte[7];
        report[0] = (byte) (buttonsMask & 0xFF);
        report[1] = (byte) ((buttonsMask >> 8) & 0xFF);
        report[2] = (byte) (hatState & 0x0F);
        report[3] = (byte) joyX;
        report[4] = (byte) joyY;
        report[5] = 0;
        report[6] = 0;
        try {
            hid.sendReport(host, 1, report);
        } catch (SecurityException ignored) {}
    }

    private static byte[] gamepadDescriptor() {
        return new byte[]{
                (byte) 0x05, (byte) 0x01,
                (byte) 0x09, (byte) 0x05,
                (byte) 0xA1, (byte) 0x01,
                (byte) 0x85, (byte) 0x01,
                (byte) 0x05, (byte) 0x09,
                (byte) 0x19, (byte) 0x01,
                (byte) 0x29, (byte) 0x10,
                (byte) 0x15, (byte) 0x00,
                (byte) 0x25, (byte) 0x01,
                (byte) 0x75, (byte) 0x01,
                (byte) 0x95, (byte) 0x10,
                (byte) 0x81, (byte) 0x02,
                (byte) 0x05, (byte) 0x01,
                (byte) 0x09, (byte) 0x39,
                (byte) 0x15, (byte) 0x00,
                (byte) 0x25, (byte) 0x07,
                (byte) 0x35, (byte) 0x00,
                (byte) 0x46, (byte) 0x3B, (byte) 0x01,
                (byte) 0x65, (byte) 0x14,
                (byte) 0x75, (byte) 0x04,
                (byte) 0x95, (byte) 0x01,
                (byte) 0x81, (byte) 0x42,
                (byte) 0x75, (byte) 0x04,
                (byte) 0x95, (byte) 0x01,
                (byte) 0x81, (byte) 0x03,
                (byte) 0x09, (byte) 0x30,
                (byte) 0x09, (byte) 0x31,
                (byte) 0x09, (byte) 0x32,
                (byte) 0x09, (byte) 0x35,
                (byte) 0x15, (byte) 0x81,
                (byte) 0x25, (byte) 0x7F,
                (byte) 0x75, (byte) 0x08,
                (byte) 0x95, (byte) 0x04,
                (byte) 0x81, (byte) 0x02,
                (byte) 0xC0
        };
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

    private static class JoystickView extends View {
        interface Listener { void onMove(int x, int y); }
        private final Listener listener;
        private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint knobPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint knobStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        private float cx, cy, baseR, knobX, knobY, knobR;

        JoystickView(Context ctx, Listener listener) {
            super(ctx);
            this.listener = listener;
            bgPaint.setColor(Color.parseColor("#661E1B3A"));
            ringPaint.setColor(Color.parseColor("#00F2FE"));
            ringPaint.setStyle(Paint.Style.STROKE);
            ringPaint.setStrokeWidth(6f);
            knobPaint.setColor(Color.parseColor("#6A11CB"));
            knobStroke.setColor(Color.parseColor("#FF2E63"));
            knobStroke.setStyle(Paint.Style.STROKE);
            knobStroke.setStrokeWidth(5f);
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            cx = w / 2f;
            cy = h / 2f;
            baseR = Math.min(w, h) * 0.42f;
            knobR = baseR * 0.42f;
            knobX = cx;
            knobY = cy;
        }

        @Override
        protected void onDraw(Canvas c) {
            c.drawCircle(cx, cy, baseR, bgPaint);
            c.drawCircle(cx, cy, baseR, ringPaint);
            c.drawCircle(knobX, knobY, knobR, knobPaint);
            c.drawCircle(knobX, knobY, knobR, knobStroke);
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            int a = e.getActionMasked();
            if (a == MotionEvent.ACTION_DOWN || a == MotionEvent.ACTION_MOVE) {
                float dx = e.getX() - cx;
                float dy = e.getY() - cy;
                float dist = (float) Math.hypot(dx, dy);
                if (dist > baseR) {
                    dx = dx * baseR / dist;
                    dy = dy * baseR / dist;
                }
                knobX = cx + dx;
                knobY = cy + dy;
                invalidate();
                listener.onMove(Math.round((dx / baseR) * 127f), Math.round((dy / baseR) * 127f));
            } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
                knobX = cx;
                knobY = cy;
                invalidate();
                listener.onMove(0, 0);
            }
            return true;
        }
    }
}

