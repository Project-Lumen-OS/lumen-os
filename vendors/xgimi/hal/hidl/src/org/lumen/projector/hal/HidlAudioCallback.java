// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.hal;

import android.os.HwParcel;
import android.util.Log;

import org.lumen.hal.gmpf.AudioEventSink;

/**
 * Java xgimi.hardware.gmpf@1.0::IAudioCallback of the HIDL projectors (Z9X, RS 20), the one object registered with
 * IGmpf 67 setAudioListener(pid, cb) (the stock GmAudioManager listener of XgimiServices). audioEvent = transaction 1:
 * token, i32 type, hidl_string msg (BnHwAudioCallback::_hidl_audioEvent of xgimi.hardware.gmpf@1.0.so: enforceInterface,
 * readInt32, readBuffer + readEmbeddedFromParcel, then Status ok + writeBool); the reply goes out at once, also on a
 * parse error; then the event goes to the sink, which must only post. Hash chain read from the same library
 * (Z9X V6.15.62 lib64, IAudioCallback::getHashChain at 0x1408f0: q0 0xb6580 + q1 0xb63f0 = self, then the IBase hash).
 */
final class HidlAudioCallback extends HidlCallback {
    static final String DESCRIPTOR = "xgimi.hardware.gmpf@1.0::IAudioCallback";
    private static final String TAG = "LumenGmAudio";
    static final int AUDIO_EVENT = 1;
    private static final byte[] HASH_SELF = hex("4506973a2c3e3232cfdf9f398a16a5f1dae3fdbb94706f2f7e33a33c1f95a448");

    private static HidlAudioCallback sCallback;
    private static volatile AudioEventSink sSink;

    private HidlAudioCallback() {
        super(TAG, DESCRIPTOR, HASH_SELF);
    }

    static synchronized void attach(AudioEventSink sink) {
        sSink = sink;
        if (sCallback == null) sCallback = new HidlAudioCallback();
    }

    static synchronized HidlAudioCallback get() {
        if (sCallback == null) sCallback = new HidlAudioCallback();
        return sCallback;
    }

    @Override
    public void onTransact(int code, HwParcel req, HwParcel reply, int flags) {
        if (code != AUDIO_EVENT) {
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
            Log.w(TAG, "audioEvent parse: " + t);
        }
        try {
            reply.writeStatus(HwParcel.STATUS_SUCCESS);
            reply.writeBool(true);
            reply.send();
        } catch (Throwable t) {
            Log.w(TAG, "audioEvent reply: " + t);
        }
        AudioEventSink s = sSink;
        if (parsed && s != null) {
            try { s.onAudioEvent(type, msg); } catch (Throwable t) { Log.w(TAG, "sink: " + t); }
        }
    }
}
