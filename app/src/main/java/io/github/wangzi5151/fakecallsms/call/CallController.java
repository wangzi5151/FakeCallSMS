package io.github.wangzi5151.fakecallsms.call;

import android.app.PendingIntent;
import android.app.Person;
import android.content.ComponentName;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.provider.CallLog;
import android.telecom.DisconnectCause;
import android.telecom.PhoneAccount;
import android.telecom.PhoneAccountHandle;
import android.telecom.TelecomManager;
import android.util.Log;
import android.media.RingtoneManager;

import io.github.wangzi5151.fakecallsms.InCallActivity;
import io.github.wangzi5151.fakecallsms.R;
import io.github.wangzi5151.fakecallsms.util.Contacts;
import io.github.wangzi5151.fakecallsms.util.Perm;

/**
 * 模拟来电的中枢：注册 self-managed PhoneAccount、触发 addNewIncomingCall、
 * 响铃/震动、接听与挂断状态机、前台服务与通知、写入系统通话记录。
 *
 * <p>所有方法都在主线程被调用（ConnectionService 回调、BroadcastReceiver、Activity）。</p>
 */
public final class CallController {

    public static final String EXTRA_NUMBER = "extra_number";
    public static final String EXTRA_NAME = "extra_name";
    public static final String EXTRA_RING_TIMEOUT = "extra_ring_timeout";

    public static final int STATE_IDLE = 0;
    public static final int STATE_RINGING = 1;
    public static final int STATE_ACTIVE = 2;

    private static final String TAG = "CallController";

    public interface Listener {
        void onCallStateChanged(int state);
    }

    private static CallController sInstance;

    public static CallController get(Context ctx) {
        synchronized (CallController.class) {
            if (sInstance == null) {
                sInstance = new CallController(ctx.getApplicationContext());
            }
            return sInstance;
        }
    }

    private final Context app;
    private final Handler main = new Handler(Looper.getMainLooper());

    private FakeConnection connection;
    private String number;
    private String name;
    private int ringTimeoutSec = 15;
    private boolean answered;
    private boolean ended = true;
    private long activeSince;

    private MediaPlayer ringtone;
    private Vibrator vibrator;
    private AudioFocusRequest focusRequest;
    private PowerManager.WakeLock wakeLock;

    private Listener listener;
    private boolean fgStarted;

    private final Runnable autoMissRunnable = new Runnable() {
        @Override
        public void run() {
            if (!answered && !ended) {
                Log.i(TAG, "ring timeout, mark missed");
                disconnect(DisconnectCause.MISSED, CallLog.Calls.MISSED_TYPE, true);
            }
        }
    };

    private CallController(Context app) {
        this.app = app;
    }

    // ================================================================
    // 对外状态
    // ================================================================

    public void setListener(Listener l) {
        this.listener = l;
    }

    public boolean hasCall() {
        return connection != null && !ended;
    }

    public boolean isAnswered() {
        return answered;
    }

    public String getNumber() {
        return number;
    }

    public String getName() {
        return name;
    }

    /** 通话时长（秒），未接听返回 0。 */
    public int getElapsedSeconds() {
        if (!answered || activeSince == 0) {
            return 0;
        }
        return (int) ((SystemClock.elapsedRealtime() - activeSince) / 1000);
    }

    // ================================================================
    // 触发来电
    // ================================================================

    public PhoneAccountHandle accountHandle() {
        return new PhoneAccountHandle(
                new ComponentName(app, FakeCallConnectionService.class), "fake");
    }

    /** 注册 self-managed PhoneAccount（幂等）。 */
    public void ensureAccount() {
        TelecomManager tm = telecom();
        if (tm == null) {
            return;
        }
        PhoneAccount account = PhoneAccount.builder(accountHandle(), app.getString(R.string.app_name))
                .setCapabilities(PhoneAccount.CAPABILITY_SELF_MANAGED)
                .setShortDescription(app.getString(R.string.section_call))
                .build();
        try {
            tm.registerPhoneAccount(account);
        } catch (RuntimeException e) {
            Log.w(TAG, "registerPhoneAccount failed", e);
        }
    }

