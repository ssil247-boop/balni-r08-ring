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

import com.balni.r08ring.ble.RingHub;
import com.balni.r08ring.core.GestureRouter;
import com.balni.r08ring.core.GuardPolicy;
import com.balni.r08ring.core.RingSettings;

import java.util.Locale;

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
        if (!isRingDevice(event.getDevice())) {
            return false;
        }
        RingSettings settings = RingHub.get(this).settings();
        if (!settings.inputEnabled()) {
            // 절전 모드: 입력을 소비만 하고 아무 동작도 하지 않는다.
            return true;
        }
        int keyCode = event.getKeyCode();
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
        if (keyCode != downKey) {
            return isMapped(keyCode);
        }
        long duration = event.getEventTime() - downAt;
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
                if (!pendingFlush) {
                    pendingFlush = true;
                    long delay = Math.max(1L, router.deadline(SystemClock.uptimeMillis()) - SystemClock.uptimeMillis());
                    handler.postDelayed(flushRunnable, delay);
                }
                break;
            case SLOT:
                RingActions.run(this, settings.actionFor(result.tapCount),
                        settings.launchPackageFor(result.tapCount));
                break;
            case COMBO_UP:
                RingActions.runCombo(this, settings.comboUp());
                break;
            case COMBO_DOWN:
                RingActions.runCombo(this, settings.comboDown());
                break;
            case HOLD:
                RingActions.runHold(this, settings.holdAction());
                break;
            case MOVE_FORWARD:
                navigator().move(true);
                break;
            case MOVE_BACKWARD:
                navigator().move(false);
                break;
            case BLOCKED:
            case NOTHING:
            default:
                break;
        }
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

    private boolean isOwnAppActive() {
        android.app.ActivityManager manager =
                (android.app.ActivityManager) getSystemService(Context.ACTIVITY_SERVICE);
        if (manager == null) {
            return false;
        }
        java.util.List<android.app.ActivityManager.RunningAppProcessInfo> processes =
                manager.getRunningAppProcesses();
        if (processes == null) {
            return false;
        }
        String pkg = getPackageName();
        for (android.app.ActivityManager.RunningAppProcessInfo process : processes) {
            if (pkg.equals(process.processName)
                    && process.importance == android.app.ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND) {
                return true;
            }
        }
        return false;
    }

    private boolean isRingDevice(InputDevice device) {
        if (device == null) {
            return false;
        }
        String name = device.getName();
        if (name == null) {
            return false;
        }
        String upper = name.toUpperCase(Locale.US);
        return upper.contains("R08") || upper.contains("SMART RING");
    }

    private boolean isTapKey(int keyCode) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:
            case KeyEvent.KEYCODE_MEDIA_PLAY:
            case KeyEvent.KEYCODE_MEDIA_PAUSE:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_SPACE:
                return true;
            default:
                return false;
        }
    }

    private boolean isSwipeUpKey(int keyCode) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_MEDIA_PREVIOUS:
            case KeyEvent.KEYCODE_DPAD_UP:
            case KeyEvent.KEYCODE_PAGE_UP:
            case KeyEvent.KEYCODE_VOLUME_UP:
                return true;
            default:
                return false;
        }
    }

    private boolean isSwipeDownKey(int keyCode) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_MEDIA_NEXT:
            case KeyEvent.KEYCODE_DPAD_DOWN:
            case KeyEvent.KEYCODE_DPAD_RIGHT:
            case KeyEvent.KEYCODE_PAGE_DOWN:
            case KeyEvent.KEYCODE_VOLUME_DOWN:
                return true;
            default:
                return false;
        }
    }

    private boolean isBackKey(int keyCode) {
        return keyCode == KeyEvent.KEYCODE_BACK || keyCode == KeyEvent.KEYCODE_ESCAPE;
    }

    private boolean isMapped(int keyCode) {
        return isTapKey(keyCode) || isSwipeUpKey(keyCode) || isSwipeDownKey(keyCode) || isBackKey(keyCode);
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
