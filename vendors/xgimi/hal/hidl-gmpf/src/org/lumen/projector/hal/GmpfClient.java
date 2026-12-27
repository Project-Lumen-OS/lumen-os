// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.hal;

import android.os.HwBlob;
import android.os.RemoteException;

/**
 * GmpfClient of the Z9X: the shared IGmpf client (GmpfBase) over the HIDL interface
 *   xgimi.hardware.gmpf@1.0::IGmpf/default   (vendor service "gmpfHw", domain hal_gmpf_xgimi)
 * with the codes of devices/g0082/hal/codes.tsv (OpCodes) and the Z9X calls of its own: the keystone point
 * structs, the stock keystone reset with correctKeystone(50), newAutoKst, the HDMI and output timing structs.
 * IGmpf2 is a separate interface with its own codes: see Gmpf2Client.
 *
 * SAFETY (hard rules of the Z9X project): no generic transact; never autoFocus 301, 299, factory or calibration
 * codes, 155 / 80 (no sensor), power 229 / 233 / 241 / 422 / 543, newAutoKst 24, manualFocus other than {17, 0, 1, 2}
 * (vendors/xgimi/hal-tables/gmpf-hidl/banned.tsv names the forbidden calls, the values of the others are in hal/codes.tsv,
 * and the transport refuses the rest). The focusEvent callback (HidlFocusCallback) answers at once and never calls the HAL.
 */
public final class GmpfClient extends GmpfBase<HidlCode> {
    public static final String IGMPF = "xgimi.hardware.gmpf@1.0::IGmpf";
    public static final String IPROJECTOR_FOCUS_CALLBACK = HidlFocusCallback.DESCRIPTOR;
    /** Asked before the first call of either interface. */
    static final StockLibrary LIBRARY = new StockLibrary(StockLibrary.PLACE, HalCodes.LIBRARY, HalCodes.OTHER_LIBRARIES);

    /** correctKeystone argument of stock setLowConfigureKeyStoneValue(50): the old one-axis value back to the centre. */
    private static final int KEYSTONE_ONE_AXIS_CENTRE = 50;
    /** stHdmiInfo: u32 width @0, u32 height @4, bool interlace @8, bool hdmi @9, u32 frame rate (1/100 Hz) @12. */
    private static final int HDMI_INFO_SIZE = 16;
    private static final int HDMI_WIDTH_AT = 0, HDMI_HEIGHT_AT = 4, HDMI_INTERLACE_AT = 8, HDMI_MODE_AT = 9, HDMI_RATE_AT = 12;
    /** OutputTimingInfo: 7 int32 (user timing, display w / h, current timing, current w / h, vfreq) + 3 int32 support table. */
    private static final int OUTPUT_TIMING_SIZE = 40, OUTPUT_TIMING_FIELDS = 7, I32 = 4;

    private final HidlWire hidl;

    public GmpfClient(FocusEventSink sink) {
        this(new HidlWire(IGMPF, false, LIBRARY), sink);
    }

    private GmpfClient(HidlWire hidl, FocusEventSink sink) {
        super(hidl, OpCodes.GMPF, HidlRules.RULES);
        this.hidl = hidl;
        HidlFocusCallback.attach(sink);
    }

    /** HwBinder.getService(IGmpf, "default", retry=false) + linkToDeath. Does not wait. True when connected. Never throws. */
    public boolean connect(DeathListener death) {
        return hidl.connect(cookie -> death.onVendorDied(), 0);
    }

    @Override public boolean refused() { return hidl.refused(); }

    /** For the log and the diagnostics: whether the vendor is the one that the numbers of this app are from. */
    public static String library() { return LIBRARY.toString(); }

    // ------------------------------------------------------------------ keystone
    /** 272 newAutoKst(9 / 10 / 11 / 12). May block: keystone thread only. */
    public byte newAutoKst(AutoKstMode m) throws RemoteException {
        return wire.i32RetI8(HalCodes.GMPF_NEW_AUTO_KST, m.wire);
    }

