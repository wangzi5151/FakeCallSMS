package io.github.wangzi5151.fakecallsms.call;

import android.content.Context;
import android.telecom.Connection;
import android.telecom.ConnectionRequest;
import android.util.Log;

/**
 * 模拟来电连接。self-managed 模式下由应用驱动状态：
 * setRinging() -&gt; setActive() -&gt; setDisconnected()。
 */
public class FakeConnection extends Connection {

    private static final String TAG = "FakeConnection";

    private final Context appContext;
    private final ConnectionRequest request;

    public FakeConnection(Context context, ConnectionRequest request) {
        this.appContext = context.getApplicationContext();
        this.request = request;
        setAudioModeIsVoip(false);
    }

    public ConnectionRequest getRequest() {
        return request;
    }

    /** 系统要求应用显示来电 UI（self-managed 由应用负责显示）。 */
    @Override
    public void onShowIncomingCallUi() {
        Log.d(TAG, "onShowIncomingCallUi");
        controller().onShowIncomingCallUi();
    }

    @Override
    public void onAnswer() {
        controller().answer();
    }

    @Override
    public void onAnswer(int videoState) {
        controller().answer();
    }

    @Override
    public void onReject() {
        controller().reject();
    }

    @Override
    public void onReject(int rejectReason) {
        controller().reject();
    }

    @Override
    public void onDisconnect() {
        controller().onSystemDisconnect();
    }

    @Override
    public void onAbort() {
        controller().onSystemDisconnect();
    }

    @Override
    public void onStateChanged(int state) {
        Log.d(TAG, "state -> " + stateToString(state));
        if (state == STATE_DISCONNECTED) {
            controller().onSystemDisconnect();
        }
    }

    private CallController controller() {
        return CallController.get(appContext);
    }
}
