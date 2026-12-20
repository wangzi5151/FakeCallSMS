package io.github.wangzi5151.fakecallsms.call;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

import io.github.wangzi5151.fakecallsms.util.Prefs;

/** 定时来电到点触发。 */
public class ScheduledCallReceiver extends BroadcastReceiver {

    private static final String TAG = "ScheduledCallReceiver";

    public static final String ACTION_FIRE = "io.github.wangzi5151.fakecallsms.ACTION_FIRE_CALL";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !ACTION_FIRE.equals(intent.getAction())) {
            return;
        }
        long at = Prefs.longVal(context, Prefs.PENDING_CALL_AT, 0);
        if (at <= 0) {
            return;
        }
        // 防止重复触发
        Prefs.remove(context, Prefs.PENDING_CALL_AT);
        if (at > System.currentTimeMillis() + 60_000) {
            Log.i(TAG, "fired too early, ignore");
            return;
        }
        String number = Prefs.str(context, Prefs.PENDING_CALL_NUMBER, "");
        String name = Prefs.str(context, Prefs.PENDING_CALL_NAME, "");
        int timeout = Prefs.intVal(context, Prefs.PENDING_CALL_TIMEOUT, 15);
        Log.i(TAG, "fire call to " + number);
        CallController.get(context).startIncomingCall(number, name, timeout);
    }
}
