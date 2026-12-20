package io.github.wangzi5151.fakecallsms.util;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.media.AudioAttributes;
import android.net.Uri;

import io.github.wangzi5151.fakecallsms.R;

/** 通知渠道：来电（无提示音，由应用自己响铃）与短信（系统默认提示音）。 */
public final class Channels {

    public static final String CALLS = "calls";
    public static final String SMS = "sms";

    private Channels() {
    }

    public static void ensure(Context ctx) {
        NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) {
            return;
        }

        NotificationChannel calls = new NotificationChannel(
                CALLS,
                ctx.getString(R.string.notif_channel_calls),
                NotificationManager.IMPORTANCE_HIGH);
        calls.setDescription(ctx.getString(R.string.notif_channel_calls_desc));
        // 响铃由应用用 MediaPlayer 播放（可控循环/停止），通知本身不发声
        calls.setSound(null, null);
        calls.enableVibration(false);
        nm.createNotificationChannel(calls);

        NotificationChannel sms = new NotificationChannel(
                SMS,
                ctx.getString(R.string.notif_channel_sms),
                NotificationManager.IMPORTANCE_HIGH);
        sms.setDescription(ctx.getString(R.string.notif_channel_sms_desc));
        sms.setSound(
                Uri.parse("content://settings/system/notification_sound"),
                new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build());
        sms.enableVibration(true);
        sms.setVibrationPattern(new long[]{0, 250, 250, 250});
        nm.createNotificationChannel(sms);
    }
}
