package com.balni.r08ring.audio;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.media.ToneGenerator;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.util.Log;

import com.balni.r08ring.core.ToneGen;

/**
 * 반지 터치가 먹었는지 귀로 알려 주는 초단시간 확인음 재생기.
 *
 * <p>1.6 에서 소리를 <b>부드러운 저·중음 물방울/마림바 톤</b>(580/660/480/520→660/260Hz,
 * 진폭 0.20~0.25)으로 바꿨습니다. 파형은 {@link ToneGen} 이 코사인 페이드를 넣어 만들고,
 * 이 클래스는 그 PCM 을 그대로 재생합니다.</p>
 *
 * <p>지연이 생기면 "터치가 먹었나?" 를 확인하려고 다시 누르게 되므로, 재생 경로에 아무 준비도
 * 남기지 않았다.</p>
 * <ol>
 *   <li>파형은 앱이 처음 소리를 낼 때 한 번만 계산해 16비트 PCM 으로 메모리에 둔다({@link ToneGen}).</li>
 *   <li>종류마다 {@code AudioTrack}(MODE_STATIC) 하나를 만들어 PCM 을 미리 채워 둔다.
 *       재생은 {@code stop() → reloadStaticData() → play()} 뿐이라 버퍼 쓰기가 없다.</li>
 *   <li>AudioTrack 을 만들 수 없는 기기(오디오 정책·드라이버 문제)에서는 {@link ToneGenerator} 로
 *       같은 뜻의 시스템 음을 대신 낸다 — 소리가 아예 안 나는 일은 없게.</li>
 * </ol>
 *
 * <p>{@code USAGE_MEDIA} 로 내보내는 이유: 안경은 블루투스(A2DP) 스피커로 붙어 있어서, 미디어
 * 사용으로 내야 안경 쪽으로 소리가 간다. 안내음 전용 사용(USAGE_ASSISTANCE_SONIFICATION)은
 * 폰 스피커로 남는 기기가 있다.</p>
 *
 * <p>재생은 전용 백그라운드 스레드에서 한다. 접근성 서비스의 메인 스레드는 키 입력을 처리하는
 * 중이라, 오디오 준비로 입력이 늦어지면 안 된다.</p>
 */
public final class RingSound {

    private static final String TAG = "BalniRingSound";

    private static volatile RingSound instance;

    public static RingSound get(Context context) {
        RingSound local = instance;
        if (local == null) {
            synchronized (RingSound.class) {
                local = instance;
                if (local == null) {
                    local = new RingSound(context.getApplicationContext());
                    instance = local;
                }
            }
        }
        return local;
    }

    private final Context context;
    private final ToneGen.Cue[] cues = ToneGen.Cue.values();
    private final AudioTrack[] tracks = new AudioTrack[ToneGen.Cue.values().length];
    /** 그 소리는 AudioTrack 으로 만들 수 없었다 — 다시 시도하지 않고 시스템 음으로 대신한다. */
    private final boolean[] failed = new boolean[ToneGen.Cue.values().length];

    private HandlerThread thread;
    private Handler handler;
    private ToneGenerator fallback;
    /** 사용자가 고른 확인음 크기(0~100). 새로 만드는 AudioTrack 에도 이 값을 바로 적용한다. */
    private volatile int volumePercent = 100;

    private RingSound(Context context) {
        this.context = context;
    }

    /**
     * 처음 소리를 내기 전에 미리 만들어 둔다(앱 시작 시 한 번). 없어도 첫 재생 때 만들어지지만,
     * 그 순간만큼 소리가 늦는다.
     */
    public void preload() {
        run(() -> {
            for (ToneGen.Cue cue : cues) {
                track(cue);
            }
        });
    }

    /** 확인음 하나를 낸다. 꺼져 있는지는 부르는 쪽이 설정({@code soundFeedback})으로 판단한다. */
    public void play(ToneGen.Cue cue) {
        if (cue == null) {
            return;
        }
        run(() -> playNow(cue));
    }

    /** 설정 화면에서 켜고 끌 때 한 번 들려주는 용도. */
    public void preview() {
        play(ToneGen.Cue.CONFIRM);
    }

    /** 앱이 완전히 끝날 때만 부른다(보통은 앱 수명 동안 살려 둔다). */
    public void release() {
        run(() -> {
            for (int i = 0; i < tracks.length; i++) {
                releaseTrack(i);
            }
            if (fallback != null) {
                try {
                    fallback.release();
                } catch (RuntimeException ignored) {
                    // 이미 해제됨
                }
                fallback = null;
            }
        });
    }

    // ------------------------------------------------------------ 재생

    private void playNow(ToneGen.Cue cue) {
        AudioTrack track = track(cue);
        if (track != null) {
            try {
                // MODE_STATIC 버퍼를 그대로 다시 재생한다 — 쓰기 없이 즉시 시작.
                track.stop();
                track.reloadStaticData();
                track.play();
                return;
            } catch (IllegalStateException | UnsupportedOperationException exception) {
                Log.w(TAG, "확인음 재생 실패 — 시스템 음으로 대체", exception);
                releaseTrack(cue.ordinal());
            }
        }
        playFallback(cue);
    }