    /** 触发一通模拟来电（走系统 Telecom 框架）。 */
    public void startIncomingCall(String number, String name, int ringTimeoutSec) {
        if (hasCall()) {
            // 上一通还没结束：直接结束
            disconnect(DisconnectCause.LOCAL, answered ? CallLog.Calls.INCOMING_TYPE : CallLog.Calls.REJECTED_TYPE, false);
        }
        this.number = number == null ? "" : number.trim();
        this.name = resolveName(this.number, name);
        this.ringTimeoutSec = Math.max(3, ringTimeoutSec);
        this.answered = false;
        this.ended = false;
        this.activeSince = 0;

        ensureAccount();

        Bundle extras = new Bundle();
        extras.putString(EXTRA_NUMBER, this.number);
        extras.putString(EXTRA_NAME, this.name);
        extras.putInt(EXTRA_RING_TIMEOUT, this.ringTimeoutSec);

        TelecomManager tm = telecom();
        if (tm == null) {
            ended = true;
            Log.e(TAG, "TelecomManager unavailable");
            return;
        }
        try {
            tm.addNewIncomingCall(accountHandle(), extras);
        } catch (RuntimeException e) {
            ended = true;
            Log.e(TAG, "addNewIncomingCall failed", e);
        }
    }

    private String resolveName(String number, String name) {
        if (name != null && !name.trim().isEmpty()) {
            return name.trim();
        }
        String contact = Contacts.lookupName(app, number);
        return contact != null ? contact : number;
    }

    private TelecomManager telecom() {
        return (TelecomManager) app.getSystemService(Context.TELECOM_SERVICE);
    }

    // ================================================================
    // ConnectionService 回调
    // ================================================================

    /**
     * 连接建立：一律以 ConnectionRequest 里的 extras 为准（进程可能在任何时刻被重建，
     * 内存中的字段不可信）。
     */
    void onConnectionCreated(FakeConnection conn, String number, String name, int timeoutSec) {
        this.connection = conn;
        this.number = number == null ? "" : number.trim();
        this.name = resolveName(this.number, name);
        this.ringTimeoutSec = Math.max(3, timeoutSec);
        this.answered = false;
        this.ended = false;
        this.activeSince = 0;

        startRinging();
        showIncomingUi();
        main.removeCallbacks(autoMissRunnable);
        main.postDelayed(autoMissRunnable, ringTimeoutSec * 1000L);
        notifyListener(STATE_RINGING);
    }

    void onIncomingFailed() {
        Log.w(TAG, "incoming connection failed");
        cleanup(false);
        notifyListener(STATE_IDLE);
    }

    /** 系统要求显示来电 UI（self-managed 由应用负责）。 */
    void onShowIncomingCallUi() {
        if (!ended) {
            showIncomingUi();
        }
    }

    private void showIncomingUi() {
        postIncomingNotification();
    }

    // ================================================================
    // 接听 / 拒接 / 挂断
    // ================================================================

    public void answer() {
        if (connection == null || answered || ended) {
            return;
        }
        answered = true;
        activeSince = SystemClock.elapsedRealtime();
        main.removeCallbacks(autoMissRunnable);
        stopRinging();

        try {
            connection.setActive();
        } catch (RuntimeException e) {
            Log.e(TAG, "setActive failed", e);
        }

        updateOngoingUi();
        InCallActivity.launch(app, InCallActivity.MODE_ACTIVE);
        notifyListener(STATE_ACTIVE);
    }

    /** 拒接（用户主动）。 */
    public void reject() {
        if (ended || connection == null) {
            return;
        }
        disconnect(DisconnectCause.REJECTED, CallLog.Calls.REJECTED_TYPE, false);
    }

    /** 通话中挂断。 */
    public void hangup() {
        if (ended || connection == null) {
            return;
        }
        if (answered) {
            disconnect(DisconnectCause.LOCAL, CallLog.Calls.INCOMING_TYPE, false);
        } else {
            disconnect(DisconnectCause.REJECTED, CallLog.Calls.REJECTED_TYPE, false);
        }
    }

    /** 系统侧断开（如被其它逻辑结束）。 */
    void onSystemDisconnect() {
        if (ended) {
            return;
        }
        if (answered) {
            disconnect(DisconnectCause.LOCAL, CallLog.Calls.INCOMING_TYPE, false);
        } else {
            disconnect(DisconnectCause.MISSED, CallLog.Calls.MISSED_TYPE, true);
        }
    }

    private void disconnect(int cause, int logType, boolean showMissed) {
        if (ended) {
            return;
        }
        ended = true;
        main.removeCallbacks(autoMissRunnable);
        stopRinging();

        FakeConnection conn = this.connection;
        if (conn != null) {
            try {
                conn.setDisconnected(new DisconnectCause(cause));
            } catch (RuntimeException e) {
                Log.w(TAG, "setDisconnected failed", e);
            }
        }

        writeCallLog(logType);
        if (showMissed) {
            CallNotifier.postMissed(app, name, number);
        }

        cleanup(true);
        notifyListener(STATE_IDLE);
    }