    /**
     * 186 getCorrectKeystoneFullPiont(mode 0): current 4 corners (reply Status + the 326-byte KstPoint). Throws
     * ReplyException if the reply is not a 326-byte buffer or a corner is outside the 3840x2160 panel.
     */
    public KstPoint getKeystonePoints() throws RemoteException {
        try {
            return hidl.send(HalCodes.GMPF_GET_CORRECT_KEYSTONE_FULL_PIONT, hidl.request().i8(KstBlob.FOUR_POINTS),
                    r -> KstPoint.fromBlob(r.readBuffer(KstBlob.SIZE)));
        } catch (IllegalArgumentException e) {
            throw new ReplyException("186 corner out of range: " + e.getMessage());
        }
    }

    /** 150 checkTrapezoidCoordinate(KstPoint) -> true when the vendor accepts the corners. */
    public boolean checkKeystonePoints(KstPoint p) throws RemoteException {
        return hidl.send(HalCodes.GMPF_CHECK_TRAPEZOID_COORDINATE, hidl.request().buffer(p.toBlob()), HidlCaller.RET_BOOL);
    }

    /** 185 correctKeystoneFullPiont(KstPoint) -> i32, applied at once. Callers checked the same points with 150 first. */
    public int applyKeystonePoints(KstPoint p) throws RemoteException {
        return hidl.send(HalCodes.GMPF_CORRECT_KEYSTONE_FULL_PIONT, hidl.request().buffer(p.toBlob()), HidlCaller.RET_I32);
    }

    /**
     * The stock keystone reset, chip part (stock KeyStoneManager reset): setIChipReset, then 181 correctKeystone(50).
     * The caller sends the rest of the stock sequence (zoomHome, IGmpf2 46 doKeystoneRatio(3), 158). Returns the 181
     * result (logged). Caller: the quick panel's "Restore default picture" row (user action) only.
     */
    public int resetKeystoneStock() throws RemoteException {
        chipReset();
        return hidl.send(HalCodes.GMPF_CORRECT_KEYSTONE, hidl.request().i8(KEYSTONE_ONE_AXIS_CENTRE), HidlCaller.RET_I32);
    }

    /** The corners-only reset of the stock manual keystone screen: setIChipReset alone. Caller: GmpfCorners. */
    public void resetKeystoneCorners() throws RemoteException {
        chipReset();
    }

    // ------------------------------------------------------------------ HDMI / output timing structs
    /** 662 getHdmiInfo(): the current HDMI input timing (reply Status + the 16-byte stHdmiInfo). Read-only. */
    public HdmiSignal getHdmiInfo() throws RemoteException {
        return hidl.send(HalCodes.GMPF_GET_HDMI_INFO, hidl.request(), r -> hdmiSignal(r.readBuffer(HDMI_INFO_SIZE)));
    }

    /** 157 getOutputTimingInfo(): Status, bool (false fails), the 40-byte OutputTimingInfo. Read-only. */
    public OutputTimingInfo getOutputTimingInfo() throws RemoteException {
        return hidl.send(HalCodes.GMPF_GET_OUTPUT_TIMING_INFO, hidl.request(), r -> {
            if (!r.readBool()) throw new IllegalStateException("157 returned false");
            HwBlob b = r.readBuffer(OUTPUT_TIMING_SIZE);
            int[] f = new int[OUTPUT_TIMING_FIELDS];
            for (int i = 0; i < f.length; i++) f[i] = b.getInt32((long) i * I32);
            return new OutputTimingInfo(f[0], f[1], f[2], f[3], f[4], f[5], f[6]);
        });
    }

    private static HdmiSignal hdmiSignal(HwBlob b) {
        StringBuilder raw = new StringBuilder(2 * HDMI_INFO_SIZE);
        for (int i = 0; i < HDMI_INFO_SIZE; i++) raw.append(String.format("%02x", b.getInt8(i) & 0xff));
        return new HdmiSignal(b.getInt32(HDMI_WIDTH_AT), b.getInt32(HDMI_HEIGHT_AT), b.getInt8(HDMI_INTERLACE_AT) != 0,
                b.getInt8(HDMI_MODE_AT) != 0, b.getInt32(HDMI_RATE_AT), raw.toString());
    }
}
