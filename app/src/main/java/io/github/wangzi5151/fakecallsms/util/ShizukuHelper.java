package io.github.wangzi5151.fakecallsms.util;

import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import io.github.wangzi5151.fakecallsms.sms.SmsPdu;
import moe.shizuku.server.IRemoteProcess;
import moe.shizuku.server.IShizukuService;
import rikka.shizuku.Shizuku;

/**
 * Shizuku 支持：以 adb / root 身份执行系统命令。
 *
 * <p>能力对照：</p>
 * <ul>
 *   <li>adb / root：pm grant 运行时权限、appops set（write_sms / schedule_exact_alarm /
 *       use_full_screen_intent）</li>
 *   <li>仅 root：发送受保护广播 android.provider.Telephony.SMS_RECEIVED（AMS 只放行
 *       ROOT/SYSTEM 等 uid，shell 会被拒绝）</li>
 * </ul>
 */
public final class ShizukuHelper {

    private static final String TAG = "ShizukuHelper";
    private static final ExecutorService EXEC = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    /** 命令执行结果。 */
    public static final class Result {
        public final int exit;
        public final String output;

        Result(int exit, String output) {
            this.exit = exit;
            this.output = output == null ? "" : output;
        }

        public boolean ok() {
            return exit == 0;
        }

        @Override
        public String toString() {
            return output.trim().isEmpty() ? ("exit=" + exit) : output.trim();
        }
    }

    public interface Callback {
        void onResult(Result result);
    }

    private ShizukuHelper() {
    }

    /** Shizuku 服务是否在运行（binder 是否存活）。 */
    public static boolean available() {
        try {
            return Shizuku.pingBinder();
        } catch (Throwable t) {
            return false;
        }
    }

    /** 本应用是否已获得 Shizuku 授权。 */
    public static boolean authorized() {
        try {
            return available() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable t) {
            return false;
        }
    }

    /** 是否为 root 身份（只有 root 才能发系统级短信广播）。 */
    public static boolean isRoot() {
        try {
            return authorized() && Shizuku.getUid() == 0;
        } catch (Throwable t) {
            return false;
        }
    }

    /** 身份描述：root / adb。 */
    public static String identity() {
        if (!authorized()) {
            return "";
        }
        try {
            return Shizuku.getUid() == 0 ? "root" : "adb";
        } catch (Throwable t) {
            return "";
        }
    }

    public static void requestPermission(int requestCode) {
        try {
            if (available()) {
                Shizuku.requestPermission(requestCode);
            }
        } catch (Throwable t) {
            Log.w(TAG, "requestPermission failed", t);
        }
    }

    /** 在后台线程执行命令，回调在主线程。unauthorized 时回调 result 为 null。 */
    public static void runAsync(final String[] cmd, final Callback cb) {
        EXEC.execute(new Runnable() {
            @Override
            public void run() {
                final Result r = exec(cmd);
                MAIN.post(new Runnable() {
                    @Override
                    public void run() {
                        if (cb != null) {
                            cb.onResult(r);
                        }
                    }
                });
            }
        });
    }

    /** 在后台线程顺序执行多条命令，回调在主线程，汇总为一段文本。 */
    public static void runSequenceAsync(final String[][] cmds, final Callback cb) {
        EXEC.execute(new Runnable() {
            @Override
            public void run() {
                StringBuilder sb = new StringBuilder();
                boolean allOk = true;
                for (String[] cmd : cmds) {
                    Result r = exec(cmd);
                    if (r == null) {
                        allOk = false;
                        sb.append("$ ").append(String.join(" ", cmd)).append("\n未授权\n");
                        break;
                    }
                    sb.append("$ ").append(String.join(" ", cmd)).append("\n");
                    if (!r.output.trim().isEmpty()) {
                        sb.append(r.output.trim()).append('\n');
                    }
                    if (!r.ok()) {
                        allOk = false;
                    }
                }
                final Result aggregate = new Result(allOk ? 0 : 1, sb.toString());
                MAIN.post(new Runnable() {
                    @Override
                    public void run() {
                        if (cb != null) {
                            cb.onResult(aggregate);
                        }
                    }
                });
            }
        });
    }

