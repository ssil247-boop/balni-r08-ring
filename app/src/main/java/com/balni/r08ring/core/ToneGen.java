package com.balni.r08ring.core;

/**
 * 안경 스피커로 내는 아주 짧은 확인음의 파형을 만드는 순수 계산기.
 *
 * <p>소리는 터치가 먹었는지 귀로 확인하는 유일한 단서라 <b>늦으면 쓸모가 없다</b>. 그래서 재생
 * 순간에는 아무 계산도 하지 않고, 앱이 켜질 때 미리 만들어 둔 16비트 PCM 조각을 그대로
 * {@code AudioTrack} 에 밀어 넣는다. 안드로이드에 의존하지 않으므로 파형·길이·주파수를 그대로
 * 단위 테스트한다.</p>
 *
 * <p>모든 소리는 15~35ms(차단음 55ms)로 짧고, 시작·끝에 짧은 페이드를 넣어 '틱' 잡음 없이
 * <b>톡</b> 하고 끊긴다. 두 음짜리(확정음)는 앞 음이 끝난 자리에서 바로 이어 붙인다.</p>
 */
public final class ToneGen {

    /** 안경·폰 모두 48kHz 를 그대로 쓴다(리샘플링 지연 없음). */
    public static final int SAMPLE_RATE = 48_000;
    /** 클리핑을 피하면서도 작은 안경 스피커에서 들리는 크기. */
    public static final double AMPLITUDE = 0.55;
    /** 시작·끝 페이드 길이 — 이게 없으면 파형이 뚝 끊겨 '지직' 소리가 난다. */
    private static final int FADE_MS = 3;

    /**
     * 확인음 종류. 사용자가 귀로 구분할 수 있게 주파수·길이를 서로 다르게 잡았다.
     *
     * <ul>
     *   <li>{@link #TAP} — 터치/탭이 먹었다: 짧은 '틱'</li>
     *   <li>{@link #SWIPE_UP} — 위로 스와이프: 높은 '톡'</li>
     *   <li>{@link #SWIPE_DOWN} — 아래로 스와이프: 낮은 '톡'</li>
     *   <li>{@link #CONFIRM} — 동작 실행 확정(1~4터치·홀드·콤보): 맑은 2음 '띠릭'</li>
     *   <li>{@link #BLOCKED} — 절전 모드라 막혔다: 낮고 긴 '뚜'</li>
     * </ul>
     */
    public enum Cue {
        TAP(1100, 22),
        SWIPE_UP(1350, 24),
        SWIPE_DOWN(880, 24),
        CONFIRM(980, 20, 1320, 22),
        BLOCKED(360, 55);

        private final int[] freqs;
        private final int[] ms;

        Cue(int... pairs) {
            int count = pairs.length / 2;
            freqs = new int[count];
            ms = new int[count];
            for (int i = 0; i < count; i++) {
                freqs[i] = pairs[i * 2];
                ms[i] = pairs[i * 2 + 1];
            }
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

    /** 소리 하나를 16비트 모노 PCM 으로 만든다. */
    public static short[] render(Cue cue) {
        return render(cue, SAMPLE_RATE, AMPLITUDE);
    }

    /** 테스트·다른 샘플레이트용. 보통은 {@link #render(Cue)} 를 쓴다. */
    public static short[] render(Cue cue, int sampleRate, double amplitude) {
        if (cue == null) {
            return new short[0];
        }
        int[] freqs = cue.frequencies();
        int[] lengths = cue.segmentMs();
        short[] out = new short[samples(cue.durationMs(), sampleRate)];
        int at = 0;
        for (int segment = 0; segment < freqs.length; segment++) {
            int count = samples(lengths[segment], sampleRate);
            int fade = Math.min(samples(FADE_MS, sampleRate), Math.max(1, count / 4));
            double step = 2.0 * Math.PI * freqs[segment] / sampleRate;
            for (int i = 0; i < count && at < out.length; i++, at++) {
                double envelope = 1.0;
                if (i < fade) {
                    envelope = (i + 1) / (double) fade;
                } else if (i >= count - fade) {
                    envelope = Math.max(0.0, (count - i - 1) / (double) fade);
                }
                double value = Math.sin(step * i) * amplitude * envelope;
                out[at] = (short) Math.round(value * Short.MAX_VALUE);
            }
        }
        return out;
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
                return "틱 (터치)";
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
