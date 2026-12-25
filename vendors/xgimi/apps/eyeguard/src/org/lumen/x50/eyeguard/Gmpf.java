// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.eyeguard;

import android.os.Parcel;
import android.os.RemoteException;

import org.lumen.hal.AidlTransport;
import org.lumen.hal.GmpfModel;

/**
 * X50 ONLY (XGIMI G0111, X50 Ultra, mt9681): the one path from this app to XGIMI's stable AIDL vendor services
 * "xgimi.hardware.gmpf.I{Display,System,Power}Manager/default" (format aidl, V1, hash rule of the model,
 * org.lumen.hal.GmpfModel; devices/g0111/research/aidl_codes.tsv). Raw Binder transactions laid out as the stock Java
 * proxies of the X50: writeInterfaceToken + arguments -> transact -> readException + value (the wire of
 * AidlCaller of the projector app).
 *
 * Allow list: only the members of {@link Call} can be sent; the list equals stock analysis
 * allowed_x50eyeguard.tsv and is held to it by the rules of the packages (also on the dex). Writes are
 * only the stock boot handshake (Handshake), each value a constant of one method: SystemManager 32 setBootAnimState
 * 1 / 2, 36 setSystemUIState 1, PowerManager 2 goToBootCompleted 0 / 1. Getters: 127 eye-protection mode, 62 the
 * user's eye-protection switch, 33 boot-animation state.
 *
 * Never sent, because the vendor stores them outside /data (the Env store in the xgimicri partition, shared by the stock
 * system, a DSU trial and Lumen; stock analysis): 61 setHumanDetectOnOff / 101 setHumanDetectOnOffEx
 * (key HumanDetect_OnOff, the stock switch "smart eye protection"), 126 setHumanDetectMode (key hd_cutout_mask_mod, the
 * stock follow / safe mode choice). 66 setHumanDetectScreenOnOff is not stored, but it drives the vendor's own
 * eye-protection cover (light flag 0x400 and the 503 / 603 events the stock UI reacts to), so it is not sent either:
 * the blank is this app's own full-screen cover (Cover). Nothing on the laser current or the heartbeat (99 / 100).
 *
 * Guard: before the first call on an interface getInterfaceVersion must be 1 and getInterfaceHash a hash the model's
 * rule accepts (org.lumen.hal.GmpfHash: the X50 v1.2.64 hash on any firmware, the v1.2.54 hash only on v1.2.54, whose
 * table devices/g0111/research/aidl_codes_v1254.tsv is v1.2.64's without DisplayManager 217..223, every call of this
 * class with the same code and signature there; the RS30 hash on the RS30); a mismatch closes that interface for the
 * process (an HB, whose hash differs, or another firmware gets nothing).
 * checkService only (never the blocking getService); calls on the main thread are refused. Since 2026-11-10 the
 * transport itself (guard, transact, call log) is the shared org.lumen.hal.AidlTransport (vendors/xgimi/modules/lumen-hal, the
 * same code this class held); this class keeps the allow list (Call) and the fixed values.
 */
final class Gmpf extends AidlTransport<GmpfCall> {
    private static final String TAG = "LumenEye";

    Gmpf() {
        super(TAG, GmpfModel.VERSION, GmpfModel.ruleOf(App.bootModel()), GmpfCall.GET_INTERFACE_VERSION,
                GmpfCall.GET_INTERFACE_HASH);
    }

    /** The vendor has received the call and answered with an error, or its interface did not pass the guard. */
    static final class BadReply extends RemoteException {
        BadReply(String msg) {
            super(msg);
        }
    }

    @Override protected RemoteException replyError(String msg) {
        return new BadReply(msg);
    }

    /** DISPLAY 127 getHumanDetectMode: 0 eye follow, 1 full screen (the user's choice, read only). */
    int mode() throws RemoteException {
        return call(GmpfCall.GET_HUMAN_DETECT_MODE, null, Parcel::readInt);
    }

    /**
     * DISPLAY 62 getHumanDetectOnOff: the user's eye-protection switch as the vendor keeps it (libxgimi
     * HumDet_MixedRuntime::getHumanDetectOnOff = Database::getEnv("HumanDetect_OnOff")). Read only.
     */
    boolean humanDetectOn() throws RemoteException {
        return call(GmpfCall.GET_HUMAN_DETECT_ON_OFF, null, Parcel::readBoolean);
    }

    /** SYSTEM 33 getBootAnimState: 2 = the boot animation finished (what every vendor HumDet path waits for). */
    int bootAnimState() throws RemoteException {
        return call(GmpfCall.GET_BOOT_ANIM_STATE, null, Parcel::readInt);
    }

    /** SYSTEM 32 setBootAnimState(1): stock BootAnimation constructor (libbootanimation). */
    void bootAnimRunning() throws RemoteException {
        call(GmpfCall.SET_BOOT_ANIM_STATE, p -> p.writeInt(Handshake.BOOT_ANIM_RUNNING), p -> null);
    }

    /** SYSTEM 32 setBootAnimState(2): stock end of BootAnimation::threadLoop (libbootanimation). */
    void bootAnimStopped() throws RemoteException {
        call(GmpfCall.SET_BOOT_ANIM_STATE, p -> p.writeInt(Handshake.BOOT_ANIM_STOPPED), p -> null);
    }

    /** SYSTEM 36 setSystemUIState(1): stock SystemUI FocusUIV2.start -> SystemUtils.systemUIServicesCompleted. */
    void systemUiReady() throws RemoteException {
        call(GmpfCall.SET_SYSTEM_UI_STATE, p -> p.writeInt(Handshake.SYSTEM_UI_READY), p -> null);
    }

    /** POWER 2 goToBootCompleted(0): stock XRMService.onCreate -> initXRMServices. */
    boolean bootCompletedEarly() throws RemoteException {
        return call(GmpfCall.GO_TO_BOOT_COMPLETED, p -> p.writeInt(Handshake.STAGE_EARLY), Parcel::readBoolean);
    }

    /** POWER 2 goToBootCompleted(1): stock BootControlService.bootCompletedCheck after unlock and bootanim stop. */
    boolean bootCompletedLate() throws RemoteException {
        return call(GmpfCall.GO_TO_BOOT_COMPLETED, p -> p.writeInt(Handshake.STAGE_LATE), Parcel::readBoolean);
    }

    /** Both handshake interfaces reachable and through the guard (a cheap getter on each). */
    boolean connect() {
        try {
            require(GmpfIface.SYSTEM);
            require(GmpfIface.POWER);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** Both are through the guard and still there (no vendor call). */
    boolean connected() {
        return connected(GmpfIface.SYSTEM) && connected(GmpfIface.POWER);
    }

    /** The guard has closed one of the two: this projector has another interface, and no wait changes that. */
    boolean refused() {
        return closed(GmpfIface.SYSTEM) || closed(GmpfIface.POWER);
    }
}
