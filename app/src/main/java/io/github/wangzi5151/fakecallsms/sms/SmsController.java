package io.github.wangzi5151.fakecallsms.sms;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Person;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.provider.Telephony;
import android.util.Log;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import io.github.wangzi5151.fakecallsms.MainActivity;
import io.github.wangzi5151.fakecallsms.R;
import io.github.wangzi5151.fakecallsms.util.Channels;
import io.github.wangzi5151.fakecallsms.util.Prefs;
import io.github.wangzi5151.fakecallsms.util.ShizukuHelper;

/**
 * 模拟短信投递，按能力自动降级：
 *
 * <ol>
 *   <li>root Shizuku：构造 PDU 注入系统级 {@code SMS_RECEIVED} 广播，
 *       由默认短信应用弹出真实系统通知并入库（最“系统级”）；</li>
 *   <li>adb Shizuku / 默认短信应用：写入系统短信数据库
 *       （{@code content://sms/inbox}，信息应用可见）+ 本地通知；</li>
 *   <li>无任何特权：仅本地通知（外观与系统短信一致）。</li>
 * </ol>
 */
public final class SmsController {

    public static final int NOTIF_ID = 2001;

    private static final String TAG = "SmsController";
    private static final ExecutorService EXEC = Executors.newSingleThreadExecutor();

    public interface DeliveredCallback {
        void onDelivered(String status);
    }

    private SmsController() {
    }

    public static boolean isDefaultSmsApp(Context ctx) {
        try {
            String def = Telephony.Sms.getDefaultSmsPackage(ctx);
            return ctx.getPackageName().equals(def);
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** 异步投递，回调在主线程。 */
    public static void deliver(final Context ctx, final String number, final String body,
                               final DeliveredCallback cb) {
        final Context app = ctx.getApplicationContext();
        EXEC.execute(new Runnable() {
            @Override
            public void run() {
                final String status = deliverSync(app, number, body);
                new android.os.Handler(android.os.Looper.getMainLooper()).post(new Runnable() {
                    @Override
                    public void run() {
                        if (cb != null) {
                            cb.onDelivered(status);
                        }
                    }
                });
            }
        });
    }

    /** 工作线程执行。返回状态描述。 */
    static String deliverSync(Context ctx, String number, String body) {
        // 1) root：注入真实系统广播
        if (ShizukuHelper.authorized() && ShizukuHelper.isRoot()) {
            ShizukuHelper.Result r = ShizukuHelper.exec(new String[]{
                    "am", "broadcast",
                    "-a", "android.provider.Telephony.SMS_RECEIVED",
                    "--es", "format", "3gpp",
                    "--esa", "pdus", SmsPdu.deliverHex(number, body, System.currentTimeMillis()),
                    "--receiver-include-background",
            });
            if (r != null && r.ok()) {
                Log.i(TAG, "system SMS_RECEIVED broadcast injected");
                return "已注入系统广播（真实短信通知由短信应用弹出）";
            }
            Log.w(TAG, "broadcast failed: " + r);
            // 失败则继续走本地路径
        }

        // 2) 写系统短信库
        String writeStatus;
        if (isDefaultSmsApp(ctx)) {
            writeStatus = insertSms(ctx, number, body)
                    ? "已写入系统短信库" : "写入系统短信库失败";
        } else if (ShizukuHelper.authorized()) {
            // adb/root Shizuku：appops 放行后即可写入（无需设为默认短信应用）。
            // 成功放行后记到 Prefs，避免每次都重跑 appops；insert 失败时再重试一次。
            boolean cached = Prefs.bool(ctx, Prefs.SMS_APPOPS_GRANTED, false);
            if (cached && insertSms(ctx, number, body)) {
                writeStatus = "Shizuku 放行后已写入系统短信库";
            } else {
                ShizukuHelper.Result r = ShizukuHelper.exec(new String[]{
                        "appops", "set", ctx.getPackageName(), "write_sms", "allow"});
                if (r != null && r.ok()) {
                    Prefs.putBool(ctx, Prefs.SMS_APPOPS_GRANTED, true);
                    writeStatus = insertSms(ctx, number, body)
                            ? "Shizuku 放行后已写入系统短信库"
                            : "Shizuku 已放行但写入失败";
                } else {
                    writeStatus = insertSms(ctx, number, body)
                            ? "已写入系统短信库"
                            : "未写入短信库（可设为默认短信应用或用 Shizuku 放行）";
                }
            }
        } else {
            writeStatus = "未写入短信库（需设为默认短信应用或 Shizuku）";
        }

        // 3) 本地通知（外观与系统短信一致）
        postNotification(ctx, number, body);
        return writeStatus + "，已显示通知";
    }

    /** 写入系统短信收件箱。 */
    static boolean insertSms(Context ctx, String number, String body) {
        try {
            ContentValues v = new ContentValues();
            v.put(Telephony.Sms.ADDRESS, number == null ? "" : number);
            v.put(Telephony.Sms.BODY, body == null ? "" : body);
            long now = System.currentTimeMillis();
            v.put(Telephony.Sms.DATE, now);
            v.put(Telephony.Sms.READ, 0);
            v.put(Telephony.Sms.SEEN, 0);
            v.put(Telephony.Sms.TYPE, Telephony.Sms.MESSAGE_TYPE_INBOX);
            try {
                long threadId = Telephony.Threads.getOrCreateThreadId(ctx, number);
                v.put(Telephony.Sms.THREAD_ID, threadId);
            } catch (RuntimeException e) {
                // 线程 id 获取失败不阻断插入
            }
            Uri uri = ctx.getContentResolver().insert(Telephony.Sms.Inbox.CONTENT_URI, v);
            return uri != null;
        } catch (SecurityException e) {
            Log.w(TAG, "insert denied", e);
            return false;
        } catch (RuntimeException e) {
            Log.w(TAG, "insert failed", e);
            return false;
        }
    }

    /** 与系统短信一致的通知（MessagingStyle）。 */
    static void postNotification(Context ctx, String number, String body) {
        Channels.ensure(ctx);
        PendingIntent pi = PendingIntent.getActivity(
                ctx, 2002,
                new Intent(ctx, MainActivity.class).setFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Notification.Builder b = new Notification.Builder(ctx, Channels.SMS)
                .setSmallIcon(R.drawable.ic_sms)
                .setContentTitle(number == null ? "短信" : number)
                .setContentText(body)
                .setContentIntent(pi)
                .setAutoCancel(true)
                .setCategory(Notification.CATEGORY_MESSAGE)
                .setPriority(Notification.PRIORITY_HIGH);

        long now = System.currentTimeMillis();
        if (Build.VERSION.SDK_INT >= 28) {
            Notification.MessagingStyle style = new Notification.MessagingStyle("模拟短信");
            style.addMessage(body, now,
                    new Person.Builder().setName(number == null ? "未知" : number).build());
            b.setStyle(style);
        } else {
            Notification.MessagingStyle style = new Notification.MessagingStyle("模拟短信");
            //noinspection deprecation
            style.addMessage(body, now, number == null ? "未知" : number);
            b.setStyle(style);
        }

        NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) {
            nm.notify(NOTIF_ID, b.build());
        }
    }
}