    /** 通话记录写入（需要 WRITE_CALL_LOG）。 */
    private void writeCallLog(int type) {
        if (!Perm.has(app, android.Manifest.permission.WRITE_CALL_LOG)) {
            return;
        }
        long duration = answered ? Math.max(0, (SystemClock.elapsedRealtime() - activeSince) / 1000) : 0;
        ContentValues v = new ContentValues();
        v.put(CallLog.Calls.NUMBER, number == null ? "" : number);
        v.put(CallLog.Calls.TYPE, type);
        v.put(CallLog.Calls.DATE, System.currentTimeMillis());
        v.put(CallLog.Calls.DURATION, duration);
        v.put(CallLog.Calls.NEW, 1);
        if (name != null && !name.isEmpty()) {
            v.put(CallLog.Calls.CACHED_NAME, name);
        }
        // 注意：不写 PHONE_ACCOUNT_COMPONENT_NAME/ID —— 指向 self-managed 伪账户会让
        // 部分拨号器标成未知/SIM 异常，甚至过滤掉该记录。
        try {
            app.getContentResolver().insert(CallLog.Calls.CONTENT_URI, v);
        } catch (RuntimeException e) {
            Log.w(TAG, "insert call log failed", e);
        }
    }

    private void cleanup(boolean cancelNotifications) {
        main.removeCallbacks(autoMissRunnable);
        stopRinging();
        releaseWakeLock();
        if (cancelNotifications) {
            CallNotifier.cancel(app);
        }
        stopForegroundBestEffort();
        this.connection = null;
        this.answered = false;
        this.activeSince = 0;
    }

    private void notifyListener(int state) {
        Listener l = listener;
        if (l != null) {
            l.onCallStateChanged(state);
        }
    }

    // ================================================================
    // 通知 / 前台服务
    // ================================================================

