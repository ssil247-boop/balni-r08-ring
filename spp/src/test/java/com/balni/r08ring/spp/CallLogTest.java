package com.balni.r08ring.spp;

import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.Calendar;
import java.util.GregorianCalendar;
import java.util.Locale;
import java.util.TimeZone;

/** "마지막 안경 호출" 문구 — 기록 없음, 시각 표기, 결과 이름. */
public class CallLogTest {

    private static final TimeZone KST = TimeZone.getTimeZone("Asia/Seoul");

    private static long at(int year, int month, int day, int hour, int minute) {
        Calendar calendar = new GregorianCalendar(KST, Locale.KOREA);
        calendar.clear();
        calendar.set(year, month - 1, day, hour, minute, 0);
        return calendar.getTimeInMillis();
    }

    @Test
    public void noRecord() {
        assertEquals("없음", CallLog.describe(0L, PhoneCallRoute.DEEPLINK, KST, Locale.KOREAN));
        assertEquals("없음", CallLog.describe(-1L, PhoneCallRoute.NONE, KST, Locale.KOREAN));
    }

    @Test
    public void describesDateAndRoute() {
        String text = CallLog.describe(at(2026, 12, 17, 16, 31), PhoneCallRoute.DEEPLINK,
                KST, Locale.KOREAN);
        assertTrue(text, text.startsWith("12월 17일"));
        assertTrue(text, text.contains("4:31"));
        assertTrue(text, text.endsWith("피클 열림"));
    }

    @Test
    public void usesGivenTimeZone() {
        long instant = at(2026, 12, 17, 16, 31);
        String seoul = CallLog.describe(instant, PhoneCallRoute.LAUNCHER, KST, Locale.KOREAN);
        String utc = CallLog.describe(instant, PhoneCallRoute.LAUNCHER,
                TimeZone.getTimeZone("UTC"), Locale.KOREAN);
        assertTrue(seoul.contains("4:31"));
        assertTrue(utc.contains("7:31"));
    }

    @Test
    public void labelsEveryRoute() {
        assertEquals("피클 열림", CallLog.label(PhoneCallRoute.DEEPLINK));
        assertEquals("피클 앱 실행", CallLog.label(PhoneCallRoute.LAUNCHER));
        assertEquals("알림으로 안내", CallLog.label(PhoneCallRoute.NOTIFICATION));
        assertEquals("피클 앱 없음", CallLog.label(PhoneCallRoute.NONE));
        assertEquals("기록 없음", CallLog.label(null));
    }
}
