package com.balni.r08ring.core;

import android.view.KeyEvent;

import com.balni.r08ring.input.KeyMap;

/**
 * 반지 미디어 키가 <b>두 길</b>로 들어올 때 한 번만 실행되게 하는 순수 규칙.
 *
 * <p>반지(R08)는 안정 모드에서 HID 미디어 키를 보낸다. 그 키는 두 곳에 닿는다.</p>
 * <ol>
 *   <li><b>접근성 서비스</b> {@code RingA11yService.onKeyEvent} — 화면이 켜져 있을 때 먼저 받는다.</li>
 *   <li><b>미디어 세션</b> {@code MediaGuard.onMediaButtonEvent} — 화면이 꺼졌거나 키가 미디어 세션으로
 *       라우팅될 때 받는다.</li>
 * </ol>
 *
 * <p>1.6 까지는 ②가 키를 <b>그냥 삼켰습니다</b>({@code return enabled;}). 그래서 사용자가 말한
 * "링앱은 왜 자꾸 앱에서 나오면 링이 작동이 안되는것 같지?" — 앱 밖(홈·다른 앱·화면 꺼짐)에서
 * 반지가 아무것도 하지 않았습니다. 이제 ②에서 ①로 키를 넘깁니다({@link com.balni.r08ring.service.MediaGuard}
 * 의 리스너).</p>
 *
 * <p>그런데 두 길이 <b>같은 누름</b>을 모두 받으면 두 번 실행되어 앱 밖에서도 '두 칸'이 됩니다.
 * 그래서 이 클래스가 두 가지를 맡습니다.</p>
 * <ul>
 *   <li><b>중복 창</b> {@link #SAME_KEY_MS} — 같은 키를 60ms 안에 다른 길이 처리했으면 실행하지 않는다
 *       ({@link #recentlyConsumed}/{@link #markConsumed}).</li>
 *   <li><b>확정 대기</b> {@link #SETTLE_MS} — 미디어 세션은 {@code ACTION_DOWN} 만 주는 경우가 있어,
 *       UP 이 끝내 오지 않으면 그냥 탭이 사라진다. DOWN 을 기억해 두었다가 확정 시각에 짧은 탭·스와이프로
 *       확정하고({@link #settle}), 그 뒤 늦게 오는 UP 은 버린다({@link #LATE_UP_MS}).</li>
 * </ul>
 *
 * <p>안드로이드 클래스에 기대지 않는 순수 클래스라 시뮬레이션으로 그대로 확인한다.</p>
 */
public final class MediaKeyRelay {

    /** 같은 누름을 두 길이 모두 받았을 때 한 번만 실행하는 창(ms) — {@link KeyDebounce#SAME_KEY_MS} 와 같은 값. */
    public static final long SAME_KEY_MS = 60L;

    /** DOWN 만 오고 UP 이 오지 않는 미디어 키를 확정하기까지 기다리는 시간(ms). */
    public static final long SETTLE_MS = KeyGesture.HOLD_MS + 120L;

    /** 이미 확정한 누름의 UP 이 늦게 도착했을 때 버리는 시간(ms). */
    public static final long LATE_UP_MS = 1500L;

    /** 이번 키 전달로 무엇을 할지. */
    public enum Step {
        /** 우리가 다루는 키가 아니다(시스템에 그대로 넘긴다). */
        NONE,
        /** 지금 제스처를 실행한다. */
        RUN,
        /** 같은 누름을 다른 길이 이미 실행했다 — 삼키기만 한다. */
        DUPLICATE,
        /** UP(또는 확정 시각)을 기다린다. */
        WAIT,
        /** 이미 끝난 누름의 늦은 전달 — 삼키기만 한다. */
        SWALLOW
    }

    /** 판정 결과 한 건. */
    public static final class Press {

        /** 다룰 것이 없음. */
        public static final Press NONE = new Press(Step.NONE, KeyDebounce.NONE, null, -1L);

        public final Step step;
        public final int keyCode;
        /** {@link Step#RUN} 일 때 실행할 제스처(그 밖에는 null). */
        public final KeyGesture.Kind gesture;
        /** {@link Step#WAIT} 일 때 확정 시각 — 그 밖에는 {@code -1}. */
        public final long deadline;

        private Press(Step step, int keyCode, KeyGesture.Kind gesture, long deadline) {
            this.step = step;
            this.keyCode = keyCode;
            this.gesture = gesture;
            this.deadline = deadline;
        }

        public boolean runs() {
            return step == Step.RUN;
        }

        @Override
        public String toString() {
            return step + (keyCode == KeyDebounce.NONE ? "" : "/" + keyCode)
                    + (gesture == null ? "" : "/" + gesture)
                    + (deadline < 0L ? "" : "@" + deadline);
        }
    }

    /** 마지막으로 실행한 키와 시각 — 다른 길이 같은 누름을 또 실행하지 않게. */
    private int lastKey = KeyDebounce.NONE;
    private long lastAt = Long.MIN_VALUE;
    /** UP 을 기다리는 키(미디어 세션에서 DOWN 만 온 경우). */
    private int downKey = KeyDebounce.NONE;
    private long downAt = Long.MIN_VALUE;
    /** 확정한 뒤 늦게 오는 UP 을 버리기 위한 기록. */
    private int lateUpKey = KeyDebounce.NONE;
    private long lateUpAt = Long.MIN_VALUE;

    /**
     * 반지로 연결을 <b>원하고 있는 동안</b>에는 미디어 키를 놓치지 않는다.
     *
     * <p>BLE 로 잠깐 끊겨 재연결 중이어도 반지는 HID 로 붙어 있을 수 있습니다. 반대로 사용자가
     * 명시적으로 <b>해제</b>를 누른 뒤({@code wantConnected() == false})에는 반지가 없으므로,
     * 다른 기기(헤드셋·리모컨)의 미디어 키를 가로채지 않고 그대로 통과시킵니다.</p>
     */
    public static boolean acceptsWhileReconnecting(boolean wantConnected, int keyCode) {
        return wantConnected && KeyMap.isMediaKey(keyCode);
    }

