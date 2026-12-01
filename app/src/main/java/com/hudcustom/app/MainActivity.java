package com.hudcustom.app;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.util.Log;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.TextView;

import org.json.JSONObject;

public class MainActivity extends Activity {
    private static final String TAG = "AmapReceiver";
    private HudEngine engine;
    private PreviewView previewView;
    private TextView tvStatus;
    private TextView tvStats;
    private TextView tvAmapData; // 新增：用于显示高德数据
    private EditText etIp;
    private EditText etPort;
    private EditText etFps;
    private EditText etLimit;
    private CheckBox cbLimit;
    private CheckBox cbMap;
    private Button btnStart;
    private Button btnStop;

    // 高德广播接收器
    private final BroadcastReceiver amapReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            String action = intent.getAction();
            if (action == null) return;

            StringBuilder sb = new StringBuilder();
            sb.append("收到广播: ").append(action).append("\n");

            if ("AUTONAVI_STANDARD_BROADCAST_SEND".equals(action)) {
                int type = intent.getIntExtra("KEY_TYPE", 0);
                sb.append("KEY_TYPE: ").append(type).append("\n");

                // 车速
                if (intent.hasExtra("CUR_SPEED")) {
                    double speed = intent.getDoubleExtra("CUR_SPEED", 0);
                    sb.append("车速: ").append(speed).append(" km/h\n");
                }

                // 车道信息 (KEY_TYPE=13012)
                if (type == 13012) {
                    String driveWay = intent.getStringExtra("EXTRA_DRIVE_WAY");
                    if (driveWay == null) driveWay = intent.getStringExtra("driveWay");
                    sb.append("车道数据: ").append(driveWay).append("\n");
                }
                
                // 红绿灯 (KEY_TYPE=60073 或通用)
                if (intent.hasExtra("EXTRA_TRAFFICLIGHTSTATUS") || intent.hasExtra("trafficLightStatus")) {
                    int status = intent.getIntExtra("EXTRA_TRAFFICLIGHTSTATUS", intent.getIntExtra("trafficLightStatus", 0));
                    int countdown = intent.getIntExtra("EXTRA_REDLIGHTCOUNTDOWNSECONDS", intent.getIntExtra("redLightCountDownSeconds", 0));
                    sb.append("红绿灯: 状态=").append(status).append(" 读秒=").append(countdown).append("\n");
                }
            } else if ("NAVITOOL_CRUISE_TRAFFIC_LIGHTS".equals(action)) {
                String data = intent.getStringExtra("data");
                sb.append("多路口红绿灯: ").append(data).append("\n");
            }

            // 将数据更新到屏幕上
            tvAmapData.setText(sb.toString());
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        tvStatus = findViewById(R.id.tvStatus);
        tvStats = findViewById(R.id.tvStats);
        tvAmapData = findViewById(R.id.tvAmapData);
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
                runOnUiThread(() -> previewView.setBitmap(bmp));
            }

            @Override
            public void onStatus(final String msg) {
                runOnUiThread(() -> tvStatus.setText("状态：" + msg));
            }

            @Override
            public void onStats(final String stats) {
                runOnUiThread(() -> tvStats.setText("统计：" + stats));
            }
        });

        loadPrefs();
        btnStop.setEnabled(false);

        // 注册广播接收器
        IntentFilter filter = new IntentFilter();
        filter.addAction("AUTONAVI_STANDARD_BROADCAST_SEND");
        filter.addAction("NAVITOOL_CRUISE_TRAFFIC_LIGHTS");
        registerReceiver(amapReceiver, filter);

        // 主动请求高德发数据 (根据资料手册 4.1)
        requestAmapData();

        btnHeartbeat.setOnClickListener(v -> new Thread(() -> engine.testHeartbeat(etIp.getText().toString().trim(), parsePort())).start());

        btnStart.setOnClickListener(v -> {
            savePrefs();
            engine.start(etIp.getText().toString().trim(), parsePort(), parseFps(), cbLimit.isChecked(), parseInt(etLimit, 80), cbMap.isChecked());
            btnStart.setEnabled(false);
            btnStop.setEnabled(true);
            // 开始推流时，持续请求高德数据
            requestAmapData();
        });

        btnStop.setOnClickListener(v -> {
            engine.stop();
            btnStart.setEnabled(true);
            btnStop.setEnabled(false);
        });

        btnSingle.setOnClickListener(v -> {
            savePrefs();
            engine.sendSingleFrame(etIp.getText().toString().trim(), parsePort(), cbLimit.isChecked(), parseInt(etLimit, 80), cbMap.isChecked());
        });

        btnRecover.setOnClickListener(v -> new Thread(() -> engine.clearHud(etIp.getText().toString().trim(), parsePort())).start());
    }

    // 向高德发送请求，让它把数据广播出来
    private void requestAmapData() {
        Intent intent = new Intent("AUTONAVI_STANDARD_BROADCAST_RECV");
        intent.putExtra("KEY_TYPE", 10062); // 请求车道
        sendBroadcast(intent);
        intent.putExtra("KEY_TYPE", 10061); // 请求状态
        sendBroadcast(intent);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        unregisterReceiver(amapReceiver);
        if (engine != null) engine.shutdown();
    }

    private int parsePort() { try { return Integer.parseInt(etPort.getText().toString().trim()); } catch (Exception e) { return 9508; } }
    private float parseFps() { try { float f = Float.parseFloat(etFps.getText().toString().trim()); if (f < 0.2f) f = 0.2f; if (f > 5f) f = 5f; return f; } catch (Exception e) { return 1f; } }
    private int parseInt(EditText et, int def) { try { return Integer.parseInt(et.getText().toString().trim()); } catch (Exception e) { return def; } }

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
        p.edit().putString("ip", etIp.getText().toString().trim()).putInt("port", parsePort())
                .putFloat("fps", parseFps()).putInt("limit", parseInt(etLimit, 80))
                .putBoolean("showLimit", cbLimit.isChecked()).putBoolean("showMap", cbMap.isChecked()).apply();
    }
}
