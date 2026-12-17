package com.balni.r08ring.spp;

import java.util.UUID;

/**
 * Balni 안경 ↔ 폰 피클 브릿지가 블루투스 SPP(RFCOMM)로 주고받는 약속.
 *
 * <p>한 줄에 하나의 평평한 JSON 객체를 UTF-8 로 보내고 줄바꿈({@code \n})으로 끝낸다.
 * Balni 내비·Balni 부동산 급매에서 실기기로 검증된 것과 같은 방식이며, 서비스 UUID 만
 * 피클 브릿지 전용으로 따로 둔다(같은 폰에서 다른 Balni 앱과 섞이지 않게).</p>
 */
public final class SppProto {

    /** 피클 브릿지 전용 SPP 서비스 UUID (임의 고정값). */
    public static final UUID SERVICE_UUID = UUID.fromString("a7c4e210-8b3d-4f92-9c11-6e2d5a4b8f10");

    /** SDP 서비스 이름 — insecure/secure 두 소켓에 서로 다른 이름을 쓴다. */
    public static final String SERVICE_NAME = "BalniPickleBridge";
    public static final String SERVICE_NAME_SECURE = "BalniPickleBridge_S";

    /** 프로토콜 버전. 양쪽 앱이 같은 값을 쓴다. */
    public static final int VERSION = 1;

    /** 한 줄 최대 길이(넘으면 버린다 — 깨진 소켓이 메모리를 먹지 않게). */
    public static final int MAX_LINE = 2048;

    // 메시지 종류
    /** 안경 → 폰, 연결 직후: 내가 누구인지 알린다. */
    public static final String T_HELLO = "hello";
    /** 폰 → 안경, hello 응답: 브릿지가 살아 있다는 증거. */
    public static final String T_WELCOME = "welcome";
    /** 안경 → 폰: 피클을 불러 달라. */
    public static final String T_PICKLE_CALL = "pickle_call";
    /** 폰 → 안경: 불러 본 결과(열림/앱 실행/알림/없음). */
    public static final String T_CALL_RESULT = "call_result";
    /** 연결 확인. */
    public static final String T_PING = "ping";
    public static final String T_PONG = "pong";

    /** hello 의 role 값. */
    public static final String ROLE_GLASSES = "glasses";
    public static final String ROLE_PHONE = "phone";

    /** pickle_call 의 src 값 — 반지/길게 누르기 어느 쪽으로 불렀는지. */
    public static final String SRC_RING = "ring";
    public static final String SRC_HOLD = "hold";

    /** 폰 브릿지가 켜져 있지 않을 때 안경에 띄우는 한 줄. */
    public static final String HINT_BRIDGE_OFF = "폰에 Balni 피클 브릿지를 켜 주세요";

    /** hello 뒤 welcome 을 이만큼 기다린다(폰이 브릿지가 아닐 때 빨리 포기). */
    public static final long WELCOME_TIMEOUT_MS = 1500L;

    private SppProto() {
    }

    public static boolean isKnownType(String type) {
        return T_HELLO.equals(type) || T_WELCOME.equals(type) || T_PICKLE_CALL.equals(type)
                || T_CALL_RESULT.equals(type) || T_PING.equals(type) || T_PONG.equals(type);
    }
}
