// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.hal;

import android.os.Parcel;
import android.os.RemoteException;

import org.lumen.aipq.AutoSwitch;
import org.lumen.aipq.DolbyMode;
import org.lumen.aipq.DolbyScreen;
import org.lumen.aipq.HdrScreen;
import org.lumen.aipq.StyleFilter;
import org.lumen.menu.FeatureId;
import org.lumen.projector.model.ModelMenu;
import org.lumen.projector.model.Unit;
import org.lumen.projector.picture.ColorSequences;

/** The colour and screen pages: white balance, colour correction, the HDR and the Dolby Vision screen, the automatic mode switch and the style filter. */
public final class ColorGmpf extends Gmpf implements DolbyScreen.Port, HdrScreen.Port, DolbyMode.Port {
    /** The window argument of the GmTvManager calls here (stock eWindow 0). */
    public static final int WINDOW = 0;

    /** The Dolby Vision picture mode calls, only where this model's picture mode list has those modes (ModelMenu). */
    private static void dolbyGuard(String what) {
        String m = Unit.model();
        if (!ModelMenu.of(m).dolbyModes) throw new IllegalStateException(what + " refused on model " + m + " (Dolby Vision modes)");
    }

    private static void wb2Guard(int item, String what) {
        if (item < 0 || item >= ColorSequences.WB2_ROWS.length) throw new IllegalArgumentException(what + " item " + item);
        extraGuard(ColorSequences.WB2_ROWS[item], what);
    }

    /** GmTvManager 18 / 20 / 22 / 24 / 26 / 28 getColorTemp{Red,Green,Blue}{Gain,Offset}(0), item = ColorSequences.WB2_ROWS index. */
    public int wb2(int item) throws RemoteException {
        wb2Guard(item, "wb2");
        switch (item) {
            case 0: return wb2Get(GmpfCall.GET_COLOR_TEMP_RED_GAIN);
            case 1: return wb2Get(GmpfCall.GET_COLOR_TEMP_GREEN_GAIN);
            case 2: return wb2Get(GmpfCall.GET_COLOR_TEMP_BLUE_GAIN);
            case 3: return wb2Get(GmpfCall.GET_COLOR_TEMP_RED_OFFSET);
            case 4: return wb2Get(GmpfCall.GET_COLOR_TEMP_GREEN_OFFSET);
            default: return wb2Get(GmpfCall.GET_COLOR_TEMP_BLUE_OFFSET);
        }
    }

    /** GmTvManager 17 / 19 / 21 / 23 / 25 / 27 setColorTemp...(0, value), value 0..100. */
    public boolean wb2Set(int item, int value) throws RemoteException {
        wb2Guard(item, "wb2Set");
        if (!ColorSequences.inRange(value)) throw new IllegalArgumentException("white balance " + value);
        switch (item) {
            case 0: return wb2Put(GmpfCall.SET_COLOR_TEMP_RED_GAIN, value);
            case 1: return wb2Put(GmpfCall.SET_COLOR_TEMP_GREEN_GAIN, value);
            case 2: return wb2Put(GmpfCall.SET_COLOR_TEMP_BLUE_GAIN, value);
            case 3: return wb2Put(GmpfCall.SET_COLOR_TEMP_RED_OFFSET, value);
            case 4: return wb2Put(GmpfCall.SET_COLOR_TEMP_GREEN_OFFSET, value);
            default: return wb2Put(GmpfCall.SET_COLOR_TEMP_BLUE_OFFSET, value);
        }
    }

    private int wb2Get(GmpfCall c) throws RemoteException {
        return call(c, p -> p.writeInt(WINDOW), Parcel::readInt);
    }

    private boolean wb2Put(GmpfCall c, int value) throws RemoteException {
        return call(c, p -> { p.writeInt(WINDOW); p.writeInt(value); }, Parcel::readBoolean);
    }

