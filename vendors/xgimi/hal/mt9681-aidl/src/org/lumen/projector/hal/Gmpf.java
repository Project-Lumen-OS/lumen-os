// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.hal;

import android.os.Parcel;
import android.os.RemoteException;

import org.lumen.hal.AidlTransport;
import org.lumen.hal.GmpfModel;
import org.lumen.menu.FeatureId;
import org.lumen.projector.model.ModelMenu;
import org.lumen.projector.model.StockLight;
import org.lumen.projector.model.Unit;
import org.lumen.projector.picture.PicturePageHal;
import org.lumen.projector.source.HdmiInfo;
import org.lumen.projector.source.HdmiRules;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * The one way from this app to the gmpf services of XGIMI ("xgimi.hardware.gmpf.I*Manager/default", stable AIDL). Each subject has a client of its own, which extends
 * this class and implements the interface that its sequences are written against: {@link GeometryGmpf}, {@link PictureGmpf} and so on, {@link Clients} has them
 * all, and an optional part has its client in its folder. Here is what they share: the guards, and the reads that several subjects make.
 *
 * <p>What can go out: only a member of the allow list {@link GmpfCall}, one for all clients, with its code of the stock's table, its range of arguments and the
 * firmwares that have it. ./gradlew :image-plan:appRules holds the list to the reviewed one of the models (research/allowed_lumenprojector.tsv) and to the code
 * table of every firmware. Every client checks its arguments against the values of the stock before it asks, and there is no generic entry. Before the first call on an
 * interface the vendor has to answer version 1 and a hash that the rule of the model accepts, or the interface stays closed ({@link AidlTransport}).
 *
 * <p>What a model must not get is refused here before any lookup, whoever asks: {@link #offered} the motors and corners that nobody has proven on it,
 * {@link #stockGuard}, {@link #boostGuard} and {@link #extraGuard} the rows that its stock does not have. Never on the main thread.
 *
 * <p>Never sent, and in no list: 101 setHumanDetectOnOffEx, 66 with false (the vendor's own cover over the picture; LumenEyeGuard owns that), its heartbeat 99 and
 * 100, the current of the lasers, the ambient light 59 and 60, and every factory call but the auto keystone at power on and the start with the mains.
 */
public abstract class Gmpf extends AidlTransport<GmpfCall> {
    private static final String TAG = "LumenProj";

    protected Gmpf() {
        super(TAG, GmpfModel.VERSION, GmpfModel.ruleOf(Unit.model()), GmpfCall.GET_INTERFACE_VERSION,
                GmpfCall.GET_INTERFACE_HASH);
    }

    /** What a vendor process that starts again has to be told. */
    private static final List<Runnable> AGAIN = new CopyOnWriteArrayList<>();

    /** {@code r} runs after every death of the vendor process, on a binder thread: it only posts. */
    static void whenVendorDied(Runnable r) { AGAIN.add(r); }

    @Override protected boolean watchesDeath() { return true; }

    @Override protected void vendorDied() { for (Runnable r : AGAIN) r.run(); }

    /**
     * The HAL call gate of this model (ModelMenu.refusesCall: a capability the model may not use sends none of its
     * calls, whoever asks), asked by AidlTransport before every lookup and transaction.
     */
    @Override protected boolean offered(GmpfCall c) {
        return !ModelMenu.refusesCall(Unit.model(), c.method());
    }

    /**
     * The light level, the DLP dynamic black and the iris only where this model's stock has the row (StockLight, keyed
     * on ro.boot.xgimi.modelname): on a model without it these calls are refused here, before any transact, whoever
     * asks. The Boost read (152) only where the stock reads it before the level (StockLight.boost).
     */
    protected static void stockGuard(FeatureId row, String what) {
        String m = Unit.model();
        if (!StockLight.has(m, row)) throw new IllegalStateException(what + " refused on model " + m + " (StockLight)");
    }

    protected static void boostGuard(String what) {
        String m = Unit.model();
        if (!StockLight.boost(m)) throw new IllegalStateException(what + " refused on model " + m + " (no Boost)");
    }

    /** {ret, field...}: the int return, then an out parcelable of n int fields (a longer, newer one is skipped by size). */
    protected static int[] readInts(Parcel p, String what, int n) {
        int[] v = new int[n + 1];
        v[0] = p.readInt();
        if (p.readInt() == 0) throw new IllegalStateException(what + ": null parcelable");
        int start = p.dataPosition();
        int size = p.readInt();
        if (size < 4 + 4 * n) throw new IllegalStateException(what + " of " + size + " bytes");
        for (int k = 1; k <= n; k++) v[k] = p.readInt();
        p.setDataPosition(start + size);
        return v;
    }

    public int pictureMode() throws RemoteException {
        return call(GmpfCall.GET_PICTURE_MODE, p -> p.writeInt(PicturePageHal.PICTURE_SOURCE), Parcel::readInt);
    }

    public int currentInputSource() throws RemoteException {
        return call(GmpfCall.GET_CURRENT_INPUT_SOURCE, null, Parcel::readInt);
    }

    public int gameOption() throws RemoteException {
        return call(GmpfCall.GET_GAME_MODE_OPTION, null, Parcel::readInt);
    }

    /**
     * 148 getGameModeProp(out GameModeProp_st): reply = boolean, then the out parcelable (int non-null, int size,
     * int state, int type, int gameModeOpt; a newer, longer parcelable is skipped by its size).
     */
    public int[] gameProp() throws RemoteException {
        return call(GmpfCall.GET_GAME_MODE_PROP, null, p -> {
            boolean ok = p.readBoolean();
            if (p.readInt() == 0) throw new IllegalStateException("getGameModeProp: null parcelable");
            int start = p.dataPosition();
            int size = p.readInt();
            if (size < 16) throw new IllegalStateException("GameModeProp_st of " + size + " bytes");
            int[] v = {p.readInt(), p.readInt(), p.readInt()};
            p.setDataPosition(start + size);
            if (!ok) throw new IllegalStateException("getGameModeProp returned false");
            return v;
        });
    }

    static void hdmiGuard(String what, int s) {
        if (!HdmiRules.isHdmi(s)) {
            throw new IllegalArgumentException(what + " source " + s + " is not an HDMI source of the stock (1..3)");
        }
    }

    /**
     * The family picture rows, the HDMI aspect ratio, the RS30's screen displacement and head only where ModelMenu names
     * the feature (ModelMenu.extras): on any other model these calls are refused here, before any transact, whoever asks.
     */
    protected static void extraGuard(FeatureId f, String what) {
        String m = Unit.model();
        if (!ModelMenu.of(m).has(f)) throw new IllegalStateException(what + " refused on model " + m + " (" + f.id + ")");
    }

    /** The argument words as they are: the parcelable, array and string layouts of GmpfParcels, one writeInt each. */
    static void write(Parcel p, int[] words) {
        for (int w : words) p.writeInt(w);
    }

    /** Up to {@code n} reply words after the return value's start (fewer when the reply ends). */
    static int[] words(Parcel r, int n) {
        int[] w = new int[Math.min(n, r.dataAvail() / 4)];
        for (int i = 0; i < w.length; i++) w[i] = r.readInt();
        return w;
    }

    public boolean videoPlaying() throws RemoteException {
        return call(GmpfCall.IS_VIDEO_PLAYING, null, Parcel::readBoolean);
    }

    public int format3d() throws RemoteException {
        return call(GmpfCall.GET_CURRENT_3D_FORMAT, null, Parcel::readByte);
    }

    /**
     * 57 getOutputTimingInfo(out OutputTimingInfo): reply = boolean, then the out parcelable (int non-null, int size,
     * user_timing_idx, ...; a newer, longer one is skipped by its size). Stock reads the field whatever the boolean says.
     */
    public int userTiming() throws RemoteException {
        return outputTiming()[1];
    }

    /** the 57 read of {@link #userTiming} and {@link #dispSize}: {boolean, user_timing_idx, disp_width, disp_height} */
    protected final int[] outputTiming() throws RemoteException {
        return outputTiming(3);
    }

    /**
     * The one place that sends 57 (PictureHal and ThreeDHal share it through {@link #userTiming}; the signal panel's
     * Panel timing line reads further, {@link #panelTimingHz}): {boolean, the first {@code ints} ints of the out parcelable}.
     * A parcel shorter than {@code ints} fails that caller only, so the mutex read stays at 3.
     */
    final int[] outputTiming(int ints) throws RemoteException {
        return call(GmpfCall.GET_OUTPUT_TIMING_INFO, null, p -> readInts(p, "getOutputTimingInfo", ints));
    }

    /**
     * One read for ThreeDHal (the 3D HDR refusal) and ProPictureHal (the gamma curves and the HDR10 tone mapping rule of
     * the family picture rows): a read only, unguarded, as every family model has both.
     */
    public int hdrType() throws RemoteException {
        return call(GmpfCall.GET_HDR_TYPE, null, Parcel::readInt);
    }

    /** 38 getHdmiInfo() whole, the fields of HdmiInfo (the signal panel's HDMI or DVI). */
    public int[] hdmiInfo() throws RemoteException {
        return call(GmpfCall.GET_HDMI_INFO, null, Gmpf::readHdmiInfo);
    }

    static int[] readHdmiInfo(Parcel p) {
        if (p.readInt() == 0) throw new IllegalStateException("getHdmiInfo: null parcelable");
        int start = p.dataPosition();
        int size = p.readInt();
        if (size < 24) throw new IllegalStateException("stHdmiInfo of " + size + " bytes");
        int[] v = new int[HdmiInfo.FIELDS];
        for (int k = 0; k < v.length; k++) v[k] = p.readInt();
        p.setDataPosition(start + size);
        return v;
    }

    public boolean screenOn() throws RemoteException {
        return call(GmpfCall.GET_SCREEN_ON_OFF, null, Parcel::readBoolean);
    }
}
