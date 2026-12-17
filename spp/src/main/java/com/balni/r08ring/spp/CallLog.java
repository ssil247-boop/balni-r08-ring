package com.balni.r08ring.spp;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/** 폰 브릿지 화면·알림에 쓰는 "마지막 안경 호출" 문구. 안드로이드에 의존하지 않아 그대로 테스트한다. */
public final class CallLog {

    private CallLog() {
    }

    /** {@code 12월 17일 오후 4:31 · 피클 열림} / 기록이 없으면 {@code 없음}. */
    public static String describe(long at, PhoneCallRoute route, TimeZone zone, Locale locale) {
        if (at <= 0L) {
            return "없음";
        }
        SimpleDateFormat format = new SimpleDateFormat("M월 d일 a h:mm", locale);
        format.setTimeZone(zone == null ? TimeZone.getDefault() : zone);
        return format.format(new Date(at)) + " · " + label(route);
    }

    public static String label(PhoneCallRoute route) {
        if (route == null) {
            return "기록 없음";
        }
        switch (route) {
            case DEEPLINK:
                return "피클 열림";
            case LAUNCHER:
                return "피클 앱 실행";
            case NOTIFICATION:
                return "알림으로 안내";
            case NONE:
            default:
                return "피클 앱 없음";
        }
    }
}
