package com.hudcustom.app;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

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
    private EditText etLimit;
    private CheckBox cbLimit;
    private CheckBox cbMap;
    private Button btnStart;
    private Button btnStop;

    private StringBuilder logBuilder = new StringBuilder();
    private SimpleDateFormat sdf = new SimpleDateFormat("HH:mm:ss", Locale.getDefault());

    private final BroadcastReceiver amapReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            String action = intent.getAction();
            if (action == null) return;

            StringBuilder sb = new StringBuilder();
            sb.append("[").append(sdf.format(new Date())).append("] ");
            
            if ("AUTONAVI_STANDARD_BROADCAST_SEND".equals(action)) {
                int type = intent.getIntExtra("KEY_TYPE", 0);
                sb.append("Type:").append(type).append(" | ");

                if (intent.hasExtra("CUR_SPEED")) {
                    double speed = intent.getDoubleExtra("CUR_SPEED", 0);
                    sb.append("车速:").append(speed).append(" ");
                }

                if (type == 13012) {
                    String driveWay = intent.getStringExtra("EXTRA_DRIVE_WAY");
                    if (driveWay == null) driveWay = intent.getStringExtra("driveWay");
                    sb.append("\n车道:").append(driveWay).append(" ");
                }
                
                if (intent.hasExtra("EXTRA_TRAFFICLIGHTSTATUS") || intent.hasExtra("trafficLightStatus")) {
                    int status = intent.getIntExtra("EXTRA_TRAFFICLIGHTSTATUS", intent.getIntExtra("trafficLightStatus", 0));
                    int countdown = intent.getIntExtra("EXTRA_REDLIGHTCOUNTDOWNSECONDS", intent.getIntExtra("redLightCountDownSeconds", 0));
                    sb.append("\n红绿灯: 状态=").append(status).append(" 读秒=").append(countdown).append(" ");
                }
            } else if ("NAVITOOL_CRUISE_TRAFFIC_LIGHTS".equals(action)) {
                String data = intent.getStringExtra("data");
                sb.append("\n多路口灯:").append(data);
            }
            sb.append("\n");

            logBuilder.append(sb.toString());
            if (logBuilder.length() > 50000) {
                logBuilder.delete(0, 20000);
            }
            
            tvAmapData.setText(logBuilder.toString());
            
            // 传统写法，避免 Lambda 崩溃
            scrollView.post(new Runnable() {
                @Override
                public void run() {
                    scrollView.fullScroll(ScrollView.FOCUS_DOWN);
                }
            });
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
        etLimit = (EditText) findViewById(R.id.etLimit);
        cbLimit = (CheckBox) findViewById(R.id.cbLimit);
        cbMap = (CheckBox) findViewById(R.id.cbMap);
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

        IntentFilter filter = new IntentFilter();
        filter.addAction("AUTONAVI_STANDARD_BROADCAST_SEND");
        filter.addAction("NAVITOOL_CRUISE_TRAFFIC_LIGHTS");
        registerReceiver(amapReceiver, filter);

        requestAmapData();

        btnHeartbeat.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                new Thread(new Runnable() {
                    @Override
                    public void run() {
                        engine.testHeartbeat(etIp.getText().toString().trim(), parsePort());
                    }
                }).start();
            }
        });

        btnStart.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                savePrefs();
                engine.start(etIp.getText().toString().trim(), parsePort(), parseFps(), cbLimit.isChecked(), parseInt(etLimit, 80), cbMap.isChecked());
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
                engine.sendSingleFrame(etIp.getText().toString().trim(), parsePort(), cbLimit.isChecked(), parseInt(etLimit, 80), cbMap.isChecked());
            }
        });

        btnRecover.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                new Thread(new Runnable() {
                    @Override
                    public void run() {
                        engine.clearHud(etIp.getText().toString().trim(), parsePort());
                    }
                }).start();
            }
        });

        btnSaveLog.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                saveLogToFile();
            }
        });
    }

    private void saveLogToFile() {
        try {
            File dir = getExternalFilesDir(null);
            if (dir != null && !dir.exists()) dir.mkdirs();
            
            File file = new File(dir, "AmapHudLog_" + System.currentTimeMillis() + ".txt");
            FileOutputStream fos = new FileOutputStream(file);
            fos.write(logBuilder.toString().getBytes());
            fos.close();
            
            Toast.makeText(this, "保存成功！路径在App私有目录中", Toast.LENGTH_LONG).show();
            tvStatus.setText("状态：日志已保存，请去 Android/data/com.hudcustom.app/files/ 提取");
        } catch (Exception e) {
            Toast.makeText(this, "保存失败: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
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
