package io.github.wangzi5151.fakecallsms.util;

import android.content.Context;
import android.content.SharedPreferences;

/** SharedPreferences 封装：保存用户输入与待触发任务（用于重启恢复）。 */
public final class Prefs {

    // 来电配置
    public static final String CALL_NUMBER = "call_number";
    public static final String CALL_NAME = "call_name";
    public static final String CALL_DELAY = "call_delay";
    public static final String CALL_RING_TIMEOUT = "call_ring_timeout";
    // 短信配置
    public static final String SMS_NUMBER = "sms_number";
    public static final String SMS_BODY = "sms_body";
    public static final String SMS_DELAY = "sms_delay";
    // 待触发的定时任务（重启后恢复）
    public static final String PENDING_CALL_AT = "pending_call_at";
    public static final String PENDING_CALL_NUMBER = "pending_call_number";
    public static final String PENDING_CALL_NAME = "pending_call_name";
    public static final String PENDING_CALL_TIMEOUT = "pending_call_timeout";
    public static final String PENDING_SMS_AT = "pending_sms_at";
    public static final String PENDING_SMS_NUMBER = "pending_sms_number";
    public static final String PENDING_SMS_BODY = "pending_sms_body";
    // Shizuku 已成功放行 write_sms 的缓存标记
    public static final String SMS_APPOPS_GRANTED = "sms_appops_granted";

    private static final String FILE = "fake_call_sms";

    private Prefs() {
    }

    public static SharedPreferences sp(Context c) {
        return c.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    public static String str(Context c, String key, String def) {
        return sp(c).getString(key, def);
    }

    public static void putStr(Context c, String key, String value) {
        sp(c).edit().putString(key, value).apply();
    }

    public static int intVal(Context c, String key, int def) {
        return sp(c).getInt(key, def);
    }

    public static void putInt(Context c, String key, int value) {
        sp(c).edit().putInt(key, value).apply();
    }

    public static long longVal(Context c, String key, long def) {
        return sp(c).getLong(key, def);
    }

    public static void putLong(Context c, String key, long value) {
        sp(c).edit().putLong(key, value).apply();
    }

    public static void remove(Context c, String key) {
        sp(c).edit().remove(key).apply();
    }

    public static boolean bool(Context c, String key, boolean def) {
        return sp(c).getBoolean(key, def);
    }

    public static void putBool(Context c, String key, boolean value) {
        sp(c).edit().putBoolean(key, value).apply();
    }
}
