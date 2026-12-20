package io.github.wangzi5151.fakecallsms;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.provider.Telephony;
import android.text.TextUtils;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

import io.github.wangzi5151.fakecallsms.call.CallController;
import io.github.wangzi5151.fakecallsms.call.CallScheduler;
import io.github.wangzi5151.fakecallsms.sms.SmsController;
import io.github.wangzi5151.fakecallsms.sms.SmsScheduler;
import io.github.wangzi5151.fakecallsms.util.Channels;
import io.github.wangzi5151.fakecallsms.util.Perm;
import io.github.wangzi5151.fakecallsms.util.Prefs;
import io.github.wangzi5151.fakecallsms.util.ShizukuHelper;
import rikka.shizuku.Shizuku;

public class MainActivity extends Activity {

    private static final int REQ_RUNTIME_PERMS = 1001;
    private static final int REQ_SHIZUKU = 1002;

    private EditText callNumber;
    private EditText callName;
    private EditText callDelay;
    private EditText ringTimeout;
    private EditText smsNumber;
    private EditText smsBody;
    private EditText smsDelay;
    private TextView statusPerm;
    private TextView statusMain;

    private String lastShizukuResult;

    private final Shizuku.OnRequestPermissionResultListener shizukuListener =
            new Shizuku.OnRequestPermissionResultListener() {
                @Override
                public void onRequestPermissionResult(int requestCode, int grantResult) {
                    if (requestCode != REQ_SHIZUKU) {
                        return;
                    }
                    boolean granted =
                            grantResult == android.content.pm.PackageManager.PERMISSION_GRANTED;
                    Toast.makeText(MainActivity.this,
                            granted ? "Shizuku 授权成功" : getString(R.string.toast_shizuku_denied),
                            Toast.LENGTH_SHORT).show();
                    refreshStatus();
                }
            };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        Channels.ensure(this);

        callNumber = findViewById(R.id.input_call_number);
        callName = findViewById(R.id.input_call_name);
        callDelay = findViewById(R.id.input_call_delay);
        ringTimeout = findViewById(R.id.input_ring_timeout);
        smsNumber = findViewById(R.id.input_sms_number);
        smsBody = findViewById(R.id.input_sms_body);
        smsDelay = findViewById(R.id.input_sms_delay);
        statusPerm = findViewById(R.id.status_permissions);
        statusMain = findViewById(R.id.status_main);

        // 恢复上次输入
        callNumber.setText(Prefs.str(this, Prefs.CALL_NUMBER, "10086"));
        callName.setText(Prefs.str(this, Prefs.CALL_NAME, ""));
        callDelay.setText(String.valueOf(Prefs.intVal(this, Prefs.CALL_DELAY, 0)));
        ringTimeout.setText(String.valueOf(Prefs.intVal(this, Prefs.CALL_RING_TIMEOUT, 15)));
        smsNumber.setText(Prefs.str(this, Prefs.SMS_NUMBER, "10086"));
        smsBody.setText(Prefs.str(this, Prefs.SMS_BODY, ""));
        smsDelay.setText(String.valueOf(Prefs.intVal(this, Prefs.SMS_DELAY, 0)));

