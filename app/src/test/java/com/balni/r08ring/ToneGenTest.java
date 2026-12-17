package com.balni.r08ring;

import com.balni.r08ring.core.ToneGen;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

/**
 * 터치 확인음 파형 테스트 — 길이·음높이·세기·페이드가 사용자가 귀로 구분할 수 있는 값인지 확인한다.
 *
 * <p>1.6 — 1100~1350Hz 의 날카로운 고음을 버리고 저·중음(260~660Hz)으로 바꾸고, 진폭을
 * 0.55 → 0.20~0.25 로 낮추고, 페이드를 3ms 선형 → 8ms 코사인으로 바꿨다("터치음도 좀 더 부드럽게해").</p>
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

    @Test
    public void cueFrequenciesAndLengthsAreTheSmoothOnes() {
        assertEquals(580, ToneGen.Cue.TAP.frequencies()[0]);
        assertEquals(28, ToneGen.Cue.TAP.durationMs());
        assertEquals(660, ToneGen.Cue.SWIPE_UP.frequencies()[0]);
        assertEquals(24, ToneGen.Cue.SWIPE_UP.durationMs());
        assertEquals(480, ToneGen.Cue.SWIPE_DOWN.frequencies()[0]);
        assertEquals(24, ToneGen.Cue.SWIPE_DOWN.durationMs());
        assertEquals(260, ToneGen.Cue.BLOCKED.frequencies()[0]);
        assertEquals(45, ToneGen.Cue.BLOCKED.durationMs());
        // 확정음은 520Hz → 660Hz 두 음을 이어 붙인다(총 52ms).
        assertEquals(2, ToneGen.Cue.CONFIRM.frequencies().length);
        assertEquals(520, ToneGen.Cue.CONFIRM.frequencies()[0]);
        assertEquals(660, ToneGen.Cue.CONFIRM.frequencies()[1]);
        assertEquals(52, ToneGen.Cue.CONFIRM.durationMs());
        assertEquals(2, ToneGen.Cue.CONFIRM.segmentMs().length);
    }

    @Test
    public void amplitudesAreGentleAndDistinct() {
        assertEquals(0.24, ToneGen.Cue.TAP.amplitude(), 0.0001);
        assertEquals(0.22, ToneGen.Cue.SWIPE_UP.amplitude(), 0.0001);
        assertEquals(0.22, ToneGen.Cue.SWIPE_DOWN.amplitude(), 0.0001);
        assertEquals(0.25, ToneGen.Cue.CONFIRM.amplitude(), 0.0001);
        assertEquals(0.20, ToneGen.Cue.BLOCKED.amplitude(), 0.0001);
        assertEquals(0.25, ToneGen.MAX_AMPLITUDE, 0.0001);
        for (ToneGen.Cue cue : ToneGen.Cue.values()) {
            assertTrue(cue + " 진폭이 예전(0.55)보다 커서는 안 됨", cue.amplitude() <= 0.25);
            assertTrue(cue + " 진폭이 0.2 이상이어야 들림", cue.amplitude() >= 0.2);
        }
    }

    @Test
    public void everyCueIsShortEnoughToFeelInstant() {
        for (ToneGen.Cue cue : ToneGen.Cue.values()) {
            int[] segments = cue.segmentMs();
            for (int length : segments) {
                int max = cue == ToneGen.Cue.BLOCKED ? 45 : 28;
                assertTrue(cue + " 한 음 길이 " + length + "ms", length >= 15 && length <= max);
            }
            assertTrue(cue + " 전체 길이 " + cue.durationMs() + "ms", cue.durationMs() <= 52);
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

    /** 예전 3ms 선형 페이드는 첫 샘플이 이미 크게 튀었다 — 1.6 은 정확히 0 에서 시작·종료. */
    @Test
    public void waveStartsAndEndsAtZeroSoThereIsNoClick() {
        for (ToneGen.Cue cue : ToneGen.Cue.values()) {
            short[] pcm = ToneGen.render(cue);
            assertEquals(cue + " 첫 샘플", 0, Math.abs(pcm[0]));
            assertEquals(cue + " 마지막 샘플", 0, Math.abs(pcm[pcm.length - 1]));
        }
    }

    /** 8ms 이상 코사인 페이드 — 8ms 앞쪽은 들리지 않을 만큼 조용하고, 가운데는 가득 찬다. */
    @Test
    public void fadeIsAtLeastEightMillisecondsAndCosineShaped() {
        int fade = ToneGen.fadeSamples(ToneGen.SAMPLE_RATE, ToneGen.Cue.TAP.sampleCount());
        assertEquals("TAP 페이드 = 8ms", Math.round(ToneGen.FADE_MS * ToneGen.SAMPLE_RATE / 1000.0), fade);
        assertTrue(ToneGen.FADE_MS >= 8);
        short[] pcm = ToneGen.render(ToneGen.Cue.TAP);
        int plateau = peakOf(pcm, fade, pcm.length - 2 * fade);
        int quarter = fade / 4;
        int firstQuarter = peakOf(pcm, 0, quarter);
        int secondQuarter = peakOf(pcm, quarter, quarter);
        int thirdQuarter = peakOf(pcm, 2 * quarter, quarter);
        // 코사인 포락선: t=0.25 → 0.15, t=0.5 → 0.5, t=0.75 → 0.85.
        assertTrue("페이드 첫 2ms 가 너무 큼: " + firstQuarter + " / " + plateau,
                firstQuarter <= plateau * 0.25);
        assertTrue("페이드 중간(2~4ms)이 코사인 값과 다름: " + secondQuarter,
                secondQuarter >= plateau * 0.35 && secondQuarter <= plateau * 0.65);
        assertTrue("페이드 4~6ms 가 코사인 값과 다름: " + thirdQuarter,
                thirdQuarter >= plateau * 0.7 && thirdQuarter <= plateau);
        // 가운데(포락선 1.0)는 진폭 그대로.
        int expected = (int) Math.round(ToneGen.Cue.TAP.amplitude() * Short.MAX_VALUE);
        assertEquals("가운데 진폭", expected, plateau, Math.max(2, expected / 50));
    }

    /** 코사인 페이드라 시작 구간이 단조 증가해야 한다(선형이어도 단조지만 기울기가 다르다). */
    @Test
    public void fadeRisesMonotonicallyWithoutSteps() {
        short[] pcm = ToneGen.render(ToneGen.Cue.SWIPE_UP);
        int fade = ToneGen.fadeSamples(ToneGen.SAMPLE_RATE, ToneGen.Cue.SWIPE_UP.sampleCount());
        int previousPeak = 0;
        int window = Math.max(1, fade / 4);
        for (int from = 0; from + window <= fade; from += window) {
            int peak = peakOf(pcm, from, window);
            assertTrue("페이드가 커져야 함(" + from + ")", peak >= previousPeak - 1);
            previousPeak = peak;
        }
    }

    @Test
    public void frequenciesAreHeardAsDifferentSounds() {
        short[] up = ToneGen.render(ToneGen.Cue.SWIPE_UP);
        short[] down = ToneGen.render(ToneGen.Cue.SWIPE_DOWN);
        // 페이드를 뺀 가운데 구간에서만 잰다.
        double upHz = frequencyOf(up, up.length / 3, up.length / 3);
        double downHz = frequencyOf(down, down.length / 3, down.length / 3);
        assertEquals(660, upHz, 60);
        assertEquals(480, downHz, 60);
        assertTrue("위·아래 스와이프 소리는 귀로 구분돼야 함", upHz > downHz + 120);
    }

    @Test
    public void confirmCueRisesFromFirstToneToSecond() {
        short[] pcm = ToneGen.render(ToneGen.Cue.CONFIRM);
        int start = ToneGen.Cue.CONFIRM.segmentStart(1);
        double firstHz = frequencyOf(pcm, 0, start);
        double secondHz = frequencyOf(pcm, start, pcm.length - start);
        assertEquals(520, firstHz, 60);
        assertEquals(660, secondHz, 60);
        assertTrue("확정음은 올라가는 두 음", secondHz > firstHz + 80);
    }

    /** 순수 사인파인지 — 피크/RMS 가 √2 에서 크게 벗어나면 고조파·클리핑이 섞인 것이다. */
    @Test
    public void waveformIsAPureSineWithoutClipping() {
        for (ToneGen.Cue cue : ToneGen.Cue.values()) {
            short[] pcm = ToneGen.render(cue);
            int peak = peakOf(pcm, 0, pcm.length);
            double rms = rmsOf(pcm);
            double crest = peak / rms;
            // 순수 사인은 1.41, 양끝 8ms 페이드가 들어가면 1.6~1.9 (고조파·클리핑이면 2 이상).
            assertTrue(cue + " 피크/RMS=" + crest + " (페이드 포함 1.4~2.0)",
                    crest > 1.4 && crest < 2.0);
            assertTrue(cue + " 클리핑: " + peak, peak < Short.MAX_VALUE * 0.3);
            assertEquals(cue + " 피크는 진폭 그대로", cue.amplitude() * Short.MAX_VALUE, peak,
                    cue.amplitude() * Short.MAX_VALUE * 0.06);
            double ratio = rms / (cue.amplitude() * Short.MAX_VALUE);
            // 페이드가 에너지를 덜어 내 순수 사인(0.707)보다 낮다 — 0.5~0.7.
            assertTrue(cue + " RMS 비율 " + ratio, ratio > 0.5 && ratio < 0.7);
        }
    }

    @Test
    public void labelsTellTheUserWhatEachSoundMeans() {
        assertTrue(ToneGen.label(ToneGen.Cue.TAP).contains("톡"));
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
        assertEquals(Math.round(28 * 8_000 / 1000.0), pcm.length, 1);
    }

    @Test
    public void explicitAmplitudeIsClampedSoItCannotClip() {
        short[] loud = ToneGen.render(ToneGen.Cue.TAP, ToneGen.SAMPLE_RATE, 5.0);
        int peak = peakOf(loud, 0, loud.length);
        assertTrue("진폭을 크게 줘도 클리핑하지 않음", peak < Short.MAX_VALUE);
    }
}
