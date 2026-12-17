package com.balni.r08ring.service;

import android.content.Context;
import android.media.AudioManager;
import android.provider.Settings;

import com.balni.r08ring.ble.RingHub;
import com.balni.r08ring.core.ComboAction;
import com.balni.r08ring.core.HoldAction;
import com.balni.r08ring.core.RingAction;

/** 반지 입력이 실제로 하는 일. 화면(Activity)과 접근성 서비스가 함께 쓴다. */
public final class RingActions {

    private RingActions() {
    }

    public static void run(Context context, RingAction action, String launchPackage) {
        RingA11yService service = RingA11yService.get();
        NativeAssistant assistant = NativeAssistant.get(context);
        assistant.bind();
        switch (action) {
            case SELECT:
                if (service != null) {
                    service.navigator().activate();
                }
                break;
            case BACK:
                if (service != null) {
                    service.navigator().back();
                }
                break;
            case PHOTO:
                if (!assistant.takePhoto()) {
                    message(context, "사진은 안경 펌웨어 1.28 이상에서 됩니다");
                }
                break;
            case VIDEO:
                if (!assistant.toggleRecording(false)) {
                    message(context, "동영상은 안경 펌웨어 1.28 이상에서 됩니다");
                }
                break;
            case AUDIO:
                if (!assistant.toggleRecording(true)) {
                    message(context, "녹음은 안경 펌웨어 1.28 이상에서 됩니다");
                }
                break;
            case PROMPT:
                if (!assistant.openAi()) {
                    message(context, "프롬프트를 열지 못했습니다");
                }
                break;
            case AI_PIN:
                if (service != null) {
                    boolean pinned = service.navigator().pinAssistant();
                    message(context, pinned ? "대화 고정" : "AI 대화에서만 고정할 수 있습니다");
                }
                break;
            case LAUNCH_APP:
                launch(context, launchPackage);
                break;
            case NONE:
            default:
                break;
        }
    }

    public static void runCombo(Context context, ComboAction action) {
        AudioManager audio = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
        switch (action) {
            case VOLUME_UP:
                adjustVolume(context, audio, AudioManager.ADJUST_RAISE);
                break;
            case VOLUME_DOWN:
                adjustVolume(context, audio, AudioManager.ADJUST_LOWER);
                break;
            case BRIGHTNESS_UP:
                adjustBrightness(context, 24);
                break;
            case BRIGHTNESS_DOWN:
                adjustBrightness(context, -24);
                break;
            case NONE:
            default:
                break;
        }
    }

    public static void runHold(Context context, HoldAction action) {
        switch (action) {
            case PROMPT:
                run(context, RingAction.PROMPT, null);
                break;
            case PHOTO:
                run(context, RingAction.PHOTO, null);
                break;
            case HIDE_SCREEN:
                toggleHideScreen(context);
                break;
            case NONE:
            default:
                break;
        }
    }

    /** 방해금지 접근 권한을 켜는 설정 화면. */
    public static android.content.Intent hideScreenSettings(Context context) {
        return HideScreen.accessIntent(context);
    }

    /** 화면 가리기(방해금지) 토글. 권한이 없으면 설정 화면을 연다. */
    public static boolean toggleHideScreen(Context context) {
        RingHub hub = RingHub.get(context);
        boolean next = hub.settings().toggleHideScreen();
        hub.saveSettings();
        if (!HideScreen.apply(context, next)) {
            hub.settings().setHideScreen(false);
            hub.saveSettings();
            message(context, "방해금지 권한이 필요합니다 — 설정에서 허용해 주세요");
            try {
                context.startActivity(HideScreen.accessIntent(context).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (RuntimeException ignored) {
                // 안경에서 설정 화면을 못 열면 메시지만 남긴다.
            }
            return false;
        }
        message(context, next ? "화면 가리기 켜짐" : "화면 가리기 꺼짐");
        return true;
    }

    private static void adjustVolume(Context context, AudioManager audio, int direction) {
        if (audio == null) {
            return;
        }
        audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, AudioManager.FLAG_SHOW_UI);
    }

    private static void adjustBrightness(Context context, int delta) {
        try {
            int current = Settings.System.getInt(context.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS);
            int next = Math.max(20, Math.min(255, current + delta));
            Settings.System.putInt(context.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, next);
        } catch (SecurityException exception) {
            message(context, "밝기 조절은 '설정 변경' 권한이 필요합니다");
        } catch (android.provider.Settings.SettingNotFoundException exception) {
            message(context, "밝기를 읽지 못했습니다");
        }
    }

    private static void launch(Context context, String packageName) {
        if (packageName == null || packageName.isEmpty()) {
            message(context, "'앱 실행'에 앱을 먼저 골라 주세요");
            return;
        }
        android.content.Intent intent = context.getPackageManager().getLaunchIntentForPackage(packageName);
        if (intent == null) {
            message(context, "앱을 찾지 못했습니다");
            return;
        }
        intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            context.startActivity(intent);
        } catch (RuntimeException exception) {
            message(context, "앱을 열지 못했습니다");
        }
    }

    private static void message(Context context, String text) {
        RingHub.get(context).setMessage(text);
        android.widget.Toast.makeText(context, text, android.widget.Toast.LENGTH_SHORT).show();
    }
}
