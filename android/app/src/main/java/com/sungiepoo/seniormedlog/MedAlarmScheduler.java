package com.sungiepoo.seniormedlog;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Locale;

/**
 * 효도 약수첩 — 네이티브 백그라운드 복용 알림 스케줄러.
 * JS(WebView)가 넘겨준 스케줄을 SharedPreferences 에 보관하고 AlarmManager 에 등록합니다.
 */
final class MedAlarmScheduler {

    static final String PREFS = "med_alarm_prefs";
    static final String KEY_SCHEDULE = "schedule_json";
    static final String KEY_CODES = "scheduled_codes";
    static final String KEY_PENDING = "pending_actions";
    static final String KEY_TAKEN_PREFIX = "taken_";

    static final String ACTION_ALARM = "com.sungiepoo.seniormedlog.action.MED_ALARM";
    static final String ACTION_TAKEN = "com.sungiepoo.seniormedlog.action.MED_TAKEN";
    static final String ACTION_SNOOZE = "com.sungiepoo.seniormedlog.action.MED_SNOOZE";

    static final int BASE_CODE = 1000;
    static final int SNOOZE_OFFSET = 5000;
    static final int SNOOZE_MINUTES = 10;

    private MedAlarmScheduler() {}

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static String dateKey(long timeMs) {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.KOREA).format(new Date(timeMs));
    }

    static String takenKey(String dateKey, String medId, String slot) {
        return KEY_TAKEN_PREFIX + dateKey + "_" + medId + "_" + slot;
    }

    static String koTimeLabel(long timeMs) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(timeMs);
        int h = c.get(Calendar.HOUR_OF_DAY);
        String ap = h < 12 ? "오전" : "오후";
        int hh = h % 12 == 0 ? 12 : h % 12;
        return ap + " " + hh + ":" + String.format(Locale.US, "%02d", c.get(Calendar.MINUTE));
    }

    static JSONObject loadSchedule(Context ctx) {
        try {
            return new JSONObject(prefs(ctx).getString(KEY_SCHEDULE, "{}"));
        } catch (Exception e) {
            return null;
        }
    }

    static JSONObject findEntry(JSONObject schedule, String medId, String slot) {
        if (schedule == null || medId == null || slot == null) return null;
        JSONArray entries = schedule.optJSONArray("entries");
        if (entries == null) return null;
        for (int i = 0; i < entries.length(); i++) {
            JSONObject e = entries.optJSONObject(i);
            if (e != null && medId.equals(e.optString("medId")) && slot.equals(e.optString("slot"))) return e;
        }
        return null;
    }

    static boolean canScheduleExact(Context ctx) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
            return am != null && am.canScheduleExactAlarms();
        }
        return true;
    }

    private static int piFlags(int base) {
        return base | (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M ? PendingIntent.FLAG_IMMUTABLE : 0);
    }

    private static long nextTriggerMs(int minuteOfDay, long now) {
        int mins = ((minuteOfDay % 1440) + 1440) % 1440;
        Calendar cal = Calendar.getInstance();
        cal.setTimeInMillis(now);
        cal.set(Calendar.HOUR_OF_DAY, mins / 60);
        cal.set(Calendar.MINUTE, mins % 60);
        cal.set(Calendar.SECOND, 0);
        cal.set(Calendar.MILLISECOND, 0);
        if (cal.getTimeInMillis() <= now + 1000L) {
            cal.add(Calendar.DAY_OF_YEAR, 1);
        }
        return cal.getTimeInMillis();
    }

    private static void setAlarm(AlarmManager am, long triggerAt, PendingIntent pi) {
        if (am == null) return;
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (am.canScheduleExactAlarms()) {
                    am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi);
                } else {
                    am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi);
                }
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi);
            } else {
                am.setExact(AlarmManager.RTC_WAKEUP, triggerAt, pi);
            }
        } catch (SecurityException e) {
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi);
                } else {
                    am.set(AlarmManager.RTC_WAKEUP, triggerAt, pi);
                }
            } catch (Exception ignore) {}
        }
    }

    private static PendingIntent alarmPendingIntent(Context ctx, int code, JSONObject entry, boolean snooze, boolean forCreate) {
        Intent intent = new Intent(ctx, MedAlarmReceiver.class);
        intent.setAction(ACTION_ALARM);
        intent.setData(Uri.parse((snooze ? "medalarm://snooze/" : "medalarm://alarm/") + code));
        if (forCreate && entry != null) {
            intent.putExtra("medId", entry.optString("medId"));
            intent.putExtra("slot", entry.optString("slot"));
            intent.putExtra("code", code);
            intent.putExtra("snooze", snooze);
        }
        int base = forCreate ? PendingIntent.FLAG_UPDATE_CURRENT : PendingIntent.FLAG_NO_CREATE;
        int flags = piFlags(base);
        int req = snooze ? code + SNOOZE_OFFSET : code;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            return PendingIntent.getBroadcast(ctx, req, intent, flags);
        }
        return PendingIntent.getBroadcast(ctx, req, intent, base);
    }

    static void scheduleDaily(Context ctx, AlarmManager am, int code, JSONObject entry, long now) {
        if (entry == null) return;
        int triggerMin = entry.optInt("triggerMin", 480);
        long at = nextTriggerMs(triggerMin, now);
        PendingIntent pi = alarmPendingIntent(ctx, code, entry, false, true);
        setAlarm(am, at, pi);
    }

    static void scheduleSnooze(Context ctx, AlarmManager am, int code, JSONObject entry, long delayMs) {
        if (entry == null) return;
        long at = System.currentTimeMillis() + delayMs;
        PendingIntent pi = alarmPendingIntent(ctx, code, entry, true, true);
        setAlarm(am, at, pi);
    }

    static void cancelDaily(Context ctx, AlarmManager am, int code) {
        PendingIntent pi = alarmPendingIntent(ctx, code, null, false, false);
        if (pi != null) {
            if (am != null) am.cancel(pi);
            pi.cancel();
        }
    }

    static void cancelSnooze(Context ctx, AlarmManager am, int code) {
        PendingIntent pi = alarmPendingIntent(ctx, code, null, true, false);
        if (pi != null) {
            if (am != null) am.cancel(pi);
            pi.cancel();
        }
    }

    /**
     * JS 에서 넘어온 전체 스케줄을 저장하고 알람을 다시 등록합니다.
     * @return 이번에 등록한 알람 개수
     */
    static int applySchedule(Context ctx, String scheduleJson) {
        SharedPreferences sp = prefs(ctx);
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);

        JSONArray oldCodes;
        try {
            oldCodes = new JSONArray(sp.getString(KEY_CODES, "[]"));
        } catch (Exception e) {
            oldCodes = new JSONArray();
        }
        for (int i = 0; i < oldCodes.length(); i++) {
            int code = oldCodes.optInt(i, -1);
            if (code >= BASE_CODE) {
                cancelDaily(ctx, am, code);
                cancelSnooze(ctx, am, code);
            }
        }

        JSONObject schedule;
        try {
            schedule = new JSONObject(scheduleJson);
        } catch (Exception e) {
            return 0;
        }

        SharedPreferences.Editor ed = sp.edit();
        for (String key : new HashSet<>(sp.getAll().keySet())) {
            if (key.startsWith(KEY_TAKEN_PREFIX)) ed.remove(key);
        }
        ed.putString(KEY_SCHEDULE, scheduleJson);

        String dk = schedule.optString("dateKey", dateKey(System.currentTimeMillis()));
        JSONObject takenToday = schedule.optJSONObject("takenToday");
        if (takenToday != null) {
            Iterator<String> it = takenToday.keys();
            while (it.hasNext()) {
                String k = it.next();
                String[] parts = k.split("\\|", 2);
                if (parts.length == 2) {
                    ed.putString(takenKey(dk, parts[0], parts[1]), takenToday.optString(k, ""));
                }
            }
        }

        JSONArray newCodes = new JSONArray();
        int count = 0;
        boolean notifyOn = schedule.optInt("notifyOn", 1) == 1;
        if (notifyOn) {
            JSONArray entries = schedule.optJSONArray("entries");
            if (entries != null) {
                long now = System.currentTimeMillis();
                for (int i = 0; i < entries.length(); i++) {
                    JSONObject e = entries.optJSONObject(i);
                    if (e == null) continue;
                    int code = BASE_CODE + i;
                    scheduleDaily(ctx, am, code, e, now);
                    newCodes.put(code);
                    count++;
                }
            }
        }
        ed.putString(KEY_CODES, newCodes.toString());
        ed.apply();
        return count;
    }

    /**
     * 재부팅·앱 업데이트·시간 변경 뒤 저장된 스케줄로 알람을 복구합니다.
     */
    static void rescheduleAll(Context ctx) {
        SharedPreferences sp = prefs(ctx);
        JSONObject schedule = loadSchedule(ctx);
        if (schedule == null) return;
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        JSONArray newCodes = new JSONArray();
        boolean notifyOn = schedule.optInt("notifyOn", 1) == 1;
        if (notifyOn) {
            JSONArray entries = schedule.optJSONArray("entries");
            if (entries != null) {
                long now = System.currentTimeMillis();
                for (int i = 0; i < entries.length(); i++) {
                    JSONObject e = entries.optJSONObject(i);
                    if (e == null) continue;
                    int code = BASE_CODE + i;
                    scheduleDaily(ctx, am, code, e, now);
                    newCodes.put(code);
                }
            }
        }
        sp.edit().putString(KEY_CODES, newCodes.toString()).apply();
    }

    static synchronized void appendPendingAction(Context ctx, JSONObject action) {
        SharedPreferences sp = prefs(ctx);
        JSONArray arr;
        try {
            arr = new JSONArray(sp.getString(KEY_PENDING, "[]"));
        } catch (Exception e) {
            arr = new JSONArray();
        }
        arr.put(action);
        sp.edit().putString(KEY_PENDING, arr.toString()).apply();
    }

    static synchronized JSONArray takePendingActions(Context ctx) {
        SharedPreferences sp = prefs(ctx);
        JSONArray arr;
        try {
            arr = new JSONArray(sp.getString(KEY_PENDING, "[]"));
        } catch (Exception e) {
            arr = new JSONArray();
        }
        sp.edit().putString(KEY_PENDING, "[]").apply();
        return arr;
    }
}
