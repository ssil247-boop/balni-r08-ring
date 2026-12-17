package com.balni.r08ring.service;

import android.content.Context;
import android.content.SharedPreferences;

import com.balni.r08ring.core.DiagLog;

import java.util.ArrayList;
import java.util.List;

/**
 * 앱이 스스로 남기는 진단 로그 — 최대 25줄, 앱을 나갔다 와도 남는다.
 *
 * <p>원격에서 기기 logcat 을 볼 수 없어서(사용자 질문 "너가 앱로그기록은 확인못해?"),
 * 접근성 연결·해제, 감시 서비스 시작, 앱 태스크 닫힘, 마지막 반지 키를 앱 안에 남기고
 * 부가기능 → <b>진단 로그 보기</b> 에서 안경으로 확인한다.</p>
 *
 * <p>줄을 쌓는 규칙은 순수 클래스 {@link DiagLog} 가 맡고, 여기서는 메모리 캐시 + SharedPreferences
 * 저장만 한다. 캐시 덕분에 반지 키가 들어올 때마다 디스크를 읽지 않는다.</p>
 */
public final class RingDiagLog {

    private static final String PREFS = "balni_diag";
    private static final String KEY_LINES = "lines";

    private static final Object LOCK = new Object();
    private static List<String> cache;

    private RingDiagLog() {
    }

    /** 사건 한 줄(접근성 연결·해제, 감시 시작, 태스크 닫힘 …). */
    public static void event(Context context, String text) {
        long now = System.currentTimeMillis();
        synchronized (LOCK) {
            List<String> lines = load(context);
            cache = DiagLog.push(lines, DiagLog.line(now, now, text));
            save(context);
        }
    }

    /** 반지 키 한 줄 — 연달아 오는 키는 마지막 한 줄만 새 키로 바꾼다(도배 방지). */
    public static void key(Context context, int keyCode, String deviceName) {
        long now = System.currentTimeMillis();
        synchronized (LOCK) {
            List<String> lines = load(context);
            cache = DiagLog.pushKey(lines, DiagLog.keyLine(now, now, keyCode, deviceName));
            save(context);
        }
    }

    /** 오래된 것부터 담긴 목록(화면에서는 뒤집어 최신이 위로 오게 보여 준다). */
    public static List<String> read(Context context) {
        synchronized (LOCK) {
            return new ArrayList<>(load(context));
        }
    }

    public static void clear(Context context) {
        synchronized (LOCK) {
            cache = new ArrayList<>();
            save(context);
        }
    }

    private static List<String> load(Context context) {
        if (cache != null) {
            return cache;
        }
        SharedPreferences prefs = context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        cache = DiagLog.split(prefs.getString(KEY_LINES, ""));
        return cache;
    }

    private static void save(Context context) {
        SharedPreferences prefs = context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        prefs.edit().putString(KEY_LINES, DiagLog.join(cache)).apply();
    }
}
