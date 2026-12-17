package com.balni.r08ring;

import android.view.KeyEvent;

import com.balni.r08ring.core.AppPresence;
import com.balni.r08ring.core.BatteryPlan;
import com.balni.r08ring.core.BatteryText;
import com.balni.r08ring.core.GestureRouter;
import com.balni.r08ring.core.InputPolicy;
import com.balni.r08ring.core.KeyGesture;
import com.balni.r08ring.core.RingSettings;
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
 * {@link KeyGesture} → {@link GestureRouter} → {@link SoundPlan} → {@link ToneGen} 순서를 실제 순서대로
 * 이어 붙여 60가지가 넘는 상황을 한 번에 돌린다. 하나라도 어긋나면 실패 목록에 이름이 남는다.</p>
 */
public class StressSimulationTest {

    private static final long WINDOW = TapCore.DEFAULT_WINDOW_MS;
    /** 반지가 안정 모드에서 보내는 탭 키. */
    private static final int TAP_KEY = KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE;
    private static final int NEXT_KEY = KeyEvent.KEYCODE_MEDIA_NEXT;
    private static final int PREV_KEY = KeyEvent.KEYCODE_MEDIA_PREVIOUS;

    // ------------------------------------------------------------ 시뮬레이터

    /**
     * 앱의 입력 파이프라인을 그대로 흉내 낸다.
     * 접근성 서비스(앱 밖)와 Activity(앱 안)는 같은 규칙({@link InputPolicy}·{@link KeyGesture})을
     * 쓰고, 확정 타이머만 각자 Handler 로 건다 — 여기서는 그 타이머를 {@link #flushAt} 으로 흉내 낸다.
     */
    private static final class Bench {
        final RingSettings settings = RingSettings.defaults();
        final GestureRouter router = new GestureRouter(settings);
        final AppPresence presence = new AppPresence();
        final List<String> actions = new ArrayList<>();
        final List<ToneGen.Cue> sounds = new ArrayList<>();
        final List<String> dropped = new ArrayList<>();
        long now;
        /** 예약된 flush 시각(예약이 없으면 -1). 두 번째 탭에서 이 값이 뒤로 밀리는지가 핵심. */
        long flushAt = -1;

        boolean foreground() {
            return presence.isMainForeground();
        }

        /**
         * 키 하나를 누르고 뗀 것처럼 넣는다(시각은 부르는 쪽이 정한다 — 간격을 그대로 재기 위해).
         * 받아들여지지 않으면 false.
         */
        boolean key(String device, String ringName, boolean external, int keyCode,
                    boolean ringConnected, boolean sawDown, long duration) {
            boolean accepted = InputPolicy.accepts(device, ringName, external, keyCode, ringConnected);
            KeyGesture.Kind gesture = KeyGesture.of(keyCode, sawDown, duration);
            if (!accepted || gesture == KeyGesture.Kind.NONE) {
                dropped.add(keyName(keyCode));
                return false;
            }
            route(gesture);
            return true;
        }

        /** 반지(이름 확인됨)의 짧은 탭. */
        void ringTap(long gapMs) {
            now += gapMs;
            key("R08-1234", "R08-1234", true, TAP_KEY, true, true, 60);
        }

        void ringSwipe(boolean up, long gapMs) {
            now += gapMs;
            key("R08-1234", "R08-1234", true, up ? PREV_KEY : NEXT_KEY, true, true, 60);
        }

