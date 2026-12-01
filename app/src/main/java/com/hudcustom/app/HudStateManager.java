package com.hudcustom.app;

public class HudStateManager {
    private static HudStateManager instance;
    
    public volatile int currentSpeed = 0;
    public volatile int lightStatus = -1;
    public volatile int lightCountdown = 0;
    
    // 从日志中提取的真实字段
    public volatile String etaText = "--:--";
    public volatile String remainDis = "-- m";
    public volatile String remainTime = "-- min";
    public volatile String turnIcon = "";
    public volatile String nextRoadName = "";

    public static HudStateManager getInstance() {
        if (instance == null) {
            synchronized (HudStateManager.class) {
                if (instance == null) {
                    instance = new HudStateManager();
                }
            }
        }
        return instance;
    }
}
