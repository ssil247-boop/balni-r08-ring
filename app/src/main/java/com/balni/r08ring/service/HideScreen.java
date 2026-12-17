package com.balni.r08ring.service;

import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.provider.Settings;

/** 화면 가리기(방해금지) 토글. 안경 시야를 가리는 알림을 한 번에 끈다. */
public final class HideScreen {

    private HideScreen() {
    }

    public static boolean canToggle(Context context) {
        if (Build.VERSION.SDK_INT < 23) {
            return false;
        }
        NotificationManager manager =
                (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        return manager != null && manager.isNotificationPolicyAccessGranted();
    }

    /** 방해금지 접근 권한을 얻는 설정 화면. */
    public static Intent accessIntent(Context context) {
        if (Build.VERSION.SDK_INT >= 23) {
            return new Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS);
        }
        return new Intent(Settings.ACTION_SETTINGS);
    }

    /**
     * @return 실제로 바뀌었으면 true, 권한이 없으면 false (설정 화면을 열어야 한다)
     */
    public static boolean apply(Context context, boolean hide) {
        if (!canToggle(context)) {
            return false;
        }
        NotificationManager manager =
                (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager == null) {
            return false;
        }
        manager.setInterruptionFilter(hide
                ? NotificationManager.INTERRUPTION_FILTER_NONE
                : NotificationManager.INTERRUPTION_FILTER_ALL);
        return true;
    }
}
