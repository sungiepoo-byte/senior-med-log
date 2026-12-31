package com.sungiepoo.seniormedlog;

import android.app.AlarmManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.widget.Toast;

import org.json.JSONObject;

/**
 * 효도 약수첩 — 알람 울림 / 알림 창의 [복용] · [나중에 다시 알림] 버튼 처리.
 */
public class MedAlarmReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context ctx, Intent intent) {
        if (ctx == null || intent == null || intent.getAction() == null) return;
        String action = intent.getAction();
        if (MedAlarmScheduler.ACTION_TAKEN.equals(action)) {
            handleTaken(ctx, intent);
        } else if (MedAlarmScheduler.ACTION_SNOOZE.equals(action)) {
            handleSnooze(ctx, intent);
        } else if (MedAlarmScheduler.ACTION_ALARM.equals(action)) {
            handleAlarmFire(ctx, intent);
        }
    }

    private void handleAlarmFire(Context ctx, Intent intent) {
        try {
            String medId = intent.getStringExtra("medId");
            String slot = intent.getStringExtra("slot");
            int code = intent.getIntExtra("code", -1);
            boolean snooze = intent.getBooleanExtra("snooze", false);

            JSONObject schedule = MedAlarmScheduler.loadSchedule(ctx);
            JSONObject entry = MedAlarmScheduler.findEntry(schedule, medId, slot);
            if (entry == null) return;

            boolean notifyOn = schedule == null || schedule.optInt("notifyOn", 1) == 1;
            AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);

            // 매일 반복: 이번 알림이 울리면 다음 날 같은 시간으로 다시 예약합니다.
            if (notifyOn && !snooze && code >= 0) {
                MedAlarmScheduler.scheduleDaily(ctx, am, code, entry, System.currentTimeMillis());
            }
            if (!notifyOn) return;

            long now = System.currentTimeMillis();
            String dk = MedAlarmScheduler.dateKey(now);
            SharedPreferences sp = MedAlarmScheduler.prefs(ctx);
            String taken = sp.getString(MedAlarmScheduler.takenKey(dk, medId, slot), "");
            if (taken != null && !taken.isEmpty()) return; // 이미 복용 완료 → 중복 알림 방지

            MedAlarmNotifier.show(ctx, medId, slot, entry, snooze, false, code, dk);
        } catch (Exception ignore) {}
    }

    private void handleTaken(Context ctx, Intent intent) {
        try {
            boolean test = intent.getBooleanExtra("test", false);
            if (test) {
                MedAlarmNotifier.cancel(ctx, MedAlarmNotifier.TEST_ID);
                toast(ctx, "알림 시험 완료! 실제 알림에서는 '복용'을 누르면 복용 완료로 기록돼요");
                return;
            }
            String medId = intent.getStringExtra("medId");
            String slot = intent.getStringExtra("slot");
            int code = intent.getIntExtra("code", -1);
            long now = System.currentTimeMillis();
            String dk = intent.getStringExtra("dateKey");
            if (dk == null || dk.isEmpty()) dk = MedAlarmScheduler.dateKey(now);
            String timeLabel = MedAlarmScheduler.koTimeLabel(now);

            JSONObject schedule = MedAlarmScheduler.loadSchedule(ctx);
            JSONObject entry = MedAlarmScheduler.findEntry(schedule, medId, slot);
            String name = entry != null ? entry.optString("medName", "약") : "약";

            SharedPreferences sp = MedAlarmScheduler.prefs(ctx);
            sp.edit().putString(MedAlarmScheduler.takenKey(dk, medId, slot), timeLabel).apply();

            JSONObject pending = new JSONObject();
            pending.put("type", "taken");
            pending.put("dateKey", dk);
            pending.put("medId", medId);
            pending.put("slot", slot);
            pending.put("timeLabel", timeLabel);
            pending.put("ts", now);
            MedAlarmScheduler.appendPendingAction(ctx, pending);

            MedAlarmNotifier.cancel(ctx, MedAlarmNotifier.idFor(medId, slot));
            if (code >= 0) {
                AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
                MedAlarmScheduler.cancelSnooze(ctx, am, code);
            }
            toast(ctx, "✅ " + name + " 복용 완료로 기록했어요");
            MedAlarmPlugin.dispatchAction(pending);
        } catch (Exception ignore) {}
    }

    private void handleSnooze(Context ctx, Intent intent) {
        try {
            boolean test = intent.getBooleanExtra("test", false);
            if (test) {
                MedAlarmNotifier.cancel(ctx, MedAlarmNotifier.TEST_ID);
                toast(ctx, "알림 시험 완료! 실제 알림에서는 10분 뒤에 다시 알려 드려요");
                return;
            }
            String medId = intent.getStringExtra("medId");
            String slot = intent.getStringExtra("slot");
            int code = intent.getIntExtra("code", -1);
            MedAlarmNotifier.cancel(ctx, MedAlarmNotifier.idFor(medId, slot));

            if (code >= 0) {
                JSONObject schedule = MedAlarmScheduler.loadSchedule(ctx);
                JSONObject entry = MedAlarmScheduler.findEntry(schedule, medId, slot);
                if (entry != null) {
                    AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
                    MedAlarmScheduler.scheduleSnooze(ctx, am, code, entry, MedAlarmScheduler.SNOOZE_MINUTES * 60L * 1000L);
                    toast(ctx, "⏰ " + MedAlarmScheduler.SNOOZE_MINUTES + "분 뒤에 다시 알려 드릴게요");
                }
            }
        } catch (Exception ignore) {}
    }

    private void toast(Context ctx, String msg) {
        try {
            Toast.makeText(ctx.getApplicationContext(), msg, Toast.LENGTH_LONG).show();
        } catch (Exception ignore) {}
    }
}
