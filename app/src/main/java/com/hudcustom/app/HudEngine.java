package com.hudcustom.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.net.wifi.WifiManager;

import java.io.ByteArrayOutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

public class HudEngine {
    public interface Listener {
        void onPreview(Bitmap bmp);
        void onStatus(String msg);
        void onStats(String stats);
    }

    private final Context context;
    private final Listener listener;
    private final AtomicInteger seq = new AtomicInteger(1);
    private final Object renderLock = new Object();

    private ScheduledExecutorService executor;
    private WifiManager.WifiLock wifiLock;
    private volatile boolean running;
    private int failCount;
    private long lastEncodeMs;
    private long lastSendMs;
    private int frameCount;
    private long lastUiUpdateMs = 0;

    private final Bitmap frameBitmap;
    private final Canvas frameCanvas;
    private final Paint borderPaint = new Paint();
    private final Paint cornerPaint = new Paint();
    private final Paint textPaint = new Paint();
    private final Paint limitPaint = new Paint();
    private final Paint mapPaint = new Paint();

    public HudEngine(Context context, Listener listener) {
        this.context = context.getApplicationContext();
        this.listener = listener;
        frameBitmap = Bitmap.createBitmap(480, 240, Bitmap.Config.ARGB_8888);
        frameCanvas = new Canvas(frameBitmap);
        borderPaint.setStyle(Paint.Style.STROKE);
        borderPaint.setStrokeWidth(4);
        borderPaint.setColor(Color.MAGENTA);
        cornerPaint.setStyle(Paint.Style.FILL);
        textPaint.setAntiAlias(true);
        limitPaint.setAntiAlias(true);
        limitPaint.setStyle(Paint.Style.STROKE);
        limitPaint.setStrokeWidth(3);
        mapPaint.setAntiAlias(true);
        mapPaint.setStyle(Paint.Style.FILL);
    }

    public void start(final String ip, final int port, final float fps,
                      final boolean showLimit, final int limit, final boolean showMap) {
        stopInternal(false);
        running = true;
        acquireWifiLock();
        long period = (long) (1000f / fps);
        if (period < 100) period = 100;
        executor = Executors.newSingleThreadScheduledExecutor();
        executor.scheduleWithFixedDelay(new Runnable() {
            @Override
            public void run() {
                if (!running) return;
                try {
                    doFrame(ip, port, showLimit, limit, showMap);
                } catch (Exception e) {
                    failCount++;
                    if (listener != null) listener.onStatus("推流错误：" + e.getMessage());
                }
            }
        }, 0, period, TimeUnit.MILLISECONDS);
        if (listener != null) listener.onStatus("推流已开始，目标 " + ip + ":" + port);
    }

    public void stop() {
        stopInternal(true);
    }

    private void stopInternal(boolean notify) {
        running = false;
        if (executor != null) {
            executor.shutdownNow();
            executor = null;
        }
        releaseWifiLock();
        if (notify && listener != null) listener.onStatus("推流已停止");
    }

    public void shutdown() {
        stopInternal(false);
    }

