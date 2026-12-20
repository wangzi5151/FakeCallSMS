package io.github.wangzi5151.fakecallsms.call;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.util.Log;

import io.github.wangzi5151.fakecallsms.util.Prefs;

/** 定时来电：AlarmManager 精确闹钟（Shizuku 可 appops 放行 SCHEDULE_EXACT_ALARM）。 */
public final class CallScheduler {

    private static final String TAG = "CallScheduler";

    private CallScheduler() {
    }

    private static PendingIntent pi(Context ctx) {
        Intent i = new Intent(ctx, ScheduledCallReceiver.class)
                .setAction(ScheduledCallReceiver.ACTION_FIRE);
        return PendingIntent.getBroadcast(
                ctx, 4001, i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    /** 是否能使用精确闹钟。 */
    public static boolean canExact(Context ctx) {
        if (Build.VERSION.SDK_INT < 31) {
            return true;
        }
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        return am != null && am.canScheduleExactAlarms();
    }

    /** 定时触发；返回是否使用了精确闹钟。 */
    public static boolean schedule(Context ctx, long atMs, String number, String name,
                                   int ringTimeoutSec) {
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        if (am == null) {
            return false;
        }
        Prefs.putLong(ctx, Prefs.PENDING_CALL_AT, atMs);
        Prefs.putStr(ctx, Prefs.PENDING_CALL_NUMBER, number == null ? "" : number);
        Prefs.putStr(ctx, Prefs.PENDING_CALL_NAME, name == null ? "" : name);
        Prefs.putInt(ctx, Prefs.PENDING_CALL_TIMEOUT, ringTimeoutSec);

        boolean exact = canExact(ctx);
        try {
            if (exact) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, pi(ctx));
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, pi(ctx));
            }
        } catch (SecurityException e) {
            Log.w(TAG, "exact alarm denied, fallback to inexact", e);
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, pi(ctx));
            exact = false;
        }
        return exact;
    }

    public static void cancel(Context ctx) {
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        if (am != null) {
            am.cancel(pi(ctx));
        }
        Prefs.remove(ctx, Prefs.PENDING_CALL_AT);
        Prefs.remove(ctx, Prefs.PENDING_CALL_NUMBER);
        Prefs.remove(ctx, Prefs.PENDING_CALL_NAME);
        Prefs.remove(ctx, Prefs.PENDING_CALL_TIMEOUT);
    }

    public static long pendingAt(Context ctx) {
        return Prefs.longVal(ctx, Prefs.PENDING_CALL_AT, 0);
    }

    /** 重启后恢复：未到期重新上闹钟，已过期立即触发。 */
    public static void rescheduleFromPrefs(Context ctx) {
        long at = pendingAt(ctx);
        if (at <= 0) {
            return;
        }
        String number = Prefs.str(ctx, Prefs.PENDING_CALL_NUMBER, "");
        String name = Prefs.str(ctx, Prefs.PENDING_CALL_NAME, "");
        int timeout = Prefs.intVal(ctx, Prefs.PENDING_CALL_TIMEOUT, 15);
        Prefs.remove(ctx, Prefs.PENDING_CALL_AT);

        if (at > System.currentTimeMillis() + 1000) {
            schedule(ctx, at, number, name, timeout);
        } else if (at > System.currentTimeMillis() - 60_000) {
            // 过期 60 秒内视为“刚错过”，立即补发
            CallController.get(ctx).startIncomingCall(number, name, timeout);
        }
        // 过期更久的任务直接丢弃，避免开机后突兀地弹出来电
    }
}
