package io.github.wangzi5151.fakecallsms;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import io.github.wangzi5151.fakecallsms.call.CallScheduler;
import io.github.wangzi5151.fakecallsms.sms.SmsScheduler;

/** 开机后恢复未触发的定时任务。 */
public class BootReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || intent.getAction() == null) {
            return;
        }
        String action = intent.getAction();
        if (Intent.ACTION_BOOT_COMPLETED.equals(action)
                || "android.intent.action.QUICKBOOT_POWERON".equals(action)) {
            CallScheduler.rescheduleFromPrefs(context);
            SmsScheduler.rescheduleFromPrefs(context);
        }
    }
}
