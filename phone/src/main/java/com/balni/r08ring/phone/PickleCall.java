package com.balni.r08ring.phone;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.util.Log;

import com.balni.r08ring.spp.PhoneCallRoute;

import java.util.List;
import java.util.Locale;

/**
 * 폰에서 피클을 실제로 연다.
 *
 * <ol>
 *   <li>{@code pickle://call} 딥링크를 받는 앱이 있으면 그걸로 피클 통화(음성 질문) 화면을 연다.</li>
 *   <li>없으면 이름에 {@code pickle} 이 들어간 앱(런처)을 연다.</li>
 *   <li>안드로이드 10+ 는 백그라운드에서 화면 열기를 막는다. '다른 앱 위에 표시'가 허용되지 않은
 *       폰에서는 열기가 조용히 무시될 수 있으므로, 그때는 같은 동작을 <b>알림</b>으로 띄운다
 *       (알림을 누르면 피클이 열린다).</li>
 * </ol>
 */
public final class PickleCall {

    private static final String TAG = "BalniPickleCall";
    private static final String CALL_URL = "pickle://call";
    static final String CHANNEL = "balni_pickle_call";
    private static final int NOTIFICATION_ID = 5105;

    public static final class Result {
        public final PhoneCallRoute route;
        public final String detail;

        Result(PhoneCallRoute route, String detail) {
            this.route = route;
            this.detail = detail;
        }
    }

    private PickleCall() {
    }

    /** 안경의 PICKLE_CALL 하나를 처리한다. */
    public static Result open(Context context) {
        PackageManager manager = context.getPackageManager();
        Intent view = new Intent(Intent.ACTION_VIEW, Uri.parse(CALL_URL))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        boolean deeplink = manager.resolveActivity(view, PackageManager.MATCH_DEFAULT_ONLY) != null;
        String picklePackage = deeplink ? null : findPicklePackage(context);
        PhoneCallRoute route = PhoneCallRoute.decide(deeplink, picklePackage != null);

        if (route == PhoneCallRoute.DEEPLINK) {
            if (start(context, view)) {
                return new Result(PhoneCallRoute.DEEPLINK, "pickle://call 열림");
            }
            postFallback(context, view);
            return new Result(PhoneCallRoute.NOTIFICATION, "백그라운드 화면 열기 차단 → 알림");
        }
        if (route == PhoneCallRoute.LAUNCHER) {
            Intent launch = manager.getLaunchIntentForPackage(picklePackage);
            if (launch != null) {
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
                if (start(context, launch)) {
                    return new Result(PhoneCallRoute.LAUNCHER, picklePackage);
                }
                postFallback(context, launch);
                return new Result(PhoneCallRoute.NOTIFICATION, "백그라운드 화면 열기 차단 → 알림");
            }
            return new Result(PhoneCallRoute.NONE, "런처 없음: " + picklePackage);
        }
        return new Result(PhoneCallRoute.NONE, "pickle 앱 없음");
    }

    private static boolean start(Context context, Intent intent) {
        try {
            context.startActivity(intent);
            Log.i(TAG, "피클 열기 요청: " + intent);
            return true;
        } catch (RuntimeException exception) {
            Log.w(TAG, "피클 화면을 열지 못했습니다: " + exception.getMessage());
            return false;
        }
    }

    /** 화면을 바로 못 열었을 때 — 눌러서 열 수 있는 알림. */
    private static void postFallback(Context context, Intent intent) {
        NotificationManager manager = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager == null) {
            return;
        }
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel channel = new NotificationChannel(CHANNEL, "안경 피클 호출",
                    NotificationManager.IMPORTANCE_HIGH);
            channel.setShowBadge(true);
            manager.createNotificationChannel(channel);
        }
        PendingIntent pending = PendingIntent.getActivity(context, 5105, intent,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder builder = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(context, CHANNEL)
                : new Notification.Builder(context);
        builder.setSmallIcon(R.drawable.ic_pickle_bridge)
                .setContentTitle("안경에서 피클을 불렀어요")
                .setContentText("눌러서 피클 열기")
                .setContentIntent(pending)
                .setAutoCancel(true)
                .setPriority(Notification.PRIORITY_HIGH)
                .setCategory(Notification.CATEGORY_CALL);
        try {
            manager.notify(NOTIFICATION_ID, builder.build());
        } catch (RuntimeException exception) {
            Log.w(TAG, "알림을 띄우지 못했습니다: " + exception.getMessage());
        }
    }

    /** 설치된 앱 중 이름에 pickle 이 들어가고 런처가 있는 패키지. */
    public static String findPicklePackage(Context context) {
        PackageManager manager = context.getPackageManager();
        List<ApplicationInfo> apps;
        try {
            apps = manager.getInstalledApplications(0);
        } catch (RuntimeException exception) {
            return null;
        }
        String best = null;
        for (ApplicationInfo info : apps) {
            String name = info.packageName == null ? "" : info.packageName.toLowerCase(Locale.ROOT);
            if (!name.contains("pickle")) {
                continue;
            }
            if (manager.getLaunchIntentForPackage(info.packageName) == null) {
                continue;
            }
            // ai.pickle / com.pickle 처럼 정확히 pickle 인 패키지를 우선한다.
            if (name.equals("ai.pickle") || name.equals("com.pickle") || name.endsWith(".pickle")) {
                return info.packageName;
            }
            if (best == null) {
                best = info.packageName;
            }
        }
        return best;
    }

    /** '다른 앱 위에 표시'가 허용돼 있는지(백그라운드 화면 열기의 핵심 조건). */
    public static boolean canOpenFromBackground(Context context) {
        return Settings.canDrawOverlays(context);
    }
}
