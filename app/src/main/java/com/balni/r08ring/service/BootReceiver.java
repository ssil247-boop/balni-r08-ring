package com.balni.r08ring.service;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** 재부팅·앱 업데이트 뒤 반지 연결과 감시를 되살린다. */
public final class BootReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null) {
            return;
        }
        String action = intent.getAction();
        if (Intent.ACTION_BOOT_COMPLETED.equals(action)
                || Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)) {
            RingKeepAliveService.restartIfWanted(context);
            // 1.9 — 자동 유지(Self-arm)를 설치해 두었으면 재부팅 뒤 셸 워치독을 다시 띄운다.
            // 셸 프로세스는 재부팅으로 사라지고, adbd 가 늦게 뜨므로 몇 번 나눠 다시 시도한다.
            SelfArmController.onBoot(context);
        }
    }
}
