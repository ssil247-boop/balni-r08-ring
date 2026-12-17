package com.balni.r08ring.core;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * 안경 화면에서 바로 볼 수 있는 초경량 진단 로그의 규칙 — <b>최대 25줄</b> 링버퍼.
 *
 * <p>사용자 질문(1.8) — <b>"너가 앱로그기록은 확인못해?"</b> 원격에서 기기 logcat 을 볼 수 없으니,
 * 앱이 스스로 중요한 사건만 한 줄씩 남기고 부가기능 → <b>진단 로그 보기</b> 에서 안경으로 읽는다.</p>
 *
 * <p>안드로이드에 기대지 않는 순수 클래스라 줄 세기·도배 방지·시각 표기를 테스트로 확인한다.
 * 실제 저장(SharedPreferences)은 {@code service/RingDiagLog} 가 맡는다.</p>
 */
public final class DiagLog {

    /** 남겨 두는 최대 줄 수 — 안경에서 훑어보기에 충분하고, 저장 공간도 거의 쓰지 않는다. */
    public static final int MAX = 25;

    /** 키 줄 표식 — 연달아 오는 키는 이 표식으로 한 줄만 남긴다. */
    public static final String KEY_TAG = "[키]";

    private DiagLog() {
    }

    /** 새 줄을 뒤에 붙이고, 25줄을 넘으면 오래된 줄부터 버린다. */
    public static List<String> push(List<String> current, String line) {
        List<String> next = new ArrayList<>(current == null ? Collections.emptyList() : current);
        if (line != null && !line.isEmpty()) {
            next.add(line);
        }
        while (next.size() > MAX) {
            next.remove(0);
        }
        return next;
    }

    /**
     * 반지 키 한 줄. 마지막 줄이 이미 키 줄이면 <b>그 줄을 새 키로 바꾼다</b> —
     * 반지는 누를 때마다 DOWN·UP 을 보내므로 그대로 쌓으면 25줄이 순식간에 키로만 찬다.
     */
    public static List<String> pushKey(List<String> current, String line) {
        List<String> next = new ArrayList<>(current == null ? Collections.emptyList() : current);
        if (!next.isEmpty() && next.get(next.size() - 1).contains(KEY_TAG)) {
            next.set(next.size() - 1, line);
            return next;
        }
        return push(next, line);
    }

    /** 저장용 문자열 — 한 줄에 개행이 없으므로 개행으로 잇고 나눈다. */
    public static String join(List<String> lines) {
        if (lines == null || lines.isEmpty()) {
            return "";
        }
        StringBuilder builder = new StringBuilder();
        for (String line : lines) {
            if (builder.length() > 0) {
                builder.append('\n');
            }
            builder.append(line);
        }
        return builder.toString();
    }

    public static List<String> split(String raw) {
        List<String> lines = new ArrayList<>();
        if (raw == null || raw.isEmpty()) {
            return lines;
        }
        for (String line : raw.split("\n")) {
            if (!line.trim().isEmpty()) {
                lines.add(line);
            }
        }
        while (lines.size() > MAX) {
            lines.remove(0);
        }
        return lines;
    }

    /** 같은 날이면 {@code 18:52:07}, 다른 날이면 {@code 12-17 18:52} — 좁은 안경 화면에 맞춘 표기. */
    public static String stamp(long epochMillis, long nowMillis) {
        return sameDay(epochMillis, nowMillis)
                ? format(epochMillis, "HH:mm:ss")
                : format(epochMillis, "MM-dd HH:mm");
    }

    /** 날짜까지 붙인 전체 표기(테스트·문서용). */
    public static String fullStamp(long epochMillis) {
        return format(epochMillis, "MM-dd HH:mm:ss");
    }

    public static String line(long epochMillis, long nowMillis, String text) {
        return stamp(epochMillis, nowMillis) + " " + (text == null ? "" : text);
    }

    public static String keyLine(long epochMillis, long nowMillis, int keyCode, String deviceName) {
        String device = deviceName == null || deviceName.trim().isEmpty() ? "장치 ?" : deviceName.trim();
        // 장치 이름을 앞에 둔다 — 화면이 좁아 끝이 잘려도 '어떤 이름으로 잡히는지'는 남는다.
        return stamp(epochMillis, nowMillis) + " " + KEY_TAG + " " + device + " · " + keyName(keyCode);
    }

    /** 키 이름 — 좁은 안경 화면에 맞춰 짧게(숫자 코드는 함께 남는다). */
    public static String keyName(int keyCode) {
        switch (keyCode) {
            case 85:
                return "탭 85";
            case 87:
                return "아래 87";
            case 88:
                return "위 88";
            case 19:
                return "UP 19";
            case 20:
                return "DOWN 20";
            case 21:
                return "LEFT 21";
            case 22:
                return "RIGHT 22";
            case 23:
                return "CENTER 23";
            case 4:
                return "BACK 4";
            case 66:
                return "ENTER 66";
            case 24:
                return "VOL+ 24";
            case 25:
                return "VOL- 25";
            default:
                return "KEY " + keyCode;
        }
    }

    private static boolean sameDay(long a, long b) {
        return format(a, "yyyyMMdd").equals(format(b, "yyyyMMdd"));
    }

    private static String format(long epochMillis, String pattern) {
        SimpleDateFormat format = new SimpleDateFormat(pattern, Locale.KOREA);
        format.setTimeZone(TimeZone.getTimeZone("Asia/Seoul"));
        return format.format(new Date(epochMillis));
    }
}
