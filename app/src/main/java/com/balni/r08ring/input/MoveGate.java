package com.balni.r08ring.input;

/**
 * 커서 이동 한 칸을 내보내도 되는지 판단하는 아주 작은 문지기.
 *
 * <p>로키드 글래스 다리 터치패드는 <b>한 번</b> 쓸었는데도 같은 이동이 두 갈래로 들어온다 —
 * ① {@code KeyEvent}(DPAD_UP/DOWN), ② {@code MotionEvent}(ACTION_DOWN→MOVE→UP),
 * ③ {@code onGenericMotionEvent} 의 {@code AXIS_VSCROLL}. 반지도 탭·스와이프를 키로 보낸다.
 * 그래서 짧은 사이에 두 번 들어온 이동을 그대로 적용하면 <b>한 칸을 건너뛴</b> 것처럼 보인다
 * (사용자 보고: "스마트링 작동(절전)칸을 건너뛰고 스크롤되네", "스크롤이 예민해 두 칸씩 건너뛰어").</p>
 *
 * <p>{@link #INTERVAL_MS} 안에 들어온 두 번째 이동은 버린다. 방향이 달라도 버리므로
 * 손가락이 떨려 위·아래가 잇따라 들어와도 커서가 제자리에서 흔들리지 않는다.
 * 안경 터치패드는 한 번 쓸 때 스크롤 이벤트를 여러 개 연달아 보내므로 간격을 넉넉히 둔다.</p>
 *
 * <p>1.6 에서 260ms → 340ms 로 넓혔습니다. 사용자 보고 "아직도 와리가리해" — 한 번 쓸었는데
 * 키(DPAD·미디어)와 스크롤 축이 <b>270~330ms</b> 사이로 갈라져 들어오는 경우가 있어, 260ms
 * 문지기를 지나친 두 번째 이동이 커서를 되돌렸습니다. 문지기는 스와이프(터치패드)와 DPAD 키가
 * 같은 문을 지나도록 Activity 의 두 경로가 함께 씁니다. 시간은 호출하는 쪽이 넘겨 주므로
 * (안드로이드 {@code SystemClock.uptimeMillis}) 단위 테스트로 그대로 확인할 수 있다.</p>
 */
public final class MoveGate {

    /** 한 번의 쓸기로 보는 간격(ms). 이보다 짧은 간격의 두 번째 이동은 무시한다. */
    public static final long INTERVAL_MS = 340L;

    private long lastAt = Long.MIN_VALUE;

    /** 지금 이동을 적용해도 되는지. 적용할 때만 시각을 기록한다. */
    public boolean allow(long nowMillis) {
        if (lastAt != Long.MIN_VALUE && nowMillis - lastAt < INTERVAL_MS) {
            return false;
        }
        lastAt = nowMillis;
        return true;
    }

    /** 화면이 바뀌는 등 흐름이 끊겼을 때 기록을 지운다. */
    public void reset() {
        lastAt = Long.MIN_VALUE;
    }
}
