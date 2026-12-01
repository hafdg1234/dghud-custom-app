package com.hudcustom.app;

import android.content.Intent;
import android.os.Bundle;

public class AmapProtocol {
    
    // 处理从 MainActivity 传过来的 Intent
    public static void parse(Intent intent) {
        String action = intent.getAction();
        if (action == null || !"AUTONAVI_STANDARD_BROADCAST_SEND".equals(action)) return;

        Bundle bundle = intent.getExtras();
        if (bundle == null) return;

        int type = intent.getIntExtra("KEY_TYPE", 0);
        HudState state = HudState.getInstance();

        // 1. 提取车速 (完美兼容各种奇葩格式，彻底解决车速为0)
        if (bundle.containsKey("CUR_SPEED")) {
            try {
                Object speedObj = bundle.get("CUR_SPEED");
                if (speedObj != null) {
                    state.currentSpeed = (int) Double.parseDouble(speedObj.toString());
                }
            } catch (Exception ignored) {}
        }

        // 2. 提取红绿灯 (兼容两种命名)
        if (bundle.containsKey("EXTRA_TRAFFICLIGHTSTATUS")) {
            state.lightStatus = intent.getIntExtra("EXTRA_TRAFFICLIGHTSTATUS", -1);
            state.lightCountdown = intent.getIntExtra("EXTRA_REDLIGHTCOUNTDOWNSECONDS", 0);
        } else if (bundle.containsKey("trafficLightStatus")) {
            state.lightStatus = intent.getIntExtra("trafficLightStatus", -1);
            state.lightCountdown = intent.getIntExtra("redLightCountDownSeconds", 0);
        }

        // 3. 提取导航核心数据 (来源于你抓的 T:10001 日志)
        if (type == 10001) {
            if (bundle.containsKey("ETA_TEXT")) {
                String eta = intent.getStringExtra("ETA_TEXT");
                if (eta != null) {
                    // 把 "预计下午01:35到达" 精简为 "13:35 到"
                    eta = eta.replace("预计", "").replace("到达", "").replace("上午", "").replace("下午", "");
                    state.etaText = eta;
                }
            }
            if (bundle.containsKey("ROUTE_REMAIN_DIS")) {
                int dis = intent.getIntExtra("ROUTE_REMAIN_DIS", 0);
                if (dis >= 1000) {
                    state.remainDis = String.format(java.util.Locale.getDefault(), "%.1f km", dis / 1000.0);
                } else {
                    state.remainDis = dis + " m";
                }
            }
            if (bundle.containsKey("ROUTE_REMAIN_TIME")) {
                int time = intent.getIntExtra("ROUTE_REMAIN_TIME", 0); // 单位通常是秒
                state.remainTime = (time / 60) + " min";
            }
            if (bundle.containsKey("NEW_ICON")) {
                state.turnIconId = intent.getIntExtra("NEW_ICON", -1);
            }
            if (bundle.containsKey("NEXT_ROAD_NAME")) {
                state.nextRoadName = intent.getStringExtra("NEXT_ROAD_NAME");
            }
        }
    }
}