    /** GmTvManager 166 getOneOfMultiPointWB(level): {red, green, blue} of that grey level, null when not filled. */
    public int[] wbPoint(int level) throws RemoteException {
        extraGuard(FeatureId.PICTURE_WB11, "wbPoint");
        if (!ColorSequences.contains(ColorSequences.WB_LEVELS, level)) throw new IllegalArgumentException("grey level " + level);
        return call(GmpfCall.GET_ONE_OF_MULTI_POINT_WB, p -> p.writeInt(level),
                r -> GmpfParcels.wbPointRead(words(r, GmpfParcels.WB_POINT_REPLY)));
    }

    /** GmTvManager 165 setOneOfMultiPointWB(level, {level, red, green, blue}). */
    public boolean wbPointSet(int level, int red, int green, int blue) throws RemoteException {
        extraGuard(FeatureId.PICTURE_WB11, "wbPointSet");
        if (!ColorSequences.contains(ColorSequences.WB_LEVELS, level) || !ColorSequences.inRange(red)
                || !ColorSequences.inRange(green) || !ColorSequences.inRange(blue)) {
            throw new IllegalArgumentException("11-point " + level + " " + red + " " + green + " " + blue);
        }
        int[] w = GmpfParcels.wbPoint(level, red, green, blue);
        return call(GmpfCall.SET_ONE_OF_MULTI_POINT_WB, p -> write(p, w), Parcel::readBoolean);
    }

    /** GmTvManager 118 getHsyColorModel(0, type): the seven colours' values of one type, null when not filled. */
    public byte[] hsy(int type) throws RemoteException {
        extraGuard(FeatureId.PICTURE_CC, "hsy");
        if (type < 0 || type >= ColorSequences.CC_ROWS.length) throw new IllegalArgumentException("HSY type " + type);
        int[] w = GmpfParcels.hsyGet(type);
        return call(GmpfCall.GET_HSY_COLOR_MODEL, p -> write(p, w), r -> GmpfParcels.hsyRead(words(r, GmpfParcels.HSY_REPLY)));
    }

    /** GmTvManager 117 setHsyColorModel(0, type, values), seven values 0..100. */
    public boolean hsySet(int type, byte[] values) throws RemoteException {
        extraGuard(FeatureId.PICTURE_CC, "hsySet");
        if (type < 0 || type >= ColorSequences.CC_ROWS.length || values == null || values.length != GmpfParcels.HSY_BYTES) {
            throw new IllegalArgumentException("HSY type " + type);
        }
        for (byte b : values) if (!ColorSequences.inRange(b)) throw new IllegalArgumentException("HSY value " + b);
        int[] w = GmpfParcels.hsySet(type, values);
        return call(GmpfCall.SET_HSY_COLOR_MODEL, p -> write(p, w), Parcel::readBoolean);
    }

    /** GmTvManager 164 ResetPictureToDefault(0, 0, paramClass): one of ColorSequences.RESET_* only. */
    public boolean colorReset(int paramClass) throws RemoteException {
        FeatureId row;
        if (paramClass == ColorSequences.RESET_WB2) row = FeatureId.PICTURE_WB2_RESET;
        else if (paramClass == ColorSequences.RESET_WB11) row = FeatureId.PICTURE_WB11_RESET;
        else if (paramClass == ColorSequences.RESET_CC) row = FeatureId.PICTURE_CC_RESET;
        else throw new IllegalArgumentException("colour reset " + paramClass);
        extraGuard(row, "colorReset");
        return call(GmpfCall.RESET_PICTURE_TO_DEFAULT, p -> { p.writeInt(WINDOW); p.writeInt(0); p.writeInt(paramClass); },
                Parcel::readBoolean);
    }

    /** GmTvManager 186 GetScreenMetaData: {gain, size} the HDR tone mapping assumes, null when not filled. */
    @Override public int[] screen() throws RemoteException {
        extraGuard(FeatureId.PICTURE_HDR, "screen");
        return call(GmpfCall.GET_SCREEN_META_DATA, null, r -> GmpfParcels.screenRead(words(r, GmpfParcels.SCREEN_REPLY)));
    }

