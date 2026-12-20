package io.github.wangzi5151.fakecallsms;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Locale;

import io.github.wangzi5151.fakecallsms.call.CallController;

/**
 * 模拟来电界面。
 *
 * <p>Android 12+ 由系统 CallStyle 全屏界面负责接听/拒接，本界面在接听后显示通话中
 * 状态；Android 8-11 由本界面承担来电接听界面（配合全屏 Intent）。</p>
 */
public class InCallActivity extends Activity implements CallController.Listener {

    private static final String TAG = "InCallActivity";

    public static final String EXTRA_MODE = "mode";
    public static final int MODE_RINGING = 0;
    public static final int MODE_ACTIVE = 1;

    private TextView statusView;
    private TextView nameView;
    private TextView numberView;
    private TextView letterView;
    private LinearLayout rowRinging;
    private LinearLayout rowActive;
    private ImageView iconMute;
    private ImageView iconSpeaker;

    private final Handler timer = new Handler(Looper.getMainLooper());
    private boolean muted = false;
    private boolean speaker = false;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            CallController c = CallController.get(InCallActivity.this);
            if (c.isAnswered() && c.hasCall()) {
                statusView.setText(getString(R.string.incall_active) + " "
                        + formatDuration(c.getElapsedSeconds()));
                timer.postDelayed(this, 1000);
            }
        }
    };

    public static Intent intent(Context ctx, int mode) {
        return new Intent(ctx, InCallActivity.class).putExtra(EXTRA_MODE, mode);
    }

    public static void launch(Context ctx, int mode) {
        try {
            Intent i = intent(ctx, mode);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            ctx.startActivity(i);
        } catch (RuntimeException e) {
            Log.w(TAG, "launch failed (background start blocked?)", e);
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true);
            setTurnScreenOn(true);
        }
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        immersive();

        final CallController c = CallController.get(this);
        if (!c.hasCall()) {
            finish();
            return;
        }

        setContentView(R.layout.activity_incall);
        statusView = findViewById(R.id.incall_status);
        nameView = findViewById(R.id.incall_name);
        numberView = findViewById(R.id.incall_number);
        letterView = findViewById(R.id.incall_avatar_letter);
        rowRinging = findViewById(R.id.row_ringing);
        rowActive = findViewById(R.id.row_active);
        iconMute = findViewById(R.id.icon_mute);
        iconSpeaker = findViewById(R.id.icon_speaker);

        String name = c.getName();
        String number = c.getNumber();
        nameView.setText(name != null && !name.isEmpty() ? name : number);
        numberView.setText(number != null && !number.isEmpty() ? number : "");
        String letter = name != null && !name.isEmpty()
                ? name.substring(0, 1) : (number != null && !number.isEmpty() ? number.substring(0, 1) : "#");
        letterView.setText(letter);

        findViewById(R.id.btn_answer).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                c.answer();
            }
        });
        findViewById(R.id.btn_decline).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                c.reject();
                finish();
            }
        });
        findViewById(R.id.btn_hangup).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                c.hangup();
                finish();
            }
        });
        findViewById(R.id.btn_mute).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                muted = !muted;
                iconMute.setAlpha(muted ? 0.5f : 1f);
            }
        });
        findViewById(R.id.btn_speaker).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                speaker = !speaker;
                iconSpeaker.setAlpha(speaker ? 0.5f : 1f);
            }
        });

        applyMode(c.isAnswered() ? MODE_ACTIVE : MODE_RINGING);
        c.setListener(this);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        CallController c = CallController.get(this);
        if (c.hasCall()) {
            applyMode(c.isAnswered() ? MODE_ACTIVE : MODE_RINGING);
        } else {
            finish();
        }
    }

    private void applyMode(int mode) {
        timer.removeCallbacks(tick);
        if (mode == MODE_ACTIVE) {
            rowRinging.setVisibility(View.GONE);
            rowActive.setVisibility(View.VISIBLE);
            statusView.setText(getString(R.string.incall_active) + " 00:00");
            timer.postDelayed(tick, 1000);
        } else {
            rowRinging.setVisibility(View.VISIBLE);
            rowActive.setVisibility(View.GONE);
            statusView.setText(R.string.incall_incoming);
        }
    }

    @Override
    public void onCallStateChanged(final int state) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (state == CallController.STATE_ACTIVE) {
                    applyMode(MODE_ACTIVE);
                } else if (state == CallController.STATE_IDLE) {
                    finish();
                }
            }
        });
    }

    @Override
    protected void onStart() {
        super.onStart();
        CallController c = CallController.get(this);
        if (!c.hasCall()) {
            finish();
            return;
        }
        c.setListener(this);
        applyMode(c.isAnswered() ? MODE_ACTIVE : MODE_RINGING);
    }

    @Override
    protected void onStop() {
        CallController.get(this).setListener(null);
        timer.removeCallbacks(tick);
        super.onStop();
    }

    @Override
    public void onBackPressed() {
        // 返回键最小化：通话/来电状态由通知栏继续承载
        finish();
    }

    private void immersive() {
        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
            WindowInsetsController controller = getWindow().getInsetsController();
            if (controller != null) {
                controller.hide(WindowInsets.Type.systemBars());
                controller.setSystemBarsBehavior(
                        WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            }
        } else {
            //noinspection deprecation
            getWindow().getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                            | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        }
        getWindow().setStatusBarColor(Color.TRANSPARENT);
    }

    private static String formatDuration(int seconds) {
        return String.format(Locale.US, "%02d:%02d", seconds / 60, seconds % 60);
    }
}