    /** 이 소리 전용 AudioTrack. 처음 한 번 만들어 캐시한다(만들 수 없으면 null). */
    private AudioTrack track(ToneGen.Cue cue) {
        int index = cue.ordinal();
        AudioTrack existing = tracks[index];
        if (existing != null) {
            return existing;
        }
        if (failed[index]) {
            return null;
        }
        short[] pcm = ToneGen.render(cue);
        if (pcm.length == 0) {
            return null;
        }
        AudioTrack created = null;
        try {
            int dataBytes = pcm.length * 2;
            // MODE_STATIC 은 버퍼 크기가 최소 버퍼보다 작으면 만들지 못하는 기기가 있다.
            // 모자라면 늘려 잡는다(뒤쪽은 짧은 무음).
            int minBytes = AudioTrack.getMinBufferSize(ToneGen.SAMPLE_RATE,
                    AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT);
            int bufferBytes = minBytes > dataBytes ? minBytes : dataBytes;
            AudioAttributes attributes = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build();
            AudioFormat format = new AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(ToneGen.SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build();
            created = new AudioTrack.Builder()
                    .setAudioAttributes(attributes)
                    .setAudioFormat(format)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .setBufferSizeInBytes(bufferBytes)
                    .build();
            // 파형 자체의 진폭(0.20~0.25)에 사용자가 고른 크기를 한 번 더 곱한다.
            // 예전에는 setVolume 을 먼저 불러도 나중에 만든 트랙에 반영되지 않았다.
            try {
                created.setVolume(volumePercent / 100f);
            } catch (RuntimeException ignored) {
                // 볼륨 조절을 지원하지 않는 기기
            }
            int written = created.write(pcm, 0, pcm.length);
            if (written <= 0) {
                throw new IllegalStateException("AudioTrack write=" + written);
            }
        } catch (RuntimeException exception) {
            Log.w(TAG, "AudioTrack 준비 실패 — 시스템 음으로 대체", exception);
            failed[index] = true;
            if (created != null) {
                try {
                    created.release();
                } catch (RuntimeException ignored) {
                    // 이미 해제됨
                }
            }
            return null;
        }
        tracks[index] = created;
        return created;
    }

    private void releaseTrack(int index) {
        AudioTrack track = tracks[index];
        tracks[index] = null;
        if (track == null) {
            return;
        }
        try {
            track.stop();
            track.release();
        } catch (RuntimeException ignored) {
            // 이미 해제됨
        }
    }

    /**
     * AudioTrack 을 못 쓰는 기기용 대체음. 주파수는 다르지만 뜻(짧은 틱 / 위 / 아래 / 확정 /
     * 차단)은 시스템 음 종류로 구분된다.
     */
    private void playFallback(ToneGen.Cue cue) {
        try {
            if (fallback == null) {
                // 1.6 — 대체음도 부드럽게. 시스템 음은 진폭을 낮출 수 없어 볼륨을 80 → 60 으로 낮춘다.
                fallback = new ToneGenerator(AudioManager.STREAM_MUSIC, 60);
            }
            int tone;
            switch (cue) {
                case SWIPE_UP:
                    tone = ToneGenerator.TONE_PROP_ACK;
                    break;
                case SWIPE_DOWN:
                    tone = ToneGenerator.TONE_PROP_BEEP2;
                    break;
                case CONFIRM:
                    tone = ToneGenerator.TONE_PROP_PROMPT;
                    break;
                case BLOCKED:
                    tone = ToneGenerator.TONE_PROP_NACK;
                    break;
                case TAP:
                default:
                    tone = ToneGenerator.TONE_PROP_BEEP;
                    break;
            }
            fallback.startTone(tone, Math.max(15, cue.durationMs()));
        } catch (RuntimeException exception) {
            Log.w(TAG, "확인음도 시스템 음도 낼 수 없음", exception);
        }
    }

    // ------------------------------------------------------------ 스레드

    private void run(Runnable action) {
        try {
            handler().post(action);
        } catch (RuntimeException exception) {
            Log.w(TAG, "확인음 스레드를 쓸 수 없음", exception);
        }
    }

    private synchronized Handler handler() {
        if (handler != null) {
            return handler;
        }
        thread = new HandlerThread("balni-ring-sound");
        thread.start();
        handler = new Handler(thread.getLooper());
        return handler;
    }

    /** 테스트/디버그에서 스레드가 살아 있는지 확인할 때. */
    public boolean isReady() {
        Looper looper = handler == null ? null : handler.getLooper();
        return looper != null && looper.getThread().isAlive();
    }

    /** 소리 크기(0~100). 폰의 미디어 볼륨을 따른다. */
    public void setVolume(int percent) {
        volumePercent = Math.max(0, Math.min(100, percent));
        run(() -> {
            int clamped = volumePercent;
            for (int i = 0; i < tracks.length; i++) {
                AudioTrack track = tracks[i];
                if (track != null) {
                    try {
                        track.setVolume(clamped / 100f);
                    } catch (RuntimeException ignored) {
                        // 볼륨 조절을 지원하지 않는 기기
                    }
                }
            }
        });
    }

    /** 폰/안경의 미디어 볼륨이 0인지 — 소리가 안 들릴 때 안내에 쓰려고 남겨 둔다. */
    public boolean isMediaMuted() {
        AudioManager manager = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
        return manager != null && manager.getStreamVolume(AudioManager.STREAM_MUSIC) == 0;
    }
}
