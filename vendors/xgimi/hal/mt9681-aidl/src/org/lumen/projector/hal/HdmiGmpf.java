// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.hal;

import android.os.Parcel;
import android.os.RemoteException;

import org.lumen.hdmi.EdidModes;
import org.lumen.menu.FeatureId;
import org.lumen.projector.panel.MenuTokens;

/** The input on screen: its source, EDID, range, window and eARC, what the vendor says of its signal, and the wake over HDMI-CEC. */
public final class HdmiGmpf extends Gmpf {
    /**
     * GmTvManager 3 switchInputSource / 4 getCurrentInputSource: stock xhplayer TV.inputToInt maps the inputs
     * HDMI1..3TVINPUTSERVICE to 1..3 and TV.switchToMM sends 0 (the media / Android picture).
     */
    public static final int SOURCE_MEDIA = 0;
    public static final int SOURCE_HDMI1 = 1;
    public static final int SOURCE_HDMI3 = 3;
    /**
     * GmTvManager 39 / 40 get / setEdidVersion, the stock HDMI mode row (lumen-hdmi EdidModes): Compatible 0, Enhanced 1.
     * Model data: feature.xml edid_2_version_val=1 on G0111 and G0100 (v1.2.64 / v1.2.54), H0062, H0063 and G0155.
     */
    public static final EdidModes EDID = EdidModes.of(EdidModes.FEATURE_HDMI_20);
    /** GmTvManager 63 setHdmiRange: stock SignalEnum COLOR_RANGE_AUTO 0, FULL 1, LIMITED 2. */
    public static final int RANGE_AUTO = 0;
    public static final int RANGE_LIMITED = 2;
    /**
     * GmTvManager 35 setAspectRatio / 36 getAspectRatio: the values stock sends from the HDMI aspect ratio row (newsettings
     * PictureRepository.setImageRatio -> GmDisplayManager.setVideoRatioCommon -> XgimiService MtkVideo.setZoomMode ->
     * GmTvManager.setAspectRatio; GMPF2 map getVideoRatioFromCommonVal): 4:3 0, 16:9 1, auto 2, original size 4.
     */
    public static final int ASPECT_4_3 = 0;
    public static final int ASPECT_16_9 = 1;
    public static final int ASPECT_AUTO = 2;
    public static final int ASPECT_ORIGINAL = 4;

    /**
     * DisplayManager 57 verticalFreq: the Hz the panel runs at now, 0 when the call says not ok (the signal panel's
     * Panel timing line over the apps). The same call as {@link #userTiming}, read to the 7th field of the out
     * parcelable: user_timing_idx, disp_width, disp_height, current timing index, its width and height, verticalFreq.
     */
    public int panelTimingHz() throws RemoteException {
        int[] t = outputTiming(TIMING_FIELDS);
        return t[0] == 1 ? t[TIMING_FIELDS] : 0;
    }

    private static final int TIMING_FIELDS = 7;

    /** GmTvManager 204 getHdmiColorSpaceInfo(HDMI 1..3) (v1.3.38): the stock signal OSD colour space code. */
    public int hdmiColorSpace(int port) throws RemoteException {
        if (port < SOURCE_HDMI1 || port > SOURCE_HDMI3) throw new IllegalArgumentException("port " + port);
        return call(GmpfCall.GET_HDMI_COLOR_SPACE_INFO, p -> p.writeInt(port), Parcel::readInt);
    }

    /** GmTvManager 53 getCecWakeUpState: HDMI devices may turn the projector on (stock node signal_auto_startup). */
    public boolean cecWakeUp() throws RemoteException {
        return call(GmpfCall.GET_CEC_WAKE_UP_STATE, null, Parcel::readBoolean);
    }

    /** GmTvManager 52 setCecWakeUp(z). */
    public boolean cecWakeUpSet(boolean on) throws RemoteException {
        return call(GmpfCall.SET_CEC_WAKE_UP, p -> p.writeBoolean(on), Parcel::readBoolean);
    }

    /** GmTvManager 58 getWakeUpSource: the id of what ended the last STR sleep, HDMI-CEC = 4 (stock caller: XRMService). */
    public int wakeUpSource() throws RemoteException {
        return call(GmpfCall.GET_WAKE_UP_SOURCE, null, Parcel::readInt);
    }

    public boolean switchInputSource(int source) throws RemoteException {
        if (source < SOURCE_MEDIA || source > SOURCE_HDMI3) {
            throw new IllegalArgumentException("switchInputSource " + source + " is not a source of the stock (0..3)");
        }
        return call(GmpfCall.SWITCH_INPUT_SOURCE, p -> p.writeInt(source), Parcel::readBoolean);
    }

    public int edidVersion() throws RemoteException {
        return call(GmpfCall.GET_EDID_VERSION, null, Parcel::readInt);
    }

    /** GmTvManager 106 getSignalStatus: the HDMI picture on screen, 3 = stable (lumen-hdmi HdmiLink). Read only. */
    public int signalStatus() throws RemoteException {
        return call(GmpfCall.GET_SIGNAL_STATUS, null, Parcel::readInt);
    }

    public boolean edidVersionSet(int v) throws RemoteException {
        if (!EDID.writable(v)) {
            throw new IllegalArgumentException("setEdidVersion " + v + " is not a stock HDMI mode value (0, 1)");
        }
        return call(GmpfCall.SET_EDID_VERSION, p -> p.writeInt(v), Parcel::readBoolean);
    }

