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
    private final Paint lightPaint = new Paint();
    private final SimpleDateFormat timeFormat = new SimpleDateFormat("HH:mm", Locale.getDefault());

    public HudEngine(Context context, Listener listener) {
        this.context = context.getApplicationContext();
        this.listener = listener;
        
        frameBitmap = Bitmap.createBitmap(480, 240, Bitmap.Config.ARGB_8888);
        frameCanvas = new Canvas(frameBitmap);
        
        borderPaint.setColor(Color.WHITE);
        borderPaint.setStyle(Paint.Style.STROKE);
        borderPaint.setStrokeWidth(2);

        textPaint.setColor(Color.WHITE);
        textPaint.setTextSize(28);
        textPaint.setAntiAlias(true);
        
        bigTextPaint.setColor(Color.WHITE);
        bigTextPaint.setTextSize(140);
        bigTextPaint.setAntiAlias(true);
        
        limitPaint.setStyle(Paint.Style.STROKE);
        limitPaint.setStrokeWidth(6);
        limitPaint.setColor(Color.RED);
        limitPaint.setAntiAlias(true);

        lightPaint.setAntiAlias(true);
        lightPaint.setStyle(Paint.Style.FILL);
    }

    public void start(final String ip, final int port, final float fps) {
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
                    doFrame(ip, port);
                } catch (Exception e) {
                    failCount++;
                }
            }
        }, 0, period, TimeUnit.MILLISECONDS);
        if (listener != null) listener.onStatus("推流已开始");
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
                    doFrame(ip, port);
                } catch (Exception e) {}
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
                listener.onStats("编码 " + lastEncodeMs + "ms  发送 " + lastSendMs + "ms  帧 " + frameCount + "  PNG " + png.length + "B");
            }
        }
    }

    private Bitmap renderFrame() {
        // 黑底不透明背景
        frameCanvas.drawColor(Color.BLACK);
        
        HudStateManager state = HudStateManager.getInstance();
        
        // === 顶部区域：导航与时间 ===
        textPaint.setTextSize(30);
        frameCanvas.drawText(state.etaText, 20, 40, textPaint);
        frameCanvas.drawText(state.remainDis, 180, 40, textPaint);
        frameCanvas.drawText(state.remainTime, 320, 40, textPaint);
        
        // === 底部左侧：超大时速 ===
        bigTextPaint.setTextSize(160);
        frameCanvas.drawText(String.valueOf(state.currentSpeed), 30, 210, bigTextPaint);
        
        textPaint.setTextSize(28);
        frameCanvas.drawText("km/h", 200, 210, textPaint);

        // === 底部右侧：红绿灯与限速 ===
        if (state.lightStatus > 0 && state.lightCountdown > 0) {
            int cx = 380;
            int cy = 160;
            int r = 50;
            
            if (state.lightStatus == 1) lightPaint.setColor(Color.RED);
            else if (state.lightStatus == 4) lightPaint.setColor(Color.GREEN);
            else lightPaint.setColor(Color.YELLOW);
            
            frameCanvas.drawCircle(cx, cy, r, lightPaint);
            
            textPaint.setColor(Color.WHITE);
            textPaint.setTextSize(60);
            String cdStr = String.valueOf(state.lightCountdown);
            float tw = textPaint.measureText(cdStr);
            frameCanvas.drawText(cdStr, cx - tw/2, cy + 20, textPaint);
        } else {
            // 没红绿灯时，显示限速圈
            limitPaint.setColor(Color.RED);
            frameCanvas.drawCircle(400, 160, 45, limitPaint);
            textPaint.setColor(Color.WHITE);
            textPaint.setTextSize(50);
            frameCanvas.drawText("80", 378, 178, textPaint);
        }

        return frameBitmap;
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
            if (listener != null) listener.onStatus("心跳离线");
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
