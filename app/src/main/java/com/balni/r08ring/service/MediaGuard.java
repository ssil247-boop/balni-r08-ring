package com.balni.r08ring.service;

import android.content.Context;
import android.content.Intent;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.Looper;
import android.os.Parcelable;
import android.view.KeyEvent;

/**
 * 반지의 미디어 키가 폰(블루투스 오디오 수신기·음악 앱)으로 새지 않게 막는 가드.
 *
 * <p>화면이 꺼져 있으면 안드로이드는 미디어 키를 "마지막으로 소리 낸 앱"의 미디어 세션으로
 * 먼저 보낸다. 그래서 짧은 무음 재생으로 그 자리를 차지한 뒤, 세션 콜백에서 반지 키를
 * 소비한다. 접근성 키 필터가 켜져 있으면 화면이 켜진 동안은 그쪽에서 먼저 소비된다.</p>
 *
 * <p><b>1.7 수정</b> — 예전에는 {@link MediaSession.Callback#onMediaButtonEvent} 가 반지 키를
 * <b>그냥 삼켰습니다</b>({@code return enabled;}). 그래서 앱 밖(홈·다른 앱·화면 꺼짐)에서는
 * 반지가 아무 동작도 하지 않고 소리도 나지 않았습니다. 이제 받은 {@link KeyEvent} 를 꺼내
 * {@link Listener}(접근성 서비스)로 넘겨 실제 제스처로 잇고, 넘길 곳이 없을 때만 예전처럼
 * 삼킵니다.</p>
 *
 * <p>또한 미디어 세션이 <b>미디어 버튼을 받을 수 있는 세션</b>으로 보이도록 재생 상태에
 * PLAY·PAUSE·PLAY_PAUSE·NEXT·PREVIOUS 액션을 명시했습니다. 액션이 비어 있으면 안드로이드가
 * 반지 키를 우리 세션이 아니라 다른 앱으로 보낼 수 있습니다.</p>
 */
public final class MediaGuard {

    /** 미디어 세션으로 들어온 반지 키를 접근성 서비스로 넘기는 통로. */
    public interface Listener {
        /**
         * @param event 미디어 버튼에 실려 온 키(없을 수 있음)
         * @return {@code true} 면 우리가 이 키를 가져간다(음악·곡 넘김으로 새지 않는다),
         *         {@code false} 면 시스템에 그대로 넘긴다.
         */
        boolean onMediaKey(KeyEvent event);
    }

    /** 재생 상태에 실어 둘 동작 — 이게 있어야 안드로이드가 미디어 버튼을 우리 세션으로 보낸다. */
    private static final long ACTIONS = PlaybackState.ACTION_PLAY
            | PlaybackState.ACTION_PAUSE
            | PlaybackState.ACTION_PLAY_PAUSE
            | PlaybackState.ACTION_SKIP_TO_NEXT
            | PlaybackState.ACTION_SKIP_TO_PREVIOUS
            | PlaybackState.ACTION_STOP;

    private static final int SAMPLE_RATE = 8000;
    private static final int FRAMES = 480;

    private final Context context;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Listener listener;
    private MediaSession session;
    private boolean enabled = true;

    public MediaGuard(Context context, Listener listener) {
        this.context = context.getApplicationContext();
        this.listener = listener;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
        if (enabled) {
            claim();
        } else {
            handler.removeCallbacksAndMessages(null);
            if (session != null) {
                session.setActive(false);
            }
        }
    }

    private void claim() {
        if (session == null) {
            session = new MediaSession(context, "balni-r08-ring-guard");
            session.setCallback(new MediaSession.Callback() {
                @Override
                public boolean onMediaButtonEvent(Intent mediaButtonIntent) {
                    // 1.7 — 반지 키를 여기서 끝내지 않고 접근성 서비스로 넘긴다.
                    return relay(mediaButtonIntent);
                }
            });
            session.setPlaybackState(new PlaybackState.Builder()
                    .setActions(ACTIONS)
                    .setState(PlaybackState.STATE_PAUSED, PlaybackState.PLAYBACK_POSITION_UNKNOWN, 1f)
                    .build());
        }
        session.setActive(true);
        playSilence();
    }

    /**
     * 미디어 버튼 인텐트에서 {@link KeyEvent} 를 꺼내 리스너에게 넘긴다.
     *
     * @return {@code true} 면 이 키를 우리가 가져간다(음악이 재생되지 않는다)
     */
    private boolean relay(Intent mediaButtonIntent) {
        if (!enabled) {
            return false;
        }
        KeyEvent event = keyEventOf(mediaButtonIntent);
        if (event == null || listener == null) {
            // 키가 실려 오지 않았거나 넘길 곳이 없다 — 예전처럼 삼켜서 곡 넘김으로 새지 않게 한다.
            return true;
        }
        return listener.onMediaKey(event);
    }

    /** 미디어 버튼 인텐트의 {@code EXTRA_KEY_EVENT}. 없거나 다른 형식이면 null. */
    private static KeyEvent keyEventOf(Intent intent) {
        if (intent == null) {
            return null;
        }
        Parcelable extra = intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT);
        return extra instanceof KeyEvent ? (KeyEvent) extra : null;
    }

    /** 마지막 재생 앱 자리를 차지하기 위한 60ms 무음. */
    private void playSilence() {
        try {
            byte[] silence = new byte[FRAMES];
            AudioTrack track = new AudioTrack.Builder()
                    .setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build())
                    .setAudioFormat(new AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(SAMPLE_RATE)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build())
                    .setBufferSizeInBytes(silence.length)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build();
            track.write(silence, 0, silence.length);
            track.play();
            handler.postDelayed(track::release, 400L);
        } catch (RuntimeException ignored) {
            // 무음 재생이 막혀도 세션은 유지된다.
        }
    }

    public void release() {
        if (session != null) {
            session.setActive(false);
            session.release();
            session = null;
        }
    }
}