    /** 同步执行（工作线程调用）。未授权返回 null。 */
    public static Result exec(String[] cmd) {
        if (!authorized()) {
            return null;
        }
        IRemoteProcess proc = null;
        try {
            IShizukuService svc = IShizukuService.Stub.asInterface(Shizuku.getBinder());
            proc = svc.newProcess(cmd, null, null);
            String out = readAll(proc.getInputStream());
            String err = readAll(proc.getErrorStream());
            int exit = proc.waitFor();
            String combined = out;
            if (!err.trim().isEmpty()) {
                combined = out.trim().isEmpty() ? err : out + "\n" + err;
            }
            return new Result(exit, combined);
        } catch (Throwable t) {
            Log.w(TAG, "exec failed: " + String.join(" ", cmd), t);
            return new Result(-1, "error: " + t.getMessage());
        } finally {
            if (proc != null) {
                try {
                    proc.destroy();
                } catch (Throwable ignored) {
                    // ignore
                }
            }
        }
    }

    private static String readAll(ParcelFileDescriptor pfd) {
        if (pfd == null) {
            return "";
        }
        InputStream in = new FileInputStream(pfd.getFileDescriptor());
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        try {
            int n;
            while ((n = in.read(buf)) > 0) {
                bos.write(buf, 0, n);
            }
        } catch (IOException e) {
            // stream closed
        } finally {
            try {
                in.close();
            } catch (IOException ignored) {
                // ignore
            }
            try {
                pfd.close();
            } catch (IOException ignored) {
                // ignore
            }
        }
        return new String(bos.toByteArray(), java.nio.charset.StandardCharsets.UTF_8);
    }

    // ================================================================
    // 业务封装
    // ================================================================

    /** pm grant 一组运行时权限。 */
    public static void grantPermissions(Context ctx, String[] permissions, Callback cb) {
        String pkg = ctx.getPackageName();
        String[][] cmds = new String[permissions.length][];
        for (int i = 0; i < permissions.length; i++) {
            cmds[i] = new String[]{"pm", "grant", pkg, permissions[i]};
        }
        runSequenceAsync(cmds, cb);
    }

    /** appops 放行（write_sms / schedule_exact_alarm / use_full_screen_intent）。 */
    public static void allowAppOps(final Context ctx, final String[] ops, final Callback cb) {
        final String pkg = ctx.getPackageName();
        EXEC.execute(new Runnable() {
            @Override
            public void run() {
                StringBuilder sb = new StringBuilder();
                boolean allOk = true;
                for (String op : ops) {
                    Result r = exec(new String[]{"appops", "set", pkg, op, "allow"});
                    if (r == null) {
                        allOk = false;
                        sb.append("未授权\n");
                        break;
                    }
                    if (!r.ok()) {
                        // 部分 ROM 的 op 名大小写敏感，重试大写
                        Result upper = exec(new String[]{
                                "appops", "set", pkg, op.toUpperCase(java.util.Locale.US), "allow"});
                        if (upper != null && upper.ok()) {
                            r = upper;
                        } else if (upper != null) {
                            r = new Result(r.exit, r.output + "\n" + upper.output);
                        }
                    }
                    sb.append("$ appops set ").append(pkg).append(' ').append(op).append(" allow\n");
                    if (!r.output.trim().isEmpty()) {
                        sb.append(r.output.trim()).append('\n');
                    }
                    if (!r.ok()) {
                        allOk = false;
                    }
                }
                final Result aggregate = new Result(allOk ? 0 : 1, sb.toString());
                MAIN.post(new Runnable() {
                    @Override
                    public void run() {
                        if (cb != null) {
                            cb.onResult(aggregate);
                        }
                    }
                });
            }
        });
    }

    /**
     * root 模式：构造 PDU 并通过系统广播注入真实 SMS_RECEIVED，
     * 由持有 RECEIVE_SMS 的短信应用（默认短信应用）接收并弹出系统级通知。
     */
    public static void injectSystemSms(String sender, String body, Callback cb) {
        String pdu = SmsPdu.deliverHex(sender, body, System.currentTimeMillis());
        runAsync(new String[]{
                "am", "broadcast",
                "-a", "android.provider.Telephony.SMS_RECEIVED",
                "--es", "format", "3gpp",
                "--esa", "pdus", pdu,
                "--receiver-include-background",
        }, cb);
    }
}
