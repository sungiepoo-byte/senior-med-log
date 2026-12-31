package com.sungiepoo.seniormedlog;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;

import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;

import org.json.JSONObject;

/**
 * 효도 약수첩 — 복용 알림 표시(복용 / 나중에 다시 알림 액션 버튼 포함).
 */
final class MedAlarmNotifier {

    static final String CH_SOUND = "med_alarm_sound_v1";
    static final String CH_SILENT = "med_alarm_silent_v1";
    static final int TEST_ID = 987654;

    private MedAlarmNotifier() {}

    static void ensureChannels(Context ctx) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return;
        try {
            NotificationManager nm = ctx.getSystemService(NotificationManager.class);
            if (nm == null) return;
            if (nm.getNotificationChannel(CH_SOUND) == null) {
                NotificationChannel ch = new NotificationChannel(CH_SOUND, "복용 알림 (소리)", NotificationManager.IMPORTANCE_HIGH);
                ch.setDescription("약 드실 시간에 울리는 알림");
                ch.enableVibration(true);
                nm.createNotificationChannel(ch);
            }
            if (nm.getNotificationChannel(CH_SILENT) == null) {
                NotificationChannel ch = new NotificationChannel(CH_SILENT, "복용 알림 (무음)", NotificationManager.IMPORTANCE_HIGH);
                ch.setDescription("약 드실 시간에 조용히 뜨는 알림");
                ch.setSound(null, null);
                ch.enableVibration(true);
                nm.createNotificationChannel(ch);
            }
        } catch (Exception ignore) {}
    }

    static int idFor(String medId, String slot) {
        int h = ((medId == null ? "" : medId) + "|" + (slot == null ? "" : slot)).hashCode() & 0x3fffffff;
        return 100000 + h;
    }

    private static int piFlags() {
        return PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M ? PendingIntent.FLAG_IMMUTABLE : 0);
    }

    static void show(Context ctx, String medId, String slot, JSONObject entry, boolean snooze, boolean test, int code, String dateKey) {
        try {
            ensureChannels(ctx);
            String slotLabel = entry != null ? entry.optString("slotLabel", "") : "";
            String medName = entry != null ? entry.optString("medName", "약") : "약";
            String time = entry != null ? entry.optString("time", "") : "";
            String memo = entry != null ? entry.optString("memo", "") : "";
            boolean sound = entry == null || entry.optInt("sound", 1) == 1;

            String title = test ? "💊 알림 시험 · 효도 약수첩" : ("💊 " + slotLabel + " 약 드실 시간이에요");
            String text = test
                ? (medName + " · " + slotLabel + " " + time + " · 이렇게 알려 드려요")
                : (medName + " · " + slotLabel + " " + time + (memo.isEmpty() ? "" : " · " + memo));
            if (!test && snooze) title = "⏰ 다시 알려 드려요 · " + slotLabel + " 약";

            Intent open = new Intent(ctx, MainActivity.class);
            open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            int contentReq = test ? 910003 : (code * 4 + 3);
            PendingIntent contentPI = PendingIntent.getActivity(ctx, contentReq, open, piFlags());

            NotificationCompat.Builder b = new NotificationCompat.Builder(ctx, sound ? CH_SOUND : CH_SILENT)
                .setSmallIcon(R.drawable.ic_stat_pill)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(new NotificationCompat.BigTextStyle().bigText(text))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .setAutoCancel(true)
                .setContentIntent(contentPI)
                .setWhen(System.currentTimeMillis())
                .setShowWhen(true)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC);

            // 액션 1: 복용
            Intent taken = new Intent(ctx, MedAlarmReceiver.class);
            taken.setAction(MedAlarmScheduler.ACTION_TAKEN);
            taken.setData(Uri.parse("medalarm://action/taken/" + (test ? "test" : String.valueOf(code))));
            taken.putExtra("medId", medId);
            taken.putExtra("slot", slot);
            taken.putExtra("dateKey", dateKey);
            taken.putExtra("code", code);
            taken.putExtra("test", test);
            int takenReq = test ? 910001 : (code * 4 + 1);
            PendingIntent takenPI = PendingIntent.getBroadcast(ctx, takenReq, taken, piFlags());
            b.addAction(0, "복용", takenPI);

            // 액션 2: 나중에 다시 알림 (10분 뒤)
            Intent later = new Intent(ctx, MedAlarmReceiver.class);
            later.setAction(MedAlarmScheduler.ACTION_SNOOZE);
            later.setData(Uri.parse("medalarm://action/snooze/" + (test ? "test" : String.valueOf(code))));
            later.putExtra("medId", medId);
            later.putExtra("slot", slot);
            later.putExtra("dateKey", dateKey);
            later.putExtra("code", code);
            later.putExtra("test", test);
            int laterReq = test ? 910002 : (code * 4 + 2);
            PendingIntent laterPI = PendingIntent.getBroadcast(ctx, laterReq, later, piFlags());
            b.addAction(0, "나중에 다시 알림", laterPI);

            int id = test ? TEST_ID : idFor(medId, slot);
            NotificationManagerCompat.from(ctx).notify(id, b.build());
        } catch (Exception ignore) {}
    }

    static void cancel(Context ctx, int id) {
        try {
            NotificationManagerCompat.from(ctx).cancel(id);
        } catch (Exception ignore) {}
    }
}
