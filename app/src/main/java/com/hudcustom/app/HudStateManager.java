package com.hudcustom.app;

public class HudStateManager {
    private static HudStateManager instance;
    
    public volatile double currentSpeed = 0.0;
    public volatile int lightStatus = -1;
    public volatile int lightCountdown = 0;
    
    // 新增：导航剩余数据
    public volatile String remainDis = "-- km";
    public volatile String remainTime = "-- min";
    public volatile String etaText = "--:--";
    public volatile String nextTurnDis = "";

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