    private PendingIntent actionIntent(String action) {
        Intent i = new Intent(app, CallActionReceiver.class).setAction(action);
        return PendingIntent.getBroadcast(
                app, action.hashCode(), i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private PendingIntent fullScreenIntent() {
        Intent i = InCallActivity.intent(app, InCallActivity.MODE_RINGING);
        return PendingIntent.getActivity(
                app, 1002, i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private void postIncomingNotification() {
        if (!Perm.notificationsEnabled(app)) {
            // 通知被禁用（权限被拒或渠道关闭）：通知/全屏 Intent 都发不出去，
            // 直接拉起应用内来电界面兜底。
            Log.w(TAG, "notifications disabled, fallback to direct activity");
            InCallActivity.launch(app, InCallActivity.MODE_RINGING);
            return;
        }
        android.app.Notification n = CallNotifier.incoming(
                app, name, number,
                actionIntent(CallActionReceiver.ACTION_ANSWER),
                actionIntent(CallActionReceiver.ACTION_DECLINE),
                fullScreenIntent());
        CallNotifier.post(app, n);
        startForegroundBestEffort(n);
    }

    private void updateOngoingUi() {
        android.app.Notification n = CallNotifier.ongoing(
                app, name, number,
                actionIntent(CallActionReceiver.ACTION_HANGUP),
                fullScreenIntent());
        CallNotifier.post(app, n);
        startForegroundBestEffort(n);
    }

    private void startForegroundBestEffort(android.app.Notification n) {
        FakeCallConnectionService svc = FakeCallConnectionService.instance();
        if (svc == null) {
            return;
        }
        try {
            if (!fgStarted) {
                try {
                    svc.startForegroundService(new Intent(app, FakeCallConnectionService.class));
                } catch (RuntimeException e) {
                    // 后台启动受限（Android 12+），忽略：通知已发出，系统仍绑定着本服务
                }
            }
            if (Build.VERSION.SDK_INT >= 34) {
                svc.startForeground(CallNotifier.NOTIF_ID, n,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL);
            } else {
                svc.startForeground(CallNotifier.NOTIF_ID, n);
            }
            fgStarted = true;
        } catch (RuntimeException e) {
            Log.w(TAG, "startForeground failed: " + e.getMessage());
            fgStarted = false;
            try {
                // 若 startForegroundService() 已成但 startForeground() 失败，
                // 立刻 stopSelf 取消系统的 5 秒义务，避免 RemoteServiceException 崩进程。
                svc.stopSelf();
            } catch (RuntimeException ignored) {
                // ignore
            }
        }
    }

    private void stopForegroundBestEffort() {
        if (!fgStarted) {
            return;
        }
        FakeCallConnectionService svc = FakeCallConnectionService.instance();
        fgStarted = false;
        if (svc == null) {
            return;
        }
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                svc.stopForeground(android.app.Service.STOP_FOREGROUND_REMOVE);
            } else {
                //noinspection deprecation
                svc.stopForeground(true);
            }
            svc.stopSelf();
        } catch (RuntimeException e) {
            Log.w(TAG, "stopForeground failed", e);
        }
    }

    // ================================================================
    // 响铃 / 震动 / 音频焦点 / 持锁
    // ================================================================

    private void startRinging() {
        acquireWakeLock();
        try {
            Uri uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE);
            if (uri != null) {
                ringtone = new MediaPlayer();
                ringtone.setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build());
                ringtone.setDataSource(app, uri);
                ringtone.setLooping(true);
                ringtone.setVolume(1f, 1f);
                ringtone.setOnErrorListener(new MediaPlayer.OnErrorListener() {
                    @Override
                    public boolean onError(MediaPlayer mp, int what, int extra) {
                        return true;
                    }
                });
                ringtone.prepareAsync();
                ringtone.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
                    @Override
                    public void onPrepared(MediaPlayer mp) {
                        try {
                            mp.start();
                        } catch (IllegalStateException ignored) {
                            // ignore
                        }
                    }
                });
            }
        } catch (Exception e) {
            Log.w(TAG, "ringtone failed", e);
            if (ringtone != null) {
                try {
                    ringtone.release();
                } catch (Exception ignored) {
                    // ignore
                }
                ringtone = null;
            }
        }

        try {
            vibrator = (Vibrator) app.getSystemService(Context.VIBRATOR_SERVICE);
            if (vibrator != null && vibrator.hasVibrator()) {
                vibrator.vibrate(VibrationEffect.createWaveform(
                        new long[]{0, 1000, 600, 1000}, 0));
            }
        } catch (Exception e) {
            Log.w(TAG, "vibrate failed", e);
        }

        requestAudioFocus();
    }

    private void stopRinging() {
        if (ringtone != null) {
            try {
                if (ringtone.isPlaying()) {
                    ringtone.stop();
                }
            } catch (IllegalStateException ignored) {
                // ignore
            }
            try {
                ringtone.release();
            } catch (Exception ignored) {
                // ignore
            }
            ringtone = null;
        }
        if (vibrator != null) {
            try {
                vibrator.cancel();
            } catch (Exception ignored) {
                // ignore
            }
            vibrator = null;
        }
        abandonAudioFocus();
    }

    private void requestAudioFocus() {
        try {
            AudioManager am = (AudioManager) app.getSystemService(Context.AUDIO_SERVICE);
            if (am == null) {
                return;
            }
            focusRequest = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                    .setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build())
                    // 必须有 listener：Android 8+ 对无 listener 的请求会抛 IllegalArgumentException
                    .setOnAudioFocusChangeListener(new AudioManager.OnAudioFocusChangeListener() {
                        @Override
                        public void onAudioFocusChange(int focusChange) {
                            // 忽略焦点变化
                        }
                    })
                    .build();
            am.requestAudioFocus(focusRequest);
        } catch (Exception e) {
            Log.w(TAG, "audio focus failed", e);
        }
    }

    private void abandonAudioFocus() {
        if (focusRequest == null) {
            return;
        }
        try {
            AudioManager am = (AudioManager) app.getSystemService(Context.AUDIO_SERVICE);
            if (am != null) {
                am.abandonAudioFocusRequest(focusRequest);
            }
        } catch (Exception ignored) {
            // ignore
        }
        focusRequest = null;
    }

    private void acquireWakeLock() {
        try {
            PowerManager pm = (PowerManager) app.getSystemService(Context.POWER_SERVICE);
            if (pm == null) {
                return;
            }
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "fakecall:ring");
            wakeLock.setReferenceCounted(false);
            wakeLock.acquire(ringTimeoutSec * 1000L + 30_000L);
        } catch (Exception e) {
            Log.w(TAG, "wakelock failed", e);
        }
    }

    private void releaseWakeLock() {
        if (wakeLock != null && wakeLock.isHeld()) {
            try {
                wakeLock.release();
            } catch (Exception ignored) {
                // ignore
            }
        }
        wakeLock = null;
    }
}
