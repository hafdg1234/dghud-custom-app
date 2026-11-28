package com.hudcustom.app;

import android.app.Activity;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.TextView;

public class MainActivity extends Activity {
    private HudEngine engine;
    private PreviewView previewView;
    private TextView tvStatus;
    private TextView tvStats;
    private EditText etIp;
    private EditText etPort;
    private EditText etFps;
    private EditText etLimit;
    private CheckBox cbLimit;
    private CheckBox cbMap;
    private Button btnStart;
    private Button btnStop;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        tvStatus = findViewById(R.id.tvStatus);
        tvStats = findViewById(R.id.tvStats);
        etIp = findViewById(R.id.etIp);
        etPort = findViewById(R.id.etPort);
        etFps = findViewById(R.id.etFps);
        etLimit = findViewById(R.id.etLimit);
        cbLimit = findViewById(R.id.cbLimit);
        cbMap = findViewById(R.id.cbMap);
        previewView = findViewById(R.id.previewView);
        btnStart = findViewById(R.id.btnStart);
        btnStop = findViewById(R.id.btnStop);
        Button btnHeartbeat = findViewById(R.id.btnHeartbeat);
        Button btnSingle = findViewById(R.id.btnSingle);
        Button btnRecover = findViewById(R.id.btnRecover);

        engine = new HudEngine(this, new HudEngine.Listener() {
            @Override
            public void onPreview(final Bitmap bmp) {
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        previewView.setBitmap(bmp);
                    }
                });
            }

            @Override
            public void onStatus(final String msg) {
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        tvStatus.setText("状态：" + msg);
                    }
                });
            }

            @Override
            public void onStats(final String stats) {
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        tvStats.setText("统计：" + stats);
                    }
                });
            }
        });

        loadPrefs();
        btnStop.setEnabled(false);

        btnHeartbeat.setOnClickListener(v -> {
            final String ip = etIp.getText().toString().trim();
            final int port = parsePort();
            new Thread(() -> engine.testHeartbeat(ip, port)).start();
        });

        btnStart.setOnClickListener(v -> {
            savePrefs();
            final String ip = etIp.getText().toString().trim();
            final int port = parsePort();
            final float fps = parseFps();
            final boolean showLimit = cbLimit.isChecked();
            final int limit = parseInt(etLimit, 80);
            final boolean showMap = cbMap.isChecked();
            engine.start(ip, port, fps, showLimit, limit, showMap);
            btnStart.setEnabled(false);
            btnStop.setEnabled(true);
        });

        btnStop.setOnClickListener(v -> {
            engine.stop();
            btnStart.setEnabled(true);
            btnStop.setEnabled(false);
        });

        btnSingle.setOnClickListener(v -> {
            savePrefs();
            engine.sendSingleFrame(etIp.getText().toString().trim(), parsePort(),
                    cbLimit.isChecked(), parseInt(etLimit, 80), cbMap.isChecked());
        });

        btnRecover.setOnClickListener(v -> {
            final String ip = etIp.getText().toString().trim();
            final int port = parsePort();
            new Thread(() -> engine.clearHud(ip, port)).start();
        });
    }

    private int parsePort() {
        try {
            return Integer.parseInt(etPort.getText().toString().trim());
        } catch (Exception e) {
            return 9508;
        }
    }

    private float parseFps() {
        try {
            float f = Float.parseFloat(etFps.getText().toString().trim());
            if (f < 0.2f) f = 0.2f;
            if (f > 5f) f = 5f;
            return f;
        } catch (Exception e) {
            return 1f;
        }
    }

    private int parseInt(EditText et, int def) {
        try {
            return Integer.parseInt(et.getText().toString().trim());
        } catch (Exception e) {
            return def;
        }
    }

    private void loadPrefs() {
        SharedPreferences p = getSharedPreferences("hud", MODE_PRIVATE);
        etIp.setText(p.getString("ip", "192.168.10.1"));
        etPort.setText(String.valueOf(p.getInt("port", 9508)));
        etFps.setText(String.valueOf(p.getFloat("fps", 1f)));
        etLimit.setText(String.valueOf(p.getInt("limit", 80)));
        cbLimit.setChecked(p.getBoolean("showLimit", true));
        cbMap.setChecked(p.getBoolean("showMap", true));
    }

    private void savePrefs() {
        SharedPreferences p = getSharedPreferences("hud", MODE_PRIVATE);
        p.edit()
                .putString("ip", etIp.getText().toString().trim())
                .putInt("port", parsePort())
                .putFloat("fps", parseFps())
                .putInt("limit", parseInt(etLimit, 80))
                .putBoolean("showLimit", cbLimit.isChecked())
                .putBoolean("showMap", cbMap.isChecked())
                .apply();
    }

    @Override
    protected void onPause() {
        super.onPause();
        savePrefs();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (engine != null) engine.shutdown();
    }
}
