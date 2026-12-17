package com.balni.r08ring;

import android.view.KeyEvent;

import com.balni.r08ring.core.AppPresence;
import com.balni.r08ring.core.BatteryPlan;
import com.balni.r08ring.core.BatteryText;
import com.balni.r08ring.core.DiagLog;
import com.balni.r08ring.core.GestureRouter;
import com.balni.r08ring.core.InputPolicy;
import com.balni.r08ring.core.KeyDebounce;
import com.balni.r08ring.core.KeyGesture;
import com.balni.r08ring.core.KeepAlivePlan;
import com.balni.r08ring.core.MediaKeyRelay;
import com.balni.r08ring.core.RingSettings;
import com.balni.r08ring.core.SelfArmPlan;
import com.balni.r08ring.core.SoundPlan;
import com.balni.r08ring.core.TapCore;
import com.balni.r08ring.core.ToneGen;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * 반지 한 번의 입력부터 소리까지, 앱이 실제로 쓰는 <b>같은 클래스</b>로 끝까지 돌려 보는 스트레스 시뮬레이션.
 *
 * <p>단위 테스트가 한 함수씩 확인하는 것과 달리, 여기서는 입력 장치 이름 → {@link InputPolicy} →
 * {@link KeyDebounce} → {@link KeyGesture} → {@link GestureRouter}(스와이프 안정화 게이트 포함) →
 * {@link SoundPlan} → {@link ToneGen} 순서를 실제 순서대로 이어 붙여 <b>120가지가 넘는</b> 상황을
 * 한 번에 돌린다. 하나라도 어긋나면 실패 목록에 이름이 남는다.</p>
 *
 * <p>1.6 에서 늘어난 그룹 — 사용자 보고 "링앱도 전보단 터치가 먹지만 아직도 와리가리해.
 * 터치음도 좀 더 부드럽게해. 터치와 스크롤 더 개선해. 시뮬레이션 100번이상해."</p>
 * <ul>
 *   <li>{@code 반동} 20 — 반대 방향 반동(와리가리)이 커서를 되돌리지 않는지</li>
 *   <li>{@code 중복} 15 — 340ms 안 같은 방향 스와이프가 두 칸 가지 않는지</li>
 *   <li>{@code 바운스} 15 — 75ms 안 같은 탭(물리·정전식 이중 입력), 60ms 키 중복</li>
 *   <li>{@code 터치} 25 — 1~4터치·콤보·홀드·절전·앱 앞뒤</li>
 *   <li>{@code 장치} 30 — {@code Virtual}·{@code null}·연결/미연결</li>
 *   <li>{@code 파형} 16 — 부드러운 확인음의 주파수·길이·진폭·RMS·코사인 페이드</li>
 * </ul>
 */
public class StressSimulationTest {

    private static final long WINDOW = TapCore.DEFAULT_WINDOW_MS;
    /** 반지가 안정 모드에서 보내는 탭 키. */
    private static final int TAP_KEY = KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE;
    private static final int NEXT_KEY = KeyEvent.KEYCODE_MEDIA_NEXT;
    private static final int PREV_KEY = KeyEvent.KEYCODE_MEDIA_PREVIOUS;
    /** 반지 BLE 로 붙은 이름. */
    private static final String RING = "R08-1234";

    // ------------------------------------------------------------ 시뮬레이터

    /**
     * 앱의 입력 파이프라인을 그대로 흉내 낸다.
     * 접근성 서비스(앱 밖)와 Activity(앱 안)는 같은 규칙({@link InputPolicy}·{@link KeyDebounce}·
     * {@link KeyGesture}·{@link GestureRouter})을 쓰고, 확정 타이머만 각자 Handler 로 건다 —
     * 여기서는 그 타이머를 {@link #flushAt} 으로 흉내 낸다.
     */
    private static final class Bench {
        final RingSettings settings = RingSettings.defaults();
        final GestureRouter router = new GestureRouter(settings);
        final AppPresence presence = new AppPresence();
        final KeyDebounce debounce = new KeyDebounce();
        final List<String> actions = new ArrayList<>();
        final List<ToneGen.Cue> sounds = new ArrayList<>();
        final List<String> dropped = new ArrayList<>();
        /** 커서가 실제로 움직인 시각 — 무작위 스트림 검사에서 '두 칸' 간격을 재는 데 쓴다. */
        final List<Long> moveTimes = new ArrayList<>();
        long now;
        /** 예약된 flush 시각(예약이 없으면 -1). 두 번째 탭에서 이 값이 뒤로 밀리는지가 핵심. */
        long flushAt = -1;

        boolean foreground() {
            return presence.isMainForeground();
        }

        /**
         * 키 하나를 누르고 뗀 것처럼 넣는다(시각은 부르는 쪽이 정한다 — 간격을 그대로 재기 위해).
         * <ol>
         *   <li>기기 판정({@link InputPolicy})</li>
         *   <li>키 중복 판정({@link KeyDebounce}) — UP 직후 60ms 안 같은 키, UP 없이 같은 DOWN</li>
         *   <li>제스처 판정({@link KeyGesture})</li>
         *   <li>라우터({@link GestureRouter})</li>
         * </ol>
         * 받아들여지지 않으면 false.
         */
        boolean key(String device, String ringName, boolean external, int keyCode,
                    boolean ringConnected, boolean sawDown, long duration, long gapMs) {
            now += gapMs;
            boolean accepted = InputPolicy.accepts(device, ringName, external, keyCode, ringConnected);
            if (!accepted) {
                dropped.add(keyName(keyCode));
                return false;
            }
            if (debounce.reject(keyCode, false, now)) {
                dropped.add("DUP_DOWN:" + keyName(keyCode));
                return false;
            }
            if (debounce.reject(keyCode, true, now)) {
                dropped.add("DUP_UP:" + keyName(keyCode));
                return false;
            }
            KeyGesture.Kind gesture = KeyGesture.of(keyCode, sawDown, duration);
            if (gesture == KeyGesture.Kind.NONE) {
                dropped.add(keyName(keyCode));
                return false;
            }
            route(gesture);
            return true;
        }

        /** UP 없이 같은 키의 DOWN 이 또 들어온 경우. true 면 중복으로 버려진 것. */
        boolean repeatedDown(int keyCode, long gapMs) {
            now += gapMs;
            return debounce.reject(keyCode, false, now);
        }

        /** 반지(이름 확인됨)의 짧은 탭. */
        void ringTap(long gapMs) {
            key(RING, RING, true, TAP_KEY, true, true, 60, gapMs);
        }

        void ringSwipe(boolean up, long gapMs) {
            key(RING, RING, true, up ? PREV_KEY : NEXT_KEY, true, true, 60, gapMs);
        }

        void ringHold(long gapMs) {
            key(RING, RING, true, TAP_KEY, true, true, KeyGesture.HOLD_MS, gapMs);
        }

        /** 시간이 흐르면 예약된 flush 를 실행한다(Handler.postDelayed 와 같은 역할). */
        void advance(long ms) {
            long target = now + ms;
            if (flushAt >= 0 && target >= flushAt) {
                now = flushAt;
                flushAt = -1;
                result(router.flush(now));
                now = target;
                return;
            }
            now = target;
        }

        int moveCount() {
            int moves = 0;
            for (String action : actions) {
                if (action.startsWith("MOVE")) {
                    moves++;
                }
            }
            return moves;
        }

        private void route(KeyGesture.Kind gesture) {
            switch (gesture) {
                case BACK:
                    actions.add("BACK");
                    break;
                case HOLD:
                    result(router.onHold(now));
                    break;
                case SWIPE_UP:
                    result(router.onSwipe(now, true));
                    break;
                case SWIPE_DOWN:
                    result(router.onSwipe(now, false));
                    break;
                case TAP:
                    result(router.onTap(now));
                    break;
                case NONE:
                default:
                    dropped.add("NONE");
                    break;
            }
        }

        private void result(GestureRouter.Result result) {
            assertNotNull("라우터 결과가 null", result);
            ToneGen.Cue cue = SoundPlan.forKind(result.kind);
            if (cue != null) {
                sounds.add(cue);
            }
            switch (result.kind) {
                case WAIT:
                    // 매번 새 마감으로 다시 건다(1.5 수정). 예전에는 첫 타이머를 그대로 뒀다.
                    flushAt = router.deadline(now);
                    actions.add("WAIT");
                    break;
                case SLOT:
                    actions.add(settings.actionFor(result.tapCount).name());
                    break;
                case COMBO_UP:
                    actions.add("COMBO:" + settings.comboUp().name());
                    break;
                case COMBO_DOWN:
                    actions.add("COMBO:" + settings.comboDown().name());
                    break;
                case HOLD:
                    actions.add("HOLD:" + settings.holdAction().name());
                    break;
                case MOVE_FORWARD:
                    actions.add("MOVE_FORWARD");
                    moveTimes.add(now);
                    break;
                case MOVE_BACKWARD:
                    actions.add("MOVE_BACKWARD");
                    moveTimes.add(now);
                    break;
                case BLOCKED:
                    actions.add("BLOCKED");
                    break;
                case NOTHING:
                default:
                    actions.add("NOTHING");
                    break;
            }
        }
    }

    /**
     * 두 길(접근성 서비스 · 미디어 세션)이 같은 누름을 <b>한 번만</b> 실행하는지 보는 작은 벤치.
     *
     * <p>1.7 — 앱 밖에서 {@code MediaGuard} 가 미디어 키를 삼키던 것을 접근성 서비스로 넘기게
     * 고쳤다. 그러자 이번엔 <b>두 길이 모두</b> 같은 키를 받아 두 번 실행할 수 있다. 그 중복을
     * {@link MediaKeyRelay} 가 막는다.</p>
     */
    private static final class RelayBench {
        final MediaKeyRelay relay = new MediaKeyRelay();
        final List<Long> runs = new ArrayList<>();
        final List<String> gestures = new ArrayList<>();

