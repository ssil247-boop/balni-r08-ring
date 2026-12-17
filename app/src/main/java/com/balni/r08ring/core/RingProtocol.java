package com.balni.r08ring.core;

/**
 * R08 스마트링 BLE 제어 패킷(16바이트).
 *
 * <p>패킷 구조와 값(0x3B 터치 제어, appType, 0x03 배터리)은
 * <a href="https://github.com/Anezium/R08-Access-Bridge">Anezium/R08-Access-Bridge</a>
 * (Apache License 2.0, Copyright 2026 Anezium)의 검증된 접근성 브리지 제어 프로토콜을
 * 참고해 한글 코드베이스로 다시 작성했습니다. 마지막 바이트는 앞 15바이트 합의 하위 8비트입니다.</p>
 */
public final class RingProtocol {

    public static final int LENGTH = 16;

    /** 터치 제어 opcode */
    public static final int OP_TOUCH = 0x3B;
    /** 배터리 조회 opcode (응답도 같은 opcode) */
    public static final int OP_BATTERY = 0x03;
    /** 수동 건강 측정 시작 */
    public static final int OP_MEASURE_START = 0x69;
    /** 수동 건강 측정 정지(정지 응답에 최종 값이 실린다) */
    public static final int OP_MEASURE_STOP = 0x6A;

    /** appType 1 — 미디어 키를 내보내는 안정 모드. 안경 조작에 쓰는 기본값. */
    public static final int APP_TYPE_STABLE = 1;
    /** appType 4 — 터치 대체 모드(진단용). */
    public static final int APP_TYPE_TOUCH = 4;

    private RingProtocol() {
    }

    /** appType 설정. sleepMinutes 0 이면 반지가 스스로 잠들지 않는다. */
    public static byte[] touchConfig(int appType, int sleepMinutes) {
        return frame(OP_TOUCH, 0x02, 0x00, appType & 0xFF, sleepMinutes & 0xFF);
    }

    /** 반지 터치 입력을 잠시 끈다(절전 모드). */
    public static byte[] touchOff() {
        return frame(OP_TOUCH, 0x02, 0x01, 0x00, 0x00);
    }

    /** 절전에서 깨어날 때 appType 을 다시 알린다. */
    public static byte[] touchWake(int appType) {
        return frame(OP_TOUCH, 0x02, 0x02, appType & 0xFF, 0x01);
    }

    public static byte[] readBattery() {
        return frame(OP_BATTERY);
    }

    public static byte[] measureStart(int manualType, int manualSub) {
        return frame(OP_MEASURE_START, manualType & 0xFF, manualSub & 0xFF);
    }

    public static byte[] measureStop(int manualType, int lastRaw) {
        return frame(OP_MEASURE_STOP, manualType & 0xFF, lastRaw & 0xFF, 0x00);
    }

    /** 16바이트 프레임을 만들고 마지막 바이트에 체크섬을 넣는다. */
    public static byte[] frame(int opcode, int... payload) {
        if (payload.length > LENGTH - 2) {
            throw new IllegalArgumentException("payload too long: " + payload.length);
        }
        byte[] data = new byte[LENGTH];
        data[0] = (byte) opcode;
        for (int i = 0; i < payload.length; i++) {
            data[i + 1] = (byte) payload[i];
        }
        int sum = 0;
        for (int i = 0; i < LENGTH - 1; i++) {
            sum += data[i] & 0xFF;
        }
        data[LENGTH - 1] = (byte) (sum & 0xFF);
        return data;
    }

    public static boolean isValid(byte[] data) {
        if (data == null || data.length != LENGTH) {
            return false;
        }
        int sum = 0;
        for (int i = 0; i < LENGTH - 1; i++) {
            sum += data[i] & 0xFF;
        }
        return (data[LENGTH - 1] & 0xFF) == (sum & 0xFF);
    }

    public static int opcode(byte[] data) {
        return data == null || data.length == 0 ? -1 : data[0] & 0x7F;
    }

    /** 배터리 응답이면 0~100, 아니면 -1. */
    public static int batteryPercent(byte[] data) {
        if (!isValid(data) || opcode(data) != OP_BATTERY) {
            return -1;
        }
        int value = data[1] & 0xFF;
        return value <= 100 ? value : -1;
    }

    public static boolean batteryCharging(byte[] data) {
        return isValid(data) && opcode(data) == OP_BATTERY && data[2] == 1;
    }

    public static String hex(byte[] data) {
        if (data == null) {
            return "";
        }
        StringBuilder out = new StringBuilder(data.length * 3);
        for (byte value : data) {
            if (out.length() > 0) {
                out.append(' ');
            }
            out.append(String.format(java.util.Locale.US, "%02X", value & 0xFF));
        }
        return out.toString();
    }
}
