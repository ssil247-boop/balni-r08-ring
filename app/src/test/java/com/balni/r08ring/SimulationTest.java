package com.balni.r08ring;

import com.balni.r08ring.core.ComboAction;
import com.balni.r08ring.core.GestureRouter;
import com.balni.r08ring.core.GuardPolicy;
import com.balni.r08ring.core.HealthMetric;
import com.balni.r08ring.core.RingAction;
import com.balni.r08ring.core.RingProtocol;
import com.balni.r08ring.core.RingSettings;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * 안경에서 반지를 실제로 쓰는 순서를 그대로 흉내 내는 시뮬레이션.
 * (입력 → 라우터 → 동작 로그) 를 끝에서 끝까지 확인한다.
 */
public class SimulationTest {

    private static final class Session {
        final RingSettings settings = RingSettings.defaults();
        final GestureRouter router = new GestureRouter(settings);
        final List<String> log = new ArrayList<>();

        void tap(long now) {
            handle(router.onTap(now));
        }

        void swipe(long now, boolean up) {
            handle(router.onSwipe(now, up));
        }

        void hold(long now) {
            handle(router.onHold(now));
        }

        void tick(long now) {
            handle(router.flush(now));
        }

        void handle(GestureRouter.Result result) {
            switch (result.kind) {
                case SLOT:
                    String pkg = settings.launchPackageFor(result.tapCount);
                    log.add(settings.actionFor(result.tapCount).name() + (pkg == null ? "" : ":" + pkg));
                    break;
                case COMBO_UP:
                    log.add("COMBO:" + settings.comboUp().name());
                    break;
                case COMBO_DOWN:
                    log.add("COMBO:" + settings.comboDown().name());
                    break;
                case HOLD:
                    log.add("HOLD:" + settings.holdAction().name());
                    break;
                case MOVE_FORWARD:
                    log.add("MOVE_FORWARD");
                    break;
                case MOVE_BACKWARD:
                    log.add("MOVE_BACKWARD");
                    break;
                case BLOCKED:
                    log.add("BLOCKED");
                    break;
                default:
                    break;
            }
        }
    }

    @Test
    public void oneToFourTapsRunTheirDefaultActionsInOrder() {
        Session session = new Session();
        session.tap(0);
        session.tick(520);                 // 1터치 → 선택 (창 480ms)
        session.tap(1000);
        session.tap(1120);
        session.tick(1700);                // 2터치 → 뒤로
        session.tap(2000);
        session.tap(2100);
        session.tap(2200);
        session.tick(2800);                // 3터치 → 프롬프트
        session.tap(3000);
        session.tap(3100);
        session.tap(3200);
        session.tap(3300);                 // 4터치 → 즉시 사진
        assertEquals(List.of("SELECT", "BACK", "PROMPT", "PHOTO"), session.log);
    }

    @Test
    public void swipesMoveAndScroll() {
        Session session = new Session();
        session.swipe(0, false);           // 아래로 → 앞으로
        session.swipe(500, true);          // 위로 → 뒤로(1.6 반동 게이트 420ms 밖)
        assertEquals(List.of("MOVE_FORWARD", "MOVE_BACKWARD"), session.log);
    }

    @Test
    public void sleepModeSilencesEverythingUntilTurnedOff() {
        Session session = new Session();
        session.settings.setAlwaysActive(false);
        session.tap(0);
        session.tick(400);
        session.swipe(800, false);
        session.hold(1200);
        assertEquals(List.of("BLOCKED", "BLOCKED", "BLOCKED", "BLOCKED"), session.log);

        session.log.clear();
        session.settings.setAlwaysActive(true);
        session.tap(2000);
        session.tick(2520);
        assertEquals(List.of("SELECT"), session.log);
    }

    @Test
    public void comboGesturesRunVolumeWhenEnabled() {
        Session session = new Session();
        session.settings.toggleComboEnabled();
        session.tap(0);
        session.swipe(120, true);          // 1탭 + 위 → 볼륨 올리기
        session.tap(1000);
        session.swipe(1120, false);        // 1탭 + 아래 → 볼륨 내리기
        session.settings.cycleComboUp();   // 볼륨 올리기 → 볼륨 내리기
        session.tap(2000);
        session.swipe(2120, true);
        assertEquals(List.of(
                "COMBO:" + ComboAction.VOLUME_UP.name(),
                "COMBO:" + ComboAction.VOLUME_DOWN.name(),
                "COMBO:" + ComboAction.VOLUME_DOWN.name()), session.log);
    }

    @Test
    public void holdTogglesHideScreenAndPhotosWhenRemapped() {
        Session session = new Session();
        session.hold(0);
        assertEquals(List.of("HOLD:" + com.balni.r08ring.core.HoldAction.HIDE_SCREEN.name()), session.log);

        session.log.clear();
        while (session.settings.holdAction() != com.balni.r08ring.core.HoldAction.PHOTO) {
            session.settings.cycleHoldAction();
        }
        session.hold(1000);
        assertEquals(List.of("HOLD:" + com.balni.r08ring.core.HoldAction.PHOTO.name()), session.log);

        session.log.clear();
        session.settings.toggleHoldEnabled();
        session.hold(2000);
        session.tick(2520);                // 홀드가 꺼지면 탭으로 처리(창 480ms)
        assertEquals(List.of("SELECT"), session.log);
    }

    @Test
    public void launchAppSlotRunsChosenPackage() {
        Session session = new Session();
        session.settings.setAction(3, RingAction.LAUNCH_APP);
        session.settings.setPackage(3, "com.rokid.os.sprite.launcher");
        session.tap(0);
        session.tap(100);
        session.tap(200);
        session.tick(700);
        assertEquals(List.of("LAUNCH_APP:com.rokid.os.sprite.launcher"), session.log);
    }

    @Test
    public void fastModeSkipsTwoStepsAfterThreeQuickSlides() {
        List<String> items = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            items.add("item" + i);
        }
        int index = 0;
        int streak = 0;
        long last = 0;
        boolean fast = true;
        long[] times = {0, 200, 400, 600};
        List<Integer> positions = new ArrayList<>();
        for (long time : times) {
            streak = streak + 1;
            int steps = GuardPolicy.moveSteps(streak, last == 0 ? Long.MAX_VALUE : time - last, fast);
            index = Math.min(items.size() - 1, index + steps);
            positions.add(index);
            last = time;
        }
        assertEquals(List.of(1, 2, 4, 6), positions);
    }

    @Test
    public void batteryAndHealthReadingsBecomeReadableText() {
        byte[] battery = RingProtocol.frame(RingProtocol.OP_BATTERY, 64, 0);
        assertEquals(64, RingProtocol.batteryPercent(battery));
        byte[] hr = RingProtocol.frame(RingProtocol.OP_MEASURE_STOP,
                HealthMetric.HEART_RATE.manualType, 72, 0);
        assertEquals(72, hr[2] & 0xFF);
        assertEquals("72회/분", HealthMetric.HEART_RATE.format(hr[2] & 0xFF));
        byte[] temp = RingProtocol.frame(RingProtocol.OP_MEASURE_STOP,
                HealthMetric.TEMPERATURE.manualType, 165, 0);
        assertEquals("36.5°C", HealthMetric.TEMPERATURE.format(temp[2] & 0xFF));
        assertTrue(RingProtocol.isValid(temp));
        assertEquals(Collections.emptyList(), Collections.emptyList());
    }
}
