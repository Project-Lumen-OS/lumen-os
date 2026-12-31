// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.hal;

import android.os.HwParcel;
import android.util.Log;

/**
 * The five callback objects that the HIDL projectors register for the events of the vendor, one of each for the whole process: the vendor keeps only a
 * reference to it. An event is transaction 1 of each interface: token, i32 type, hidl_string text, and a bool back (BnHw...Callback of
 * xgimi.hardware.gmpf@1.0.so). The answer goes out at once, also after a parse error, because the vendor holds the list of its listeners until it has it. Then the event
 * goes to the sink, which must only post it. Nothing here calls the vendor or waits.
 */
final class HidlEvents extends HidlCallback {
    interface Sink { void onEvent(int type, String text); }

    /** For setProjectorFocusListener, setGmTvListener, setAudioListener and setTemperatureListener. The hashes are those that getHashChain of the same library gives. */
    static final HidlEvents FOCUS = new HidlEvents("LumenGmpf", "IProjectorFocusCallback", 1, "657623bcdeadd6be8c60deb99c61eecef80732eebedd3dad9ae54949dbd2611e"),
            TV = new HidlEvents("LumenGmTv", "IGmTvCallback", 1, "e0e732ce0a370d085e5fa65314da361e3e090f528884aa1e631ed8f045556c44"),
            AUDIO = new HidlEvents("LumenGmAudio", "IAudioCallback", 1, "4506973a2c3e3232cfdf9f398a16a5f1dae3fdbb94706f2f7e33a33c1f95a448"),
            TEMPERATURE = new HidlEvents("LumenHeat", "ITemperatureCallback", 1, "4f981da213ac45795009a3be484d5659fa8266205ac08520635662a8b5cc9182");
    /**
     * For setSystemListener of the T10. Its two other methods, nuiEvent and onGmpfCalled, get their bool as well: no, nothing was done here. The vendor asks
     * the screen for its eye protection by its pipe, never by nuiEvent.
     */
    static final HidlEvents SYSTEM = new HidlEvents("LumenGmSystem", "ISystemCallback", 3, "efb6c2c210f0a80490cb06a5733310091a3a2131bcf069bdc8aba57be81d2339");

    private static final int EVENT = 1;

    private final String tag, descriptor;
    private final int methods;
    private volatile Sink sink;

    private HidlEvents(String tag, String name, int methods, String hash) { this(tag, methods, "xgimi.hardware.gmpf@1.0::" + name, hash); }

    private HidlEvents(String tag, int methods, String descriptor, String hash) {
        super(tag, descriptor, hex(hash));
        this.tag = tag;
        this.descriptor = descriptor;
        this.methods = methods;
    }

    /** Who hears the events from now on, null for nobody. */
    void to(Sink sink) { this.sink = sink; }

    @Override public void onTransact(int code, HwParcel req, HwParcel reply, int flags) {
        if (code < EVENT || code > methods) answerIBase(code, req, reply);
        else if (code != EVENT) answer(reply, false);
        else event(req, reply);
    }

    private void event(HwParcel req, HwParcel reply) {
        int type = -1;
        String text = null;
        boolean parsed = false;
        try {
            req.enforceInterface(descriptor);
            type = req.readInt32();
            text = req.readString();
            parsed = true;
        } catch (Throwable t) {
            Log.w(tag, "event: " + t);
        }
        answer(reply, true);
        Sink s = sink;
        if (!parsed || s == null) return;
        try {
            s.onEvent(type, text);
        } catch (Throwable t) {
            Log.w(tag, "sink: " + t);
        }
    }

    private void answer(HwParcel reply, boolean yes) {
        try {
            reply.writeStatus(HwParcel.STATUS_SUCCESS);
            reply.writeBool(yes);
            reply.send();
        } catch (Throwable t) {
            Log.w(tag, "reply: " + t);
        }
    }
}