        findViewById(R.id.btn_permissions).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                requestRuntimePermissions();
            }
        });
        findViewById(R.id.btn_exact_alarm).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openExactAlarmSettings();
            }
        });
        findViewById(R.id.btn_call_now).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                triggerCall(false);
            }
        });
        findViewById(R.id.btn_call_schedule).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                triggerCall(true);
            }
        });
        findViewById(R.id.btn_sms_now).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                triggerSms(false);
            }
        });
        findViewById(R.id.btn_sms_schedule).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                triggerSms(true);
            }
        });
        findViewById(R.id.btn_cancel_call).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                CallScheduler.cancel(MainActivity.this);
                Toast.makeText(MainActivity.this, R.string.toast_scheduled_canceled,
                        Toast.LENGTH_SHORT).show();
                refreshStatus();
            }
        });
        findViewById(R.id.btn_cancel_sms).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                SmsScheduler.cancel(MainActivity.this);
                Toast.makeText(MainActivity.this, R.string.toast_scheduled_canceled,
                        Toast.LENGTH_SHORT).show();
                refreshStatus();
            }
        });
        findViewById(R.id.btn_default_sms).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                becomeDefaultSmsApp();
            }
        });
        findViewById(R.id.btn_shizuku_permission).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                requestShizukuPermission();
            }
        });
        findViewById(R.id.btn_shizuku_setup).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                shizukuSetup();
            }
        });
    }

    @Override
    protected void onStart() {
        super.onStart();
        try {
            Shizuku.addRequestPermissionResultListener(shizukuListener);
        } catch (Throwable ignored) {
            // binder 未就绪时忽略
        }
        refreshStatus();
    }

    @Override
    protected void onStop() {
        try {
            Shizuku.removeRequestPermissionResultListener(shizukuListener);
        } catch (Throwable ignored) {
            // ignore
        }
        super.onStop();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshStatus();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_RUNTIME_PERMS) {
            int granted = 0;
            for (int r : grantResults) {
                if (r == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                    granted++;
                }
            }
            Toast.makeText(this, "已授予 " + granted + "/" + permissions.length + " 项权限",
                    Toast.LENGTH_SHORT).show();
            refreshStatus();
        }
    }

    // ================================================================
    // 权限
    // ================================================================

    private void requestRuntimePermissions() {
        if (ShizukuHelper.authorized()) {
            ShizukuHelper.grantPermissions(this, Perm.runtimePermissions(),
                    new ShizukuHelper.Callback() {
                        @Override
                        public void onResult(ShizukuHelper.Result result) {
                            showShizukuResult(result);
                        }
                    });
            return;
        }
        Perm.request(this, REQ_RUNTIME_PERMS);
    }

    private void openExactAlarmSettings() {
        if (CallScheduler.canExact(this)) {
            Toast.makeText(this, "精确闹钟已允许", Toast.LENGTH_SHORT).show();
            return;
        }
        if (Build.VERSION.SDK_INT >= 31) {
            try {
                startActivity(new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                        Uri.parse("package:" + getPackageName())));
            } catch (ActivityNotFoundException e) {
                Toast.makeText(this, "请在系统设置中允许“闹钟和提醒”", Toast.LENGTH_SHORT).show();
            }
        }
        refreshStatus();
    }

    /** 来电/短信的 UI 都依赖通知，未开启时引导授予并阻止触发。 */
    private boolean ensureNotifications() {
        if (Perm.notificationsEnabled(this)) {
            return true;
        }
        Toast.makeText(this, R.string.toast_notifications_needed, Toast.LENGTH_LONG).show();
        Perm.request(this, REQ_RUNTIME_PERMS);
        return false;
    }

    // ================================================================
    // 来电
    // ================================================================

    private void triggerCall(boolean scheduled) {
        if (!ensureNotifications()) {
            return;
        }
        String number = callNumber.getText().toString().trim();
        if (number.isEmpty()) {
            Toast.makeText(this, R.string.toast_need_number, Toast.LENGTH_SHORT).show();
            return;
        }
        String name = callName.getText().toString().trim();
        int delay = parseInt(callDelay, 0);
        int timeout = parseInt(ringTimeout, 15);

        Prefs.putStr(this, Prefs.CALL_NUMBER, number);
        Prefs.putStr(this, Prefs.CALL_NAME, name);
        Prefs.putInt(this, Prefs.CALL_DELAY, delay);
        Prefs.putInt(this, Prefs.CALL_RING_TIMEOUT, timeout);

        if (scheduled) {
            if (delay <= 0) {
                Toast.makeText(this, "请填写延迟秒数", Toast.LENGTH_SHORT).show();
                return;
            }
            long at = System.currentTimeMillis() + delay * 1000L;
            boolean exact = CallScheduler.schedule(this, at, number, name, timeout);
            Toast.makeText(this,
                    (exact ? getString(R.string.toast_call_scheduled, delay)
                            : getString(R.string.toast_call_scheduled, delay) + "（非精确）"),
                    Toast.LENGTH_SHORT).show();
        } else {
            CallScheduler.cancel(this);
            CallController.get(this).startIncomingCall(number, name, timeout);
            Toast.makeText(this, R.string.toast_call_started, Toast.LENGTH_SHORT).show();
        }
        refreshStatus();
    }

    // ================================================================
    // 短信
    // ================================================================

    private void triggerSms(boolean scheduled) {
        if (!ensureNotifications()) {
            return;
        }
        String number = smsNumber.getText().toString().trim();
        String body = smsBody.getText().toString();
        if (body.trim().isEmpty()) {
            Toast.makeText(this, R.string.toast_need_body, Toast.LENGTH_SHORT).show();
            return;
        }
        int delay = parseInt(smsDelay, 0);
        Prefs.putStr(this, Prefs.SMS_NUMBER, number);
        Prefs.putStr(this, Prefs.SMS_BODY, body);
        Prefs.putInt(this, Prefs.SMS_DELAY, delay);

        if (scheduled) {
            if (delay <= 0) {
                Toast.makeText(this, "请填写延迟秒数", Toast.LENGTH_SHORT).show();
                return;
            }
            long at = System.currentTimeMillis() + delay * 1000L;
            boolean exact = SmsScheduler.schedule(this, at, number, body);
            Toast.makeText(this,
                    (exact ? getString(R.string.toast_sms_scheduled, delay)
                            : getString(R.string.toast_sms_scheduled, delay) + "（非精确）"),
                    Toast.LENGTH_SHORT).show();
            refreshStatus();
        } else {
            SmsScheduler.cancel(this);
            Toast.makeText(this, R.string.toast_sms_delivered, Toast.LENGTH_SHORT).show();
            SmsController.deliver(this, number, body, new SmsController.DeliveredCallback() {
                @Override
                public void onDelivered(String status) {
                    lastShizukuResult = status;
                    Toast.makeText(MainActivity.this, status, Toast.LENGTH_LONG).show();
                    refreshStatus();
                }
            });
        }
    }

    private void becomeDefaultSmsApp() {
        if (SmsController.isDefaultSmsApp(this)) {
            Toast.makeText(this, "已是默认短信应用", Toast.LENGTH_SHORT).show();
            refreshStatus();
            return;
        }
        try {
            Intent i = new Intent(Telephony.Sms.Intents.ACTION_CHANGE_DEFAULT);
            i.putExtra(Telephony.Sms.Intents.EXTRA_PACKAGE_NAME, getPackageName());
            startActivity(i);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "系统不支持该操作", Toast.LENGTH_SHORT).show();
        }
    }

    // ================================================================
    // Shizuku
    // ================================================================

    private void requestShizukuPermission() {
        if (!ShizukuHelper.available()) {
            Toast.makeText(this, R.string.toast_shizuku_need, Toast.LENGTH_SHORT).show();
            refreshStatus();
            return;
        }
        ShizukuHelper.requestPermission(REQ_SHIZUKU);
    }

    /** 一键系统配置：pm grant 运行时权限 + appops 放行。 */
    private void shizukuSetup() {
        if (!ShizukuHelper.available()) {
            Toast.makeText(this, R.string.toast_shizuku_need, Toast.LENGTH_SHORT).show();
            return;
        }
        if (!ShizukuHelper.authorized()) {
            ShizukuHelper.requestPermission(REQ_SHIZUKU);
            return;
        }
        ShizukuHelper.grantPermissions(this, Perm.runtimePermissions(),
                new ShizukuHelper.Callback() {
                    @Override
                    public void onResult(ShizukuHelper.Result grants) {
                        ShizukuHelper.allowAppOps(MainActivity.this,
                                new String[]{"write_sms", "schedule_exact_alarm",
                                        "use_full_screen_intent"},
                                new ShizukuHelper.Callback() {
                                    @Override
                                    public void onResult(ShizukuHelper.Result ops) {
                                        String summary = summarize(grants, ops);
                                        lastShizukuResult = summary;
                                        Toast.makeText(MainActivity.this,
                                                getString(R.string.toast_shizuku_setup_done,
                                                        ops != null && ops.ok() ? "成功" : "部分成功"),
                                                Toast.LENGTH_LONG).show();
                                        refreshStatus();
                                    }
                                });
                    }
                });
    }

    private String summarize(ShizukuHelper.Result grants, ShizukuHelper.Result ops) {
        StringBuilder sb = new StringBuilder();
        if (grants != null) {
            sb.append("权限授予：\n").append(grants.toString().trim()).append('\n');
        }
        if (ops != null) {
            sb.append("appops：\n").append(ops.toString().trim());
        }
        return sb.toString().trim();
    }

    private void showShizukuResult(ShizukuHelper.Result result) {
        if (result == null) {
            Toast.makeText(this, R.string.toast_shizuku_need, Toast.LENGTH_SHORT).show();
            return;
        }
        lastShizukuResult = result.toString();
        Toast.makeText(this, result.ok() ? "Shizuku 授权完成" : "部分权限未成功，请查看状态区",
                Toast.LENGTH_LONG).show();
        refreshStatus();
    }

    // ================================================================
    // 状态刷新
    // ================================================================

    private void refreshStatus() {
        StringBuilder p = new StringBuilder();
        for (String perm : Perm.runtimePermissions()) {
            p.append(permLabel(perm)).append("：")
                    .append(Perm.has(this, perm)
                            ? getString(R.string.perm_granted)
                            : getString(R.string.perm_denied))
                    .append('\n');
        }
        p.append("通知：").append(Perm.notificationsEnabled(this) ? "已开启" : "未开启");
        statusPerm.setText(p.toString().trim());

        StringBuilder s = new StringBuilder();
        s.append("Shizuku：").append(shizukuStatusText()).append('\n');
        s.append("精确闹钟：").append(CallScheduler.canExact(this) ? "允许" : "未允许").append('\n');
        s.append("全屏来电界面：")
                .append(Perm.canUseFullScreenIntent(this)
                        ? "可用" : "受限（允许全屏通知或用 Shizuku 放行）")
                .append('\n');
        s.append("默认短信应用：")
                .append(SmsController.isDefaultSmsApp(this) ? "是" : "否（仅通知/需 Shizuku 写库）")
                .append('\n');
        long callAt = CallScheduler.pendingAt(this);
        s.append("待触发来电：").append(callAt > 0 ? formatTime(callAt) : "无").append('\n');
        long smsAt = SmsScheduler.pendingAt(this);
        s.append("待触发短信：").append(smsAt > 0 ? formatTime(smsAt) : "无");
        if (!TextUtils.isEmpty(lastShizukuResult)) {
            s.append("\n\n").append(lastShizukuResult);
        }
        statusMain.setText(s.toString());
    }

    private String shizukuStatusText() {
        if (!ShizukuHelper.available()) {
            return getString(R.string.shizuku_not_running);
        }
        if (!ShizukuHelper.authorized()) {
            return getString(R.string.shizuku_unauthorized);
        }
        return getString(ShizukuHelper.isRoot()
                ? R.string.shizuku_authorized_root
                : R.string.shizuku_authorized_shell);
    }

    private String permLabel(String perm) {
        switch (perm) {
            case android.Manifest.permission.POST_NOTIFICATIONS:
                return "通知";
            case android.Manifest.permission.WRITE_CALL_LOG:
                return "通话记录";
            case android.Manifest.permission.READ_CONTACTS:
                return "联系人";
            case android.Manifest.permission.READ_SMS:
                return "短信读取";
            default:
                return perm;
        }
    }

    private static String formatTime(long ms) {
        return new SimpleDateFormat("MM-dd HH:mm:ss", Locale.US).format(new Date(ms));
    }

    private int parseInt(EditText et, int def) {
        try {
            return Integer.parseInt(et.getText().toString().trim());
        } catch (NumberFormatException e) {
            return def;
        }
    }
}
