package io.github.wangzi5151.fakecallsms.sms;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.util.Log;

import io.github.wangzi5151.fakecallsms.call.CallScheduler;
import io.github.wangzi5151.fakecallsms.util.Prefs;

/** 定时短信。 */
public final class SmsScheduler {

    private static final String TAG = "SmsScheduler";

    private SmsScheduler() {
    }

    private static PendingIntent pi(Context ctx) {
        Intent i = new Intent(ctx, ScheduledSmsReceiver.class)
                .setAction(ScheduledSmsReceiver.ACTION_FIRE);
        return PendingIntent.getBroadcast(
                ctx, 4002, i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    public static boolean schedule(Context ctx, long atMs, String number, String body) {
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        if (am == null) {
            return false;
        }
        Prefs.putLong(ctx, Prefs.PENDING_SMS_AT, atMs);
        Prefs.putStr(ctx, Prefs.PENDING_SMS_NUMBER, number == null ? "" : number);
        Prefs.putStr(ctx, Prefs.PENDING_SMS_BODY, body == null ? "" : body);

        boolean exact = CallScheduler.canExact(ctx);
        try {
            if (exact) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, pi(ctx));
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, pi(ctx));
            }
        } catch (SecurityException e) {
            Log.w(TAG, "exact alarm denied, fallback", e);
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
        Prefs.remove(ctx, Prefs.PENDING_SMS_AT);
        Prefs.remove(ctx, Prefs.PENDING_SMS_NUMBER);
        Prefs.remove(ctx, Prefs.PENDING_SMS_BODY);
    }

    public static long pendingAt(Context ctx) {
        return Prefs.longVal(ctx, Prefs.PENDING_SMS_AT, 0);
    }

    /** 重启恢复。 */
    public static void rescheduleFromPrefs(Context ctx) {
        long at = pendingAt(ctx);
        if (at <= 0) {
            return;
        }
        String number = Prefs.str(ctx, Prefs.PENDING_SMS_NUMBER, "");
        String body = Prefs.str(ctx, Prefs.PENDING_SMS_BODY, "");
        Prefs.remove(ctx, Prefs.PENDING_SMS_AT);

        if (at > System.currentTimeMillis() + 1000) {
            schedule(ctx, at, number, body);
        } else if (at > System.currentTimeMillis() - 60_000) {
            SmsController.deliver(ctx, number, body, null);
        }
        // 过期超过 60 秒的定时短信直接丢弃
    }
}
