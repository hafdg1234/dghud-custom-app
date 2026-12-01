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
import android.widget.ScrollView;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.Set;

public class MainActivity extends Activity {
    private HudEngine engine;
    private PreviewView previewView;
    private TextView tvStatus;
    private TextView tvStats;
    private TextView tvAmapData;
    private ScrollView scrollView;
    private EditText etIp;
    private EditText etPort;
    private EditText etFps;
    private Button btnStart;
    private Button btnStop;

    private SimpleDateFormat sdf = new SimpleDateFormat("HH:mm:ss", Locale.getDefault());
    private StringBuilder logBuilder = new StringBuilder();

    private Handler uiHandler = new Handler(Looper.getMainLooper());
    private Runnable uiUpdateRunnable = new Runnable() {
        @Override
        public void run() {
            // 每秒只刷新一次界面，防止卡顿
            tvAmapData.setText(logBuilder.toString());
            scrollView.post(new Runnable() {
                @Override
                public void run() { scrollView.fullScroll(ScrollView.FOCUS_DOWN); }
            });
            uiHandler.postDelayed(this, 1000); 
        }
    };

    private final BroadcastReceiver amapReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            String action = intent.getAction();
            if (action == null || !"AUTONAVI_STANDARD_BROADCAST_SEND".equals(action)) return;

            Bundle bundle = intent.getExtras();
            if (bundle == null) return;

            int type = intent.getIntExtra("KEY_TYPE", 0);
            HudStateManager state = HudStateManager.getInstance();

            // 1. 解析核心数据供 HUD 绘图
            if (bundle.containsKey("CUR_SPEED")) {
                state.currentSpeed = intent.getDoubleExtra("CUR_SPEED", 0);
            }
            if (bundle.containsKey("EXTRA_TRAFFICLIGHTSTATUS")) {
                state.lightStatus = intent.getIntExtra("EXTRA_TRAFFICLIGHTSTATUS", -1);
                state.lightCountdown = intent.getIntExtra("EXTRA_REDLIGHTCOUNTDOWNSECONDS", 0);
            } else if (bundle.containsKey("trafficLightStatus")) {
                state.lightStatus = intent.getIntExtra("trafficLightStatus", -1);
                state.lightCountdown = intent.getIntExtra("redLightCountDownSeconds", 0);
            }

            // 2. 扒出所有隐藏字段，只记录有非空值的包
            StringBuilder sb = new StringBuilder();
            Set<String> keys = bundle.keySet();
            for (String key : keys) {
                if (key.equals("KEY_TYPE")) continue;
                Object value = bundle.get(key);
                if (value != null && !value.toString().isEmpty()) {
                    sb.append(key).append("=").append(value).append("; ");
                }
            }

            if (sb.length() > 0) {
                logBuilder.append("[").append(sdf.format(new Date())).append("] T:").append(type).append(" | ").append(sb.toString()).append("\n");
                // 限制日志长度防止内存溢出
                if (logBuilder.length() > 30000) {
                    logBuilder.delete(0, 10000);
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
        scrollView = (ScrollView) findViewById(R.id.scrollView);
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

        btnSaveLog.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                tvStatus.setText("状态：请去 Android/data/com.hudcustom.app/files/ 提取");
            }
        });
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
