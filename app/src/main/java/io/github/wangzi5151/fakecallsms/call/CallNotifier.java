package io.github.wangzi5151.fakecallsms.call;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Person;
import android.content.Context;
import android.os.Build;

import io.github.wangzi5151.fakecallsms.MainActivity;
import io.github.wangzi5151.fakecallsms.R;
import io.github.wangzi5151.fakecallsms.util.Channels;

/**
 * 来电通知。
 *
 * <p>Android 12+ 使用系统渲染的 {@link Notification.CallStyle}（与真实来电一致的
 * 全屏接听/拒接界面）；Android 8-11 使用全屏 Intent + 悬浮通知操作按钮。</p>
 */
public final class CallNotifier {

    public static final int NOTIF_ID = 1001;
    public static final int MISSED_NOTIF_ID = 1002;

    private CallNotifier() {
    }

    public static void post(Context ctx, Notification n) {
        NotificationManager nm = manager(ctx);
        if (nm != null) {
            nm.notify(NOTIF_ID, n);
        }
    }

    public static void cancel(Context ctx) {
        NotificationManager nm = manager(ctx);
        if (nm != null) {
            nm.cancel(NOTIF_ID);
        }
    }

    /** 来电中通知（可全屏）。 */
    public static Notification incoming(Context ctx, String name, String number,
                                        PendingIntent answer, PendingIntent decline,
                                        PendingIntent fullScreen) {
        Channels.ensure(ctx);
        String title = displayName(name, number);
        Notification.Builder b = new Notification.Builder(ctx, Channels.CALLS)
                .setSmallIcon(R.drawable.ic_call)
                .setContentTitle(title)
                .setContentText(ctx.getString(R.string.notif_incoming)
                        + (number == null || number.isEmpty() ? "" : " · " + number))
                .setCategory(Notification.CATEGORY_CALL)
                .setOngoing(true)
                .setAutoCancel(false)
                .setContentIntent(fullScreen)
                .setFullScreenIntent(fullScreen, true);
        if (Build.VERSION.SDK_INT >= 31) {
            b.setStyle(incomingStyle(title, answer, decline));
        } else {
            b.setPriority(Notification.PRIORITY_MAX)
                    .addAction(new Notification.Action.Builder(
                            R.drawable.ic_call, ctx.getString(R.string.btn_answer), answer).build())
                    .addAction(new Notification.Action.Builder(
                            R.drawable.ic_call_end, ctx.getString(R.string.btn_decline), decline).build());
        }
        return b.build();
    }

    /** 通话中（前台服务）通知。 */
    public static Notification ongoing(Context ctx, String name, String number,
                                       PendingIntent hangup, PendingIntent contentIntent) {
        Channels.ensure(ctx);
        String title = displayName(name, number);
        Notification.Builder b = new Notification.Builder(ctx, Channels.CALLS)
                .setSmallIcon(R.drawable.ic_call)
                .setContentTitle(title)
                .setContentText(ctx.getString(R.string.notif_ongoing))
                .setCategory(Notification.CATEGORY_CALL)
                .setOngoing(true)
                .setContentIntent(contentIntent);
        if (Build.VERSION.SDK_INT >= 31) {
            b.setStyle(ongoingStyle(title, hangup));
        } else {
            b.setPriority(Notification.PRIORITY_DEFAULT)
                    .addAction(new Notification.Action.Builder(
                            R.drawable.ic_call_end, ctx.getString(R.string.btn_hangup), hangup).build());
        }
        return b.build();
    }

    /** 未接来电通知（超时未接听）。 */
    public static void postMissed(Context ctx, String name, String number) {
        Channels.ensure(ctx);
        PendingIntent pi = PendingIntent.getActivity(
                ctx, 3001,
                new android.content.Intent(ctx, MainActivity.class)
                        .setFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification n = new Notification.Builder(ctx, Channels.CALLS)
                .setSmallIcon(R.drawable.ic_call_end)
                .setContentTitle(ctx.getString(R.string.notif_missed))
                .setContentText(displayName(name, number))
                .setContentIntent(pi)
                .setAutoCancel(true)
                .setPriority(Notification.PRIORITY_DEFAULT)
                .build();
        NotificationManager nm = manager(ctx);
        if (nm != null) {
            nm.notify(MISSED_NOTIF_ID, n);
        }
    }

    public static void cancelMissed(Context ctx) {
        NotificationManager nm = manager(ctx);
        if (nm != null) {
            nm.cancel(MISSED_NOTIF_ID);
        }
    }

    private static String displayName(String name, String number) {
        if (name != null && !name.isEmpty()) {
            return name;
        }
        return number == null || number.isEmpty() ? "模拟来电" : number;
    }

    private static NotificationManager manager(Context ctx) {
        return (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
    }

    // ---- API 31+ ----

    private static Notification.Style incomingStyle(String title, PendingIntent answer,
                                                    PendingIntent decline) {
        Person person = new Person.Builder().setName(title).setImportant(true).build();
        return Notification.CallStyle.forIncomingCall(person, answer, decline);
    }

    private static Notification.Style ongoingStyle(String title, PendingIntent hangup) {
        Person person = new Person.Builder().setName(title).setImportant(true).build();
        return Notification.CallStyle.forOngoingCall(person, hangup);
    }
}
