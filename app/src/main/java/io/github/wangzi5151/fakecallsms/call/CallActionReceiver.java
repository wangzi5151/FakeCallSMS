package io.github.wangzi5151.fakecallsms.call;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

/** 通知栏来电操作：接听 / 拒接 / 挂断。 */
public class CallActionReceiver extends BroadcastReceiver {

    private static final String TAG = "CallActionReceiver";

    public static final String ACTION_ANSWER = "io.github.wangzi5151.fakecallsms.ACTION_ANSWER";
    public static final String ACTION_DECLINE = "io.github.wangzi5151.fakecallsms.ACTION_DECLINE";
    public static final String ACTION_HANGUP = "io.github.wangzi5151.fakecallsms.ACTION_HANGUP";

    @Override
    public void onReceive(Context context, Intent intent) {
        String action = intent.getAction();
        if (action == null) {
            return;
        }
        Log.i(TAG, "action=" + action);
        CallController c = CallController.get(context);
        switch (action) {
            case ACTION_ANSWER:
                c.answer();
                break;
            case ACTION_DECLINE:
                c.reject();
                break;
            case ACTION_HANGUP:
                c.hangup();
                break;
            default:
                break;
        }
    }
}
