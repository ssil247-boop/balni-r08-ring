package com.balni.r08ring.service;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Log;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityEvent;

import com.balni.r08ring.audio.RingSound;
import com.balni.r08ring.ble.RingHub;
import com.balni.r08ring.ble.RingMatcher;
import com.balni.r08ring.core.GestureRouter;
import com.balni.r08ring.core.GuardPolicy;
import com.balni.r08ring.core.RingSettings;
import com.balni.r08ring.core.ToneGen;
import com.balni.r08ring.input.KeyMap;


/**
 * 반지 키를 받아 1~4터치·콤보·홀드로 해석하고, 안경 화면 조작으로 실행한다.
 *
 * <p>R08 은 안정 모드(appType 1)에서 HID 미디어 키를 보낸다: 탭=PLAY_PAUSE,
 * 아래로=MEDIA_NEXT, 위로=MEDIA_PREVIOUS. 그래서 이 서비스는 미디어 키를 "가로채"
 * 안경 앱 조작으로 바꾼다.</p>
 */
public final class RingA11yService extends AccessibilityService {

    private static final String TAG = "BalniRingA11y";
    public static final long HOLD_MS = 520L;

    private static volatile RingA11yService instance;

    public static RingA11yService get() {
        return instance;
    }

    private final Handler handler = new Handler(Looper.getMainLooper());
    private Navigator navigator;
    private GestureRouter router;
    private MediaGuard mediaGuard;
    private NativeAssistant assistant;

    private int downKey = KeyEvent.KEYCODE_UNKNOWN;
    private long downAt;
    private boolean swallowPress;
    private boolean pendingFlush;
    private long lastConsumedAt;

    private final Runnable flushRunnable = () -> {
        pendingFlush = false;
        if (router != null) {
            dispatch(router.flush(SystemClock.uptimeMillis()));
        }
    };

