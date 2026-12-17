package com.balni.r08ring.service;

import android.content.Context;
import android.provider.Settings;

/**
 * 접근성 서비스가 꺼졌을 때 스스로 되살리려 시도한다.
 *
 * <p>안드로이드는 앱이 스스로 접근성 서비스를 켜지 못하게 막는다(설정에서 사용자가 켜야 함).
 * 다만 셸(adb)로 WRITE_SECURE_SETTINGS 를 허용해 둔 기기라면 이 경로로 바로 복구된다.
 * 권한이 없으면 예외를 삼키고 false 를 돌려주므로, 그때는 화면에 한 줄 안내만 남긴다.</p>
 */
public final class AccessibilityFixer {

    private AccessibilityFixer() {
    }

    public static String component(Context context) {
        return context.getPackageName() + "/" + RingA11yService.class.getName();
    }

    public static boolean isEnabled(Context context) {
        String enabled = Settings.Secure.getString(context.getContentResolver(),
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (enabled == null) {
            return false;
        }
        String component = component(context);
        return enabled.contains(component) || enabled.contains(context.getPackageName() + "/.service.RingA11yService");
    }

    /** @return 실제로 켰으면 true */
    @SuppressWarnings("deprecation")
    public static boolean tryEnable(Context context) {
        if (isEnabled(context)) {
            return true;
        }
        try {
            String current = Settings.Secure.getString(context.getContentResolver(),
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            String next = current == null || current.trim().isEmpty()
                    ? component(context)
                    : current + ":" + component(context);
            Settings.Secure.putString(context.getContentResolver(),
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, next);
            Settings.Secure.putInt(context.getContentResolver(),
                    Settings.Secure.ACCESSIBILITY_ENABLED, 1);
            return isEnabled(context);
        } catch (SecurityException | IllegalArgumentException exception) {
            return false;
        }
    }
}
