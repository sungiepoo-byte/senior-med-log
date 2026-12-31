package com.sungiepoo.seniormedlog;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * 효도 약수첩 — 재부팅·앱 업데이트·시간 변경 뒤 복용 알람을 다시 예약합니다.
 */
public class MedAlarmBootReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context ctx, Intent intent) {
        if (ctx == null || intent == null || intent.getAction() == null) return;
        String a = intent.getAction();
        if (Intent.ACTION_BOOT_COMPLETED.equals(a)
            || Intent.ACTION_MY_PACKAGE_REPLACED.equals(a)
            || Intent.ACTION_TIME_CHANGED.equals(a)
            || Intent.ACTION_TIMEZONE_CHANGED.equals(a)
            || "android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED".equals(a)) {
            try {
                MedAlarmScheduler.rescheduleAll(ctx);
            } catch (Exception ignore) {}
        }
    }
}