        /** 접근성 서비스(앱 밖) onKeyEvent 가 이 누름을 처리했다. */
        boolean accessibility(int keyCode, long at) {
            if (relay.recentlyConsumed(keyCode, at)) {
                return false;               // 미디어 세션이 먼저 처리했다 — 실행하지 않는다.
            }
            relay.markConsumed(keyCode, at);
            run(keyCode, KeyGesture.of(keyCode, true, 60L), at);
            return true;
        }

        /** 미디어 세션(MediaGuard) onMediaButtonEvent 가 넘긴 키 하나. */
        MediaKeyRelay.Step media(int action, int repeatCount, int keyCode, long at) {
            MediaKeyRelay.Press press = relay.onKey(action, repeatCount, keyCode, at);
            if (press.step == MediaKeyRelay.Step.RUN) {
                run(keyCode, press.gesture, at);
            }
            return press.step;
        }

        /** DOWN 만 온 키의 확정 타이머가 울렸다. */
        void settle(long at) {
            MediaKeyRelay.Press press = relay.settle(at);
            if (press.step == MediaKeyRelay.Step.RUN) {
                run(press.keyCode, press.gesture, at);
            }
        }

        private void run(int keyCode, KeyGesture.Kind gesture, long at) {
            runs.add(at);
            gestures.add(keyName(keyCode) + ":" + gesture);
        }

        /** 지금까지 실제로 실행된 제스처 수. */
        int count() {
            return runs.size();
        }
    }

