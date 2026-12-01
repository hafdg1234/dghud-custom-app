package com.hudcustom.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.net.wifi.WifiManager;

import java.io.ByteArrayOutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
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
    private final Paint textPaint = new Paint();
    private final Paint bigTextPaint = new Paint();
    private final Paint limitPaint = new Paint();
    private final Paint progressPaint = new Paint();
    private final Paint progressBgPaint = new Paint();
    private final Paint lightPaint = new Paint();
    private final SimpleDateFormat timeFormat = new SimpleDateFormat("HH:mm", Locale.getDefault());

    public HudEngine(Context context, Listener listener) {
        this.context = context.getApplicationContext();
        this.listener = listener;
        frameBitmap = Bitmap.createBitmap(480, 240, Bitmap.Config.ARGB_8888);
        frameCanvas = new Canvas(frameBitmap);
        
        borderPaint.setColor(Color.DKGRAY);
        borderPaint.setStyle(Paint.Style.STROKE);
        borderPaint.setStrokeWidth(2);

        textPaint.setColor(Color.WHITE);
        textPaint.setTextSize(20);
        textPaint.setAntiAlias(true);
        
        bigTextPaint.setColor(Color.WHITE);
        bigTextPaint.setTextSize(90);
        bigTextPaint.setAntiAlias(true);
        
        limitPaint.setStyle(Paint.Style.STROKE);
        limitPaint.setStrokeWidth(4);
        limitPaint.setColor(Color.RED);
        limitPaint.setAntiAlias(true);

        progressPaint.setColor(Color.GREEN);
        progressBgPaint.setColor(Color.GRAY);
        
        lightPaint.setAntiAlias(true);
        lightPaint.setStyle(Paint.Style.FILL);
    }

    public void start(final String ip, final int port, final float fps) {
        stopInternal(false);
        running = true;
        acquireWifiLock();
        
        new Thread(new Runnable() {
            @Override
            public void run() {
                sendHudpLayout(ip, port);
            }
        }).start();

        long period = (long) (1000f / fps);
        if (period < 100) period = 100;
        executor = Executors.newSingleThreadScheduledExecutor();
        executor.scheduleWithFixedDelay(new Runnable() {
            @Override
            public void run() {
                if (!running) return;
                try {
                    doFrame(ip, port);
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

    public void sendSingleFrame(final String ip, final int port) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    sendHudpLayout(ip, port);
                    doFrame(ip, port);
                    if (listener != null) listener.onStatus("单帧已发送");
                } catch (Exception e) {
                    failCount++;
                    if (listener != null) listener.onStatus("单帧失败：" + e.getMessage());
                }
            }
        }).start();
    }

    private void doFrame(String ip, int port) throws Exception {
        Bitmap bmp;
        byte[] png;
        int seqVal;
        synchronized (renderLock) {
            seqVal = seq.getAndIncrement() & 0xFFFF;
            bmp = renderFrame();
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            long t0 = System.currentTimeMillis();
            bmp.compress(Bitmap.CompressFormat.PNG, 100, baos);
            lastEncodeMs = System.currentTimeMillis() - t0;
            png = baos.toByteArray();
        }
        
        long t1 = System.currentTimeMillis();
        
        sendHud1KeepAlive(ip, port, seqVal);
        sendHudi(png, seqVal, ip, port);
        
        lastSendMs = System.currentTimeMillis() - t1;
        frameCount++;
        
        long now = System.currentTimeMillis();
        if (now - lastUiUpdateMs >= 1000) {
            lastUiUpdateMs = now;
            if (listener != null) {
                Bitmap copy = bmp.copy(Bitmap.Config.ARGB_8888, false);
                listener.onPreview(copy);
                listener.onStats("编码 " + lastEncodeMs + "ms  发送 " + lastSendMs
                        + "ms  失败 " + failCount + "  帧 " + frameCount
                        + "  PNG " + png.length + "B");
            }
        }
    }

    private Bitmap renderFrame() {
        frameCanvas.drawColor(Color.BLACK);
        
        // 画一个边框，用来确认是否铺满了整个 480x240 区域
        frameCanvas.drawRect(1, 1, 479, 239, borderPaint);
        
        HudStateManager state = HudStateManager.getInstance();
        
        // === 左侧区域：时间与行程信息 ===
        textPaint.setTextSize(22);
        textPaint.setColor(Color.WHITE);
        frameCanvas.drawText(timeFormat.format(new Date()), 20, 40, textPaint);
        
        textPaint.setTextSize(16);
        frameCanvas.drawText("16:40 到", 20, 80, textPaint);
        frameCanvas.drawText("6.3 km", 20, 110, textPaint);
        frameCanvas.drawText("12 min", 20, 140, textPaint);

        // === 中间区域：车速与限速 ===
        int speed = (int) state.currentSpeed;
        bigTextPaint.setTextSize(90);
        frameCanvas.drawText(String.valueOf(speed), 190, 185, bigTextPaint);
        
        textPaint.setTextSize(18);
        frameCanvas.drawText("km/h", 310, 185, textPaint);
        
        // 限速图标
        limitPaint.setColor(Color.WHITE);
        frameCanvas.drawCircle(390, 150, 24, limitPaint);
        textPaint.setColor(Color.WHITE);
        textPaint.setTextSize(24);
        frameCanvas.drawText("80", 373, 159, textPaint);

        // === 中间下方进度条 ===
        progressBgPaint.setColor(Color.GRAY);
        frameCanvas.drawRect(160, 210, 340, 216, progressBgPaint);
        progressPaint.setColor(Color.GREEN);
        frameCanvas.drawRect(160, 210, 250, 216, progressPaint);

        // === 右侧区域：红绿灯 ===
        if (state.lightStatus > 0 && state.lightCountdown > 0) {
            int cx = 430;
            int cy = 60;
            int r = 30;
            
            if (state.lightStatus == 1) {
                lightPaint.setColor(Color.RED);
            } else if (state.lightStatus == 4) {
                lightPaint.setColor(Color.GREEN);
            } else {
                lightPaint.setColor(Color.YELLOW);
            }
            frameCanvas.drawCircle(cx, cy, r, lightPaint);
            
            textPaint.setColor(Color.WHITE);
            textPaint.setTextSize(28);
            String cdStr = String.valueOf(state.lightCountdown);
            float tw = textPaint.measureText(cdStr);
            frameCanvas.drawText(cdStr, cx - tw/2, cy + 10, textPaint);
        } else {
            // 没有红绿灯数据时，画个灰圈占位
            limitPaint.setColor(Color.GRAY);
            frameCanvas.drawCircle(430, 60, 30, limitPaint);
        }

        return frameBitmap;
    }

    private void sendHudpLayout(String ip, int port) {
        try {
            DatagramSocket socket = new DatagramSocket();
            try {
                sendHudpPacket(socket, ip, port, 3, 0, 35, 0); 
                sendHudpPacket(socket, ip, port, 4, 0, 480, 0);
            } finally {
                socket.close();
            }
        } catch (Exception e) {}
    }

    private void sendHudpPacket(DatagramSocket socket, String ip, int port, int kind, int channel, int v1, int v2) throws Exception {
        ByteBuffer bb = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN);
        bb.put("HUDP".getBytes(StandardCharsets.US_ASCII));
        bb.putShort((short) 1);
        bb.put((byte) kind);
        bb.put((byte) channel);
        bb.putShort((short) v1);
        bb.putShort((short) v2);
        socket.send(new DatagramPacket(bb.array(), bb.array().length, InetAddress.getByName(ip), port));
    }

    private void sendHud1KeepAlive(String ip, int port, int seqVal) {
        try {
            DatagramSocket socket = new DatagramSocket();
            try {
                ByteBuffer bb = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN);
                bb.put("HUD1".getBytes(StandardCharsets.US_ASCII));
                bb.putShort((short) 3);
                bb.putShort((short) (seqVal & 0xFFFF));
                bb.put((byte) 1); 
                bb.put((byte) 0); 
                bb.put((byte) 0); 
                socket.send(new DatagramPacket(bb.array(), bb.array().length, InetAddress.getByName(ip), port));
            } finally {
                socket.close();
            }
        } catch (Exception e) {}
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
                socket.send(new DatagramPacket(bb.array(), bb.array().length, addr, port));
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
                socket.send(new DatagramPacket(bb.array(), bb.array().length, InetAddress.getByName(ip), port));
            } finally {
                socket.close();
            }
            if (listener != null) listener.onStatus("已发送清屏指令");
        } catch (Exception e) {}
    }

    public void testHeartbeat(String ip, int port) {
        try {
            DatagramSocket socket = new DatagramSocket();
            socket.setSoTimeout(700);
            try {
                byte[] pkt = new byte[12];
                System.arraycopy("HUDH".getBytes(StandardCharsets.US_ASCII), 0, pkt, 0, 4);
                socket.send(new DatagramPacket(pkt, pkt.length, InetAddress.getByName(ip), port));
                byte[] buf = new byte[128];
                DatagramPacket recv = new DatagramPacket(buf, buf.length);
                socket.receive(recv);
                if (listener != null) listener.onStatus("心跳在线");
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
        } catch (Exception ignored) {}
    }

    private void releaseWifiLock() {
        try {
            if (wifiLock != null && wifiLock.isHeld()) wifiLock.release();
        } catch (Exception ignored) {}
        wifiLock = null;
    }
}
