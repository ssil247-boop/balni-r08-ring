package com.balni.r08ring;

import com.balni.r08ring.core.ExtraList;
import com.balni.r08ring.core.HoldAction;
import com.balni.r08ring.core.RingAction;
import com.balni.r08ring.core.RingSettings;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * 사용자 요청 \"기능선택사항에 하이로키드도 넣어줘\" — 1~4터치 동작과 길게 누르기 양쪽에서
 * '하이로키드 (Hi Rokid)' 를 고를 수 있고, 고른 값이 저장·복원되는지 확인한다.
 */
public class RingActionTest {

    @Test
    public void hiRokidIsInTheSelectableActionList() {
        List<String> labels = new ArrayList<>();
        Collections.addAll(labels, RingAction.labels());
        assertTrue("1~4터치 동작 목록에 하이로키드가 있어야 함: " + labels,
                labels.contains("하이로키드 (Hi Rokid)"));
        assertEquals(RingAction.HI_ROKID, RingAction.fromId("hi_rokid", RingAction.NONE));
        assertEquals("hi_rokid", RingAction.HI_ROKID.id);
    }

    @Test
    public void hiRokidCanBeAssignedToATap() {
        RingSettings settings = RingSettings.defaults();
        settings.setAction(2, RingAction.HI_ROKID);
        assertEquals(RingAction.HI_ROKID, settings.actionFor(2));
        // 메인 화면 2터치 줄에 그대로 보인다.
        assertEquals("하이로키드 (Hi Rokid)",
                settings.slotLabels(Collections.<String, String>emptyMap())[1]);
        // 하이로키드는 앱 실행이 아니므로 실행 패키지는 없다.
        assertEquals(null, settings.launchPackageFor(2));
    }

    @Test
    public void hiRokidSurvivesSaveAndRestore() {
        RingSettings settings = RingSettings.defaults();
        settings.setAction(3, RingAction.HI_ROKID);
        Map<String, String> saved = settings.toMap();
        RingSettings restored = RingSettings.fromMap(saved);
        assertEquals(RingAction.HI_ROKID, restored.actionFor(3));
    }

    @Test
    public void hiRokidIsSelectedByItsOwnIdNotByPosition() {
        // 목록 순서가 바뀌어도 저장된 값이 다른 동작으로 둔갑하지 않는다.
        assertEquals(RingAction.HI_ROKID, RingAction.fromId("hi_rokid", RingAction.SELECT));
        assertFalse(RingAction.fromId("hi_rokid", RingAction.SELECT) == RingAction.SELECT);
    }

    @Test
    public void hiRokidIsAvailableForLongPress() {
        assertEquals(HoldAction.HI_ROKID, HoldAction.fromId("hi_rokid", HoldAction.NONE));
        List<String> labels = new ArrayList<>();
        Collections.addAll(labels, HoldAction.labels());
        assertTrue("길게 누르기 목록에 하이로키드가 있어야 함: " + labels,
                labels.contains("하이로키드 (Hi Rokid)"));
        assertEquals("하이로키드", ExtraList.shortHold(HoldAction.HI_ROKID));
    }

    @Test
    public void holdCycleReachesHiRokid() {
        RingSettings settings = RingSettings.defaults();
        for (int i = 0; i < HoldAction.values().length; i++) {
            if (settings.holdAction() == HoldAction.HI_ROKID) {
                return;
            }
            settings.cycleHoldAction();
        }
        assertEquals("길게 누르기 순환에서 하이로키드에 닿아야 함", HoldAction.HI_ROKID, settings.holdAction());
    }

    @Test
    public void holdHiRokidSurvivesSaveAndRestore() {
        RingSettings settings = RingSettings.defaults();
        while (settings.holdAction() != HoldAction.HI_ROKID) {
            settings.cycleHoldAction();
        }
        RingSettings restored = RingSettings.fromMap(settings.toMap());
        assertEquals(HoldAction.HI_ROKID, restored.holdAction());
    }

    /** 사용자 요청 "피클앱을 음성으로 실행시키는것 추가" — 하이 로키드 대신 피클을 부른다. */
    @Test
    public void pickleAiIsInTheSelectableActionList() {
        List<String> labels = new ArrayList<>();
        Collections.addAll(labels, RingAction.labels());
        assertTrue("1~4터치 동작 목록에 피클(음성 질문)이 있어야 함: " + labels,
                labels.contains("피클 (음성 질문)"));
        assertEquals(RingAction.PICKLE_AI, RingAction.fromId("pickle_ai", RingAction.NONE));
        assertEquals("pickle_ai", RingAction.PICKLE_AI.id);
    }

    @Test
    public void pickleAiCanBeAssignedToATap() {
        RingSettings settings = RingSettings.defaults();
        settings.setAction(1, RingAction.PICKLE_AI);
        assertEquals(RingAction.PICKLE_AI, settings.actionFor(1));
        assertEquals("피클 (음성 질문)",
                settings.slotLabels(Collections.<String, String>emptyMap())[0]);
        assertEquals(null, settings.launchPackageFor(1));

        RingSettings restored = RingSettings.fromMap(settings.toMap());
        assertEquals(RingAction.PICKLE_AI, restored.actionFor(1));
    }

    @Test
    public void pickleAiIsAvailableForLongPress() {
        assertEquals(HoldAction.PICKLE_AI, HoldAction.fromId("pickle_ai", HoldAction.NONE));
        List<String> labels = new ArrayList<>();
        Collections.addAll(labels, HoldAction.labels());
        assertTrue("길게 누르기 목록에 피클(음성 질문)이 있어야 함: " + labels,
                labels.contains("피클 (음성 질문)"));
        assertEquals("피클", ExtraList.shortHold(HoldAction.PICKLE_AI));

        RingSettings settings = RingSettings.defaults();
        for (int i = 0; i < HoldAction.values().length; i++) {
            if (settings.holdAction() == HoldAction.PICKLE_AI) {
                return;
            }
            settings.cycleHoldAction();
        }
        assertEquals("길게 누르기 순환에서 피클에 닿아야 함", HoldAction.PICKLE_AI, settings.holdAction());
    }
}