    /** 이 키를 방금({@link #SAME_KEY_MS} 안) 다른 길에서 처리했는지. */
    public boolean recentlyConsumed(int keyCode, long now) {
        if (keyCode == KeyDebounce.NONE || lastKey != keyCode || lastAt == Long.MIN_VALUE) {
            return false;
        }
        long delta = now - lastAt;
        return delta >= 0L && delta < SAME_KEY_MS;
    }

    /** 이 길에서 키를 처리했다고 알린다 — 반대쪽 길이 같은 누름을 또 실행하지 않게. */
    public void markConsumed(int keyCode, long now) {
        lastKey = keyCode;
        lastAt = now;
    }

    /** UP(또는 확정)을 기다리는 키가 있는지. */
    public boolean waiting() {
        return downKey != KeyDebounce.NONE;
    }

    /** 지금 걸어야 할 확정 타이머 시각 — 기다리는 키가 없으면 {@code -1}. */
    public long deadline() {
        return downKey == KeyDebounce.NONE ? -1L : downAt + SETTLE_MS;
    }

    /** 미디어 세션이 준 키 한 건. */
    public Press onKey(int action, int repeatCount, int keyCode, long now) {
        if (action == KeyEvent.ACTION_DOWN) {
            return onDown(repeatCount > 0 ? repeatCount : 0, keyCode, now);
        }
        if (action == KeyEvent.ACTION_UP) {
            return onUp(keyCode, now);
        }
        return Press.NONE;
    }

    private Press onDown(int repeatCount, int keyCode, long now) {
        if (recentlyConsumed(keyCode, now)) {
            // 접근성 서비스가 방금 같은 누름을 처리했다 — 두 번 실행하지 않는다.
            // 이 키의 UP 은 60ms 창을 넘겨 도착할 수 있으므로 '늦은 UP'으로도 기억한다.
            clearDown();
            rememberLate(keyCode, now);
            return new Press(Step.DUPLICATE, keyCode, null, -1L);
        }
        if (repeatCount > 0) {
            // 길게 누르는 동안 반복해 오는 DOWN — HOLD_MS 를 넘겼으면 길게 누르기로 확정한다.
            if (downKey == keyCode && now - downAt >= KeyGesture.HOLD_MS) {
                clearDown();
                rememberLate(keyCode, now);
                markConsumed(keyCode, now);
                return new Press(Step.RUN, keyCode, KeyGesture.Kind.HOLD, -1L);
            }
            return new Press(Step.SWALLOW, keyCode, null, -1L);
        }
        if (downKey == keyCode) {
            // UP 없이 같은 DOWN 이 또 왔다 — 한 번의 누름으로 본다.
            return new Press(Step.DUPLICATE, keyCode, null, -1L);
        }
        downKey = keyCode;
        downAt = now;
        return new Press(Step.WAIT, keyCode, null, now + SETTLE_MS);
    }

    private Press onUp(int keyCode, long now) {
        boolean paired = downKey == keyCode;
        long duration = paired ? now - downAt : 0L;
        if (!paired) {
            // DOWN 없이 온 UP — 확정(settle)이나 다른 길의 처리 뒤에 도착한 것일 수 있다.
            if (lateUpKey == keyCode && lateUpAt != Long.MIN_VALUE
                    && now - lateUpAt >= 0L && now - lateUpAt <= LATE_UP_MS) {
                clearLate();
                return new Press(Step.SWALLOW, keyCode, null, -1L);
            }
            if (recentlyConsumed(keyCode, now)) {
                return new Press(Step.DUPLICATE, keyCode, null, -1L);
            }
            markConsumed(keyCode, now);
            return new Press(Step.RUN, keyCode, KeyGesture.of(keyCode, false, 0L), -1L);
        }
        clearDown();
        clearLate();
        if (recentlyConsumed(keyCode, now)) {
            // 접근성 서비스가 같은 누름을 이미 실행했다.
            return new Press(Step.DUPLICATE, keyCode, null, -1L);
        }
        markConsumed(keyCode, now);
        return new Press(Step.RUN, keyCode, KeyGesture.of(keyCode, true, duration), -1L);
    }

    /**
     * UP 이 끝내 오지 않았다 — 기다린 시간을 알 수 없으므로 짧은 탭·스와이프로 확정한다
     * ({@link KeyGesture#of} 에 {@code sawDown == false} 를 주는 것과 같은 뜻).
     */
    public Press settle(long now) {
        if (downKey == KeyDebounce.NONE) {
            return Press.NONE;
        }
        int keyCode = downKey;
        clearDown();
        rememberLate(keyCode, now);
        markConsumed(keyCode, now);
        return new Press(Step.RUN, keyCode, KeyGesture.of(keyCode, false, 0L), -1L);
    }

    /** 흐름이 끊겼을 때(서비스 재시작·가드 끔) 기록을 지운다. */
    public void reset() {
        lastKey = KeyDebounce.NONE;
        lastAt = Long.MIN_VALUE;
        clearDown();
        clearLate();
    }

    private void rememberLate(int keyCode, long now) {
        lateUpKey = keyCode;
        lateUpAt = now;
    }

    private void clearLate() {
        lateUpKey = KeyDebounce.NONE;
        lateUpAt = Long.MIN_VALUE;
    }

    private void clearDown() {
        downKey = KeyDebounce.NONE;
        downAt = Long.MIN_VALUE;
    }
}