    private static String keyName(int keyCode) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:
                return "PLAY_PAUSE";
            case KeyEvent.KEYCODE_MEDIA_NEXT:
                return "MEDIA_NEXT";
            case KeyEvent.KEYCODE_MEDIA_PREVIOUS:
                return "MEDIA_PREVIOUS";
            case KeyEvent.KEYCODE_DPAD_UP:
                return "DPAD_UP";
            case KeyEvent.KEYCODE_DPAD_CENTER:
                return "DPAD_CENTER";
            case KeyEvent.KEYCODE_VOLUME_UP:
                return "VOLUME_UP";
            case KeyEvent.KEYCODE_BACK:
                return "BACK";
            case KeyEvent.KEYCODE_ENTER:
                return "ENTER";
            default:
                return "KEY_" + keyCode;
        }
    }

    private static <T> int countOf(List<T> list, T value) {
        int count = 0;
        for (T item : list) {
            if (value.equals(item)) {
                count++;
            }
        }
        return count;
    }

    private static int peakOf(short[] pcm, int from, int length) {
        int peak = 0;
        for (int i = from; i < from + length && i < pcm.length; i++) {
            peak = Math.max(peak, Math.abs(pcm[i]));
        }
        return peak;
    }

    private static double rmsOf(short[] pcm) {
        long energy = 0;
        for (short value : pcm) {
            energy += (long) value * value;
        }
        return Math.sqrt(energy / (double) pcm.length);
    }

    /** 시나리오 하나를 담는 그릇 — 이름과 검사 본문. */
    private interface Body {
        void run() throws Exception;
    }

    private static final class Run {
        final String group;
        final String name;
        final Body body;

        Run(String group, String name, Body body) {
            this.group = group;
            this.name = name;
            this.body = body;
        }
    }

    private final List<Run> runs = new ArrayList<>();
    private final List<String> failures = new ArrayList<>();

    private void add(String group, String name, Body body) {
        runs.add(new Run(group, name, body));
    }

    // ------------------------------------------------------------ 1. 입력 장치 × 연결 상태 (30)

    private void deviceScenarios() {
        String[] names = {null, "Virtual", RING, "Rokid Glasses"};
        int[] keys = {TAP_KEY, NEXT_KEY, KeyEvent.KEYCODE_DPAD_UP};
        for (String name : names) {
            for (int c = 0; c < 2; c++) {
                for (int keyCode : keys) {
                    final String device = name;
                    final boolean connected = c == 1;
                    final boolean named = RING.equals(name);
                    final boolean wantsName = keyCode == KeyEvent.KEYCODE_DPAD_UP;
                    final boolean expected = named || (!wantsName && connected);
                    add("장치", "name=" + name + " connected=" + connected + " " + keyName(keyCode),
                            () -> assertEquals("수락 여부", expected,
                                    InputPolicy.accepts(device, RING, true, keyCode, connected)));
                }
            }
        }
        // 나머지 6종 — 실제로 반지가 다시 붙는 이름들.
        add("장치", "AVRCP · 연결 중 · 탭 키", () ->
                assertTrue(InputPolicy.accepts("AVRCP", RING, true, TAP_KEY, true)));
        add("장치", "AVRCP · 미연결 · 탭 키는 거부", () ->
                assertFalse(InputPolicy.accepts("AVRCP", RING, true, TAP_KEY, false)));
        add("장치", "R08 Keyboard · 미연결 · DPAD 도 반지", () ->
                assertTrue("이름이 반지면 연결 전에도 받는다",
                        InputPolicy.accepts("R08 Keyboard", RING, false, KeyEvent.KEYCODE_DPAD_UP, false)));
        add("장치", "QRing Keyboard · 미연결 · 스와이프", () ->
                assertTrue(InputPolicy.accepts("QRing Keyboard", "QRing 2", false, NEXT_KEY, false)));
        add("장치", "null · 연결 중 · ENTER 는 받는다", () ->
                assertTrue(InputPolicy.accepts(null, RING, true, KeyEvent.KEYCODE_ENTER, true)));
        add("장치", "null · 연결 중 · BACK 은 반지 이름일 때만", () ->
                assertFalse(InputPolicy.accepts(null, RING, true, KeyEvent.KEYCODE_BACK, true)));
        add("장치", "Virtual 과 null 은 같은 판정", () -> {
            for (int keyCode : new int[]{TAP_KEY, NEXT_KEY, PREV_KEY, KeyEvent.KEYCODE_ENTER,
                    KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_VOLUME_UP}) {
                assertEquals("key=" + keyName(keyCode),
                        InputPolicy.accepts(null, RING, true, keyCode, true),
                        InputPolicy.accepts("Virtual", RING, true, keyCode, true));
            }
        });
        add("장치", "안경 다리 키보드는 반지가 아님", () ->
                assertFalse("이름에 R08 이 없으면 DPAD 는 받지 않는다",
                        InputPolicy.accepts("Rokid Glasses", RING, false,
                                KeyEvent.KEYCODE_DPAD_UP, true)));
        add("장치", "반지 미연결이면 외부 장치 미디어 키도 거부", () ->
                assertFalse(InputPolicy.accepts("Bluetooth Keyboard", null, true, NEXT_KEY, false)));
    }

    // ------------------------------------------------------------ 2. 반대 방향 반동 "와리가리" (20)

    private void reboundScenarios() {
        long[] gaps = {20, 60, 120, 200, 300, 380, 419};
        for (long gap : gaps) {
            add("반동", "아래→" + gap + "ms→위 는 반동으로 버림", () -> {
                Bench bench = new Bench();
                bench.ringSwipe(false, 0);
                bench.ringSwipe(true, gap);
                assertEquals("커서는 한 번만 움직여야 함(반동은 NOTHING 으로 소비)",
                        List.of("MOVE_FORWARD", "NOTHING"), bench.actions);
                assertEquals("소리도 한 번만", List.of(ToneGen.Cue.SWIPE_DOWN), bench.sounds);
                assertEquals(1, bench.moveCount());
            });
        }
        for (long gap : gaps) {
            add("반동", "위→" + gap + "ms→아래 는 반동으로 버림", () -> {
                Bench bench = new Bench();
                bench.ringSwipe(true, 0);
                bench.ringSwipe(false, gap);
                assertEquals(List.of("MOVE_BACKWARD", "NOTHING"), bench.actions);
                assertEquals(List.of(ToneGen.Cue.SWIPE_UP), bench.sounds);
            });
        }
        // 반동 경계 — 420ms 부터는 진짜 반대 스와이프.
        add("반동", "아래→420ms→위 는 진짜 스와이프", () -> {
            Bench bench = new Bench();
            bench.ringSwipe(false, 0);
            bench.ringSwipe(true, GestureRouter.SWIPE_REBOUND_MS);
            assertEquals(List.of("MOVE_FORWARD", "MOVE_BACKWARD"), bench.actions);
        });
        add("반동", "위→420ms→아래 도 진짜 스와이프", () -> {
            Bench bench = new Bench();
            bench.ringSwipe(true, 0);
            bench.ringSwipe(false, GestureRouter.SWIPE_REBOUND_MS);
            assertEquals(List.of("MOVE_BACKWARD", "MOVE_FORWARD"), bench.actions);
        });
        // 콤보 대기 중 반동이 와도 1탭은 살아 있어야 한다(먹은 탭을 잃지 않음).
        add("반동", "콤보 대기 중 반동은 탭을 삼키지 않는다", () -> {
            Bench bench = new Bench();
            bench.settings.toggleComboEnabled();
            bench.ringSwipe(false, 0);
            bench.ringTap(300);
            bench.ringSwipe(true, 100);            // 0 기준 400ms — 반동(콤보 후보였지만 버려짐)
            assertEquals(List.of("MOVE_FORWARD", "WAIT", "NOTHING"), bench.actions);
            bench.advance(WINDOW);
            assertEquals("탭은 1터치로 확정", List.of("MOVE_FORWARD", "WAIT", "NOTHING", "SELECT"),
                    bench.actions);
        });
        // 반동을 세 번 연속 보내도 커서는 한 번만.
        add("반동", "아래 뒤 위·아래·위 연속 반동", () -> {
            Bench bench = new Bench();
            bench.ringSwipe(false, 0);
            bench.ringSwipe(true, 100);
            bench.ringSwipe(false, 100);
            bench.ringSwipe(true, 100);
            assertEquals(List.of("MOVE_FORWARD", "NOTHING", "NOTHING", "NOTHING"), bench.actions);
            assertEquals("커서는 한 번만", 1, bench.moveCount());
        });
        // 반동이 지나간 뒤 같은 방향을 다시 쓰는 것은 막지 않는다.
        add("반동", "반동 뒤 같은 방향 재입력은 통과", () -> {
            Bench bench = new Bench();
            bench.ringSwipe(false, 0);
            bench.ringSwipe(true, 80);             // 반동 — 버려짐
            bench.ringSwipe(false, 500);           // 0 기준 580ms, 같은 방향·간격 충분
            assertEquals(List.of("MOVE_FORWARD", "NOTHING", "MOVE_FORWARD"), bench.actions);
            assertEquals(2, bench.moveCount());
        });
        // 버려진 반동은 게이트 시각을 밀지 않는다 — 420ms 뒤 위는 통과.
        add("반동", "버려진 반동은 게이트를 밀지 않는다", () -> {
            Bench bench = new Bench();
            bench.ringSwipe(false, 0);
            bench.ringSwipe(true, 100);
            bench.ringSwipe(false, 200);
            bench.ringSwipe(true, 120);            // 0 기준 420ms
            assertEquals(List.of("MOVE_FORWARD", "NOTHING", "NOTHING", "MOVE_BACKWARD"),
                    bench.actions);
        });
    }

    // ------------------------------------------------------------ 3. 340ms 안 같은 방향 중복 스와이프 (15)

    private void duplicateSwipeScenarios() {
        long[] downGaps = {20, 60, 100, 150, 200, 250, 300, 339};
        for (long gap : downGaps) {
            add("중복", "아래 스와이프 " + gap + "ms 뒤 또 아래", () -> {
                Bench bench = new Bench();
                bench.ringSwipe(false, 0);
                bench.ringSwipe(false, gap);
                // 60ms 안이면 키 중복 필터가, 60~339ms 면 라우터 게이트가 막는다 — 둘 다 커서는 한 칸.
                assertEquals("한 칸만", "MOVE_FORWARD", bench.actions.get(0));
                assertEquals(1, bench.moveCount());
                assertEquals("소리도 한 번", 1, bench.sounds.size());
            });
        }
        long[] upGaps = {20, 60, 100, 150, 200, 250, 339};
        for (long gap : upGaps) {
            add("중복", "위 스와이프 " + gap + "ms 뒤 또 위", () -> {
                Bench bench = new Bench();
                bench.ringSwipe(true, 0);
                bench.ringSwipe(true, gap);
                assertEquals("한 칸만", "MOVE_BACKWARD", bench.actions.get(0));
                assertEquals(1, bench.moveCount());
                assertEquals("소리도 한 번", 1, bench.sounds.size());
            });
        }
    }

    // ------------------------------------------------------------ 4. 75ms 바운스 · 60ms 키 중복 (15)

    private void bounceScenarios() {
        long[] insideBounce = {0, 10, 20, 30, 40, 50, 60, 70, 74};
        for (long gap : insideBounce) {
            add("바운스", gap + "ms 두 번째 탭은 같은 누름", () -> {
                Bench bench = new Bench();
                bench.ringTap(0);
                bench.ringTap(gap);
                bench.advance(WINDOW);
                assertEquals("1터치로 확정", "SELECT", bench.actions.get(bench.actions.size() - 1));
                assertFalse("2터치(뒤로)로 세면 안 됨", bench.actions.contains("BACK"));
                assertEquals("WAIT 는 한 번만", 1, countOf(bench.actions, "WAIT"));
                assertEquals("먹은 소리도 한 번", 2, bench.sounds.size());
            });
        }
        long[] realTaps = {75, 76, 90, 120, 150, 200};
        for (long gap : realTaps) {
            add("바운스", gap + "ms 는 진짜 2터치", () -> {
                Bench bench = new Bench();
                bench.ringTap(0);
                bench.ringTap(gap);
                bench.advance(WINDOW);
                assertEquals(List.of("WAIT", "WAIT", "BACK"), bench.actions);
                assertEquals(List.of(ToneGen.Cue.TAP, ToneGen.Cue.TAP, ToneGen.Cue.CONFIRM),
                        bench.sounds);
            });
        }
    }

    // ------------------------------------------------------------ 5. 1~4터치·콤보·홀드·절전·앱 앞뒤 (25)

    private void tapScenarios() {
        add("터치", "1터치 → 선택", () -> {
            Bench bench = new Bench();
            bench.ringTap(0);
            bench.advance(WINDOW);
            assertEquals(List.of("WAIT", "SELECT"), bench.actions);
            assertEquals(List.of(ToneGen.Cue.TAP, ToneGen.Cue.CONFIRM), bench.sounds);
        });
        for (long gap : new long[]{150, 250, 350, 470}) {
            add("터치", gap + "ms 간격 2터치 → 뒤로", () -> {
                Bench bench = new Bench();
                bench.ringTap(0);
                bench.ringTap(gap);
                bench.advance(WINDOW);
                assertEquals(List.of("WAIT", "WAIT", "BACK"), bench.actions);
            });
        }
        add("터치", "3터치(250ms 간격) → 프롬프트", () -> {
            Bench bench = new Bench();
            bench.ringTap(0);
            bench.ringTap(250);
            bench.ringTap(250);
            bench.advance(WINDOW);
            assertEquals(List.of("WAIT", "WAIT", "WAIT", "PROMPT"), bench.actions);
        });
        add("터치", "4터치(300ms 간격)는 기다리지 않고 바로 확정", () -> {
            Bench bench = new Bench();
            bench.ringTap(0);
            bench.ringTap(300);
            bench.ringTap(300);
            bench.ringTap(300);
            assertEquals(List.of("WAIT", "WAIT", "WAIT", "PHOTO"), bench.actions);
        });
        add("터치", "4터치(100ms 간격)도 4터치", () -> {
            Bench bench = new Bench();
            bench.ringTap(0);
            bench.ringTap(100);
            bench.ringTap(100);
            bench.ringTap(100);
            assertEquals(List.of("WAIT", "WAIT", "WAIT", "PHOTO"), bench.actions);
        });
        add("터치", "380ms 간격 3연타 → 프롬프트", () -> {
            Bench bench = new Bench();
            bench.ringTap(0);
            bench.ringTap(380);
            bench.ringTap(380);
            bench.advance(WINDOW);
            assertEquals(List.of("WAIT", "WAIT", "WAIT", "PROMPT"), bench.actions);
        });
        add("터치", "500ms 넘게 떨어지면 각각 1터치", () -> {
            Bench bench = new Bench();
            bench.ringTap(0);
            bench.advance(520);
            bench.ringTap(0);
            bench.advance(520);
            assertEquals(List.of("WAIT", "SELECT", "WAIT", "SELECT"), bench.actions);
        });
        add("터치", "두 번째 탭에서 확정 타이머가 뒤로 밀린다", () -> {
            Bench bench = new Bench();
            bench.ringTap(0);
            long firstDeadline = bench.flushAt;
            bench.ringTap(200);
            assertTrue("타이머가 연장돼야 함", bench.flushAt > firstDeadline);
            assertEquals("첫 마감에서 아직 확정되지 않는다",
                    GestureRouter.Kind.NOTHING, bench.router.flush(firstDeadline).kind);
            assertEquals("새 마감에서 2터치로 확정", 2, bench.router.flush(bench.flushAt).tapCount);
        });
        add("터치", "3터치에서도 마감이 계속 뒤로 밀린다", () -> {
            Bench bench = new Bench();
            bench.ringTap(0);
            long d1 = bench.flushAt;
            bench.ringTap(300);
            long d2 = bench.flushAt;
            bench.ringTap(300);
            long d3 = bench.flushAt;
            assertTrue("d1 < d2", d1 < d2);
            assertTrue("d2 < d3", d2 < d3);
            assertEquals("3터치 확정", 3, bench.router.flush(d3).tapCount);
        });
        add("터치", "마감 직전 탭은 이어지고 직후 탭은 새로 시작", () -> {
            Bench bench = new Bench();
            bench.ringTap(0);
            bench.ringTap(WINDOW - 10);
            assertEquals("창 안", 2, bench.router.pendingTaps());
            bench.advance(WINDOW);
            bench.ringTap(0);
            assertEquals("새 시퀀스", 1, bench.router.pendingTaps());
        });
        // 콤보
        add("터치", "콤보(1탭+위)는 볼륨 올리기와 확정음", () -> {
            Bench bench = new Bench();
            bench.settings.toggleComboEnabled();
            bench.ringTap(0);
            bench.ringSwipe(true, 150);
            assertEquals(List.of("WAIT", "COMBO:VOLUME_UP"), bench.actions);
            assertEquals(List.of(ToneGen.Cue.TAP, ToneGen.Cue.CONFIRM), bench.sounds);
        });
        add("터치", "콤보(1탭+아래)는 볼륨 내리기", () -> {
            Bench bench = new Bench();
            bench.settings.toggleComboEnabled();
            bench.ringTap(0);
            bench.ringSwipe(false, 150);
            assertEquals(List.of("WAIT", "COMBO:VOLUME_DOWN"), bench.actions);
        });
        add("터치", "콤보 끄면 1탭+위는 각각 동작", () -> {
            Bench bench = new Bench();
            bench.ringTap(0);
            bench.ringSwipe(true, 150);
            assertEquals("콤보가 아니라 이동", List.of("WAIT", "MOVE_BACKWARD"), bench.actions);
            assertEquals(List.of(ToneGen.Cue.TAP, ToneGen.Cue.SWIPE_UP), bench.sounds);
        });
        // 홀드
        add("터치", "520ms 홀드 → 화면 가리기(확정음)", () -> {
            Bench bench = new Bench();
            bench.ringHold(0);
            assertEquals(List.of("HOLD:HIDE_SCREEN"), bench.actions);
            assertEquals(List.of(ToneGen.Cue.CONFIRM), bench.sounds);
        });
        add("터치", "519ms 는 홀드가 아니라 탭", () -> {
            Bench bench = new Bench();
            bench.key(RING, RING, true, TAP_KEY, true, true, KeyGesture.HOLD_MS - 1, 0);
            assertEquals(List.of("WAIT"), bench.actions);
        });
        add("터치", "홀드 끄면 길게 눌러도 탭", () -> {
            Bench bench = new Bench();
            bench.settings.toggleHoldEnabled();
            bench.ringHold(0);
            assertEquals(List.of("WAIT"), bench.actions);
            bench.advance(WINDOW);
            assertEquals(List.of("WAIT", "SELECT"), bench.actions);
        });
        add("터치", "홀드 액션이 없으면 탭으로 되돌림", () -> {
            Bench bench = new Bench();
            while (bench.settings.holdAction() != com.balni.r08ring.core.HoldAction.NONE) {
                bench.settings.cycleHoldAction();
            }
            bench.ringHold(0);
            assertEquals(List.of("WAIT"), bench.actions);
        });
        // 절전
        add("터치", "절전 모드 → 차단음 '뚜'", () -> {
            Bench bench = new Bench();
            bench.settings.setAlwaysActive(false);
            bench.ringTap(0);
            assertEquals(List.of("BLOCKED"), bench.actions);
            assertEquals(List.of(ToneGen.Cue.BLOCKED), bench.sounds);
        });
        add("터치", "절전에서 스와이프·홀드도 차단", () -> {
            Bench bench = new Bench();
            bench.settings.setAlwaysActive(false);
            bench.ringSwipe(false, 0);
            bench.ringHold(600);
            assertEquals(List.of("BLOCKED", "BLOCKED"), bench.actions);
            assertEquals(List.of(ToneGen.Cue.BLOCKED, ToneGen.Cue.BLOCKED), bench.sounds);
        });
        add("터치", "절전에서 돌아오면 다시 동작", () -> {
            Bench bench = new Bench();
            bench.settings.setAlwaysActive(false);
            bench.ringTap(0);
            bench.settings.setAlwaysActive(true);
            bench.ringTap(600);
            bench.advance(WINDOW);
            assertEquals(List.of("BLOCKED", "WAIT", "SELECT"), bench.actions);
        });
        // 앱 앞뒤
        add("터치", "앱 앞/뒤를 오가도 결과가 같다", () -> {
            Bench inside = new Bench();
            inside.presence.setMainForeground(true);
            Bench outside = new Bench();
            outside.presence.setMainForeground(false);
            for (Bench bench : new Bench[]{inside, outside}) {
                bench.ringTap(0);
                bench.ringTap(200);
                bench.advance(WINDOW);
                bench.ringSwipe(false, 600);
                bench.ringHold(600);
            }
            assertEquals(inside.actions, outside.actions);
            assertEquals(inside.sounds, outside.sounds);
            assertEquals(List.of("WAIT", "WAIT", "BACK", "MOVE_FORWARD", "HOLD:HIDE_SCREEN"),
                    inside.actions);
        });
        add("터치", "앱을 나가면 접근성 서비스가 이어받는다", () -> {
            Bench bench = new Bench();
            bench.presence.setMainForeground(true);
            bench.ringTap(0);
            bench.presence.setMainForeground(false);
            bench.ringTap(200);
            bench.advance(WINDOW);
            assertEquals("2터치가 그대로 이어진다", List.of("WAIT", "WAIT", "BACK"), bench.actions);
        });
        // DOWN 없이 UP 만
        add("터치", "DOWN 없이 UP 만 온 탭도 1터치", () -> {
            Bench bench = new Bench();
            bench.key(RING, RING, true, TAP_KEY, true, false, 0, 0);
            bench.advance(WINDOW);
            assertEquals(List.of("WAIT", "SELECT"), bench.actions);
        });
        add("터치", "DOWN 없이 UP 만 온 스와이프도 이동", () -> {
            Bench bench = new Bench();
            bench.key(null, RING, true, NEXT_KEY, true, false, 0, 0);
            assertEquals(List.of("MOVE_FORWARD"), bench.actions);
            assertEquals(List.of(ToneGen.Cue.SWIPE_DOWN), bench.sounds);
        });
    }

    // ------------------------------------------------------------ 6. 부드러운 확인음 파형 (16)

    private void toneScenarios() {
        add("파형", "TAP 580Hz·28ms", () -> {
            assertEquals(580, ToneGen.Cue.TAP.frequencies()[0]);
            assertEquals(28, ToneGen.Cue.TAP.durationMs());
        });
        add("파형", "SWIPE_UP 660Hz·24ms", () -> {
            assertEquals(660, ToneGen.Cue.SWIPE_UP.frequencies()[0]);
            assertEquals(24, ToneGen.Cue.SWIPE_UP.durationMs());
        });
        add("파형", "SWIPE_DOWN 480Hz·24ms", () -> {
            assertEquals(480, ToneGen.Cue.SWIPE_DOWN.frequencies()[0]);
            assertEquals(24, ToneGen.Cue.SWIPE_DOWN.durationMs());
        });
        add("파형", "CONFIRM 520→660Hz 두 음·52ms", () -> {
            assertEquals(2, ToneGen.Cue.CONFIRM.frequencies().length);
            assertEquals(520, ToneGen.Cue.CONFIRM.frequencies()[0]);
            assertEquals(660, ToneGen.Cue.CONFIRM.frequencies()[1]);
            assertEquals(52, ToneGen.Cue.CONFIRM.durationMs());
        });
        add("파형", "BLOCKED 260Hz·45ms", () -> {
            assertEquals(260, ToneGen.Cue.BLOCKED.frequencies()[0]);
            assertEquals(45, ToneGen.Cue.BLOCKED.durationMs());
        });
        add("파형", "진폭이 부드러운 값(0.20~0.25)인가", () -> {
            assertEquals(0.24, ToneGen.Cue.TAP.amplitude(), 0.0001);
            assertEquals(0.22, ToneGen.Cue.SWIPE_UP.amplitude(), 0.0001);
            assertEquals(0.22, ToneGen.Cue.SWIPE_DOWN.amplitude(), 0.0001);
            assertEquals(0.25, ToneGen.Cue.CONFIRM.amplitude(), 0.0001);
            assertEquals(0.20, ToneGen.Cue.BLOCKED.amplitude(), 0.0001);
        });
        add("파형", "8ms 코사인 페이드 샘플 수", () ->
                assertEquals(Math.round(ToneGen.FADE_MS * ToneGen.SAMPLE_RATE / 1000.0),
                        ToneGen.fadeSamples(ToneGen.SAMPLE_RATE, ToneGen.Cue.TAP.sampleCount())));
        add("파형", "페이드 첫 구간이 조용하다(딱딱한 틱 없음)", () -> {
            short[] pcm = ToneGen.render(ToneGen.Cue.TAP);
            int fade = ToneGen.fadeSamples(ToneGen.SAMPLE_RATE, pcm.length);
            int plateau = peakOf(pcm, fade, pcm.length - 2 * fade);
            assertTrue("첫 2ms 가 너무 큼", peakOf(pcm, 0, fade / 4) <= plateau * 0.25);
        });
        add("파형", "시작·끝이 정확히 0(클릭 노이즈 없음)", () -> {
            for (ToneGen.Cue cue : ToneGen.Cue.values()) {
                short[] pcm = ToneGen.render(cue);
                assertEquals(cue + " 시작", 0, Math.abs(pcm[0]));
                assertEquals(cue + " 끝", 0, Math.abs(pcm[pcm.length - 1]));
            }
        });
        add("파형", "가운데 진폭이 정확하다", () -> {
            short[] pcm = ToneGen.render(ToneGen.Cue.SWIPE_UP);
            int fade = ToneGen.fadeSamples(ToneGen.SAMPLE_RATE, pcm.length);
            int expected = (int) Math.round(ToneGen.Cue.SWIPE_UP.amplitude() * Short.MAX_VALUE);
            assertEquals(expected, peakOf(pcm, fade, pcm.length - 2 * fade), Math.max(2, expected / 50));
        });
        add("파형", "클리핑이 없다", () -> {
            for (ToneGen.Cue cue : ToneGen.Cue.values()) {
                int peak = peakOf(ToneGen.render(cue), 0, cue.sampleCount());
                assertTrue(cue + " 클리핑: " + peak, peak < Short.MAX_VALUE * 0.3);
            }
        });
        add("파형", "RMS 가 진폭에 맞는다(무음 아님)", () -> {
            for (ToneGen.Cue cue : ToneGen.Cue.values()) {
                short[] pcm = ToneGen.render(cue);
                double ratio = rmsOf(pcm) / (cue.amplitude() * Short.MAX_VALUE);
                // 페이드(양끝 8ms)가 에너지를 덜어 내 순수 사인(0.707)보다 낮다 — 0.5~0.7.
                assertTrue(cue + " RMS 비율 " + ratio, ratio > 0.5 && ratio < 0.7);
            }
        });
        add("파형", "피크/RMS 가 사인파답다(고조파 없음)", () -> {
            for (ToneGen.Cue cue : ToneGen.Cue.values()) {
                short[] pcm = ToneGen.render(cue);
                double crest = peakOf(pcm, 0, pcm.length) / rmsOf(pcm);
                // 순수 사인은 1.41, 양끝 페이드가 들어가면 1.6~1.9 — 2.0 을 넘으면 고조파·클리핑.
                assertTrue(cue + " crest=" + crest, crest > 1.4 && crest < 2.0);
            }
        });
        add("파형", "다섯 소리가 서로 다르다", () -> {
            assertEquals(5, ToneGen.Cue.values().length);
            for (ToneGen.Cue a : ToneGen.Cue.values()) {
                for (ToneGen.Cue b : ToneGen.Cue.values()) {
                    if (a != b) {
                        assertFalse("같은 소리", java.util.Arrays.equals(ToneGen.render(a), ToneGen.render(b)));
                    }
                }
            }
        });
        add("파형", "확정음은 올라가는 두 음", () -> {
            int[] freqs = ToneGen.Cue.CONFIRM.frequencies();
            assertTrue(freqs[1] > freqs[0]);
            assertTrue(ToneGen.Cue.CONFIRM.segmentStart(1) > 0);
        });
        add("파형", "8kHz 낮은 샘플레이트에서도 길이가 맞다", () -> {
            short[] pcm = ToneGen.render(ToneGen.Cue.TAP, 8_000, 0.5);
            assertEquals(Math.round(28 * 8_000 / 1000.0), pcm.length, 1);
        });
        add("파형", "모든 소리가 15~52ms 로 짧다", () -> {
            for (ToneGen.Cue cue : ToneGen.Cue.values()) {
                assertTrue(cue + " 길이", cue.durationMs() >= 15 && cue.durationMs() <= 52);
            }
        });
    }

    // ------------------------------------------------------------ 7. 키 중복 필터 단위 (6)

    private void debounceScenarios() {
        add("키중복", "UP 직후 60ms 안 같은 키 DOWN 은 중복", () -> {
            KeyDebounce debounce = new KeyDebounce();
            assertFalse(debounce.reject(TAP_KEY, false, 0));
            assertFalse(debounce.reject(TAP_KEY, true, 0));
            assertTrue("60ms 안 같은 키 DOWN", debounce.reject(TAP_KEY, false, 30));
            assertTrue(debounce.reject(TAP_KEY, true, 40));
        });
        add("키중복", "60ms 가 지나면 새 누름", () -> {
            KeyDebounce debounce = new KeyDebounce();
            debounce.reject(TAP_KEY, false, 0);
            debounce.reject(TAP_KEY, true, 0);
            assertFalse(debounce.reject(TAP_KEY, false, KeyDebounce.SAME_KEY_MS));
        });
        add("키중복", "다른 키는 영향 없음", () -> {
            KeyDebounce debounce = new KeyDebounce();
            debounce.reject(TAP_KEY, false, 0);
            debounce.reject(TAP_KEY, true, 0);
            assertFalse(debounce.reject(NEXT_KEY, false, 10));
        });
        add("키중복", "UP 없이 같은 DOWN 두 번은 두 번째를 버린다", () -> {
            KeyDebounce debounce = new KeyDebounce();
            assertFalse(debounce.reject(TAP_KEY, false, 0));
            assertTrue(debounce.reject(TAP_KEY, false, 5));
        });
        add("키중복", "reset 뒤에는 바로 받는다", () -> {
            KeyDebounce debounce = new KeyDebounce();
            debounce.reject(TAP_KEY, false, 0);
            debounce.reject(TAP_KEY, true, 0);
            assertTrue(debounce.reject(TAP_KEY, false, 10));
            debounce.reset();
            assertFalse(debounce.reject(TAP_KEY, false, 20));
        });
        add("키중복", "시각이 뒤로 가도 예외 없이 동작", () -> {
            KeyDebounce debounce = new KeyDebounce();
            debounce.reject(TAP_KEY, false, 1_000);
            debounce.reject(TAP_KEY, true, 1_000);
            assertFalse("음수 간격은 중복으로 보지 않는다", debounce.reject(TAP_KEY, false, 900));
        });
    }

    // ------------------------------------------------------------ 8. 배터리 (7)

    private void batteryScenarios() {
        add("배터리", "값이 없으면 2초 뒤 한 번 더 묻는다", () -> {
            assertTrue(BatteryPlan.shouldRetry(-1));
            assertEquals(BatteryPlan.RETRY_MS, BatteryPlan.retryDelayMs(-1));
        });
        add("배터리", "값이 오면 재요청을 걸지 않는다", () -> {
            assertFalse(BatteryPlan.shouldRetry(82));
            assertEquals(-1L, BatteryPlan.retryDelayMs(82));
        });
        add("배터리", "즉시 수신 — 재요청 0회", () -> {
            int last = 82;
            assertFalse(BatteryPlan.shouldRetry(last));
            assertEquals("반지 82%", BatteryText.label(last, false));
        });
        add("배터리", "끝내 응답이 없으면 --% 로 남는다", () -> {
            assertEquals(BatteryText.UNKNOWN, BatteryText.label(-1, false));
            assertTrue("다음 주기(3분)에 다시 묻는다", BatteryPlan.POLL_MS > BatteryPlan.RETRY_MS);
        });
        add("배터리", "충전 중 표기와 알림 꼬리표", () -> {
            assertEquals("충전 82%", BatteryText.label(82, true));
            assertEquals(" · 충전 82%", BatteryText.suffix(82, true));
            assertEquals(" · 반지 82%", BatteryText.suffix(82, false));
        });
        add("배터리", "값이 없을 때 꼬리표", () ->
                assertTrue(BatteryText.suffix(-1, false).contains("--%")));
        add("배터리", "100%·0% 경계와 범위 밖 값", () -> {
            assertEquals("반지 100%", BatteryText.label(100, false));
            assertEquals("반지 0%", BatteryText.label(0, false));
            assertEquals(BatteryText.UNKNOWN, BatteryText.label(101, false));
        });
    }

    // ------------------------------------------------------------ 9. 앱 밖 포워딩 (MediaGuard → 접근성) (20)

    private void relayScenarios() {
        add("포워딩", "미디어 세션 단독 탭 — DOWN+UP 이면 바로 한 번", () -> {
            RelayBench bench = new RelayBench();
            assertEquals(MediaKeyRelay.Step.WAIT, bench.media(KeyEvent.ACTION_DOWN, 0, TAP_KEY, 0));
            assertEquals("UP 이 오면 즉시 실행", MediaKeyRelay.Step.RUN,
                    bench.media(KeyEvent.ACTION_UP, 0, TAP_KEY, 80));
            assertEquals(List.of("PLAY_PAUSE:TAP"), bench.gestures);
        });
        add("포워딩", "미디어 세션 단독 스와이프 아래", () -> {
            RelayBench bench = new RelayBench();
            bench.media(KeyEvent.ACTION_DOWN, 0, NEXT_KEY, 0);
            bench.media(KeyEvent.ACTION_UP, 0, NEXT_KEY, 80);
            assertEquals(List.of("MEDIA_NEXT:SWIPE_DOWN"), bench.gestures);
        });
        add("포워딩", "미디어 세션 단독 스와이프 위", () -> {
            RelayBench bench = new RelayBench();
            bench.media(KeyEvent.ACTION_DOWN, 0, PREV_KEY, 0);
            bench.media(KeyEvent.ACTION_UP, 0, PREV_KEY, 80);
            assertEquals(List.of("MEDIA_PREVIOUS:SWIPE_UP"), bench.gestures);
        });
        add("포워딩", "UP 이 끝내 안 와도 확정 시각에 탭", () -> {
            RelayBench bench = new RelayBench();
            MediaKeyRelay.Step step = bench.media(KeyEvent.ACTION_DOWN, 0, TAP_KEY, 1000);
            assertEquals(MediaKeyRelay.Step.WAIT, step);
            assertEquals("마감 = DOWN + 640ms", 1000 + MediaKeyRelay.SETTLE_MS, bench.relay.deadline());
            bench.settle(bench.relay.deadline());
            assertEquals(List.of("PLAY_PAUSE:TAP"), bench.gestures);
            assertEquals("늦게 온 UP 은 삼킨다", MediaKeyRelay.Step.SWALLOW,
                    bench.media(KeyEvent.ACTION_UP, 0, TAP_KEY, 1700));
            assertEquals(1, bench.count());
        });
        add("포워딩", "홀드 — DOWN 을 오래 잡고 있으면 길게 누르기", () -> {
            RelayBench bench = new RelayBench();
            bench.media(KeyEvent.ACTION_DOWN, 0, TAP_KEY, 0);
            assertEquals(MediaKeyRelay.Step.RUN, bench.media(KeyEvent.ACTION_UP, 0, TAP_KEY, 700));
            assertEquals(List.of("PLAY_PAUSE:HOLD"), bench.gestures);
        });
        add("포워딩", "홀드 — 반복 DOWN 으로 먼저 확정되면 늦은 UP 은 버림", () -> {
            RelayBench bench = new RelayBench();
            bench.media(KeyEvent.ACTION_DOWN, 0, TAP_KEY, 0);
            assertEquals(MediaKeyRelay.Step.SWALLOW, bench.media(KeyEvent.ACTION_DOWN, 3, TAP_KEY, 300));
            assertEquals(MediaKeyRelay.Step.RUN, bench.media(KeyEvent.ACTION_DOWN, 9, TAP_KEY, 600));
            assertEquals(MediaKeyRelay.Step.SWALLOW, bench.media(KeyEvent.ACTION_UP, 0, TAP_KEY, 700));
            assertEquals(List.of("PLAY_PAUSE:HOLD"), bench.gestures);
        });
        add("포워딩", "접근성 먼저 · 미디어 세션이 또 받아도 한 번", () -> {
            RelayBench bench = new RelayBench();
            assertTrue(bench.accessibility(TAP_KEY, 5000));
            assertEquals(MediaKeyRelay.Step.DUPLICATE, bench.media(KeyEvent.ACTION_DOWN, 0, TAP_KEY, 5002));
            assertEquals("그 UP 도 늦게 실행되지 않는다", MediaKeyRelay.Step.SWALLOW,
                    bench.media(KeyEvent.ACTION_UP, 0, TAP_KEY, 5080));
            assertEquals(1, bench.count());
        });
        add("포워딩", "미디어 세션 먼저 · 접근성이 또 받아도 한 번", () -> {
            RelayBench bench = new RelayBench();
            bench.media(KeyEvent.ACTION_DOWN, 0, TAP_KEY, 6000);
            bench.media(KeyEvent.ACTION_UP, 0, TAP_KEY, 6080);
            assertFalse("60ms 안에 온 접근성 경로는 실행하지 않는다", bench.accessibility(TAP_KEY, 6081));
            assertEquals(1, bench.count());
        });
        add("포워딩", "60ms 가 지나면 새 누름으로 실행", () -> {
            RelayBench bench = new RelayBench();
            bench.media(KeyEvent.ACTION_DOWN, 0, TAP_KEY, 7000);
            bench.media(KeyEvent.ACTION_UP, 0, TAP_KEY, 7080);
            assertTrue(bench.accessibility(TAP_KEY, 7080 + MediaKeyRelay.SAME_KEY_MS));
            assertEquals(2, bench.count());
        });
        add("포워딩", "UP 없이 같은 DOWN 두 번은 한 번", () -> {
            RelayBench bench = new RelayBench();
            bench.media(KeyEvent.ACTION_DOWN, 0, TAP_KEY, 8000);
            assertEquals(MediaKeyRelay.Step.DUPLICATE, bench.media(KeyEvent.ACTION_DOWN, 0, TAP_KEY, 8040));
            assertEquals(0, bench.count());
        });
        add("포워딩", "두 번 누르면 두 번 실행", () -> {
            RelayBench bench = new RelayBench();
            bench.media(KeyEvent.ACTION_DOWN, 0, TAP_KEY, 9000);
            bench.media(KeyEvent.ACTION_UP, 0, TAP_KEY, 9080);
            bench.media(KeyEvent.ACTION_DOWN, 0, TAP_KEY, 9300);
            bench.media(KeyEvent.ACTION_UP, 0, TAP_KEY, 9380);
            assertEquals(2, bench.count());
        });
        add("포워딩", "여러 키 — 탭·아래·위가 제 방향으로", () -> {
            RelayBench bench = new RelayBench();
            bench.media(KeyEvent.ACTION_DOWN, 0, TAP_KEY, 0);
            bench.media(KeyEvent.ACTION_UP, 0, TAP_KEY, 80);
            bench.media(KeyEvent.ACTION_DOWN, 0, NEXT_KEY, 200);
            bench.media(KeyEvent.ACTION_UP, 0, NEXT_KEY, 280);
            bench.media(KeyEvent.ACTION_DOWN, 0, PREV_KEY, 400);
            bench.media(KeyEvent.ACTION_UP, 0, PREV_KEY, 480);
            assertEquals(List.of("PLAY_PAUSE:TAP", "MEDIA_NEXT:SWIPE_DOWN", "MEDIA_PREVIOUS:SWIPE_UP"),
                    bench.gestures);
        });
        add("포워딩", "반지를 원하지 않으면(해제) 미디어 키를 가로채지 않는다", () -> {
            assertFalse(MediaKeyRelay.acceptsWhileReconnecting(false, TAP_KEY));
            assertFalse(MediaKeyRelay.acceptsWhileReconnecting(false, NEXT_KEY));
            assertFalse(MediaKeyRelay.acceptsWhileReconnecting(false, PREV_KEY));
        });
        add("포워딩", "BLE 재연결 중이어도(원하는 중) 미디어 키는 받는다", () -> {
            assertTrue(MediaKeyRelay.acceptsWhileReconnecting(true, TAP_KEY));
            assertTrue(MediaKeyRelay.acceptsWhileReconnecting(true, NEXT_KEY));
            assertTrue(MediaKeyRelay.acceptsWhileReconnecting(true, PREV_KEY));
        });
        add("포워딩", "방향·볼륨 키는 미디어 세션 길로 오지 않는다", () -> {
            assertFalse(MediaKeyRelay.acceptsWhileReconnecting(true, KeyEvent.KEYCODE_DPAD_UP));
            assertFalse(MediaKeyRelay.acceptsWhileReconnecting(true, KeyEvent.KEYCODE_VOLUME_UP));
            assertFalse(MediaKeyRelay.acceptsWhileReconnecting(true, KeyEvent.KEYCODE_BACK));
        });
        add("포워딩", "reset 뒤에는 기다리던 키도 잊는다", () -> {
            RelayBench bench = new RelayBench();
            bench.media(KeyEvent.ACTION_DOWN, 0, TAP_KEY, 1000);
            assertTrue(bench.relay.waiting());
            bench.relay.reset();
            assertFalse(bench.relay.waiting());
            assertEquals(-1L, bench.relay.deadline());
            bench.settle(2000);
            assertEquals("기다리던 키가 없으면 확정해도 아무 일 없음", 0, bench.count());
        });
        add("포워딩", "접근성과 미디어가 동시에 와도 커서는 한 칸", () -> {
            RelayBench bench = new RelayBench();
            assertTrue(bench.accessibility(NEXT_KEY, 3000));
            bench.media(KeyEvent.ACTION_DOWN, 0, NEXT_KEY, 3001);
            bench.media(KeyEvent.ACTION_UP, 0, NEXT_KEY, 3070);
            assertEquals(List.of("MEDIA_NEXT:SWIPE_DOWN"), bench.gestures);
        });
        add("포워딩", "미디어 세션은 반지가 보낸 세 키를 모두 한 번씩", () -> {
            RelayBench bench = new RelayBench();
            for (int keyCode : new int[]{TAP_KEY, NEXT_KEY, PREV_KEY}) {
                bench.media(KeyEvent.ACTION_DOWN, 0, keyCode, 4000);
                bench.media(KeyEvent.ACTION_UP, 0, keyCode, 4080);
            }
            assertEquals(3, bench.count());
            assertEquals(1, countOf(bench.gestures, "PLAY_PAUSE:TAP"));
            assertEquals(1, countOf(bench.gestures, "MEDIA_NEXT:SWIPE_DOWN"));
            assertEquals(1, countOf(bench.gestures, "MEDIA_PREVIOUS:SWIPE_UP"));
        });
        add("포워딩", "확정 시간은 홀드 기준보다 길다", () ->
                assertTrue("DOWN 만 온 키를 너무 일찍 탭으로 확정하면 길게 누르기를 잃는다",
                        MediaKeyRelay.SETTLE_MS > KeyGesture.HOLD_MS));
        add("포워딩", "중복 창은 키 중복 필터와 같은 60ms", () ->
                assertEquals(KeyDebounce.SAME_KEY_MS, MediaKeyRelay.SAME_KEY_MS));
    }

    // ------------------------------------------------------------ 9. 앱 밖 유지 — 접근성 감시 (1.8)

    /**
     * 1.8 — 사용자 보고 "앱에서 나오면 접근성이 꺼져" 의 재발을 막는 규칙.
     * 태스크 닫기·재부팅·접근성 껴짐/켜짐을 반복해도 감시가 매번 돌아오는지 본다.
     */
    private void keepAliveScenarios() {
        add("유지", "태스크를 10번 닫아도 매번 감시를 다시 건다", () -> {
            for (int i = 0; i < 10; i++) {
                assertTrue("닫기 " + i, KeepAlivePlan.restartOnTaskRemoved(true));
                assertEquals("닫기 " + i + " 시작 방식", KeepAlivePlan.Start.FOREGROUND,
                        KeepAlivePlan.startMode(34, true));
            }
        });
        add("유지", "감시 주기 5초 — 1분에 12번 확인한다", () ->
                assertEquals(12L, 60_000L / KeepAlivePlan.WATCH_MS));
        add("유지", "해제를 누르면 태스크가 닫혀도 되살리지 않는다", () -> {
            assertFalse(KeepAlivePlan.restartOnTaskRemoved(false));
            assertEquals(KeepAlivePlan.Start.NONE, KeepAlivePlan.startMode(34, false));
        });
        add("유지", "해제했다가 다시 연결하면 그때부터 되살린다", () -> {
            assertFalse(KeepAlivePlan.restartOnTaskRemoved(false));
            assertTrue(KeepAlivePlan.restartOnTaskRemoved(true));
        });
        add("유지", "접근성 껴짐/켜짐 100번 전환을 매번 알아챈다", () -> {
            boolean alive = true;
            int warnings = 0;
            for (int i = 0; i < 100; i++) {
                alive = !alive;
                if (KeepAlivePlan.warning(alive)) {
                    warnings++;
                }
            }
            assertEquals(50, warnings);
        });
        add("유지", "꺼져 있으면 5초마다 다시 켜 보고, 켜져 있으면 건드리지 않는다", () -> {
            assertTrue(KeepAlivePlan.fixAttemptDue(false));
            assertFalse(KeepAlivePlan.fixAttemptDue(true));
        });
        add("유지", "되살리기 알람은 5초 감시보다 먼저 온다", () ->
                assertTrue(KeepAlivePlan.TASK_GONE_GRACE_MS < KeepAlivePlan.WATCH_MS));
        add("유지", "알람 시각은 태스크 종료 직후", () -> {
            long now = 123_456L;
            assertEquals(now + 500L, KeepAlivePlan.alarmAt(now));
        });
        add("유지", "BLE 재연결은 연결됨/찾는중/연결중이 아닐 때만", () -> {
            assertTrue(KeepAlivePlan.reconnectDue(false, false, false));
            assertFalse(KeepAlivePlan.reconnectDue(true, false, false));
            assertFalse(KeepAlivePlan.reconnectDue(false, true, false));
            assertFalse(KeepAlivePlan.reconnectDue(false, false, true));
        });
        add("유지", "안드로이드 12 안경도 포그라운드 서비스로 시작한다", () ->
                assertEquals(KeepAlivePlan.Start.FOREGROUND, KeepAlivePlan.startMode(31, true)));
        add("유지", "안드로이드 8 미만만 평범한 서비스", () ->
                assertEquals(KeepAlivePlan.Start.PLAIN, KeepAlivePlan.startMode(25, true)));
        add("유지", "알림 줄 — 켜져 있으면 대기, 꺼져 있으면 경고", () -> {
            assertEquals("반지 입력 대기 중 · 반지 82%",
                    KeepAlivePlan.notificationText(true, " · 반지 82%"));
            assertEquals("접근성을 켜면 반지 조작이 됩니다 · 반지 82%",
                    KeepAlivePlan.notificationText(false, " · 반지 82%"));
        });
        add("유지", "배터리 값이 없어도 알림 줄이 비지 않는다", () -> {
            assertTrue(KeepAlivePlan.notificationText(true, " · 반지 --%").endsWith("반지 --%"));
            assertEquals("반지 입력 대기 중", KeepAlivePlan.notificationText(true, ""));
        });
        add("유지", "감시 고리는 연결을 원할 때만 돈다", () -> {
            assertTrue(KeepAlivePlan.keepWatching(true));
            assertFalse(KeepAlivePlan.keepWatching(false));
        });
        add("유지", "진단 로그는 25줄까지만 남는다", () -> {
            java.util.List<String> lines = new ArrayList<>();
            for (int i = 0; i < 60; i++) {
                lines = DiagLog.push(lines, "줄 " + i);
            }
            assertEquals(DiagLog.MAX, lines.size());
            assertTrue(lines.get(lines.size() - 1).endsWith("줄 59"));
        });
        add("유지", "반지 키가 쏟아져도 진단 로그는 한 줄이다", () -> {
            java.util.List<String> lines = new ArrayList<>();
            for (int i = 0; i < 40; i++) {
                lines = DiagLog.pushKey(lines, DiagLog.keyLine(1_766_022_727_000L,
                        1_766_022_727_000L, 85, RING));
            }
            assertEquals(1, lines.size());
        });
        add("유지", "진단 로그에 남는 키 이름", () -> {
            assertTrue(DiagLog.keyLine(0, 0, 87, RING).contains("아래 87"));
            assertTrue(DiagLog.keyLine(0, 0, 88, RING).contains("위 88"));
            assertTrue(DiagLog.keyLine(0, 0, 85, RING).contains("탭 85"));
        });
    }

    // ------------------------------------------------------------ 1.9 자동 유지(Self-arm)

    private void selfArmScenarios() {
        final String script = SelfArmPlan.script();
        add("자동유지", "워치독은 1초마다 확인한다", () -> {
            assertEquals(1, SelfArmPlan.POLL_SECONDS);
            assertTrue(script.contains("sleep \"$POLL_SECONDS\""));
        });
        add("자동유지", "워치독이 접근성을 다시 켜는 명령을 쓴다", () -> {
            assertTrue(script.contains("settings put secure enabled_accessibility_services"));
            assertTrue(script.contains("settings put secure accessibility_enabled 1"));
        });
        add("자동유지", "force-stop 된 앱은 서비스 목록을 껐다 켜 재바인딩한다", () -> {
            assertTrue(script.contains("services_without_balni"));
            assertTrue(script.contains("am start -n \"$WAKE\""));
        });
        add("자동유지", "워치독은 이름으로 자기 프로세스만 알아본다", () ->
                assertTrue(script.contains("\"$NAME.sh\"")));
        add("자동유지", "워치독 로그는 64KB에서 자른다", () -> {
            assertTrue(script.contains("MAX_LOG_BYTES=65536"));
            assertTrue(script.contains("tail -c 32768"));
        });
        add("자동유지", "부트스트랩은 설치·권한·시작·확인·끝표시 순서다", () -> {
            String command = SelfArmPlan.bootstrapCommand(SelfArmPlan.scriptBase64());
            int install = command.indexOf("base64 -d > " + SelfArmPlan.REMOTE_SCRIPT);
            int grant = command.indexOf("pm grant com.balni.r08ring android.permission.WRITE_SECURE_SETTINGS");
            int start = command.indexOf(SelfArmPlan.startCommand());
            int status = command.indexOf(SelfArmPlan.statusCommand());
            int marker = command.indexOf(SelfArmPlan.RESULT_MARKER);
            assertTrue(install >= 0 && install < grant && grant < start && start < status && status < marker);
        });
        add("자동유지", "스크립트 base64 는 100번 왕복해도 같다", () -> {
            for (int i = 0; i < 100; i++) {
                assertEquals(script, new String(java.util.Base64.getDecoder()
                        .decode(SelfArmPlan.scriptBase64()), java.nio.charset.StandardCharsets.UTF_8));
            }
        });
        add("자동유지", "상태 파싱 100번 — pid·하트비트를 그대로 읽는다", () -> {
            for (int i = 1; i <= 100; i++) {
                String out = "running=yes\npid=" + (1000 + i) + "\nheartbeat=" + (2_000_000_000L + i)
                        + "\napp_pid=55\naccessibility_enabled=1\n"
                        + "enabled_accessibility_services=com.balni.r08ring/.service.RingA11yService\npoll_seconds=1\n";
                SelfArmPlan.Status s = SelfArmPlan.parseStatus(out);
                assertTrue(s.running);
                assertEquals(1000 + i, s.pid);
                assertEquals(2_000_000_000L + i, s.heartbeat);
                assertTrue(s.accessibilityEnabled);
                assertEquals("com.balni.r08ring/.service.RingA11yService", s.services);
            }
        });
        add("자동유지", "하트비트는 15초까지 살아 있고 16초에 끊긴 것으로 본다", () -> {
            SelfArmPlan.Status s = SelfArmPlan.parseStatus(
                    "running=yes\npid=42\nheartbeat=1000\n");
            assertTrue(SelfArmPlan.isHealthy(s, 1000L + 15L));
            assertFalse(SelfArmPlan.isHealthy(s, 1000L + 16L));
        });
        add("자동유지", "멈춘 워치독·상태 없음·하트비트 끊김은 모두 재무장 대상", () -> {
            assertTrue(SelfArmPlan.shouldRearm(true, SelfArmPlan.parseStatus("running=no\n"), 1000L));
            assertTrue(SelfArmPlan.shouldRearm(true, null, 1000L));
            assertTrue(SelfArmPlan.shouldRearm(true,
                    SelfArmPlan.parseStatus("running=yes\npid=1\nheartbeat=10\n"), 1000L));
        });
        add("자동유지", "살아 있는 워치독·무장 전에는 재무장하지 않는다", () -> {
            SelfArmPlan.Status alive = SelfArmPlan.parseStatus(
                    "running=yes\npid=1\nheartbeat=1000\n");
            assertFalse(SelfArmPlan.shouldRearm(true, alive, 1003L));
            assertFalse(SelfArmPlan.shouldRearm(false, alive, 1003L));
            assertFalse(SelfArmPlan.shouldRearm(false, null, 1003L));
        });
        add("자동유지", "재무장 판단은 200번 반복해도 흔들리지 않는다", () -> {
            SelfArmPlan.Status alive = SelfArmPlan.parseStatus(
                    "running=yes\npid=7\nheartbeat=5000\n");
            for (int i = 0; i < 200; i++) {
                boolean healthy = SelfArmPlan.isHealthy(alive, 5000L + (i % 15));
                assertTrue("i=" + i, healthy);
                assertFalse(SelfArmPlan.shouldRearm(true, alive, 5000L + (i % 15)));
                assertTrue(SelfArmPlan.shouldRearm(true, alive, 5000L + 16L + i));
            }
        });
        add("자동유지", "시작 줄(새로 시작/이미 실행 중)만 성공이다", () -> {
            assertTrue(SelfArmPlan.startSucceeded("started pid=4321 version=2026-12-17.1"));
            assertTrue(SelfArmPlan.startSucceeded("already running pid=77 version=2026-12-17.1"));
            assertFalse(SelfArmPlan.startSucceeded("failed to start"));
            assertFalse(SelfArmPlan.startSucceeded(""));
        });
        add("자동유지", "부트스트랩은 끝 표시가 있어야 끝난 것이다", () -> {
            assertTrue(SelfArmPlan.bootstrapFinished("started pid=1\n" + SelfArmPlan.RESULT_MARKER));
            assertFalse(SelfArmPlan.bootstrapFinished("started pid=1"));
            assertFalse(SelfArmPlan.bootstrapFinished(null));
        });
        add("자동유지", "실패 코드마다 짧은 안내와 진단 줄이 다르다", () -> {
            String[] codes = {"refused", "unauthorized", "tls", "timeout", "probe", "??"};
            java.util.Set<String> messages = new java.util.HashSet<>();
            for (String code : codes) {
                SelfArmPlan.Result r = SelfArmPlan.explainError(code);
                assertFalse(code, r.ok);
                assertTrue(r.message.length() > 0);
                assertTrue(code + " → " + r.diag, r.diag.startsWith("자동유지 실패"));
                messages.add(r.message);
            }
            assertEquals(codes.length, messages.size());
        });
        add("자동유지", "성공 결과에는 워치독 pid 와 나이가 들어간다", () -> {
            SelfArmPlan.Result r = SelfArmPlan.success(SelfArmPlan.parseStatus(
                    "running=yes\npid=4321\nheartbeat=1000\n"), 1004L);
            assertTrue(r.ok);
            assertTrue(r.message.contains("pid 4321"));
            assertTrue(r.message.contains("4초 전"));
            assertTrue(r.diag.startsWith("자동유지 워치독 시작"));
        });
        add("자동유지", "멈춘 워치독 설명은 '멈춤'이다", () -> {
            assertTrue(SelfArmPlan.describe(SelfArmPlan.parseStatus("running=no\n"), 0L).contains("멈춤"));
            assertTrue(SelfArmPlan.describe(SelfArmPlan.parseStatus(
                    "running=yes\npid=9\nheartbeat=\n"), 0L).contains("하트비트 없음"));
        });
        add("자동유지", "로그가 비거나 망가져도 파싱이 죽지 않는다", () -> {
            for (String broken : new String[]{null, "", "\n\n", "garbage", "pid=NaN\nheartbeat=??\n", "running=\n"}) {
                SelfArmPlan.Status s = SelfArmPlan.parseStatus(broken);
                assertFalse(s.running);
                assertEquals(0, s.pid);
                assertEquals(0L, s.heartbeat);
                assertFalse(SelfArmPlan.isHealthy(s, 0L));
            }
        });
    }

    // ------------------------------------------------------------ 실행

    @Test
    public void moreThanOneHundredTwentyScenariosRunWithoutASingleFailure() {
        deviceScenarios();
        reboundScenarios();
        duplicateSwipeScenarios();
        bounceScenarios();
        tapScenarios();
        toneScenarios();
        debounceScenarios();
        batteryScenarios();
        relayScenarios();
        keepAliveScenarios();
        selfArmScenarios();

        StringBuilder report = new StringBuilder();
        String currentGroup = "";
        for (Run run : runs) {
            if (!run.group.equals(currentGroup)) {
                currentGroup = run.group;
                report.append("\n[").append(currentGroup).append("]");
            }
            try {
                run.body.run();
                report.append("\n  OK   ").append(run.name);
            } catch (AssertionError error) {
                failures.add(currentGroup + " / " + run.name + " → " + error.getMessage());
                report.append("\n  FAIL ").append(run.name).append(" → ").append(error.getMessage());
            } catch (Exception error) {
                failures.add(currentGroup + " / " + run.name + " → " + error);
                report.append("\n  ERROR ").append(run.name).append(" → ").append(error);
            }
        }
        System.out.println("[스트레스 시뮬레이션] 시나리오 " + runs.size()
                + "개, 실패 " + failures.size() + "개" + report);

        assertTrue("시나리오가 120개 이상이어야 함: " + runs.size(), runs.size() >= 120);
        assertTrue("실패한 시나리오:\n" + String.join("\n", failures), failures.isEmpty());
    }

    /**
     * 무작위 스트림 검사 — 사람이 짜 둔 시나리오가 놓치는 조합(간격 37ms, 41ms …)까지 훑는다.
     *
     * <p>지켜야 할 성질은 하나다. <b>커서가 두 번 움직인 간격은 언제나 340ms 이상</b>이다
     * (같은 방향은 340ms, 반대 방향은 420ms 로 막으므로). 이 성질이 깨지면 사용자가 말한
     * "와리가리"·"두 칸씩" 이 그대로 재현된 것이다. 씨앗을 고정해 결과가 늘 같다.</p>
     */
    @Test
    public void fuzzRandomStreamsNeverMoveTheCursorTwiceWithin340ms() {
        java.util.Random random = new java.util.Random(20261217L);
        int streams = 200;
        int eventsPerStream = 40;
        int moves = 0;
        int taps = 0;
        int holds = 0;
        for (int stream = 0; stream < streams; stream++) {
            Bench bench = new Bench();
            for (int event = 0; event < eventsPerStream; event++) {
                long gap = random.nextInt(500);
                int kind = random.nextInt(10);
                if (kind < 5) {
                    bench.ringTap(gap);
                    taps++;
                } else if (kind < 9) {
                    bench.ringSwipe(random.nextBoolean(), gap);
                } else {
                    bench.ringHold(gap);
                    holds++;
                }
            }
            bench.advance(WINDOW);
            moves += bench.moveTimes.size();
            for (int i = 1; i < bench.moveTimes.size(); i++) {
                long between = bench.moveTimes.get(i) - bench.moveTimes.get(i - 1);
                assertTrue("stream " + stream + " 에서 " + between + "ms 만에 두 칸 움직임",
                        between >= GestureRouter.SWIPE_REPEAT_MS);
            }
            // 소리는 결과에서만 나온다 — MOVE 마다 정확히 한 번.
            assertEquals("움직임 수와 스와이프 소리 수", bench.moveCount(),
                    countOf(bench.sounds, ToneGen.Cue.SWIPE_UP) + countOf(bench.sounds, ToneGen.Cue.SWIPE_DOWN));
        }
        assertTrue("무작위 입력 " + (streams * eventsPerStream) + "개에서 움직임이 한 번도 없으면 검사가 무의미",
                moves > streams);
        System.out.println("[무작위 스트림] 스트림 " + streams + "개 · 입력 " + (streams * eventsPerStream)
                + "개(탭 " + taps + "·홀드 " + holds + ") · 커서 이동 " + moves + "회 · 340ms 위반 0회");
    }

    /**
     * 1.7 핵심 성질 — <b>한 번의 누름은 어떤 순서로 도착해도 정확히 한 번만 실행된다</b>.
     *
     * <p>접근성 서비스(앱 밖)·미디어 세션(MediaGuard) 두 길에 같은 누름을 무작위 순서로 흘려
     * 보낸다 — 접근성 먼저, 미디어 먼저, 미디어만(DOWN+UP), 미디어 DOWN 만(확정 타이머),
     * 접근성만. 사람이 짜 둔 시나리오가 놓치는 조합까지 훑는다.</p>
     */
    @Test
    public void fuzzTwoPathsRunEachPressExactlyOnce() {
        java.util.Random random = new java.util.Random(20261218L);
        int[] keys = {TAP_KEY, NEXT_KEY, PREV_KEY};
        int streams = 200;
        int pressesPerStream = 25;
        int totalPresses = 0;
        int lateUpSwallowed = 0;
        for (int stream = 0; stream < streams; stream++) {
            RelayBench bench = new RelayBench();
            long now = 1000;
            for (int press = 0; press < pressesPerStream; press++) {
                now += 70 + random.nextInt(400);
                int keyCode = keys[random.nextInt(keys.length)];
                int mode = random.nextInt(5);
                switch (mode) {
                    case 0: // 두 길 모두 — 접근성이 먼저(같은 순간)
                        bench.accessibility(keyCode, now);
                        bench.media(KeyEvent.ACTION_DOWN, 0, keyCode, now);
                        assertEquals(MediaKeyRelay.Step.SWALLOW,
                                bench.media(KeyEvent.ACTION_UP, 0, keyCode, now + 80));
                        lateUpSwallowed++;
                        break;
                    case 1: // 두 길 모두 — 미디어 세션이 먼저
                        bench.media(KeyEvent.ACTION_DOWN, 0, keyCode, now);
                        bench.media(KeyEvent.ACTION_UP, 0, keyCode, now + 80);
                        assertFalse(bench.accessibility(keyCode, now + 80));
                        now += 80;
                        break;
                    case 2: // 미디어 세션만 — DOWN+UP
                        bench.media(KeyEvent.ACTION_DOWN, 0, keyCode, now);
                        bench.media(KeyEvent.ACTION_UP, 0, keyCode, now + 80);
                        now += 80;
                        break;
                    case 3: // 미디어 세션 DOWN 만 — 확정 타이머가 울린다
                        bench.media(KeyEvent.ACTION_DOWN, 0, keyCode, now);
                        bench.settle(now + MediaKeyRelay.SETTLE_MS);
                        now += MediaKeyRelay.SETTLE_MS;
                        break;
                    default: // 접근성만
                        bench.accessibility(keyCode, now);
                        break;
                }
                totalPresses++;
                assertEquals("stream " + stream + " 누름 " + press + "(" + keyName(keyCode)
                        + ", mode " + mode + ") 실행 횟수", press + 1, bench.count());
            }
        }
        assertTrue("검사한 누름이 너무 적음", totalPresses >= 4000);
        System.out.println("[두 길 포워딩] 누름 " + totalPresses + "회 · 스트림 " + streams
                + "개 · 두 번 실행 0회 · 늦은 UP 으로 삼킨 키 " + lateUpSwallowed + "회");
    }

    /** 시뮬레이터 자체가 앱과 같은 규칙을 쓰는지(빈 껍데기가 아닌지) 확인한다. */
    @Test
    public void simulatorUsesTheSameRulesAsTheApp() {
        Bench bench = new Bench();
        bench.ringTap(0);
        assertEquals("첫 탭의 flush 마감 = 지금 + 창", TapCore.DEFAULT_WINDOW_MS, bench.flushAt - bench.now);
        assertEquals(ToneGen.Cue.TAP, SoundPlan.forKind(GestureRouter.Kind.WAIT));
        assertNull(SoundPlan.forKind(GestureRouter.Kind.NOTHING));
        assertEquals(520L, KeyGesture.HOLD_MS);
        assertEquals(480L, TapCore.DEFAULT_WINDOW_MS);
        assertEquals("1.6 바운스 75ms", 75L, TapCore.BOUNCE_MS);
        assertEquals("1.6 스와이프 중복 340ms", 340L, GestureRouter.SWIPE_REPEAT_MS);
        assertEquals("1.6 반동 차단 420ms", 420L, GestureRouter.SWIPE_REBOUND_MS);
        assertEquals("1.6 키 중복 60ms", 60L, KeyDebounce.SAME_KEY_MS);
        assertEquals("1.7 두 길 중복 창", KeyDebounce.SAME_KEY_MS, MediaKeyRelay.SAME_KEY_MS);
        assertEquals("1.7 DOWN 만 온 미디어 키 확정 = 홀드 기준 + 120ms",
                KeyGesture.HOLD_MS + 120L, MediaKeyRelay.SETTLE_MS);
    }
}
