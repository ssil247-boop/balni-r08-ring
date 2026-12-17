package com.balni.r08ring.service;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.Looper;

/**
 * 반지의 미디어 키가 폰(블루투스 오디오 수신기)으로 새지 않게 막는 가드.
 *
 * <p>화면이 꺼져 있으면 안드로이드는 미디어 키를 "마지막으로 소리 낸 앱"의 미디어 세션으로
 * 먼저 보낸다. 그래서 짧은 무음 재생으로 그 자리를 차지한 뒤, 세션 콜백에서 반지 키를
 * 소비한다. 접근성 키 필터가 켜져 있으면 화면이 켜진 동안은 그쪽에서 먼저 소비된다.</p>
 */
public final class MediaGuard {

    private static final int SAMPLE_RATE = 8000;
    private static final int FRAMES = 480;

    private final Context context;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private MediaSession session;
    private boolean enabled = true;

    public MediaGuard(Context context) {
        this.context = context.getApplicationContext();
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
                public boolean onMediaButtonEvent(android.content.Intent mediaButtonIntent) {
                    // 반지 키는 여기서 끝난다. 재생/곡 넘김으로 새지 않는다.
                    return enabled;
                }
            });
            session.setPlaybackState(new PlaybackState.Builder()
                    .setState(PlaybackState.STATE_NONE, PlaybackState.PLAYBACK_POSITION_UNKNOWN, 1f)
                    .build());
        }
        session.setActive(true);
        playSilence();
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
