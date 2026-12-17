package com.balni.r08ring.core;

/**
 * 안경 스피커로 내는 아주 짧은 확인음의 파형을 만드는 순수 계산기.
 *
 * <p>소리는 터치가 먹었는지 귀로 확인하는 유일한 단서라 <b>늦으면 쓸모가 없다</b>. 그래서 재생
 * 순간에는 아무 계산도 하지 않고, 앱이 켜질 때 미리 만들어 둔 16비트 PCM 조각을 그대로
 * {@code AudioTrack} 에 밀어 넣는다. 안드로이드에 의존하지 않으므로 파형·길이·주파수를 그대로
 * 단위 테스트한다.</p>
 *
 * <p><b>1.6 — 부드러운 소리로 전면 교체.</b> 사용자 요청 "터치음도 좀 더 부드럽게해" 에 따라
 * 1100~1350Hz 의 날카로운 고음을 버리고 <b>저·중음 물방울/마림바 톤</b>으로 바꿨습니다.</p>
 * <ul>
 *   <li>{@link #TAP} 580Hz·28ms·진폭 0.24 — 부드러운 '톡'</li>
 *   <li>{@link #SWIPE_UP} 660Hz·24ms·0.22 / {@link #SWIPE_DOWN} 480Hz·24ms·0.22</li>
 *   <li>{@link #CONFIRM} 520Hz→660Hz 두 음·총 52ms·0.25</li>
 *   <li>{@link #BLOCKED} 260Hz·45ms·0.20 — 낮고 긴 '뚜'</li>
 * </ul>
 *
 * <p>째지는 소리('지지직')는 세 가지를 함께 없앴습니다 — ① 고조파가 섞인 파형 대신 <b>순수
 * 사인파</b>, ② 진폭을 0.55 → 0.20~0.25 로 낮춰 작은 스피커에서 클리핑되지 않게, ③ 시작·끝에
 * <b>8ms 이상의 raised-cosine(코사인) 페이드</b>. 예전 3ms 선형 페이드는 파형의 기울기가 갑자기
 * 꺾여 딱딱한 '틱'이 들렸습니다. 코사인 페이드는 양 끝의 기울기가 0 이라 소리가 저절로
 * 떠오르고 사라집니다.</p>
 */
public final class ToneGen {

    /** 안경·폰 모두 48kHz 를 그대로 쓴다(리샘플링 지연 없음). */
    public static final int SAMPLE_RATE = 48_000;
    /** 가장 센 소리(확정음)의 진폭 — 작은 안경 스피커에서도 클리핑되지 않는 값. */
    public static final double MAX_AMPLITUDE = 0.25;
    /**
     * 시작·끝 페이드 길이(ms). 이게 없으면 파형이 뚝 끊겨 '지직' 소리가 난다.
     * 1.6 에서 3ms → 8ms, 선형 → 코사인(raised-cosine)으로 바꿔 딱딱한 '틱'을 없앴다.
     */
    public static final int FADE_MS = 8;

    /**
     * 확인음 종류. 사용자가 귀로 구분할 수 있게 음높이·길이·세기를 서로 다르게 잡았다.
     *
     * <ul>
     *   <li>{@link #TAP} — 터치/탭이 먹었다: 부드러운 '톡'</li>
     *   <li>{@link #SWIPE_UP} — 위로 스와이프: 조금 높은 '톡'</li>
     *   <li>{@link #SWIPE_DOWN} — 아래로 스와이프: 낮은 '톡'</li>
     *   <li>{@link #CONFIRM} — 동작 실행 확정(1~4터치·홀드·콤보): 올라가는 2음 '띠릭'</li>
     *   <li>{@link #BLOCKED} — 절전 모드라 막혔다: 낮고 긴 '뚜'</li>
     * </ul>
     */
    public enum Cue {
        TAP(0.24, 580, 28),
        SWIPE_UP(0.22, 660, 24),
        SWIPE_DOWN(0.22, 480, 24),
        CONFIRM(0.25, 520, 24, 660, 28),
        BLOCKED(0.20, 260, 45);

        private final double amplitude;
        private final int[] freqs;
        private final int[] ms;

        Cue(double amplitude, int... pairs) {
            int count = pairs.length / 2;
            this.amplitude = amplitude;
            freqs = new int[count];
            ms = new int[count];
            for (int i = 0; i < count; i++) {
                freqs[i] = pairs[i * 2];
                ms[i] = pairs[i * 2 + 1];
            }
        }