    /** GmTvManager 185 SetScreenMetaData(0, 0, gain, size, 0, 0, 54 zero bytes). */
    @Override public int screenSet(int gain, int size) throws RemoteException {
        extraGuard(FeatureId.PICTURE_HDR, "screenSet");
        if (!DolbyScreen.isGain(gain) || !ColorSequences.SCREEN.isSize(size)) {
            throw new IllegalArgumentException("screen " + gain + " " + size);
        }
        int[] w = GmpfParcels.screenMeta(gain, size);
        return call(GmpfCall.SET_SCREEN_META_DATA, p -> write(p, w), Parcel::readInt);
    }

    @Override public int dvSize() throws RemoteException {
        extraGuard(FeatureId.PICTURE_DV_SCREEN, "dvSize");
        return call(GmpfCall.GET_DOLBY_VISION_TMAX_SIZE, null, Parcel::readInt);
    }

    @Override public int dvGain() throws RemoteException {
        extraGuard(FeatureId.PICTURE_DV_SCREEN, "dvGain");
        return call(GmpfCall.GET_DOLBY_VISION_TMAX_GAIN, null, Parcel::readInt);
    }

    @Override public boolean dvSet(int gain, int size) throws RemoteException {
        extraGuard(FeatureId.PICTURE_DV_SCREEN, "dvSet");
        if (!DolbyScreen.isGain(gain) || !DolbyScreen.isSize(size)) {
            throw new IllegalArgumentException("Dolby Vision " + gain + " " + size);
        }
        return call(GmpfCall.SET_DOLBY_VISION_TMAX, p -> { p.writeInt(gain); p.writeInt(size); }, Parcel::readBoolean);
    }

    /** GmTvManager 75 getDolbyVisionPicMode(). */
    @Override public int dvMode() throws RemoteException {
        dolbyGuard("dvMode");
        return dolbyVisionPicMode();
    }

    /** GmTvManager 74 setDolbyVisionPicMode(mode). */
    @Override public boolean dvModeSet(int mode) throws RemoteException {
        dolbyGuard("dvModeSet");
        if (!DolbyMode.isMode(mode)) throw new IllegalArgumentException("Dolby Vision picture mode " + mode);
        return call(GmpfCall.SET_DOLBY_VISION_PIC_MODE, p -> p.writeInt(mode), Parcel::readBoolean);
    }

    /** GmTvManager 75 getDolbyVisionPicMode(): 0 bright, 1 dark. */
    public int dolbyVisionPicMode() throws RemoteException {
        return call(GmpfCall.GET_DOLBY_VISION_PIC_MODE, null, Parcel::readInt);
    }

    /** GmTvManager 163 getExtDecInfo("function&amp;auto_switcher"): 1 while the auto mode switch is on. */
    public int autoSwitch() throws RemoteException {
        extraGuard(FeatureId.PICTURE_AUTO_SWITCH, "autoSwitch");
        int[] w = GmpfParcels.string(AutoSwitch.KEY);
        return call(GmpfCall.GET_EXT_DEC_INFO, p -> write(p, w), Parcel::readInt);
    }

    /** GmTvManager 162 toggleAutoMode(0, on). */
    public boolean autoSwitchSet(boolean on) throws RemoteException {
        extraGuard(FeatureId.PICTURE_AUTO_SWITCH, "autoSwitchSet");
        return call(GmpfCall.TOGGLE_AUTO_MODE, p -> { p.writeInt(WINDOW); p.writeBoolean(on); }, Parcel::readBoolean);
    }

    /** GmTvManager 155 getCustomized3DLut(): the cube file in use. */
    public String lut() throws RemoteException {
        extraGuard(FeatureId.PICTURE_STYLE_FILTER, "lut");
        return call(GmpfCall.GET_CUSTOMIZED_3D_LUT, null, Parcel::readString);
    }

    /** GmTvManager 154 setCustomized3DLut(the model's own original cube, org.lumen.aipq.StyleFilter.original), nothing else. */
    public boolean lutOriginalSet() throws RemoteException {
        extraGuard(FeatureId.PICTURE_STYLE_FILTER, "lutOriginalSet");
        int[] w = GmpfParcels.string(StyleFilter.original(Unit.model()));
        return call(GmpfCall.SET_CUSTOMIZED_3D_LUT, p -> write(p, w), Parcel::readBoolean);
    }
}