    public int hdmiRange() throws RemoteException {
        return call(GmpfCall.GET_HDMI_RANGE, null, Parcel::readByte);
    }

    public boolean hdmiRangeSet(int r) throws RemoteException {
        if (r < RANGE_AUTO || r > RANGE_LIMITED) {
            throw new IllegalArgumentException("setHdmiRange " + r + " is not a stock value (0..2)");
        }
        return call(GmpfCall.SET_HDMI_RANGE, p -> p.writeByte((byte) r), Parcel::readBoolean);
    }

    public boolean earc() throws RemoteException {
        return call(GmpfCall.GET_EARC_ENABLE_STATE, null, Parcel::readBoolean);
    }

    public boolean earcSet(boolean on) throws RemoteException {
        return call(GmpfCall.SET_EARC_ENABLE, p -> p.writeBoolean(on), Parcel::readBoolean);
    }

    public int earcStatus() throws RemoteException {
        return call(GmpfCall.GET_EARC_STATUS, null, Parcel::readInt);
    }

    /** GmTvManager 36 getAspectRatio(): the HDMI aspect ratio row's read (XgimiService MtkVideo.getVideoArcType). */
    public int aspect() throws RemoteException {
        extraGuard(FeatureId.PICTURE_ASPECT, "aspect");
        return call(GmpfCall.GET_ASPECT_RATIO, null, Parcel::readInt);
    }

    /** GmTvManager 35 setAspectRatio(value): only the four values the stock HDMI aspect ratio row sends. */
    public boolean aspectSet(int value) throws RemoteException {
        if (MenuTokens.ASPECT.word(value) == null) throw new IllegalArgumentException("setAspectRatio " + value);
        return aspectSend(value, "aspectSet");
    }

    /** The one send of 35, behind the model's aspect row (both the HDMI row and the game menu's item). */
    boolean aspectSend(int value, String caller) throws RemoteException {
        extraGuard(FeatureId.PICTURE_ASPECT, caller);
        return call(GmpfCall.SET_ASPECT_RATIO, p -> p.writeInt(value), Parcel::readBoolean);
    }

    /**
     * GmTvManager 151 getDisplayArea(out stDisplayArea): {left, top, width, height} in panel pixels (stock
     * GmDisplayManager.getDisplayArea), null when the vendor answered false. The game menu's screen shift only.
     */
    public int[] displayArea() throws RemoteException {
        extraGuard(FeatureId.PICTURE_ASPECT, "displayArea");
        int[] v = call(GmpfCall.GET_DISPLAY_AREA, null, p -> readInts(p, "getDisplayArea", 4));
        return v[0] == 0 ? null : new int[] {v[1], v[2], v[3], v[4]};
    }

    /**
     * GmTvManager 171 restoreWinByAspRatio(ratio), a 36 value only (0..2, 4..6): the screen shift's reset (21:9 5, 32:9 6)
     * and the stock player start's display area check (lumen-hdmi AreaReset, Mt9681AreaReset: the value 36 reads).
     */
    public boolean restoreWin(int ratio) throws RemoteException {
        if (ratio < 0 || ratio > 6 || ratio == 3) throw new IllegalArgumentException("restoreWinByAspRatio " + ratio);
        extraGuard(FeatureId.PICTURE_ASPECT, "restoreWin");
        return call(GmpfCall.RESTORE_WIN_BY_ASP_RATIO, p -> p.writeInt(ratio), Parcel::readBoolean);
    }

    /** GmTvManager 153 getHdmiHwConfig(source 1..3) -> {hwPortId, cecEnable, arcEnable, physicalAddr}, null for none. */
    public int[] hdmiHwConfig(int source) throws RemoteException {
        hdmiGuard("getHdmiHwConfig", source);
        return call(GmpfCall.GET_HDMI_HW_CONFIG, p -> p.writeInt(source), p -> {
            if (p.readInt() != GmpfParcels.NON_NULL) return null;
            p.readInt();                                             // SIZE
            int[] f = new int[GmpfParcels.HDMI_HW_FIELDS];
            for (int i = 0; i < f.length; i++) f[i] = p.readInt();
            return f;
        });
    }

    /**
     * 122 getVideoInfo(out stVideoInfo): reply = boolean, int (0 = no struct), then stVideoInfo.readFromParcel = int
     * size, width, height, frameRate, bHdmiOrDvi, videoType (each read only while inside size), position moved to
     * start + size. Returns {ok, width, height, frameRate, bHdmiOrDvi, videoType}, null without a struct.
     */
    public int[] videoInfo() throws RemoteException {
        return call(GmpfCall.GET_VIDEO_INFO, null, HdmiGmpf::readVideoInfo);
    }

    static int[] readVideoInfo(Parcel p) {
        boolean ok = p.readBoolean();
        if (p.readInt() == 0) return null;
        int start = p.dataPosition();
        int size = p.readInt();
        if (size < 4) throw new IllegalStateException("stVideoInfo too small");
        int[] v = new int[6];
        v[0] = ok ? 1 : 0;
        for (int k = 1; k < v.length && p.dataPosition() - start < size; k++) v[k] = p.readInt();
        p.setDataPosition(start + size);
        return v;
    }

    /** DisplayManager 57 {disp_width, disp_height} (stock MTK.getTimingInfo, the player start's area check). */
    public int[] dispSize() throws RemoteException {
        int[] t = outputTiming();
        return new int[] {t[2], t[3]};
    }
}