        /** 이 소리의 진폭(0~1). 예전 0.55 의 절반 이하로 낮춰 부드럽게 들린다. */
        public double amplitude() {
            return amplitude;
        }

        /** 이 소리를 이루는 음들의 길이 합(ms). */
        public int durationMs() {
            int total = 0;
            for (int value : ms) {
                total += value;
            }
            return total;
        }

        public int[] frequencies() {
            return freqs.clone();
        }

        public int[] segmentMs() {
            return ms.clone();
        }

        /** 첫 음의 시작 샘플 위치(두 번째 음부터 0 이 아님). */
        public int segmentStart(int index) {
            int start = 0;
            for (int i = 0; i < index && i < ms.length; i++) {
                start += samples(ms[i], SAMPLE_RATE);
            }
            return start;
        }

        public int sampleCount() {
            return samples(durationMs(), SAMPLE_RATE);
        }
    }

    private ToneGen() {
    }

    /** 소리 하나를 16비트 모노 PCM 으로 만든다(소리마다 정해진 진폭). */
    public static short[] render(Cue cue) {
        return cue == null ? new short[0] : render(cue, SAMPLE_RATE, cue.amplitude());
    }

    /** 테스트·다른 샘플레이트용. 보통은 {@link #render(Cue)} 를 쓴다. */
    public static short[] render(Cue cue, int sampleRate, double amplitude) {
        if (cue == null) {
            return new short[0];
        }
        int[] freqs = cue.frequencies();
        int[] lengths = cue.segmentMs();
        double safeAmplitude = Math.max(0.0, Math.min(MAX_AMPLITUDE * 2.0, amplitude));
        short[] out = new short[samples(cue.durationMs(), sampleRate)];
        int at = 0;
        for (int segment = 0; segment < freqs.length; segment++) {
            int count = samples(lengths[segment], sampleRate);
            int fade = fadeSamples(sampleRate, count);
            double step = 2.0 * Math.PI * freqs[segment] / sampleRate;
            for (int i = 0; i < count && at < out.length; i++, at++) {
                double envelope = raisedCosine(i, count, fade);
                double value = Math.sin(step * i) * safeAmplitude * envelope;
                out[at] = (short) Math.round(value * Short.MAX_VALUE);
            }
        }
        return out;
    }

    /** 이 소리 길이에 맞는 페이드 샘플 수 — 8ms 를 넘지 않고, 음의 1/3 을 넘지 않는다. */
    public static int fadeSamples(int sampleRate, int segmentSamples) {
        return Math.min(samples(FADE_MS, sampleRate), Math.max(1, segmentSamples / 3));
    }

    /**
     * raised-cosine 페이드 포락선. 시작은 0 에서 부드럽게 올라오고, 끝은 0 으로 부드럽게 내려간다.
     * 양끝의 기울기가 0 이라 파형이 꺾이지 않는다(딱딱한 '틱'·'지직' 없음).
     */
    private static double raisedCosine(int index, int count, int fade) {
        if (index < fade) {
            double t = index / (double) fade;
            return 0.5 * (1.0 - Math.cos(Math.PI * t));
        }
        int fromEnd = count - 1 - index;
        if (fromEnd < fade) {
            double t = fromEnd / (double) fade;
            return 0.5 * (1.0 - Math.cos(Math.PI * t));
        }
        return 1.0;
    }

    /** ms 를 샘플 개수로. 반올림해서 소리 길이가 1샘플도 어긋나지 않게 한다. */
    private static int samples(int ms, int sampleRate) {
        return Math.max(1, (int) Math.round(ms * sampleRate / 1000.0));
    }

    /**
     * 이 소리가 사용자에게 '들리는' 한 줄 이름. 부가기능 화면·기기 확인 목록에서 쓴다.
     */
    public static String label(Cue cue) {
        switch (cue) {
            case TAP:
                return "톡 (터치)";
            case SWIPE_UP:
                return "톡↑ (위로)";
            case SWIPE_DOWN:
                return "톡↓ (아래로)";
            case CONFIRM:
                return "띠릭 (확정)";
            case BLOCKED:
            default:
                return "뚜 (절전 차단)";
        }
    }
}
