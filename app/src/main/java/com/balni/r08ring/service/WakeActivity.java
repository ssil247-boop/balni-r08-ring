package com.balni.r08ring.service;

import android.app.Activity;
import android.os.Bundle;

/**
 * 셸 워치독이 앱을 다시 깨우는 투명 Activity(1.9).
 *
 * <p>YodaOS 가 {@code am force-stop} 으로 앱을 죽이면 안드로이드는 그 패키지를 'stopped' 로
 * 표시해 브로드캐스트·접근성 재바인딩이 막힌다. 셸이 이 Activity 를 열면 stopped 표시가 지워지고
 * 앱 프로세스가 살아나면서 감시 서비스({@link RingKeepAliveService})도 다시 시작된다.</p>
 *
 * <p>화면은 차지하지 않는다({@code Theme.NoDisplay} + onCreate 에서 바로 finish). 외부 앱이
 * 함부로 열지 못하도록 매니페스트에서 {@code android:permission="android.permission.DUMP"} 를
 * 걸어 두었다 — adb 셸만 이 권한을 가진다. {@code Anezium/R08-Access-Bridge} 의
 * {@code RecoveryActivity} 와 같은 방식이다(Apache-2.0).</p>
 */
public final class WakeActivity extends Activity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // 사용자가 연결을 원하는 상태면 반지 연결 유지 서비스(포그라운드)를 다시 켠다.
        RingKeepAliveService.restartIfWanted(this);
        finish();
    }
}
