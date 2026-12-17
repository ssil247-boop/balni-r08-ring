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
     * 반지에서 온 키로 받아들일지 판단하는 순수 규칙.
     *
     * <p>예전에는 입력 장치 이름에 R08·SR08·QRING·COLMI 가 들어 있어야만 반지로 인정해서,
     * 반지가 안드로이드의 <b>블루투스 HID 키보드</b>나 <b>AVRCP 미디어 키</b>, 또는 이름이
     * {@code Virtual} 인 가상 입력으로 다시 붙는 순간 키가 통째로 버려졌다 — 사용자가 말한
     * "링이 작동 터치 및 스와이프가 잘 안 되지" 의 원인이다.</p>
     *
     * <p>그래서 반지가 BLE 로 붙어 있는 동안(ringConnected)에는, 출처가 분명한 외부 입력
     * 장치(isExternal)이거나 반지가 보내는 미디어 키(isMediaOrMappedKey)면 반지 입력으로 본다.
     * 장치를 알 수 없는 경우(device == null, 이름이 {@code Virtual})는 부르는 쪽이
     * isExternal=true 로 넘긴다.</p>
     *
     * @param deviceName         키를 보낸 입력 장치 이름(null 가능)
     * @param isExternal         장치를 알 수 없거나 외부(블루투스·USB·가상) 장치로 보이는지
     * @param isMediaOrMappedKey 반지가 안정 모드에서 보내는 미디어 키(또는 반지 조작 키)인지
     * @param ringConnected      BLE 로 반지가 붙어 있는지
     */
    public static boolean isAcceptableRingInput(String deviceName, boolean isExternal,
                                                boolean isMediaOrMappedKey, boolean ringConnected) {
        return isAcceptableRingInput(deviceName, null, isExternal, isMediaOrMappedKey, ringConnected);
    }

    /**
     * {@link #isAcceptableRingInput(String, boolean, boolean, boolean)} 에 'BLE 로 붙은 반지 이름'까지
     * 넘기는 판. HID 로 다시 붙어 이름이 조금 달라진 반지("R08 Keyboard")도 같은 기기로 본다.
     */
    public static boolean isAcceptableRingInput(String deviceName, String ringDeviceName,
                                                boolean isExternal, boolean isMediaOrMappedKey,
                                                boolean ringConnected) {
        // ① 이름이 반지로 보이거나, BLE 로 붙은 반지와 같은 이름이면 언제나 반지다.
        if (looksLikeRingName(deviceName)) {
            return true;
        }
        if (ringDeviceName != null && !ringDeviceName.isEmpty()
                && sameName(deviceName, ringDeviceName)) {
            return true;
        }
        // ② 이름으로 알 수 없어도, 반지가 붙어 있는 동안 들어온 외부/가상 장치 키·미디어 키는 반지 입력.
        if (!ringConnected) {
            return false;
        }
        return isExternal || isMediaOrMappedKey;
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
