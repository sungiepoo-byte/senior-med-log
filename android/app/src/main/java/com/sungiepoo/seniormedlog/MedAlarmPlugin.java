package com.sungiepoo.seniormedlog;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;

import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;

import com.getcapacitor.JSArray;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;
import com.getcapacitor.annotation.Permission;

import org.json.JSONArray;
import org.json.JSONObject;

import java.lang.ref.WeakReference;

/**
 * 효도 약수첩 — JS(WebView) ↔ 네이티브 백그라운드 복용 알림 브리지.
 */
@CapacitorPlugin(
    name = "MedAlarm",
    permissions = { @Permission(alias = "notifications", strings = { Manifest.permission.POST_NOTIFICATIONS }) }
)
public class MedAlarmPlugin extends Plugin {

    private static WeakReference<MedAlarmPlugin> activeRef = new WeakReference<>(null);

    @Override
    public void load() {
        activeRef = new WeakReference<>(this);
        try {
            MedAlarmNotifier.ensureChannels(getContext());
        } catch (Exception ignore) {}
    }

    @Override
    protected void handleOnDestroy() {
        if (activeRef.get() == this) activeRef = new WeakReference<>(null);
        super.handleOnDestroy();
    }

    /** 알림 창의 [복용] 버튼이 처리되면 앱이 열려 있을 때 JS로 즉시 알려 줍니다. */
    static void dispatchAction(JSONObject action) {
        final MedAlarmPlugin p = activeRef.get();
        if (p == null || action == null) return;
        try {
            final JSObject data = JSObject.fromJSONObject(action);
            new Handler(Looper.getMainLooper()).post(() -> {
                try {
                    p.notifyListeners("action", data);
                } catch (Exception ignore) {}
            });
        } catch (Exception ignore) {}
    }

    /** JS의 전체 스케줄(약·시간대·시간·미리알림·오늘 복용 상태)을 받아 알람을 다시 등록합니다. */
    @PluginMethod
    public void sync(PluginCall call) {
        JSObject schedule = call.getObject("schedule");
        if (schedule == null) {
            call.reject("schedule is required");
            return;
        }
        try {
            int n = MedAlarmScheduler.applySchedule(getContext(), schedule.toString());
            JSObject res = new JSObject();
            res.put("ok", true);
            res.put("scheduled", n);
            res.put("exact", MedAlarmScheduler.canScheduleExact(getContext()));
            call.resolve(res);
        } catch (Exception e) {
            call.reject("sync failed: " + e.getMessage());
        }
    }

    /** 알림 창에서 누른 [복용] 기록을 가져오고 비웁니다. */
    @PluginMethod
    public void getPendingActions(PluginCall call) {
        JSONArray arr = MedAlarmScheduler.takePendingActions(getContext());
        JSArray out = new JSArray();
        for (int i = 0; i < arr.length(); i++) {
            try {
                out.put(arr.get(i));
            } catch (Exception ignore) {}
        }
        JSObject res = new JSObject();
        res.put("actions", out);
        call.resolve(res);
    }

    @PluginMethod
    public void getStatus(PluginCall call) {
        Context ctx = getContext();
        boolean notifyGranted;
        if (Build.VERSION.SDK_INT >= 33) {
            notifyGranted = ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED;
        } else {
            notifyGranted = NotificationManagerCompat.from(ctx).areNotificationsEnabled();
        }
        boolean enabled = NotificationManagerCompat.from(ctx).areNotificationsEnabled();
        int scheduled = 0;
        try {
            scheduled = new JSONArray(MedAlarmScheduler.prefs(ctx).getString(MedAlarmScheduler.KEY_CODES, "[]")).length();
        } catch (Exception ignore) {}
        JSObject res = new JSObject();
        res.put("notifyGranted", notifyGranted);
        res.put("notificationsEnabled", enabled);
        res.put("exactAlarm", MedAlarmScheduler.canScheduleExact(ctx));
        res.put("canAskExact", Build.VERSION.SDK_INT >= Build.VERSION_CODES.S);
        res.put("scheduled", scheduled);
        res.put("sdk", Build.VERSION.SDK_INT);
        call.resolve(res);
    }

    @PluginMethod
    public void openNotificationSettings(PluginCall call) {
        try {
            Context ctx = getContext();
            Intent i;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                i = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS);
                i.putExtra(Settings.EXTRA_APP_PACKAGE, ctx.getPackageName());
            } else {
                i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
                i.setData(Uri.parse("package:" + ctx.getPackageName()));
            }
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
            call.resolve();
        } catch (Exception e) {
            call.reject("openNotificationSettings failed: " + e.getMessage());
        }
    }

    @PluginMethod
    public void openExactAlarmSettings(PluginCall call) {
        try {
            Context ctx = getContext();
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                Intent i = new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM);
                i.setData(Uri.parse("package:" + ctx.getPackageName()));
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                try {
                    ctx.startActivity(i);
                } catch (Exception e) {
                    Intent j = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
                    j.setData(Uri.parse("package:" + ctx.getPackageName()));
                    j.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    ctx.startActivity(j);
                }
            }
            call.resolve();
        } catch (Exception e) {
            call.reject("openExactAlarmSettings failed: " + e.getMessage());
        }
    }

    /** 알림 시험: 액션 버튼이 달린 실제 알림 창을 바로 띄웁니다. */
    @PluginMethod
    public void testNotification(PluginCall call) {
        try {
            Context ctx = getContext();
            JSONObject schedule = MedAlarmScheduler.loadSchedule(ctx);
            JSONObject entry = null;
            if (schedule != null) {
                JSONArray entries = schedule.optJSONArray("entries");
                if (entries != null && entries.length() > 0) entry = entries.optJSONObject(0);
            }
            if (entry == null) {
                entry = new JSONObject();
                entry.put("medName", "혈압약 (예시)");
                entry.put("slotLabel", "아침");
                entry.put("time", "08:00");
                entry.put("memo", "");
                entry.put("sound", 1);
            }
            String dk = MedAlarmScheduler.dateKey(System.currentTimeMillis());
            MedAlarmNotifier.show(ctx, "test", "test", entry, false, true, 0, dk);
            call.resolve();
        } catch (Exception e) {
            call.reject("testNotification failed: " + e.getMessage());
        }
    }
}
