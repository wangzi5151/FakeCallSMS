package io.github.wangzi5151.fakecallsms.call;

import android.net.Uri;
import android.os.Bundle;
import android.telecom.Connection;
import android.telecom.ConnectionRequest;
import android.telecom.ConnectionService;
import android.telecom.PhoneAccount;
import android.telecom.PhoneAccountHandle;
import android.telecom.TelecomManager;
import android.util.Log;

/**
 * 接入系统 Telecom 框架的 self-managed ConnectionService。
 *
 * <p>系统在 addNewIncomingCall 后绑定本服务并回调 onCreateIncomingConnection，
 * 返回一个 RINGING 状态的 {@link FakeConnection}。</p>
 */
public class FakeCallConnectionService extends ConnectionService {

    private static final String TAG = "FakeCallConnectionService";

    private static FakeCallConnectionService sInstance;

    public static FakeCallConnectionService instance() {
        return sInstance;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        sInstance = this;
    }

    @Override
    public void onDestroy() {
        if (sInstance == this) {
            sInstance = null;
        }
        super.onDestroy();
    }

    @Override
    public Connection onCreateIncomingConnection(
            PhoneAccountHandle connectionManagerPhoneAccount, ConnectionRequest request) {
        Log.i(TAG, "onCreateIncomingConnection: " + request);

        Bundle extras = request.getExtras();
        String number = extras != null ? extras.getString(CallController.EXTRA_NUMBER) : null;
        String name = extras != null ? extras.getString(CallController.EXTRA_NAME) : null;
        int timeout = extras != null
                ? extras.getInt(CallController.EXTRA_RING_TIMEOUT, 15) : 15;

        if ((number == null || number.isEmpty()) && request.getAddress() != null) {
            number = request.getAddress().getSchemeSpecificPart();
        }

        FakeConnection conn = new FakeConnection(this, request);
        if (number != null && !number.isEmpty()) {
            conn.setAddress(Uri.fromParts(PhoneAccount.SCHEME_TEL, number, null),
                    TelecomManager.PRESENTATION_ALLOWED);
        }
        String display = (name == null || name.isEmpty()) ? number : name;
        if (display != null && !display.isEmpty()) {
            conn.setCallerDisplayName(display, TelecomManager.PRESENTATION_ALLOWED);
        }
        conn.setRinging();

        CallController controller = CallController.get(this);
        controller.onConnectionCreated(conn, number, display, timeout);
        return conn;
    }

    @Override
    public void onCreateIncomingConnectionFailed(
            PhoneAccountHandle connectionManagerPhoneAccount, ConnectionRequest request) {
        Log.w(TAG, "onCreateIncomingConnectionFailed: " + request);
        CallController.get(this).onIncomingFailed();
    }
}