    private final RingHub.Observer hubObserver = this::refreshGuards;

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
        AccessibilityServiceInfo info = getServiceInfo();
        if (info != null) {
            info.flags |= AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS;
            setServiceInfo(info);
        }
        navigator = new Navigator(this);
        mediaGuard = new MediaGuard(this);
        assistant = NativeAssistant.get(this);
        assistant.bind();
        RingHub hub = RingHub.get(this);
        hub.addObserver(hubObserver);
        router = new GestureRouter(hub.settings());
        refreshGuards();
        // 확인음은 터치 순간에 바로 나야 하므로 미리 만들어 둔다.
        RingSound.get(this).preload();
        // 화면이 떠 있으면 '접근성 켜기' 버튼을 바로 지울 수 있게 알린다.
        hub.notifyObservers();
        Log.i(TAG, "반지 접근성 서비스 시작");
    }

    @Override
    public boolean onUnbind(android.content.Intent intent) {
        instance = null;
        RingHub hub = RingHub.get(this);
        hub.removeObserver(hubObserver);
        hub.notifyObservers();
        if (mediaGuard != null) {
            mediaGuard.release();
        }
        if (assistant != null) {
            assistant.unbind();
        }
        return super.onUnbind(intent);
    }

    public Navigator navigator() {
        return navigator == null ? new Navigator(this) : navigator;
    }

    public void setNavigator(Navigator navigator) {
        this.navigator = navigator;
    }

    public void refreshGuards() {
        RingSettings settings = RingHub.get(this).settings();
        router = new GestureRouter(settings);
        if (mediaGuard != null) {
            mediaGuard.setEnabled(settings.isMediaGuard());
        }
    }

    @Override
    protected boolean onKeyEvent(KeyEvent event) {
        if (event == null) {
            return false;
        }
        if (isOwnAppActive()) {
            // 우리 앱 화면에서는 Activity 가 직접 다룬다.
            return false;
        }
        int keyCode = event.getKeyCode();
        if (!isRingDevice(event, keyCode)) {
            return false;
        }
        RingSettings settings = RingHub.get(this).settings();
        if (!settings.inputEnabled()) {
            // 절전 모드: 입력을 소비만 하고 아무 동작도 하지 않는다.
            // 다만 '눌렸다'는 사실은 낮은 '뚜' 소리로 알려 준다(안 먹은 것과 구분되게).
            if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
                cue(ToneGen.Cue.BLOCKED);
            }
            return true;
        }
        long now = SystemClock.uptimeMillis();
        if (event.getAction() == KeyEvent.ACTION_DOWN) {
            if (event.getRepeatCount() > 0) {
                return true;
            }
            if (GuardPolicy.swallowForWake(isScreenOn(), settings.isWakeGuard())) {
                wakeScreen();
                swallowPress = true;
                downKey = keyCode;
                downAt = event.getEventTime();
                return true;
            }
            swallowPress = false;
            downKey = keyCode;
            downAt = event.getEventTime();
            return isMapped(keyCode);
        }
        if (event.getAction() != KeyEvent.ACTION_UP) {
            return isMapped(keyCode);
        }
        if (swallowPress) {
            swallowPress = false;
            return true;
        }
        // HID·AVRCP 로 들어온 키는 DOWN 없이 UP 만 오기도 한다(반지가 키를 '누름' 상태로
        // 보내지 않는 모드). 그때도 짧은 탭/스와이프로 처리해야 터치가 먹는다.
        long duration = (downKey == KeyEvent.KEYCODE_UNKNOWN || keyCode != downKey)
                ? 0L : event.getEventTime() - downAt;
        downKey = KeyEvent.KEYCODE_UNKNOWN;
        lastConsumedAt = now;

        if (isBackKey(keyCode)) {
            routeBack();
            return true;
        }
        boolean tapKey = isTapKey(keyCode);
        boolean up = isSwipeUpKey(keyCode);
        boolean down = isSwipeDownKey(keyCode);
        if (!tapKey && !up && !down) {
            return false;
        }
        if (tapKey && duration >= HOLD_MS) {
            dispatch(router.onHold(now));
            return true;
        }
        if (up || down) {
            dispatch(router.onSwipe(now, up));
            return true;
        }
        dispatch(router.onTap(now));
        return true;
    }

    private void routeBack() {
        navigator().back();
    }

    private void dispatch(GestureRouter.Result result) {
        if (result == null) {
            return;
        }
        RingSettings settings = RingHub.get(this).settings();
        switch (result.kind) {
            case WAIT:
                // 탭이 하나 먹었다 — 바로 '틱'.
                cue(ToneGen.Cue.TAP);
                // 창을 매번 새 마감 시각으로 다시 건다. 예전에는 pendingFlush 만 보고 있어서
                // 두 번째 탭이 와도 타이머가 연장되지 않아 2·3터치가 1터치로 확정됐다.
                handler.removeCallbacks(flushRunnable);
                pendingFlush = true;
                long delay = Math.max(1L, router.deadline(SystemClock.uptimeMillis()) - SystemClock.uptimeMillis());
                handler.postDelayed(flushRunnable, delay);
                break;
            case SLOT:
                cue(ToneGen.Cue.CONFIRM);
                RingActions.run(this, settings.actionFor(result.tapCount),
                        settings.launchPackageFor(result.tapCount));
                break;
            case COMBO_UP:
                cue(ToneGen.Cue.CONFIRM);
                RingActions.runCombo(this, settings.comboUp());
                break;
            case COMBO_DOWN:
                cue(ToneGen.Cue.CONFIRM);
                RingActions.runCombo(this, settings.comboDown());
                break;
            case HOLD:
                cue(ToneGen.Cue.CONFIRM);
                RingActions.runHold(this, settings.holdAction());
                break;
            case MOVE_FORWARD:
                cue(ToneGen.Cue.SWIPE_DOWN);
                navigator().move(true);
                break;
            case MOVE_BACKWARD:
                cue(ToneGen.Cue.SWIPE_UP);
                navigator().move(false);
                break;
            case BLOCKED:
                cue(ToneGen.Cue.BLOCKED);
                break;
            case NOTHING:
            default:
                break;
        }
    }

    /** 설정에서 '터치 확인음'이 켜져 있을 때만 소리를 낸다. */
    private void cue(ToneGen.Cue sound) {
        if (!RingHub.get(this).settings().isSoundFeedback()) {
            return;
        }
        RingSound.get(this).play(sound);
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event != null && event.getEventType() == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            if (navigator != null) {
                navigator.reset();
            }
        }
    }

    @Override
    public void onInterrupt() {
        // 사용자가 서비스를 끊었을 때
    }

    // ------------------------------------------------------------ 도우미

    /**
     * 우리 앱 화면이 지금 앞에 있는지.
     *
     * <p>예전에는 {@code getRunningAppProcesses()} 의 IMPORTANCE_FOREGROUND 로 판단했는데,
     * {@code RingKeepAliveService}(포그라운드 서비스)와 이 접근성 서비스가 살아 있는 동안에는
     * 앱을 나가도 프로세스 importance 가 FOREGROUND 로 남아 <b>항상 '앱 안'</b>으로 잘못 판정했다.
     * 그래서 앱 밖(홈·다른 앱·화면 꺼짐)에서 반지 키가 전부 무시됐다.
     * 이제 MainActivity 가 onResume/onPause/onDestroy 에서 알려 주는 값만 본다.</p>
     */
    private boolean isOwnAppActive() {
        return RingHub.get(this).isMainForeground();
    }

    private boolean isRingDevice(KeyEvent event, int keyCode) {
        InputDevice device = event.getDevice();
        String name = device == null ? null : device.getName();
        RingHub hub = RingHub.get(this);
        String ringName = hub.deviceName();
        boolean ringConnected = hub.isConnected();
        boolean external = isExternalSource(device, name);
        if (!RingMatcher.isAcceptableRingInput(name, ringName, external,
                KeyMap.isMediaKey(keyCode), ringConnected)) {
            return false;
        }
        // 이름으로 반지가 확인되면 어떤 키든 반지 것이다.
        if (RingMatcher.looksLikeRingName(name)
                || (ringName != null && RingMatcher.sameName(name, ringName))) {
            return true;
        }
        // 이름으로는 반지가 아닌 외부 장치(블루투스 키보드·리모컨)일 때:
        // 안경 다리 터치패드의 DPAD·뒤로·볼륨 키까지 가로채면 다른 앱의 커서가 멈춘다.
        // 그래서 앱 밖에서는 반지가 보내는 미디어/탭 키만 받는다.
        return !(KeyMap.isDpadKey(keyCode) || KeyMap.isBackKey(keyCode)
                || KeyMap.isVolumeOrPageKey(keyCode));
    }

    /**
     * 입력 장치를 알 수 없거나(device == null) 외부·가상 장치인지. 반지가 HID 키보드나 가상
     * 입력으로 다시 붙으면 이름이 {@code Virtual} 이 되거나 isExternal() 이 참이 된다.
     */
    private static boolean isExternalSource(InputDevice device, String name) {
        if (device == null) {
            return true;
        }
        if (name != null && name.toLowerCase(java.util.Locale.US).contains("virtual")) {
            return true;
        }
        try {
            return device.isExternal();
        } catch (RuntimeException exception) {
            return false;
        }
    }

    private boolean isTapKey(int keyCode) {
        return KeyMap.isTapKey(keyCode);
    }

    private boolean isSwipeUpKey(int keyCode) {
        return KeyMap.isSwipeUpKey(keyCode);
    }

    private boolean isSwipeDownKey(int keyCode) {
        return KeyMap.isSwipeDownKey(keyCode);
    }

    private boolean isBackKey(int keyCode) {
        return KeyMap.isBackKey(keyCode);
    }

    private boolean isMapped(int keyCode) {
        return KeyMap.isMappedKey(keyCode);
    }

    private boolean isScreenOn() {
        PowerManager manager = (PowerManager) getSystemService(Context.POWER_SERVICE);
        return manager == null || manager.isInteractive();
    }

    @SuppressWarnings("deprecation")
    private void wakeScreen() {
        PowerManager manager = (PowerManager) getSystemService(Context.POWER_SERVICE);
        if (manager == null) {
            return;
        }
        PowerManager.WakeLock lock = manager.newWakeLock(
                PowerManager.SCREEN_BRIGHT_WAKE_LOCK | PowerManager.ACQUIRE_CAUSES_WAKEUP
                        | PowerManager.ON_AFTER_RELEASE, "balni:ring-wake");
        lock.acquire(2500L);
    }
}
