package com.balni.r08ring.core;

/**
 * 반지 배터리를 화면·알림에 쓰는 한 가지 표기로 만든다.
 *
 * <p>안경 상단 오른쪽, 폰 알림, 부가기능 화면이 서로 다른 말을 하면 사용자는 어느 쪽을 믿어야
 * 할지 모른다. 그래서 표기는 여기 한 곳에서만 만든다.</p>
 *
 * <ul>
 *   <li>아직 값을 못 받음 → {@code 반지 --%} (자리를 비워 둔다 — 값이 와도 위치가 바뀌지 않게)</li>
 *   <li>충전 중 → {@code 충전 82%}</li>
 *   <li>그 밖 → {@code 반지 82%}</li>
 * </ul>
 */
public final class BatteryText {

    /** 값이 아직 없을 때 쓰는 표기. */
    public static final String UNKNOWN = "반지 --%";

    private BatteryText() {
    }

    public static String label(int battery, boolean charging) {
        if (battery < 0 || battery > 100) {
            return UNKNOWN;
        }
        return charging ? "충전 " + battery + "%" : "반지 " + battery + "%";
    }

    /** 알림·안내 문구 뒤에 덧붙이는 짧은 꼬리표(" · 반지 82%"). 값이 없어도 자리를 지킨다. */
    public static String suffix(int battery, boolean charging) {
        return " · " + label(battery, charging);
    }
}
