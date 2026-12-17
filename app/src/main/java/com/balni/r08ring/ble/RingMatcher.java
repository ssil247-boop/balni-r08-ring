package com.balni.r08ring.ble;

import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * R08 계열 반지인지 이름·광고 서비스 UUID 로 판별한다.
 *
 * <p>이름은 R08 뿐 아니라 SR08·QRing·Colmi 같은 같은 계열(호환) 브랜드도 잡는다.
 * 다만 'RING' 만 들어간 낱말(SPRING, EARRING, KEYRING, HEARING …)은 반지가 아니므로
 * 걸러 낸다. 안드로이드 클래스에 의존하지 않아 단위 테스트로 그대로 검증한다.</p>
 */
public final class RingMatcher {

    /** R08 계열 반지의 제어 서비스 UUID. */
    public static final UUID CONTROL_SERVICE =
            UUID.fromString("6e40fff0-b5a3-f393-e0a9-e50e24dcca9e");

    public static final int RANK_NONE = 0;
    /** 이름에 RING 만 있는 경우 — 반지일 수도 있는 약한 일치. */
    public static final int RANK_WEAK = 1;
    /** R08·SR08·QRing·Colmi 처럼 확실한 이름. */
    public static final int RANK_STRONG = 2;

    /** 확실한 반지 이름 표식. */
    private static final String[] STRONG_MARKERS = {
            "R08", "SR08", "QRING", "COLMI", "SMARTRING", "RINGCON", "RINGFIT",
    };

    /** 'RING' 이 들어가지만 반지가 아닌 낱말들. */
    private static final String[] NOT_RING_WORDS = {
            "EARRING", "KEYRING", "SPRING", "STRING", "CEILING", "HEARING",
            "MONITORING", "PAIRING", "SCREENING", "RINGTONE", "RINGKE", "DURING",
    };

    private RingMatcher() {
    }

    /**
     * 광고 이름이 반지로 보이면 그 확신도를 돌려준다.
     *
     * @param name 스캔 결과의 기기 이름(없으면 null)
     */
    public static int rank(String name) {
        String normalized = normalize(name);
        if (normalized.isEmpty()) {
            return RANK_NONE;
        }
        for (String marker : STRONG_MARKERS) {
            if (normalized.contains(marker)) {
                return RANK_STRONG;
            }
        }
        for (String word : NOT_RING_WORDS) {
            if (normalized.contains(word)) {
                return RANK_NONE;
            }
        }
        if (normalized.contains("RING")) {
            return RANK_WEAK;
        }
        return RANK_NONE;
    }

    public static boolean looksLikeRingName(String name) {
        return rank(name) != RANK_NONE;
    }

    /** 광고에 R08 제어 서비스 UUID 가 들어 있으면 이름과 무관하게 반지다. */
    public static boolean advertisesControlService(List<UUID> serviceUuids) {
        if (serviceUuids == null) {
            return false;
        }
        for (UUID uuid : serviceUuids) {
            if (CONTROL_SERVICE.equals(uuid)) {
                return true;
            }
        }
        return false;
    }

    /** 최종 판정: 제어 서비스를 광고하거나, 이름이 반지로 보이면 참. */
    public static boolean isRing(boolean controlServiceAdvertised, String name) {
        return controlServiceAdvertised || looksLikeRingName(name);
    }

    /**
     * BLE 로 연결된 반지 이름과 안드로이드 입력 장치(InputDevice) 이름이 사실상 같은지.
     *
     * <p>HID 키보드로 다시 붙은 반지는 BLE 이름("R08-1234" 등)과 입력 장치 이름
     * ("R08 Keyboard" 등)이 조금 다르다. 대소문자·공백·구두점을 지우고 한쪽이 다른 쪽을
     * 품고 있으면 같은 기기로 본다.</p>
     */
    public static boolean sameName(String a, String b) {
        String left = normalize(a);
        String right = normalize(b);
        if (left.length() < 3 || right.length() < 3) {
            return false;
        }
        if (left.equals(right) || left.contains(right) || right.contains(left)) {
            return true;
        }
        // "R08-1234" 와 "R08 Keyboard" 처럼 앞부분만 같은 경우는 낱말 단위로 본다.
        for (String token : tokens(a)) {
            if (token.length() < 3) {
                continue;
            }
            for (String other : tokens(b)) {
                if (token.equals(other)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** 이름을 구두점·공백으로 나눈 낱말들(대문자). */
    private static String[] tokens(String name) {
        String upper = name == null ? "" : name.toUpperCase(Locale.US);
        StringBuilder builder = new StringBuilder(upper.length());
        for (int i = 0; i < upper.length(); i++) {
            char ch = upper.charAt(i);
            builder.append(Character.isLetterOrDigit(ch) ? ch : ' ');
        }
        String trimmed = builder.toString().trim();
        return trimmed.isEmpty() ? new String[0] : trimmed.split("\\s+");
    }

    static String normalize(String name) {
        if (name == null) {
            return "";
        }
        String upper = name.toUpperCase(Locale.US);
        StringBuilder builder = new StringBuilder(upper.length());
        for (int i = 0; i < upper.length(); i++) {
            char ch = upper.charAt(i);
            if (ch == ' ' || ch == '_' || ch == '-' || ch == '.' || ch == ':' || ch == '\t') {
                continue;
            }
            builder.append(ch);
        }
        return builder.toString();
    }
}
