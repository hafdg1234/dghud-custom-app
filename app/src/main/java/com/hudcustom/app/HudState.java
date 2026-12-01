package com.hudcustom.app;

public class HudState {
    private static HudState instance;

    // 基础行驶数据
    public volatile int currentSpeed = 0;

    // 红绿灯数据
    public volatile int lightStatus = -1; // 1红, 2黄, 4绿
    public volatile int lightCountdown = 0;

    // 导航核心数据
    public volatile String etaText = "--:--";
    public volatile String remainDis = "-- km";
    public volatile String remainTime = "-- min";
    public volatile int turnIconId = -1; // 转向图标ID
    public volatile String nextRoadName = "";

    public static HudState getInstance() {
        if (instance == null) {
            synchronized (HudState.class) {
                if (instance == null) {
                    instance = new HudState();
                }
            }
        }
        return instance;
    }
}
