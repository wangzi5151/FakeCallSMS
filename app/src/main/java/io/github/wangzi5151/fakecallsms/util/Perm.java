package io.github.wangzi5151.fakecallsms.util;

import android.Manifest;
import android.app.Activity;
import android.app.NotificationManager;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;

/** 运行时权限辅助。 */
public final class Perm {

    private Perm() {
    }

    public static boolean has(Context c, String permission) {
        return c.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED;
    }

    public static boolean notificationsEnabled(Context c) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) {
            return false;
        }
        if (Build.VERSION.SDK_INT >= 33) {
            return has(c, Manifest.permission.POST_NOTIFICATIONS);
        }
        return nm.areNotificationsEnabled();
    }

    /** 需要在运行时申请的危险权限。 */
    public static String[] runtimePermissions() {
        if (Build.VERSION.SDK_INT >= 33) {
            return new String[]{
                    Manifest.permission.POST_NOTIFICATIONS,
                    Manifest.permission.WRITE_CALL_LOG,
                    Manifest.permission.READ_CONTACTS,
                    Manifest.permission.READ_SMS,
            };
        }
        return new String[]{
                Manifest.permission.WRITE_CALL_LOG,
                Manifest.permission.READ_CONTACTS,
                Manifest.permission.READ_SMS,
        };
    }

    public static void request(Activity a, int requestCode) {
        a.requestPermissions(runtimePermissions(), requestCode);
    }

    /** Android 14+ 检查「全屏 Intent」权限是否可用（被系统关掉时锁屏来电不会全屏）。 */
    public static boolean canUseFullScreenIntent(Context c) {
        if (Build.VERSION.SDK_INT < 34) {
            return true;
        }
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        return nm != null && nm.canUseFullScreenIntent();
    }
}