    public void sendSingleFrame(final String ip, final int port,
                                final boolean showLimit, final int limit, final boolean showMap) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    doFrame(ip, port, showLimit, limit, showMap);
                    if (listener != null) listener.onStatus("单帧已发送");
                } catch (Exception e) {
                    failCount++;
                    if (listener != null) listener.onStatus("单帧失败：" + e.getMessage());
                }
            }
        }).start();
    }

    private void doFrame(String ip, int port, boolean showLimit, int limit, boolean showMap) throws Exception {
        Bitmap bmp;
        byte[] png;
        int seqVal;
        synchronized (renderLock) {
            seqVal = seq.getAndIncrement() & 0xFFFF;
            bmp = renderFrame(seqVal, showLimit, limit, showMap);
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            long t0 = System.currentTimeMillis();
            bmp.compress(Bitmap.CompressFormat.PNG, 100, baos);
            lastEncodeMs = System.currentTimeMillis() - t0;
            png = baos.toByteArray();
        }
        long t1 = System.currentTimeMillis();
        sendHudi(png, seqVal, ip, port);
        // 发送 HUD1 保活包，防止画面因超时消失
        sendHud1KeepAlive(ip, port, seqVal);
        
        lastSendMs = System.currentTimeMillis() - t1;
        frameCount++;
        
        long now = System.currentTimeMillis();
        boolean updateUi = (now - lastUiUpdateMs >= 1000);
        if (updateUi) {
            lastUiUpdateMs = now;
        }

        if (listener != null) {
            if (updateUi) {
                Bitmap copy = bmp.copy(Bitmap.Config.ARGB_8888, false);
                listener.onPreview(copy);
            }
            listener.onStats("编码 " + lastEncodeMs + "ms  发送 " + lastSendMs
                    + "ms  失败 " + failCount + "  帧 " + frameCount
                    + "  PNG " + png.length + "B");
        }
    }

    // 发送 44 字节保活状态包
    private void sendHud1KeepAlive(String ip, int port, int seqVal) {
        try {
            DatagramSocket socket = new DatagramSocket();
            try {
                ByteBuffer bb = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN);
                bb.put("HUD1".getBytes(StandardCharsets.US_ASCII));
                bb.putShort((short) (seqVal & 0xFFFF)); // seq
                bb.put((byte) 1); // mode = 1 (NAVI)
                bb.put((byte) 0); // lights count
                bb.put((byte) 0); // lanes count
                bb.put((byte) 0); // origin x
                bb.put((byte) 0); // origin y
                // 剩余字节默认 0
                socket.send(new DatagramPacket(bb.array(), bb.array().length,
                        InetAddress.getByName(ip), port));
            } finally {
                socket.close();
            }
        } catch (Exception e) {
            // 保活失败静默处理，不阻塞推图
        }
    }

    private Bitmap renderFrame(int seqVal, boolean showLimit, int limit, boolean showMap) {
        frameCanvas.drawColor(Color.BLACK);
        frameCanvas.drawRect(2, 2, 478, 238, borderPaint);

        cornerPaint.setColor(Color.RED);
        frameCanvas.drawRect(2, 2, 22, 22, cornerPaint);
        cornerPaint.setColor(Color.GREEN);
        frameCanvas.drawRect(458, 2, 478, 22, cornerPaint);
        cornerPaint.setColor(Color.BLUE);
        frameCanvas.drawRect(2, 218, 22, 238, cornerPaint);
        cornerPaint.setColor(Color.rgb(255, 140, 0));
        frameCanvas.drawRect(458, 218, 478, 238, cornerPaint);

        textPaint.setColor(Color.WHITE);
        textPaint.setTextSize(18);
        frameCanvas.drawText("HUD 480x240  seq=" + seqVal, 30, 60, textPaint);

        if (showLimit) {
            limitPaint.setColor(Color.YELLOW);
            frameCanvas.drawCircle(400, 120, 38, limitPaint);
            textPaint.setColor(Color.YELLOW);
            textPaint.setTextSize(36);
            frameCanvas.drawText(String.valueOf(limit), 380, 132, textPaint);
            textPaint.setTextSize(14);
            frameCanvas.drawText("限速", 390, 170, textPaint);
        }

        if (showMap) {
            mapPaint.setColor(0x6600A0FF);
            frameCanvas.drawRoundRect(new RectF(30, 120, 230, 220), 12, 12, mapPaint);
            textPaint.setColor(Color.WHITE);
            textPaint.setTextSize(16);
            frameCanvas.drawText("地图小窗占位", 60, 175, textPaint);
        }
        return frameBitmap;
    }

    private void sendHudi(byte[] png, int seqVal, String ip, int port) throws Exception {
        final int chunkSize = 1200;
        int chunkCount = (png.length + chunkSize - 1) / chunkSize;
        if (chunkCount < 1) chunkCount = 1;
        InetAddress addr = InetAddress.getByName(ip);
        DatagramSocket socket = new DatagramSocket();
        try {
            socket.setTrafficClass(0x10);
            for (int i = 0; i < chunkCount; i++) {
                int offset = i * chunkSize;
                int len = Math.min(chunkSize, png.length - offset);
                if (len < 0) len = 0;
                ByteBuffer bb = ByteBuffer.allocate(30 + len).order(ByteOrder.LITTLE_ENDIAN);
                bb.put("HUDI".getBytes(StandardCharsets.US_ASCII));
                bb.putShort((short) 1);
                bb.putShort((short) seqVal);
                bb.putShort((short) 0);
                bb.putShort((short) 0);
                bb.putShort((short) 480);
                bb.putShort((short) 240);
                bb.put((byte) 1);
                bb.put((byte) 0);
                bb.putShort((short) i);
                bb.putShort((short) chunkCount);
                bb.putShort((short) len);
                bb.putShort((short) 0);
                bb.putInt(png.length);
                if (len > 0) bb.put(png, offset, len);
                byte[] data = bb.array();
                socket.send(new DatagramPacket(data, data.length, addr, port));
                Thread.sleep(2);
            }
        } finally {
            socket.close();
        }
    }

    public void clearHud(String ip, int port) {
        try {
            int seqVal = seq.getAndIncrement() & 0xFFFF;
            ByteBuffer bb = ByteBuffer.allocate(30).order(ByteOrder.LITTLE_ENDIAN);
            bb.put("HUDI".getBytes(StandardCharsets.US_ASCII));
            bb.putShort((short) 1);
            bb.putShort((short) seqVal);
            bb.putShort((short) 0);
            bb.putShort((short) 0);
            bb.putShort((short) 480);
            bb.putShort((short) 240);
            bb.put((byte) 1);
            bb.put((byte) 1);
            bb.putShort((short) 0);
            bb.putShort((short) 1);
            bb.putShort((short) 0);
            bb.putShort((short) 0);
            bb.putInt(0);
            DatagramSocket socket = new DatagramSocket();
            try {
                socket.send(new DatagramPacket(bb.array(), bb.array().length,
                        InetAddress.getByName(ip), port));
            } finally {
                socket.close();
            }
            if (listener != null) listener.onStatus("已发送清屏指令，观察HUD是否恢复");
        } catch (Exception e) {
            if (listener != null) listener.onStatus("清屏失败：" + e.getMessage());
        }
    }

    public void testHeartbeat(String ip, int port) {
        try {
            DatagramSocket socket = new DatagramSocket();
            socket.setSoTimeout(700);
            try {
                byte[] pkt = new byte[12];
                System.arraycopy("HUDH".getBytes(StandardCharsets.US_ASCII), 0, pkt, 0, 4);
                socket.send(new DatagramPacket(pkt, pkt.length,
                        InetAddress.getByName(ip), port));
                byte[] buf = new byte[128];
                DatagramPacket recv = new DatagramPacket(buf, buf.length);
                socket.receive(recv);
                if (listener != null) listener.onStatus("心跳在线，收到 " + recv.getLength() + " 字节");
            } finally {
                socket.close();
            }
        } catch (Exception e) {
            if (listener != null) listener.onStatus("心跳离线：" + e.getMessage());
        }
    }

    private void acquireWifiLock() {
        try {
            WifiManager wm = (WifiManager) context.getSystemService(Context.WIFI_SERVICE);
            if (wm != null) {
                wifiLock = wm.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "HudCustom:WifiLock");
                wifiLock.setReferenceCounted(false);
                wifiLock.acquire();
            }
        } catch (Exception ignored) {
        }
    }

    private void releaseWifiLock() {
        try {
            if (wifiLock != null && wifiLock.isHeld()) wifiLock.release();
        } catch (Exception ignored) {
        }
        wifiLock = null;
    }
}
