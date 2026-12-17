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
import com.balni.r08ring.core.GestureRouter;
import com.balni.r08ring.core.GuardPolicy;
import com.balni.r08ring.core.InputPolicy;
import com.balni.r08ring.core.KeyDebounce;
import com.balni.r08ring.core.KeyGesture;
import com.balni.r08ring.core.MediaKeyRelay;
import com.balni.r08ring.core.RingSettings;
import com.balni.r08ring.core.SoundPlan;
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
    /** 길게 누르기 기준 — {@link KeyGesture#HOLD_MS} 와 같은 값(밖에서 참조하는 곳이 있어 남겨 둠). */
    public static final long HOLD_MS = KeyGesture.HOLD_MS;

    private static volatile RingA11yService instance;

    public static RingA11yService get() {
        return instance;
    }

    private final Handler handler = new Handler(Looper.getMainLooper());
    /**
     * 같은 키가 떼진 뒤 60ms 안에 또 들어오는 중복(손가락이 떨려 패드에 다시 닿음)을 버린다.
     * 1.6 — 사용자 보고 "아직도 와리가리해" 의 한 원인.
     */
    private final KeyDebounce keyDebounce = new KeyDebounce();
    /**
     * 미디어 세션(MediaGuard)에서 넘어온 같은 누름을 두 번 실행하지 않고, DOWN 만 온 키를
     * 확정 시각에 탭·스와이프로 마무리한다. 1.7 — 앱 밖에서 반지가 안 먹던 원인 수정.
     */
    private final MediaKeyRelay mediaRelay = new MediaKeyRelay();
    private Navigator navigator;
    private GestureRouter router;
    private MediaGuard mediaGuard;
    private NativeAssistant assistant;

    private int downKey = KeyEvent.KEYCODE_UNKNOWN;
    private long downAt;
    private boolean swallowPress;
    private boolean pendingFlush;

    private final Runnable flushRunnable = () -> {
        pendingFlush = false;
        if (router != null) {
            dispatch(router.flush(SystemClock.uptimeMillis()));
        }
    };

    /** 미디어 세션이 DOWN 만 주고 UP 을 주지 않았을 때, 기다린 뒤 짧은 탭·스와이프로 확정한다. */
    private final Runnable mediaSettleRunnable = () -> {
        long now = SystemClock.uptimeMillis();
        MediaKeyRelay.Press press = mediaRelay.settle(now);
        if (press.step == MediaKeyRelay.Step.RUN) {
            runGesture(press.gesture, now);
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
        // 1.7 — 미디어 세션이 받은 반지 키를 이 서비스의 제스처로 잇는다(예전에는 삼켰다).
        mediaGuard = new MediaGuard(this, this::handleMediaButtonKey);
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
        // 1.8 — 앱을 나갔다 와도 '언제 연결됐는지'를 안경에서 볼 수 있게 남긴다.
        RingDiagLog.event(this, "접근성 연결");
        // 1.9 — 자동 유지(Self-arm)를 설치해 두었으면 연결 직후 셸 워치독 생존을 확인한다
        // (펌웨어가 앱을 force-stop 한 뒤 접근성이 다시 붙는 시점이 재무장의 좋은 기회다).
        SelfArmController.onServiceConnected(this);
    }

    @Override
    public boolean onUnbind(android.content.Intent intent) {
        instance = null;
        RingDiagLog.event(this, "접근성 해제 — 시스템이 끊음");
        RingHub hub = RingHub.get(this);
        hub.removeObserver(hubObserver);
        hub.notifyObservers();
        if (mediaGuard != null) {
            mediaGuard.release();
        }
        mediaRelay.reset();
        handler.removeCallbacks(mediaSettleRunnable);
        if (assistant != null) {
            assistant.unbind();
        }
        return super.onUnbind(intent);
    }

    /** 앱 프로세스가 정리될 때 — 다음에 켜졌을 때 '왜 꺼졌는지'를 진단 로그에서 본다. */
    @Override
    public void onDestroy() {
        instance = null;
        RingDiagLog.event(this, "접근성 서비스 종료");
        super.onDestroy();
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
        // 1.8 진단 로그 — 어떤 키가 어느 장치 이름으로 들어오는지 한 줄만 남긴다.
        if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
            RingDiagLog.key(this, keyCode, deviceName(event));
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
        if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() > 0) {
            // 길게 누르는 동안 반복해서 오는 DOWN 은 첫 DOWN 이 이미 처리했다.
            return true;
        }
        // 손가락이 떼지며 같은 키가 한 번 더 오거나(UP 직후 60ms 안), UP 없이 같은 DOWN 이
        // 또 오면 한 번의 누름으로 본다. 두 번째 입력이 '2터치'·'반대 스와이프'로 새는 것을 막는다.
        // 우리가 다루지 않는 키는 건드리지 않고 그대로 시스템에 넘긴다.
        if (isMapped(keyCode) && keyDebounce.reject(keyCode, event.getAction() == KeyEvent.ACTION_UP, now)) {
            return true;
        }
        if (mediaRelay.recentlyConsumed(keyCode, now)) {
            // 미디어 세션(MediaGuard)이 방금 같은 누름을 처리했다 — 앱 밖에서 두 번 실행하지 않는다.
            return true;
        }
        if (event.getAction() == KeyEvent.ACTION_DOWN) {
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
        boolean sawDown = downKey != KeyEvent.KEYCODE_UNKNOWN && keyCode == downKey;
        long duration = sawDown ? event.getEventTime() - downAt : 0L;
        downKey = KeyEvent.KEYCODE_UNKNOWN;

        // 제스처 판단은 core/KeyGesture 한 곳에서 — 앱 안(Activity)과 같은 규칙이다.
        KeyGesture.Kind gesture = KeyGesture.of(keyCode, sawDown, duration);
        if (gesture == KeyGesture.Kind.NONE) {
            return false;
        }
        // 다른 길(미디어 세션)이 같은 누름을 또 실행하지 않게 기록한다.
        mediaRelay.markConsumed(keyCode, now);
        runGesture(gesture, now);
        return true;
    }

    /**
     * 미디어 세션({@link MediaGuard})이 받은 반지 미디어 키를 받아 제스처로 잇는다.
     *
     * <p><b>1.7 수정</b> — 예전에는 이 길로 온 키가 {@link MediaGuard} 안에서 그냥 삼켜져
     * 앱 밖(홈·다른 앱·화면 꺼짐)에서 반지가 아무 동작도 하지 않고 확인음도 나지 않았습니다.</p>
     *
     * @return {@code true} 면 이 키를 우리가 가져간다(음악·곡 넘김으로 새지 않는다)
     */
    public boolean handleMediaButtonKey(KeyEvent event) {
        if (event == null) {
            return true;
        }
        int keyCode = event.getKeyCode();
        RingHub hub = RingHub.get(this);
        RingSettings settings = hub.settings();
        if (isOwnAppActive()) {
            // 앱 화면이 앞에 있으면 Activity 가 직접 제스처로 바꾼다 — 두 번 실행하지 않고,
            // 미디어 키가 음악으로 새지 않게만 한다.
            return KeyMap.isMediaKey(keyCode);
        }
        if (!MediaKeyRelay.acceptsWhileReconnecting(hub.prefs().wantConnected(), keyCode)) {
            // 반지로 볼 수 없는 미디어 키(사용자가 '해제'를 누른 뒤 등)는 시스템에 그대로 넘긴다.
            return false;
        }
        // 1.8 진단 로그 — 미디어 세션 길로 들어온 키도 한 줄 남긴다.
        if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
            RingDiagLog.key(this, keyCode, deviceName(event));
        }
        if (!settings.inputEnabled()) {
            // 절전 모드 — 소비만 하고 낮은 '뚜' 소리로 눌렸다는 것만 알린다.
            if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
                cue(ToneGen.Cue.BLOCKED);
            }
            return true;
        }
        long now = SystemClock.uptimeMillis();
        MediaKeyRelay.Press press = mediaRelay.onKey(event.getAction(), event.getRepeatCount(), keyCode, now);
        switch (press.step) {
            case RUN:
                handler.removeCallbacks(mediaSettleRunnable);
                runGesture(press.gesture, now);
                return true;
            case WAIT:
                scheduleMediaSettle(press.deadline);
                return true;
            case DUPLICATE:
            case SWALLOW:
                handler.removeCallbacks(mediaSettleRunnable);
                return true;
            case NONE:
            default:
                return KeyMap.isMediaKey(keyCode);
        }
    }

    private void scheduleMediaSettle(long deadline) {
        handler.removeCallbacks(mediaSettleRunnable);
        if (deadline < 0L) {
            return;
        }
        long delay = Math.max(1L, deadline - SystemClock.uptimeMillis());
        handler.postDelayed(mediaSettleRunnable, delay);
    }

    /** 키 이벤트를 보낸 장치 이름(없으면 null). 진단 로그에 '어떤 이름으로 잡히는지' 남긴다. */
    private static String deviceName(KeyEvent event) {
        try {
            return event.getDevice() == null ? null : event.getDevice().getName();
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    /** 제스처 하나를 실제 동작으로 — 앱 안(Activity)과 같은 표({@link SoundPlan})를 쓴다. */
    private void runGesture(KeyGesture.Kind gesture, long now) {
        if (gesture == null || router == null) {
            return;
        }
        switch (gesture) {
            case BACK:
                routeBack();
                break;
            case HOLD:
                dispatch(router.onHold(now));
                break;
            case SWIPE_UP:
                dispatch(router.onSwipe(now, true));
                break;
            case SWIPE_DOWN:
                dispatch(router.onSwipe(now, false));
                break;
            case TAP:
                dispatch(router.onTap(now));
                break;
            case NONE:
            default:
                break;
        }
    }

    private void routeBack() {
        navigator().back();
    }

    private void dispatch(GestureRouter.Result result) {
        if (result == null || router == null) {
            return;
        }
        RingSettings settings = RingHub.get(this).settings();
        // 소리는 결과 종류에서 한 번에 정한다(core/SoundPlan — 앱 안과 같은 표).
        ToneGen.Cue sound = SoundPlan.forKind(result.kind);
        if (sound != null) {
            cue(sound);
        }
        switch (result.kind) {
            case WAIT:
                // 창을 매번 새 마감 시각으로 다시 건다. 예전에는 pendingFlush 만 보고 있어서
                // 두 번째 탭이 와도 타이머가 연장되지 않아 2·3터치가 1터치로 확정됐다.
                handler.removeCallbacks(flushRunnable);
                pendingFlush = true;
                long delay = Math.max(1L, router.deadline(SystemClock.uptimeMillis()) - SystemClock.uptimeMillis());
                handler.postDelayed(flushRunnable, delay);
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
        // 앱 밖(24시간)에서도 반지 키를 받되, 안경 다리 터치패드·헤드셋 키는 가로채지 않는다.
        if (InputPolicy.accepts(name, hub.deviceName(), isExternalSource(device, name),
                keyCode, hub.isConnected())) {
            return true;
        }
        // 1.7 — 반지로 연결을 원하고 있는 동안에는 BLE 가 잠깐 끊겨 재연결 중이어도 반지가
        // HID 로 붙어 있을 수 있다. 그때의 미디어 키를 버리지 않는다.
        // (사용자가 '해제'를 누른 뒤에는 wantConnected 가 false 라 여기서 통과한다.)
        return MediaKeyRelay.acceptsWhileReconnecting(hub.prefs().wantConnected(), keyCode);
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
