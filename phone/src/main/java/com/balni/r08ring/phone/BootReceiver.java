package com.balni.r08ring.phone;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** 재부팅·앱 업데이트 뒤 브릿지를 되살린다(끄기로 해 둔 경우는 켜지 않는다). */
public final class BootReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null) {
            return;
        }
        String action = intent.getAction();
        if (Intent.ACTION_BOOT_COMPLETED.equals(action)
                || Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)) {
            if (new BridgePrefs(context).enabled()) {
                PickleBridgeService.start(context);
            }
        }
    }
}