        void ringHold(long gapMs) {
            now += gapMs;
            key("R08-1234", "R08-1234", true, TAP_KEY, true, true, KeyGesture.HOLD_MS);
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
                    break;
                case MOVE_BACKWARD:
                    actions.add("MOVE_BACKWARD");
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

    // ------------------------------------------------------------ 1. 입력 장치 × 연결 상태

    private static boolean namer(String name) {
        return name != null && name.startsWith("R08");
    }

    private void deviceScenarios() {
        String[] names = {null, "Virtual", "R08-1234", "Rokid Glasses", "AVRCP"};
        int[][] keys = {
                {KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, 1},
                {KeyEvent.KEYCODE_MEDIA_NEXT, 1},
                {KeyEvent.KEYCODE_DPAD_UP, 0},
                {KeyEvent.KEYCODE_VOLUME_UP, 0},
                {KeyEvent.KEYCODE_BACK, 0},
        };
        for (String name : names) {
            for (int c = 0; c < 2; c++) {
                for (int[] key : keys) {
                    final String device = name;
                    final int keyCode = key[0];
                    final boolean connected = c == 1;
                    final boolean wantsKey = key[1] == 1;
                    final boolean isRingName = namer(name);
                    final boolean expected = isRingName || (connected && wantsKey);
                    add("장치", "name=" + name + " connected=" + connected + " " + keyName(keyCode),
                            () -> {
                                boolean accepted = InputPolicy.accepts(device, "R08-1234", true,
                                        keyCode, connected);
                                assertEquals("수락 여부", expected, accepted);
                            });
                }
            }
        }
        // 장치를 알 수 없는(null) 것과 이름이 Virtual 인 것은 같은 취급이어야 한다.
        add("장치", "null 과 Virtual 은 같은 판정", () -> {
            for (int keyCode : new int[]{TAP_KEY, NEXT_KEY, PREV_KEY, KeyEvent.KEYCODE_ENTER,
                    KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_VOLUME_UP}) {
                assertEquals("key=" + keyName(keyCode),
                        InputPolicy.accepts(null, "R08-1234", true, keyCode, true),
                        InputPolicy.accepts("Virtual", "R08-1234", true, keyCode, true));
            }
        });
        // BLE 로 붙은 이름과 HID 키보드 이름이 조금 달라도 같은 반지.
        add("장치", "R08 Keyboard vs R08-1234", () ->
                assertTrue(InputPolicy.accepts("R08 Keyboard", "R08-1234", false, TAP_KEY, true)));
        add("장치", "다른 반지 계열 이름도 반지", () -> {
            assertTrue(InputPolicy.accepts("QRing Keyboard", "QRing 2", false, NEXT_KEY, false));
            assertTrue(InputPolicy.accepts("Colmi R02", null, false, KeyEvent.KEYCODE_BACK, false));
        });
        add("장치", "안경 다리 키보드는 반지가 아님", () ->
                assertFalse("이름에 R08 이 없으면 DPAD 는 받지 않는다",
                        InputPolicy.accepts("Rokid Glasses", "R08-1234", false,
                                KeyEvent.KEYCODE_DPAD_UP, true)));
    }

    // ------------------------------------------------------------ 2. DOWN 없이 UP 만

    private void upOnlyScenarios() {
        int[] keys = {TAP_KEY, NEXT_KEY, PREV_KEY, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_BACK};
        for (int keyCode : keys) {
            add("UP만", keyName(keyCode) + " DOWN 없이 UP", () -> {
                Bench bench = new Bench();
                boolean accepted = bench.key("R08-1234", "R08-1234", true, keyCode, true, false, 0);
                assertTrue("UP 만 와도 받아야 함", accepted);
                KeyGesture.Kind kind = KeyGesture.of(keyCode, false, 0);
                assertFalse("DOWN 을 못 봤으면 길게 누르기로 볼 수 없다", kind == KeyGesture.Kind.HOLD);
            });
        }
        add("UP만", "DOWN 없이 UP → 탭으로 처리(소리 틱)", () -> {
            Bench bench = new Bench();
            bench.key("Virtual", "R08-1234", true, TAP_KEY, true, false, 0);
            assertEquals(List.of("WAIT"), bench.actions);
            assertEquals(List.of(ToneGen.Cue.TAP), bench.sounds);
            bench.advance(WINDOW);
            assertEquals(List.of("WAIT", "SELECT"), bench.actions);
            assertEquals(ToneGen.Cue.CONFIRM, bench.sounds.get(bench.sounds.size() - 1));
        });
        add("UP만", "UP 만 온 스와이프도 이동", () -> {
            Bench bench = new Bench();
            bench.key(null, "R08-1234", true, NEXT_KEY, true, false, 0);
            assertEquals(List.of("MOVE_FORWARD"), bench.actions);
            assertEquals(List.of(ToneGen.Cue.SWIPE_DOWN), bench.sounds);
        });
        add("UP만", "UP 만 온 BACK 은 뒤로", () -> {
            Bench bench = new Bench();
            bench.key("R08-1234", "R08-1234", true, KeyEvent.KEYCODE_BACK, true, false, 0);
            assertEquals(List.of("BACK"), bench.actions);
            assertTrue("뒤로가기는 확인음을 내지 않는다", bench.sounds.isEmpty());
        });
        add("UP만", "UP 만 온 키도 2터치로 이어진다", () -> {
            Bench bench = new Bench();
            bench.key("R08-1234", "R08-1234", true, TAP_KEY, true, false, 0);
            bench.now += 200;
            bench.key("R08-1234", "R08-1234", true, TAP_KEY, true, false, 0);
            bench.advance(WINDOW);
            assertEquals(List.of("WAIT", "WAIT", "BACK"), bench.actions);
        });
    }

    // ------------------------------------------------------------ 3. 연속 터치와 타이머

    private void tapScenarios() {
        long[] gaps = {150, 250, 350, 470};
        for (long gap : gaps) {
            add("터치", gap + "ms 간격 2터치", () -> {
                Bench bench = new Bench();
                bench.ringTap(0);
                bench.ringTap(gap);
                bench.advance(WINDOW);
                assertEquals("2터치 → 뒤로", List.of("WAIT", "WAIT", "BACK"), bench.actions);
                assertEquals("틱·틱·띠릭", List.of(ToneGen.Cue.TAP, ToneGen.Cue.TAP,
                        ToneGen.Cue.CONFIRM), bench.sounds);
            });
        }
        // 바운스 기준(35ms) 경계 — 그 아래는 같은 탭, 위는 새 탭.
        add("터치", "30ms 간격은 같은 탭(바운스)으로 무시", () -> {
            Bench bench = new Bench();
            bench.ringTap(0);
            bench.ringTap(30);
            bench.advance(WINDOW);
            assertEquals(List.of("WAIT", "NOTHING", "SELECT"), bench.actions);
            assertEquals("중복 입력에는 소리를 내지 않는다", 2, bench.sounds.size());
        });
        add("터치", "34ms(바운스 한계 안쪽)도 무시", () -> {
            Bench bench = new Bench();
            bench.ringTap(0);
            bench.ringTap(TapCore.BOUNCE_MS - 1);
            bench.advance(WINDOW);
            assertEquals(List.of("WAIT", "NOTHING", "SELECT"), bench.actions);
        });
        add("터치", "36ms(바운스 바로 바깥)는 2터치", () -> {
            Bench bench = new Bench();
            bench.ringTap(0);
            bench.ringTap(TapCore.BOUNCE_MS + 1);
            bench.advance(WINDOW);
            assertEquals(List.of("WAIT", "WAIT", "BACK"), bench.actions);
        });
        add("터치", "50ms 간격은 바운스가 아니라 2터치", () -> {
            Bench bench = new Bench();
            bench.ringTap(0);
            bench.ringTap(50);
            bench.advance(WINDOW);
            assertEquals(List.of("WAIT", "WAIT", "BACK"), bench.actions);
        });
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
        add("터치", "500ms 넘게 떨어지면 각각 1터치", () -> {
            Bench bench = new Bench();
            bench.ringTap(0);
            bench.advance(520);     // 첫 탭 확정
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
    }

    // ------------------------------------------------------------ 4. 스와이프·콤보·홀드·절전

    private void gestureScenarios() {
        add("제스처", "위 스와이프 → 이전 항목(높은 톡)", () -> {
            Bench bench = new Bench();
            bench.ringSwipe(true, 0);
            assertEquals(List.of("MOVE_BACKWARD"), bench.actions);
            assertEquals(List.of(ToneGen.Cue.SWIPE_UP), bench.sounds);
        });
        add("제스처", "아래 스와이프 → 다음 항목(낮은 톡)", () -> {
            Bench bench = new Bench();
            bench.ringSwipe(false, 0);
            assertEquals(List.of("MOVE_FORWARD"), bench.actions);
            assertEquals(List.of(ToneGen.Cue.SWIPE_DOWN), bench.sounds);
        });
        add("제스처", "콤보(1탭+위)는 볼륨 올리기와 확정음", () -> {
            Bench bench = new Bench();
            bench.settings.toggleComboEnabled();
            bench.ringTap(0);
            bench.ringSwipe(true, 150);
            assertEquals(List.of("WAIT", "COMBO:VOLUME_UP"), bench.actions);
            assertEquals("콤보는 확정음 하나", List.of(ToneGen.Cue.TAP, ToneGen.Cue.CONFIRM), bench.sounds);
        });
        add("제스처", "콤보 끄면 1탭+위는 각각 동작", () -> {
            Bench bench = new Bench();
            bench.ringTap(0);
            bench.ringSwipe(true, 150);
            assertEquals("콤보가 아니라 이동", List.of("WAIT", "MOVE_BACKWARD"), bench.actions);
            assertEquals(List.of(ToneGen.Cue.TAP, ToneGen.Cue.SWIPE_UP), bench.sounds);
        });
        add("제스처", "520ms 홀드 → 화면 가리기(확정음)", () -> {
            Bench bench = new Bench();
            bench.ringHold(0);
            assertEquals(List.of("HOLD:HIDE_SCREEN"), bench.actions);
            assertEquals(List.of(ToneGen.Cue.CONFIRM), bench.sounds);
        });
        add("제스처", "519ms 는 홀드가 아니라 탭", () -> {
            Bench bench = new Bench();
            bench.key("R08-1234", "R08-1234", true, TAP_KEY, true, true, KeyGesture.HOLD_MS - 1);
            assertEquals(List.of("WAIT"), bench.actions);
        });
        add("제스처", "절전 모드 → 차단음 '뚜'", () -> {
            Bench bench = new Bench();
            bench.settings.setAlwaysActive(false);
            bench.ringTap(0);
            assertEquals(List.of("BLOCKED"), bench.actions);
            assertEquals(List.of(ToneGen.Cue.BLOCKED), bench.sounds);
        });
        add("제스처", "절전에서 스와이프·홀드도 차단", () -> {
            Bench bench = new Bench();
            bench.settings.setAlwaysActive(false);
            bench.ringSwipe(false, 0);
            bench.ringHold(600);
            assertEquals(List.of("BLOCKED", "BLOCKED"), bench.actions);
            assertEquals(List.of(ToneGen.Cue.BLOCKED, ToneGen.Cue.BLOCKED), bench.sounds);
        });
        add("제스처", "절전에서 돌아오면 다시 동작", () -> {
            Bench bench = new Bench();
            bench.settings.setAlwaysActive(false);
            bench.ringTap(0);
            bench.settings.setAlwaysActive(true);
            bench.ringTap(600);
            bench.advance(WINDOW);
            assertEquals(List.of("BLOCKED", "WAIT", "SELECT"), bench.actions);
        });
        add("제스처", "홀드 끄면 길게 눌러도 탭", () -> {
            Bench bench = new Bench();
            bench.settings.toggleHoldEnabled();
            bench.ringHold(0);
            assertEquals(List.of("WAIT"), bench.actions);
            bench.advance(WINDOW);
            assertEquals(List.of("WAIT", "SELECT"), bench.actions);
        });
    }

    // ------------------------------------------------------------ 5. 앱 안/밖 24시간

    private void presenceScenarios() {
        add("앱앞뒤", "앱이 앞에 있어도 반지 탭 동작", () -> {
            Bench bench = new Bench();
            bench.presence.setMainForeground(true);
            bench.ringTap(0);
            bench.advance(WINDOW);
            assertEquals(List.of("WAIT", "SELECT"), bench.actions);
        });
        add("앱앞뒤", "앱을 나가도 같은 규칙으로 동작", () -> {
            Bench bench = new Bench();
            bench.presence.setMainForeground(false);
            bench.ringTap(0);
            bench.advance(WINDOW);
            assertEquals(List.of("WAIT", "SELECT"), bench.actions);
            assertEquals(List.of(ToneGen.Cue.TAP, ToneGen.Cue.CONFIRM), bench.sounds);
        });
        add("앱앞뒤", "앞/뒤를 오가도 결과가 같다", () -> {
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
        add("앱앞뒤", "앱을 나가면 접근성 서비스가 이어받는다", () -> {
            Bench bench = new Bench();
            bench.presence.setMainForeground(true);
            bench.ringTap(0);
            bench.presence.setMainForeground(false);
            bench.ringTap(200);
            bench.advance(WINDOW);
            assertEquals("2터치가 그대로 이어진다", List.of("WAIT", "WAIT", "BACK"), bench.actions);
        });
        add("앱앞뒤", "앱으로 돌아와도 타이머가 살아 있다", () -> {
            Bench bench = new Bench();
            bench.presence.setMainForeground(false);
            bench.ringTap(0);
            bench.presence.setMainForeground(true);
            bench.advance(WINDOW);
            assertEquals(List.of("WAIT", "SELECT"), bench.actions);
        });
    }

    // ------------------------------------------------------------ 6. 배터리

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
            int requests = 1;
            int last = -1;
            last = 82;                       // 0.5초 뒤 응답
            assertFalse("값이 왔으면 재요청 없음", BatteryPlan.shouldRetry(last));
            assertEquals(1, requests);
            assertEquals("반지 82%", BatteryText.label(last, false));
        });
        add("배터리", "2초 지연 수신 — 재요청 1회 뒤 값", () -> {
            int requests = 1;
            int last = -1;
            long at = 0;
            while (at < BatteryPlan.RETRY_MS && last < 0) {
                at += 100;
            }
            if (BatteryPlan.shouldRetry(last)) {
                requests++;                  // 2초 뒤 한 번 더 요청
                last = 76;                   // 그 요청에 응답
            }
            assertEquals(2, requests);
            assertEquals("반지 76%", BatteryText.label(last, false));
            assertFalse(BatteryPlan.shouldRetry(last));
        });
        add("배터리", "끝내 응답이 없으면 --% 로 남는다", () -> {
            int last = -1;
            assertEquals(BatteryText.UNKNOWN, BatteryText.label(last, false));
            assertTrue("다음 주기(3분)에 다시 묻는다", BatteryPlan.POLL_MS > BatteryPlan.RETRY_MS);
        });
        add("배터리", "충전 중 표기와 알림 꼬리표", () -> {
            assertEquals("충전 82%", BatteryText.label(82, true));
            assertEquals(" · 충전 82%", BatteryText.suffix(82, true));
            assertEquals(" · 반지 82%", BatteryText.suffix(82, false));
            assertTrue(BatteryText.suffix(-1, false).contains("--%"));
        });
        add("배터리", "100%·0% 경계와 범위 밖 값", () -> {
            assertEquals("반지 100%", BatteryText.label(100, false));
            assertEquals("반지 0%", BatteryText.label(0, false));
            assertEquals(BatteryText.UNKNOWN, BatteryText.label(101, false));
            assertTrue(BatteryPlan.shouldRetry(200));
        });
    }

    // ------------------------------------------------------------ 7. 확인음 파형

    private void toneScenarios() {
        for (ToneGen.Cue cue : ToneGen.Cue.values()) {
            add("파형", cue + " 길이·클리핑·무음 없음", () -> {
                short[] pcm = ToneGen.render(cue);
                assertEquals("샘플 수", cue.sampleCount(), pcm.length);
                assertTrue("길이", cue.durationMs() >= 15 && cue.durationMs() <= 60);
                int peak = 0;
                long energy = 0;
                for (short sample : pcm) {
                    peak = Math.max(peak, Math.abs(sample));
                    energy += (long) sample * sample;
                }
                assertTrue("클리핑 없음", peak < Short.MAX_VALUE);
                assertTrue("들릴 만큼 큼", peak > Short.MAX_VALUE * 0.4);
                int rms = (int) Math.sqrt(energy / (double) pcm.length);
                assertTrue("무음 아님(rms=" + rms + ")", rms > Short.MAX_VALUE * 0.2);
            });
        }
        add("파형", "다섯 소리가 서로 다른가", () -> {
            assertEquals(5, ToneGen.Cue.values().length);
            for (ToneGen.Cue a : ToneGen.Cue.values()) {
                for (ToneGen.Cue b : ToneGen.Cue.values()) {
                    if (a != b) {
                        assertFalse("같은 소리", java.util.Arrays.equals(ToneGen.render(a), ToneGen.render(b)));
                    }
                }
            }
        });
        add("파형", "확정음은 두 음이 이어진다", () -> {
            assertEquals(2, ToneGen.Cue.CONFIRM.segmentMs().length);
            int split = ToneGen.Cue.CONFIRM.segmentStart(1);
            assertTrue(split > 0 && split < ToneGen.Cue.CONFIRM.sampleCount());
        });
        add("파형", "절전 차단음은 가장 낮고 길다", () -> {
            int blocked = ToneGen.Cue.BLOCKED.frequencies()[0];
            for (ToneGen.Cue cue : ToneGen.Cue.values()) {
                assertTrue(cue + " 보다 낮아야", blocked <= cue.frequencies()[0]);
            }
        });
    }

    // ------------------------------------------------------------ 실행

    @Test
    public void moreThanFiftyScenariosRunWithoutASingleFailure() {
        deviceScenarios();
        upOnlyScenarios();
        tapScenarios();
        gestureScenarios();
        presenceScenarios();
        batteryScenarios();
        toneScenarios();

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

        assertTrue("시나리오가 50개 이상이어야 함: " + runs.size(), runs.size() >= 50);
        assertTrue("실패한 시나리오:\n" + String.join("\n", failures), failures.isEmpty());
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
        assertEquals(35L, TapCore.BOUNCE_MS);
    }
}
