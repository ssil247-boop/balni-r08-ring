package com.balni.r08ring.core;

/**
 * 우리 앱 화면(MainActivity)이 지금 사용자 앞에 있는지.
 *
 * <p>이 상태가 필요한 이유: 접근성 서비스({@code RingA11yService})는 <b>앱 화면이 앞에 있을 때만</b>
 * 반지 키를 Activity 에게 양보하고, 그 밖(다른 앱·홈·화면 꺼짐)에서는 서비스가 직접 받아 동작시켜야 한다.
 * 예전에는 {@code ActivityManager.getRunningAppProcesses()} 의 {@code IMPORTANCE_FOREGROUND} 로
 * 판단했는데, {@code RingKeepAliveService}(포그라운드 서비스)와 접근성 서비스가 살아 있는 동안에는
 * 앱을 나가도 프로세스 importance 가 계속 FOREGROUND 로 남아 **항상 '앱 안'으로 잘못 판정**했다.
 * 그래서 앱 밖에서 반지가 전혀 먹지 않았다.</p>
 *
 * <p>이제 Activity 의 onResume/onPause/onDestroy 가 이 값을 직접 뒤집는다. 안드로이드에 의존하지
 * 않으므로 판정을 그대로 테스트한다.</p>
 */
public final class AppPresence {

    private volatile boolean mainForeground;

    public void setMainForeground(boolean value) {
        mainForeground = value;
    }

    /** 앱 화면이 앞에 있는지. */
    public boolean isMainForeground() {
        return mainForeground;
    }

    /** 앱 화면이 없으면 접근성 서비스가 반지 키를 직접 받아 처리한다(24시간, 앱 밖에서도). */
    public boolean isInBackground() {
        return !mainForeground;
    }
}
