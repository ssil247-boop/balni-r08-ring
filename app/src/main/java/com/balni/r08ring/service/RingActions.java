package com.balni.r08ring.service;

import android.content.Context;
import android.media.AudioManager;
import android.provider.Settings;

import com.balni.r08ring.ble.RingHub;
import com.balni.r08ring.core.ComboAction;
import com.balni.r08ring.core.HoldAction;
import com.balni.r08ring.core.PicklePlan;
import com.balni.r08ring.core.RingAction;
import com.balni.r08ring.spp.SppProto;

/** 반지 입력이 실제로 하는 일. 화면(Activity)과 접근성 서비스가 함께 쓴다. */
public final class RingActions {

    /**
     * '하이 로키드'로 열어 볼 앱 패키지. 안경·폰 어느 쪽에 깔려 있어도 첫 번째로 잡힌다.
     * (글로벌 Hi Rokid = com.rokid.sprite.global.aiapp, 중국판 Rokid AI = com.rokid.sprite.aiapp)
     */
    private static final String[] HI_ROKID_PACKAGES = {
            "com.rokid.sprite.global.aiapp",
            "com.rokid.sprite.aiapp",
            "com.rokid.hirokid",
    };

    /** 피클 앱의 음성 질문(통화) 딥링크. */
    private static final String PICKLE_CALL_URL = "pickle://call";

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
            case HI_ROKID:
                openHiRokid(context, assistant);
                break;
            case PICKLE_AI:
                openPickleVoice(context, SppProto.SRC_RING);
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
            case HI_ROKID:
                run(context, RingAction.HI_ROKID, null);
                break;
            case PICKLE_AI:
                openPickleVoice(context, SppProto.SRC_HOLD);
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

    /**
     * '하이 로키드'를 연다. 세 갈래를 차례로 시도한다.
     *
     * <ol>
     *   <li>안경 어시스턴트 서비스(`com.rokid.os.sprite.assistserver`)에 Hi Rokid 씬을 요청 —
     *       씬 브로드캐스트를 받는 펌웨어(1.28 미만·userdebug)면 이것으로 끝난다.</li>
     *   <li>안경/폰에 Hi Rokid 앱(`com.rokid.sprite.global.aiapp` 등)이 깔려 있으면 그 앱을 연다.</li>
     *   <li>그래도 안 되면 Rokid AI 화면(`ai_assist`)을 여는 기존 경로로 넘어간다.</li>
     * </ol>
     */
    private static void openHiRokid(Context context, NativeAssistant assistant) {
        if (assistant.openHiRokid()) {
            message(context, "하이 로키드");
            return;
        }
        for (String packageName : HI_ROKID_PACKAGES) {
            if (launchQuietly(context, packageName)) {
                message(context, "하이 로키드");
                return;
            }
        }
        if (assistant.openAi()) {
            message(context, "하이 로키드 (Rokid AI 화면)");
            return;
        }
        message(context, "하이로키드를 열지 못했습니다 — 안경 펌웨어를 확인해 주세요");
    }

    /** 설치돼 있을 때만 앱을 연다(없으면 메시지 없이 false). */
    private static boolean launchQuietly(Context context, String packageName) {
        android.content.Intent intent = context.getPackageManager().getLaunchIntentForPackage(packageName);
        if (intent == null) {
            return false;
        }
        intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            context.startActivity(intent);
            return true;
        } catch (RuntimeException exception) {
            return false;
        }
    }

    /**
     * 반지 터치로 <b>피클에게 말로 묻기</b> — 하이 로키드 AI 대신 피클을 부른다.
     *
     * <ol>
     *   <li>안경에 피클 앱이 있으면 그 자리에서 연다 — 통화(음성 질문) 딥링크
     *       {@code pickle://call}, 없으면 이름에 {@code pickle} 이 들어간 앱의 런처.</li>
     *   <li>안경에 없으면 <b>블루투스 SPP</b> 로 짝지어 둔 폰의 {@code BalniPickleBridge} 에
     *       {@code PICKLE_CALL} 을 보낸다. 폰에서 피클 통화가 열리면 안경 마이크·스피커로 말한다.</li>
     *   <li>폰 브릿지도 응답이 없을 때만 {@code 폰에 Balni 피클 브릿지를 켜 주세요} 안내.</li>
     * </ol>
     *
     * @param source {@link SppProto#SRC_RING}(반지) 또는 {@link SppProto#SRC_HOLD}(길게 누르기)
     */
    private static void openPickleVoice(Context context, String source) {
        android.content.Intent view = new android.content.Intent(android.content.Intent.ACTION_VIEW,
                android.net.Uri.parse(PICKLE_CALL_URL));
        view.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
        boolean deeplink = view.resolveActivity(context.getPackageManager()) != null;
        String picklePackage = deeplink ? null : findPicklePackage(context);
        PickleBridgeClient bridge = PickleBridgeClient.get(context);
        PicklePlan.Action action = PicklePlan.decide(deeplink, picklePackage != null, bridge.isConnected());
        if (action == PicklePlan.Action.OPEN_DEEPLINK) {
            try {
                context.startActivity(view);
                message(context, PicklePlan.message(action));
                return;
            } catch (RuntimeException ignored) {
                // 안경에서 딥링크가 막히면 앱 실행으로 넘어간다.
                picklePackage = findPicklePackage(context);
                if (picklePackage != null && launchQuietly(context, picklePackage)) {
                    message(context, PicklePlan.message(PicklePlan.Action.OPEN_LAUNCHER));
                    return;
                }
            }
        } else if (action == PicklePlan.Action.OPEN_LAUNCHER) {
            if (launchQuietly(context, picklePackage)) {
                message(context, PicklePlan.message(action));
                return;
            }
        }
        PickleBridgeClient.Result result = bridge.requestPickleCall(source);
        if (result == PickleBridgeClient.Result.UNAVAILABLE) {
            message(context, SppProto.HINT_BRIDGE_OFF);
            return;
        }
        message(context, PicklePlan.message(bridge.isConnected()
                ? PicklePlan.Action.SEND_BRIDGE : PicklePlan.Action.TRY_BRIDGE));
    }

    /** 설치된 앱 중 이름에 {@code pickle} 이 들어간(런처가 있는) 패키지를 찾는다. */
    private static String findPicklePackage(Context context) {
        android.content.pm.PackageManager manager = context.getPackageManager();
        java.util.List<android.content.pm.ApplicationInfo> apps;
        try {
            apps = manager.getInstalledApplications(0);
        } catch (RuntimeException exception) {
            return null;
        }
        for (android.content.pm.ApplicationInfo info : apps) {
            String name = info.packageName == null ? "" : info.packageName.toLowerCase(java.util.Locale.ROOT);
            if (!name.contains("pickle")) {
                continue;
            }
            if (manager.getLaunchIntentForPackage(info.packageName) != null) {
                return info.packageName;
            }
        }
        return null;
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
