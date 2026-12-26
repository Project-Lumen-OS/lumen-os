// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.hal;

import android.os.HwParcel;
import android.util.Log;

import org.lumen.hal.gmpf.SystemEventSink;

/**
 * Java xgimi.hardware.gmpf@1.0::ISystemCallback of the T10, the one object registered with IGmpf 428 setSystemListener(pid, cb). systemEvent =
 * transaction 1: token, i32 type, hidl_string msg, a bool back (BnHwSystemCallback of xgimi.hardware.gmpf@1.0.so and ISystemCallback$Stub of the
 * services of v1.6.3, where the hash of the interface stands too); the reply goes out at once, also on a parse error, as the vendor holds the list
 * of its listeners meanwhile; then the event goes to the sink, which must only post. The two others, nuiEvent (2) and onGmpfCalled (3), get their
 * bool as well: no, nothing was done here. The vendor asks the screen for its eye protection by its pipe, never by nuiEvent.
 */
final class HidlSystemCallback extends HidlCallback {
    static final String DESCRIPTOR = "xgimi.hardware.gmpf@1.0::ISystemCallback";
    private static final String TAG = "LumenGmSystem";
    static final int SYSTEM_EVENT = 1, NUI_EVENT = 2, ON_GMPF_CALLED = 3;
    private static final byte[] HASH_SELF = hex("efb6c2c210f0a80490cb06a5733310091a3a2131bcf069bdc8aba57be81d2339");

    private static HidlSystemCallback sCallback;
    private static volatile SystemEventSink sSink;

    private HidlSystemCallback() {
        super(TAG, DESCRIPTOR, HASH_SELF);
    }

    static synchronized void attach(SystemEventSink sink) {
        sSink = sink;
        if (sCallback == null) sCallback = new HidlSystemCallback();
    }

    static synchronized HidlSystemCallback get() {
        if (sCallback == null) sCallback = new HidlSystemCallback();
        return sCallback;
    }

    @Override
    public void onTransact(int code, HwParcel req, HwParcel reply, int flags) {
        if (code == NUI_EVENT || code == ON_GMPF_CALLED) {
            answer(reply, false);
            return;
        }
        if (code != SYSTEM_EVENT) {
            answerIBase(code, req, reply);
            return;
        }
        int type = -1;
        String msg = null;
        boolean parsed = false;
        try {
            req.enforceInterface(DESCRIPTOR);
            type = req.readInt32();
            msg = req.readString();
            parsed = true;
        } catch (Throwable t) {
            Log.w(TAG, "systemEvent parse: " + t);
        }
        answer(reply, true);
        SystemEventSink s = sSink;
        if (parsed && s != null) {
            try { s.onSystemEvent(type, msg); } catch (Throwable t) { Log.w(TAG, "sink: " + t); }
        }
    }

    private static void answer(HwParcel reply, boolean yes) {
        try {
            reply.writeStatus(HwParcel.STATUS_SUCCESS);
            reply.writeBool(yes);
            reply.send();
        } catch (Throwable t) {
            Log.w(TAG, "reply: " + t);
        }
    }
}
