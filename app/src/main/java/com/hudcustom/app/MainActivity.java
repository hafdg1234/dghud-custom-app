package com.hudcustom.app;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class MainActivity extends Activity {
    private HudEngine engine;
    private PreviewView previewView;
    private TextView tvStatus;
    private TextView tvStats;
    private TextView tvAmapData;
    private EditText etIp;
    private EditText etPort;
    private EditText etFps;
    private Button btnStart;
    private Button btnStop;

    private SimpleDateFormat sdf = new SimpleDateFormat("HH:mm:ss", Locale.getDefault());

    // 定时刷新UI的Handler
    private Handler uiHandler = new Handler(Looper.getMainLooper());
    private Runnable uiUpdateRunnable = new Runnable() {
        @Override
        public void run() {
            HudStateManager state = HudStateManager.getInstance();
            tvAmapData.setText("实时数据:\n车速: " + state.currentSpeed + " km/h\n" +
                               "红绿灯状态: " + state.lightStatus + "\n" +
                               "读秒: " + state.lightCountdown + " s");
            uiHandler.postDelayed(this, 1000); // 每秒刷新一次界面文本
        }
    };

    private final BroadcastReceiver amapReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            String action = intent.getAction();
            if (action == null) return;

            HudStateManager state = HudStateManager.getInstance();

            if ("AUTONAVI_STANDARD_BROADCAST_SEND".equals(action)) {
                // 1. 抓取车速
                if (intent.hasExtra("CUR_SPEED")) {
                    state.currentSpeed = intent.getDoubleExtra("CUR_SPEED", 0);
                }

                // 2. 抓取红绿灯 (兼容两种命名方式)
                int lStatus = -1;
                int lCountdown = 0;
                boolean hasLight = false;

                if (intent.hasExtra("EXTRA_TRAFFICLIGHTSTATUS")) {
                    lStatus = intent.getIntExtra("EXTRA_TRAFFICLIGHTSTATUS", -1);
                    lCountdown = intent.getIntExtra("EXTRA_REDLIGHTCOUNTDOWNSECONDS", 0);
                    hasLight = true;
                } else if (intent.hasExtra("trafficLightStatus")) {
                    lStatus = intent.getIntExtra("trafficLightStatus", -1);
                    lCountdown = intent.getIntExtra("redLightCountDownSeconds", 0);
                    hasLight = true;
                }

                if (hasLight) {
                    state.lightStatus = lStatus;
                    state.lightCountdown = lCountdown;
                }
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        tvStatus = (TextView) findViewById(R.id.tvStatus);
        tvStats = (TextView) findViewById(R.id.tvStats);
        tvAmapData = (TextView) findViewById(R.id.tvAmapData);
        etIp = (EditText) findViewById(R.id.etIp);
        etPort = (EditText) findViewById(R.id.etPort);
        etFps = (EditText) findViewById(R.id.etFps);
        previewView = (PreviewView) findViewById(R.id.previewView);
        btnStart = (Button) findViewById(R.id.btnStart);
        btnStop = (Button) findViewById(R.id.btnStop);
        Button btnHeartbeat = (Button) findViewById(R.id.btnHeartbeat);
        Button btnSingle = (Button) findViewById(R.id.btnSingle);
        Button btnRecover = (Button) findViewById(R.id.btnRecover);
        Button btnSaveLog = (Button) findViewById(R.id.btnSaveLog);

        engine = new HudEngine(this, new HudEngine.Listener() {
            @Override
            public void onPreview(final Bitmap bmp) {
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() { previewView.setBitmap(bmp); }
                });
            }
            @Override
            public void onStatus(final String msg) {
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() { tvStatus.setText("状态：" + msg); }
                });
            }
            @Override
            public void onStats(final String stats) {
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() { tvStats.setText("统计：" + stats); }
                });
            }
        });

        loadPrefs();
        btnStop.setEnabled(false);

        IntentFilter filter = new IntentFilter();
        filter.addAction("AUTONAVI_STANDARD_BROADCAST_SEND");
        registerReceiver(amapReceiver, filter);

        requestAmapData();
        
        // 启动定时刷新UI
        uiHandler.post(uiUpdateRunnable);

        btnHeartbeat.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                new Thread(new Runnable() {
                    @Override
                    public void run() { engine.testHeartbeat(etIp.getText().toString().trim(), parsePort()); }
                }).start();
            }
        });

        btnStart.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                savePrefs();
                engine.start(etIp.getText().toString().trim(), parsePort(), parseFps());
                btnStart.setEnabled(false);
                btnStop.setEnabled(true);
                requestAmapData();
            }
        });

        btnStop.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                engine.stop();
                btnStart.setEnabled(true);
                btnStop.setEnabled(false);
            }
        });

        btnSingle.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                savePrefs();
                engine.sendSingleFrame(etIp.getText().toString().trim(), parsePort());
            }
        });

        btnRecover.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                new Thread(new Runnable() {
                    @Override
                    public void run() { engine.clearHud(etIp.getText().toString().trim(), parsePort()); }
                }).start();
            }
        });

        btnSaveLog.setVisibility(View.GONE);
    }

    private void requestAmapData() {
        Intent intent = new Intent("AUTONAVI_STANDARD_BROADCAST_RECV");
        intent.setPackage("com.autonavi.amapauto");
        intent.putExtra("KEY_TYPE", 10062);
        sendBroadcast(intent);
        intent.putExtra("KEY_TYPE", 10061);
        sendBroadcast(intent);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        uiHandler.removeCallbacks(uiUpdateRunnable);
        unregisterReceiver(amapReceiver);
        if (engine != null) engine.shutdown();
    }

    private int parsePort() { try { return Integer.parseInt(etPort.getText().toString().trim()); } catch (Exception e) { return 9508; } }
    private float parseFps() { try { float f = Float.parseFloat(etFps.getText().toString().trim()); if (f < 0.2f) f = 0.2f; if (f > 5f) f = 5f; return f; } catch (Exception e) { return 2f; } }

    private void loadPrefs() {
        SharedPreferences p = getSharedPreferences("hud", MODE_PRIVATE);
        etIp.setText(p.getString("ip", "192.168.10.1"));
        etPort.setText(String.valueOf(p.getInt("port", 9508)));
        etFps.setText(String.valueOf(p.getFloat("fps", 2f)));
    }

    private void savePrefs() {
        SharedPreferences p = getSharedPreferences("hud", MODE_PRIVATE);
        p.edit().putString("ip", etIp.getText().toString().trim()).putInt("port", parsePort())
                .putFloat("fps", parseFps()).apply();
    }
}
