package io.github.wangzi5151.fakecallsms.sms;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

import io.github.wangzi5151.fakecallsms.util.Prefs;

/** 定时短信到点触发。 */
public class ScheduledSmsReceiver extends BroadcastReceiver {

    private static final String TAG = "ScheduledSmsReceiver";

    public static final String ACTION_FIRE = "io.github.wangzi5151.fakecallsms.ACTION_FIRE_SMS";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !ACTION_FIRE.equals(intent.getAction())) {
            return;
        }
        long at = Prefs.longVal(context, Prefs.PENDING_SMS_AT, 0);
        if (at <= 0) {
            return;
        }
        Prefs.remove(context, Prefs.PENDING_SMS_AT);
        if (at > System.currentTimeMillis() + 60_000) {
            Log.i(TAG, "fired too early, ignore");
            return;
        }
        String number = Prefs.str(context, Prefs.PENDING_SMS_NUMBER, "");
        String body = Prefs.str(context, Prefs.PENDING_SMS_BODY, "");
        Log.i(TAG, "fire sms to " + number);
        SmsController.deliver(context, number, body, null);
    }
}
