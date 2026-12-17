package com.balni.r08ring;

import com.balni.r08ring.core.ToneGen;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

/**
 * 터치 확인음 파형 테스트 — 길이·음높이·이어짐이 사용자가 귀로 구분할 수 있는 값인지 확인한다.
 */
public class ToneGenTest {

    /** 0을 가로지르는 횟수로 대략의 주파수를 잰다(사인파 → 초당 2회). */
    private static double frequencyOf(short[] samples, int from, int length) {
        int crossings = 0;
        for (int i = from + 1; i < from + length && i < samples.length; i++) {
            if ((samples[i - 1] < 0 && samples[i] >= 0) || (samples[i - 1] >= 0 && samples[i] < 0)) {
                crossings++;
            }
        }
        double seconds = length / (double) ToneGen.SAMPLE_RATE;
        return crossings / 2.0 / seconds;
    }

    @Test
    public void cueLengthsMatchTheRequestedTones() {
        assertEquals(1100, ToneGen.Cue.TAP.frequencies()[0]);
        assertEquals(22, ToneGen.Cue.TAP.durationMs());
        assertEquals(1350, ToneGen.Cue.SWIPE_UP.frequencies()[0]);
        assertEquals(880, ToneGen.Cue.SWIPE_DOWN.frequencies()[0]);
        assertEquals(360, ToneGen.Cue.BLOCKED.frequencies()[0]);
        assertEquals(55, ToneGen.Cue.BLOCKED.durationMs());
        // 확정음은 980Hz → 1320Hz 두 음을 이어 붙인다.
        assertEquals(2, ToneGen.Cue.CONFIRM.frequencies().length);
        assertEquals(42, ToneGen.Cue.CONFIRM.durationMs());
    }

    @Test
    public void everyCueIsShortEnoughToFeelInstant() {
        for (ToneGen.Cue cue : ToneGen.Cue.values()) {
            int[] segments = cue.segmentMs();
            for (int length : segments) {
                int max = cue == ToneGen.Cue.BLOCKED ? 60 : 35;
                assertTrue(cue + " 한 음 길이 " + length + "ms", length >= 15 && length <= max);
            }
            assertTrue(cue + " 전체 길이 " + cue.durationMs() + "ms", cue.durationMs() <= 60);
        }
    }

    @Test
    public void renderedSamplesMatchDurationAndSampleRate() {
        for (ToneGen.Cue cue : ToneGen.Cue.values()) {
            short[] pcm = ToneGen.render(cue);
            assertEquals(cue + " 샘플 수", cue.sampleCount(), pcm.length);
            assertEquals(Math.round(cue.durationMs() * ToneGen.SAMPLE_RATE / 1000.0), pcm.length, 1);
        }
    }

    @Test
    public void renderedCueStartsAndEndsSilentlySoThereIsNoClick() {
        for (ToneGen.Cue cue : ToneGen.Cue.values()) {
            short[] pcm = ToneGen.render(cue);
            assertEquals(cue + " 시작", 0, Math.abs(pcm[0]), 800);
            assertEquals(cue + " 끝", 0, Math.abs(pcm[pcm.length - 1]), 800);
        }
    }

    @Test
    public void frequenciesAreHeardAsDifferentSounds() {
        short[] up = ToneGen.render(ToneGen.Cue.SWIPE_UP);
        short[] down = ToneGen.render(ToneGen.Cue.SWIPE_DOWN);
        // 페이드를 뺀 가운데 구간에서만 잰다.
        double upHz = frequencyOf(up, up.length / 3, up.length / 3);
        double downHz = frequencyOf(down, down.length / 3, down.length / 3);
        assertEquals(1350, upHz, 120);
        assertEquals(880, downHz, 120);
        assertTrue("위·아래 스와이프 소리는 귀로 구분돼야 함", upHz > downHz + 300);
    }

    @Test
    public void confirmCueRisesFromFirstToneToSecond() {
        short[] pcm = ToneGen.render(ToneGen.Cue.CONFIRM);
        int start = ToneGen.Cue.CONFIRM.segmentStart(1);
        int firstLength = start;
        int secondLength = pcm.length - start;
        double firstHz = frequencyOf(pcm, 0, firstLength);
        double secondHz = frequencyOf(pcm, start, secondLength);
        assertEquals(980, firstHz, 140);
        assertEquals(1320, secondHz, 160);
        assertTrue("확정음은 올라가는 두 음", secondHz > firstHz + 150);
    }

    @Test
    public void amplitudeIsAudibleButDoesNotClip() {
        for (ToneGen.Cue cue : ToneGen.Cue.values()) {
            short[] pcm = ToneGen.render(cue);
            int peak = 0;
            for (short value : pcm) {
                peak = Math.max(peak, Math.abs(value));
            }
            assertTrue(cue + " 너무 작음: " + peak, peak > Short.MAX_VALUE * 0.4);
            assertTrue(cue + " 클리핑: " + peak, peak < Short.MAX_VALUE);
        }
    }

    @Test
    public void labelsTellTheUserWhatEachSoundMeans() {
        assertTrue(ToneGen.label(ToneGen.Cue.TAP).contains("틱"));
        assertTrue(ToneGen.label(ToneGen.Cue.SWIPE_UP).contains("위"));
        assertTrue(ToneGen.label(ToneGen.Cue.SWIPE_DOWN).contains("아래"));
        assertTrue(ToneGen.label(ToneGen.Cue.CONFIRM).contains("확정"));
        assertTrue(ToneGen.label(ToneGen.Cue.BLOCKED).contains("절전"));
        assertNotEquals(ToneGen.label(ToneGen.Cue.SWIPE_UP), ToneGen.label(ToneGen.Cue.SWIPE_DOWN));
    }

    @Test
    public void smallSampleRateStillProducesUsableWaveform() {
        short[] pcm = ToneGen.render(ToneGen.Cue.TAP, 8_000, 0.5);
        assertTrue(pcm.length > 0);
        assertEquals(Math.round(22 * 8_000 / 1000.0), pcm.length, 1);
    }
}
