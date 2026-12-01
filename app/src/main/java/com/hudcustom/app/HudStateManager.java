package com.hudcustom.app;

public class HudStateManager {
    private static HudStateManager instance;
    
    public volatile double currentSpeed = 0.0;
    public volatile int lightStatus = -1;
    public volatile int lightCountdown = 0;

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
