// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.hal;

import android.os.Parcel;
import android.os.RemoteException;

import org.lumen.menu.ElderColorRule;
import org.lumen.menu.FeatureId;
import org.lumen.projector.model.ModelMenu;
import org.lumen.projector.model.RealCinema;
import org.lumen.projector.model.Unit;
import org.lumen.projector.modules.CoreLight;
import org.lumen.projector.modules.DimHal;
import org.lumen.projector.picture.AiScenes;
import org.lumen.projector.picture.CustomPictureHal;
import org.lumen.projector.picture.PictureHal;
import org.lumen.projector.picture.PictureItem;
import org.lumen.projector.picture.PicturePageHal;
import org.lumen.projector.picture.PicturePageSequences;
import org.lumen.projector.picture.PictureSequences;
import org.lumen.projector.picture.ProPictureHal;
import org.lumen.projector.picture.ProPictureSequences;

/**
 * The pages of the picture: the light level, the iris, the picture modes with the user's own ones, their levels, the dynamic black, motion, gamut, contrast, gamma
 * and noise. A row that the stock of the model does not have is refused here.
 */
public class PictureGmpf extends Gmpf implements PicturePageHal, PictureHal, ProPictureHal, CustomPictureHal, DimHal {
    @Override public int lightLevel() throws RemoteException {
        stockGuard(FeatureId.LAMP, "lightLevel");
        return call(GmpfCall.GET_DLP_LUMENS_LEVEL, null, Parcel::readByte);
    }

    @Override public void lightLevelSet(int level) throws RemoteException {
        stockGuard(FeatureId.LAMP, "lightLevelSet");
        if (level == PicturePageHal.LIGHT_BOOST) boostGuard("lightLevelSet " + level);     // the Boost step: Boost models only
        else if (level < PicturePageHal.LIGHT_MIN || level > PicturePageHal.LIGHT_MAX) throw new IllegalArgumentException("light level " + level);
        try {
            call(GmpfCall.SET_DLP_LUMENS_LEVEL, p -> p.writeByte((byte) level), p -> null);
        } finally {
            CoreLight.userChanged();                     // also after a bad answer: the vendor may have taken it
        }
    }

    /**
     * GmTvManager 124 switchDisplayImax(true): the answer to the vendor's TV event 18 IMAX_LOGO_ON / IMAX_LOGO_OFF
     * (ImaxAnswer, stock SystemUI IMaxHelper.handleEvent). Only true: the vendor's IMAX thread closes IMAX by itself.
     */
    public boolean imaxDisplayOn() throws RemoteException {
        return call(GmpfCall.SWITCH_DISPLAY_IMAX, p -> p.writeBoolean(true), Parcel::readBoolean);
    }

    /** The dynamic black level tuning (192 / 193) where the model's stock tree has the row (StockLight). */
    @Override public double blackTuning() throws RemoteException {
        stockGuard(FeatureId.PICTURE_BLACK_TUNING, "blackTuning");
        return call(GmpfCall.GET_VIBRANT_HDRX_COEFF, null, Parcel::readDouble);
    }

    @Override public boolean blackTuningSet(double value) throws RemoteException {
        stockGuard(FeatureId.PICTURE_BLACK_TUNING, "blackTuningSet");
        double lim = PicturePageHal.BLACK_TUNING_MAX / PicturePageHal.BLACK_TUNING_SCALE;
        if (!(value >= -lim && value <= lim)) throw new IllegalArgumentException("black tuning " + value);
        return call(GmpfCall.SET_VIBRANT_HDRX_COEFF, p -> p.writeDouble(value), Parcel::readBoolean);
    }

    /**
     * The Boost read (152): the light slider and the colour gamut rule (stock SettingMutexManager refuses the gamut under
     * Boost) where the model's stock reads it (StockLight.boost: the X50 Ultra, Ultra Max and the TITANs).
     */
    @Override public int lensDispMode() throws RemoteException {
        boostGuard("lensDispMode");
        return call(GmpfCall.GET_LENS_DISP_MODE, null, Parcel::readInt);
    }

    @Override public int dynamicBlack() throws RemoteException {
        stockGuard(FeatureId.PICTURE_DYNAMIC_BLACK, "dynamicBlack");
        return call(GmpfCall.GET_DYNAMIC_BLACK_TYPE, null, Parcel::readInt);
    }

    @Override public boolean dynamicBlackSet(boolean on) throws RemoteException {
        stockGuard(FeatureId.PICTURE_DYNAMIC_BLACK, "dynamicBlackSet");
        return call(GmpfCall.SET_DYNAMIC_BLACK_TYPE, p -> p.writeInt(on ? 1 : 0), Parcel::readBoolean);
    }

    private static boolean blackSteps() { return ModelMenu.of(Unit.model()).blackSteps(); }

    /** The row that brings the level: the one under the switch, or that of the page. */
    private static FeatureId blackLevelRow() { return blackSteps() ? FeatureId.PICTURE_DYNAMIC_BLACK_LEVEL : FeatureId.PICTURE_DB_LEVEL; }

    @Override public int dynamicBlackLevel() throws RemoteException {
        extraGuard(blackLevelRow(), "dynamicBlackLevel");
        return call(GmpfCall.GET_DYNAMIC_BLACK_LEVEL, null, Parcel::readInt);
    }

    @Override public boolean dynamicBlackLevelSet(int level) throws RemoteException {
        extraGuard(blackLevelRow(), "dynamicBlackLevelSet");
        if (level != DYNAMIC_BLACK_LOW && level != DYNAMIC_BLACK_HIGH && !(level == DYNAMIC_BLACK_MEDIUM && blackSteps())) throw new IllegalArgumentException("level " + level);
        return call(GmpfCall.SET_DYNAMIC_BLACK_LEVEL, p -> p.writeInt(level), Parcel::readBoolean);
    }

    @Override public boolean dynamicContrast() throws RemoteException {
        return call(GmpfCall.GET_TV_DYNAMIC_CONTRAST_ENABLE, p -> p.writeInt(PicturePageHal.PICTURE_SOURCE), Parcel::readBoolean);
    }

    @Override public boolean dynamicContrastSet(boolean on) throws RemoteException {
        return call(GmpfCall.SET_TV_DYNAMIC_CONTRAST_ENABLE, p -> { p.writeInt(PicturePageHal.PICTURE_SOURCE); p.writeBoolean(on); },
                Parcel::readBoolean);
    }

    @Override public boolean pictureModeSet(int id) throws RemoteException {
        if (!ModelMenu.of(Unit.model()).offered(id)) {
            throw new IllegalArgumentException("setPictureMode " + id + " is not a stock picture mode of this model's menu");
        }
        return call(GmpfCall.SET_PICTURE_MODE, p -> { p.writeInt(PicturePageHal.PICTURE_SOURCE); p.writeInt(id); }, Parcel::readBoolean);
    }

    @Override public int customCreate() throws RemoteException {
        return call(GmpfCall.CREATE_NEW_CUSTOM_IMAGE_MODE, p -> p.writeInt(CUSTOM_FROM_CURRENT), Parcel::readInt);
    }

    @Override public int customDelete(int id) throws RemoteException {
        return call(GmpfCall.DELETE_CUSTOM_IMAGE_MODE, p -> p.writeInt(userId(id)), Parcel::readInt);
    }

    @Override public int customBase(int id) throws RemoteException {
        return call(GmpfCall.GET_CUSTOM_IMAGE_MODE_MAPPING, p -> p.writeInt(userId(id)), Parcel::readInt);
    }

    @Override public int customBaseSet(int id, int base) throws RemoteException {
        if (!ModelMenu.of(Unit.model()).offered(base)) throw new IllegalArgumentException("custom base " + base + " is no stock mode");
        return call(GmpfCall.SWITCH_CUSTOM_IMAGE_MODE_MAPPING, p -> { p.writeInt(userId(id)); p.writeInt(base); }, Parcel::readInt);
    }

    @Override public boolean customSelect(int id) throws RemoteException {
        return call(GmpfCall.SET_PICTURE_MODE, p -> { p.writeInt(PicturePageHal.PICTURE_SOURCE); p.writeInt(userId(id)); }, Parcel::readBoolean);
    }

    /** CreateNewCustomImageMode argument of the stock menu: the new mode copies the mode in use. */
    private static final int CUSTOM_FROM_CURRENT = -1;

    /** A user mode id: never a stock picture mode of this model (those go through pictureModeSet). */
    private static int userId(int id) {
        if (id < 0 || ModelMenu.of(Unit.model()).offered(id)) throw new IllegalArgumentException("user picture mode " + id);
        return id;
    }

    /** The AI scenes of setPictureMode (EN_XGIMI_PICTURE_MODE tv 10 .. football 17), AiScenes only. */
    static final int AI_SCENE_FIRST = 10, AI_SCENE_LAST = 17;

    /**
     * GmTvManager 33 setPictureMode(0, scene): the AI scene the stock AI picture quality writes over the menu's AI 10
     * (AiScenes); 10..17 only (the Youku bluray modes 19 / 20 of stock AIPQ are refused: no Youku app on Lumen).
     */
    public boolean aiSceneSet(int scene) throws RemoteException {
        if (scene < AI_SCENE_FIRST || scene > AI_SCENE_LAST) {
            throw new IllegalArgumentException("setPictureMode " + scene + " is not an AI scene (10..17)");
        }
        return call(GmpfCall.SET_PICTURE_MODE, p -> { p.writeInt(PicturePageHal.PICTURE_SOURCE); p.writeInt(scene); }, Parcel::readBoolean);
    }

    /** PicturePageSequences.pictureModeChoose right after 33: the AI picture quality handles the app's own write (AiScenes). */
    @Override public void pictureModeWritten(int id) {
        AiScenes.afterOwnWrite(this, id);
    }

    @Override public int pictureGet(PictureItem item) throws RemoteException {
        switch (item) {
            case BRIGHTNESS: return call(GmpfCall.GET_BRIGHTNESS, p -> p.writeInt(PicturePageHal.PICTURE_SOURCE), Parcel::readInt);
            case CONTRAST: return call(GmpfCall.GET_CONTRAST, p -> p.writeInt(PicturePageHal.PICTURE_SOURCE), Parcel::readInt);
            case SATURATION: return call(GmpfCall.GET_SATURATION, p -> p.writeInt(PicturePageHal.PICTURE_SOURCE), Parcel::readInt);
            case SHARPNESS: return call(GmpfCall.GET_SHARPNESS, p -> p.writeInt(PicturePageHal.PICTURE_SOURCE), Parcel::readInt);
            default: throw new IllegalArgumentException(String.valueOf(item));
        }
    }

    @Override public boolean pictureSet(PictureItem item, int v) throws RemoteException {
        if (v < PicturePageHal.PICTURE_MIN || v > PicturePageHal.PICTURE_MAX) {
            throw new IllegalArgumentException(item + " " + v + " is outside the stock range 0..100");
        }
        Args a = p -> { p.writeInt(PicturePageHal.PICTURE_SOURCE); p.writeInt(v); };
        switch (item) {
            case BRIGHTNESS: return call(GmpfCall.SET_BRIGHTNESS, a, Parcel::readBoolean);
            case CONTRAST: return call(GmpfCall.SET_CONTRAST, a, Parcel::readBoolean);
            case SATURATION: return call(GmpfCall.SET_SATURATION, a, Parcel::readBoolean);
            case SHARPNESS: return call(GmpfCall.SET_SHARPNESS, a, Parcel::readBoolean);
            default: throw new IllegalArgumentException(String.valueOf(item));
        }
    }

    @Override public int irisLevel() throws RemoteException {
        stockGuard(FeatureId.PICTURE_IRIS, "irisLevel");
        return call(GmpfCall.GET_IRIS_LEVEL, null, Parcel::readInt);
    }

    @Override public void irisLevelSet(int level) throws RemoteException {
        stockGuard(FeatureId.PICTURE_IRIS, "irisLevelSet");
        if (!PicturePageSequences.isIrisLevel(level)) throw new IllegalArgumentException("iris level " + level);
        call(GmpfCall.SET_IRIS_LEVEL, p -> p.writeInt(level), Parcel::readInt);
    }

    /** The Dolby Vision start of the stock system UI (Mt9681VideoFormat): DisplayManager 139. */
    public int dolbyDefaultMode() throws RemoteException {
        return call(GmpfCall.GET_DOLBY_DEFAULT_MODE, null, Parcel::readInt);
    }

    /** DisplayManager 138 with 0 or 1 only (stock DolbyHelper: 1 on Dolby Vision, 0 after it). */
    public void dolbyDefaultModeSet(int mode) throws RemoteException {
        if (mode != 0 && mode != 1) throw new IllegalArgumentException("setDolbyDefaultMode " + mode);
        call(GmpfCall.SET_DOLBY_DEFAULT_MODE, p -> p.writeInt(mode), Parcel::readBoolean);
    }

    @Override public int aisr() throws RemoteException {
        return call(GmpfCall.GET_AISR_TYPE, null, Parcel::readInt);
    }

    @Override public boolean aisrSet(boolean on) throws RemoteException {
        return call(GmpfCall.SET_AISR_TYPE, p -> p.writeInt(on ? 1 : 0), Parcel::readBoolean);
    }

    @Override public int memcLevel() throws RemoteException {
        extraGuard(FeatureId.PICTURE_MEMC, "memcLevel");
        return call(GmpfCall.GET_MEMC_LEVEL, p -> p.writeInt(PictureHal.WINDOW), Parcel::readInt);
    }

    @Override public boolean memcLevelSet(int level) throws RemoteException {
        extraGuard(FeatureId.PICTURE_MEMC, "memcLevelSet");
        if (level < PictureHal.MEMC_OFF || level > PictureHal.MEMC_MAX) throw new IllegalArgumentException("memc " + level);
        return call(GmpfCall.SET_MEMC_LEVEL, p -> { p.writeInt(PictureHal.WINDOW); p.writeInt(level); }, Parcel::readBoolean);
    }

    @Override public int fdBoost() throws RemoteException {
        extraGuard(FeatureId.PICTURE_MEMC, "fdBoost");
        return call(GmpfCall.GET_FD_BOOST_STATUS, p -> p.writeInt(PictureHal.WINDOW), Parcel::readInt);
    }

    @Override public boolean fdBoostOff() throws RemoteException {
        extraGuard(FeatureId.PICTURE_MEMC, "fdBoostOff");
        return call(GmpfCall.TOGGLE_FD_BOOST, p -> { p.writeInt(PictureHal.WINDOW); p.writeInt(0); }, Parcel::readBoolean);
    }

    @Override public boolean fdBoostOn() throws RemoteException {
        extraGuard(FeatureId.PICTURE_MEMC, "fdBoostOn");
        return call(GmpfCall.TOGGLE_FD_BOOST, p -> { p.writeInt(PictureHal.WINDOW); p.writeInt(1); }, Parcel::readBoolean);
    }

    /** RealCinema.timingStep of the boot model, read once (one feature.xml read, no vendor call). */
    private volatile Boolean timingStep;

    @Override public boolean originalTimingStep() {
        Boolean t = timingStep;
        if (t == null) timingStep = t = RealCinema.timingStep(Unit.model());
        return t;
    }

    /**
     * The original frame's timing step calls only on a unit whose original frame needs it (originalTimingStep: the
     * TITAN v1.2.99) and with the motion row: refused before any transact on the X50s, the RS30 Ultra Max, the TITAN
     * v1.3.38 and every other model.
     */
    private void timingGuard(String what) {
        extraGuard(FeatureId.PICTURE_MEMC, what);
        if (!originalTimingStep()) throw new IllegalStateException(what + " refused on model " + Unit.model() + " (no timing step)");
    }

    /** 49 setOutputTiming(6): the stock timing step after 160(0, 1) (PictureSequences.originalWrite), the value 6 only. */
    @Override public boolean outputTimingDefault() throws RemoteException {
        timingGuard("outputTimingDefault");
        return call(GmpfCall.SET_OUTPUT_TIMING, p -> p.writeInt(PictureSequences.TIMING_DEFAULT), Parcel::readBoolean);
    }

    /** 132 getImaxType(): the stock toast's choice after a refused timing step (PictureSequences.timingImaxNote). */
    @Override public int imaxType() throws RemoteException {
        timingGuard("imaxType");
        return call(GmpfCall.GET_IMAX_TYPE, null, Parcel::readInt);
    }

    @Override public int aiContrast() throws RemoteException {
        extraGuard(FeatureId.PICTURE_AI_CONTRAST, "aiContrast");
        return call(GmpfCall.GET_AI_CONTRAST_STATUS, p -> p.writeInt(PictureHal.WINDOW), Parcel::readInt);
    }

    @Override public boolean aiContrastSet(boolean on) throws RemoteException {
        extraGuard(FeatureId.PICTURE_AI_CONTRAST, "aiContrastSet");
        return call(GmpfCall.TOGGLE_AI_CONTRAST, p -> { p.writeInt(PictureHal.WINDOW); p.writeInt(on ? 1 : 0); },
                Parcel::readBoolean);
    }

    @Override public int antiRbe() throws RemoteException {
        extraGuard(FeatureId.PICTURE_ANTI_RBE, "antiRbe");
        return call(GmpfCall.GET_RAINBOW_REDUCTION_STATUS, null, Parcel::readInt);
    }

    @Override public boolean antiRbeSet(boolean on) throws RemoteException {
        extraGuard(FeatureId.PICTURE_ANTI_RBE, "antiRbeSet");
        return call(GmpfCall.SET_RAINBOW_REDUCTION_STATUS, p -> p.writeInt(on ? 1 : 0), Parcel::readBoolean);
    }

    @Override public int antiRbeMode() throws RemoteException {
        extraGuard(FeatureId.PICTURE_ANTI_RBE_MODE, "antiRbeMode");
        return call(GmpfCall.GET_RAINBOW_REDUCTION_LEVEL, null, Parcel::readInt);
    }

    @Override public boolean antiRbeModeSet(int mode) throws RemoteException {
        extraGuard(FeatureId.PICTURE_ANTI_RBE_MODE, "antiRbeModeSet");
        if (mode != PictureHal.RBE_STANDARD && mode != PictureHal.RBE_ENHANCED) {
            throw new IllegalArgumentException("setRainbowReductionLevel " + mode);
        }
        return call(GmpfCall.SET_RAINBOW_REDUCTION_LEVEL, p -> p.writeInt(mode), Parcel::readBoolean);
    }

    @Override public int gamut(int source, int pictureMode) throws RemoteException {
        extraGuard(FeatureId.PICTURE_GAMUT, "gamut");
        if (source < PictureHal.SOURCE_NONE || source > PictureHal.SOURCE_MAX) throw new IllegalArgumentException("gamut source " + source);
        if (pictureMode < PictureHal.PICTURE_MODE_MIN || pictureMode > PictureHal.PICTURE_MODE_MAX) {
            throw new IllegalArgumentException("gamut picture mode " + pictureMode);
        }
        return call(GmpfCall.GET_DISP_COLOR_SPACE, p -> { p.writeInt(source); p.writeInt(pictureMode); }, Parcel::readInt);
    }

    @Override public int gamutSet(int value) throws RemoteException {
        extraGuard(FeatureId.PICTURE_GAMUT, "gamutSet");
        if (PictureSequences.token(PictureSequences.GAMUT_TOKENS, PictureSequences.GAMUT_VALUES, value) == null) {
            throw new IllegalArgumentException("gamut " + value);
        }
        return call(GmpfCall.SWITCH_DISP_COLOR_SPACE, p -> p.writeInt(value), Parcel::readInt);
    }

    private static final int W = ProPictureHal.WINDOW;

    @Override public boolean userLight(int mode, int sys, int all) throws RemoteException {
        stockGuard(FeatureId.LAMP, "userLight");
        boolean level = sys >= 0 && sys <= 10 && all == 0, thousand = sys == -1 && all >= 0 && all <= 1000;
        if (mode < 0 || mode > 31 || !(level || thousand)) throw new IllegalArgumentException("userLight " + mode + " " + sys + " " + all);
        int[] w = GmpfParcels.userLight(mode, sys, all);
        return call(GmpfCall.SET_USER_LUMENS_MODE_AND_LEVEL, p -> write(p, w), Parcel::readBoolean);
    }

    @Override public int lightMode() throws RemoteException {
        extraGuard(FeatureId.PICTURE_COLOR_TEMP, "lightMode");
        return call(GmpfCall.GET_DLP_LUMENS_MODE, null, Parcel::readByte);
    }

    @Override public void lightModeSet(int mode) throws RemoteException {
        extraGuard(FeatureId.PICTURE_COLOR_TEMP, "lightModeSet");
        if (!ProPictureSequences.COLOR_TEMP_MODES.contains(mode)) throw new IllegalArgumentException("light mode " + mode);
        call(GmpfCall.SET_DLP_LUMENS_MODE, p -> p.writeByte((byte) mode), r -> null);
    }

    @Override public int noise() throws RemoteException {
        extraGuard(FeatureId.PICTURE_NOISE, "noise");
        return call(GmpfCall.GET_3DNR, p -> p.writeInt(W), Parcel::readInt);
    }

    @Override public boolean noiseSet(int level) throws RemoteException {
        extraGuard(FeatureId.PICTURE_NOISE, "noiseSet");
        if (ProPictureSequences.at(ProPictureSequences.NOISE_TOKENS, level) == null) throw new IllegalArgumentException("noise " + level);
        return call(GmpfCall.SET_3DNR, p -> { p.writeInt(W); p.writeInt(level); }, Parcel::readBoolean);
    }

    @Override public int localContrast() throws RemoteException {
        extraGuard(FeatureId.PICTURE_LOCAL_CONTRAST, "localContrast");
        return call(GmpfCall.GET_UCD_LEVEL, p -> p.writeInt(W), Parcel::readInt);
    }

    @Override public boolean localContrastSet(int level) throws RemoteException {
        extraGuard(FeatureId.PICTURE_LOCAL_CONTRAST, "localContrastSet");
        if (ProPictureSequences.at(ProPictureSequences.LOCAL_CONTRAST_TOKENS, level) == null) {
            throw new IllegalArgumentException("local contrast " + level);
        }
        return call(GmpfCall.SET_UCD_LEVEL, p -> { p.writeInt(W); p.writeInt(level); }, Parcel::readBoolean);
    }

    @Override public int gamma() throws RemoteException {
        extraGuard(FeatureId.PICTURE_GAMMA, "gamma");
        return call(GmpfCall.GET_TV_GAMMA_LEVEL, p -> p.writeInt(W), Parcel::readInt);
    }

    @Override public boolean gammaSet(int level) throws RemoteException {
        extraGuard(FeatureId.PICTURE_GAMMA, "gammaSet");
        if (ProPictureSequences.gammaToken(level) == null) throw new IllegalArgumentException("gamma " + level);
        return call(GmpfCall.SET_TV_GAMMA_LEVEL, p -> { p.writeInt(W); p.writeInt(level); }, Parcel::readBoolean);
    }

    @Override public boolean colorOpt() throws RemoteException {
        extraGuard(FeatureId.PICTURE_COLOR_OPT, "colorOpt");
        return call(GmpfCall.GET_HSY_PICTURE_MODE_ENABLE, p -> p.writeInt(W), Parcel::readBoolean);
    }

    @Override public boolean colorOptSet(boolean on) throws RemoteException {
        extraGuard(FeatureId.PICTURE_COLOR_OPT, "colorOptSet");
        return call(GmpfCall.SET_HSY_PICTURE_MODE_ENABLE, p -> { p.writeInt(W); p.writeBoolean(on); }, Parcel::readBoolean);
    }

    @Override public int hdrMapping() throws RemoteException {
        extraGuard(FeatureId.PICTURE_HDR_MAPPING, "hdrMapping");
        return call(GmpfCall.GET_HDRDY_TONE_MAPPING_STATUS, p -> p.writeInt(W), Parcel::readInt);
    }

    @Override public boolean hdrMappingSet(boolean on) throws RemoteException {
        extraGuard(FeatureId.PICTURE_HDR_MAPPING, "hdrMappingSet");
        return call(GmpfCall.TOGGLE_HDRDY_TONE_MAPPING, p -> { p.writeInt(W); p.writeInt(on ? 1 : 0); }, Parcel::readBoolean);
    }

    @Override public int elderTone() throws RemoteException {
        extraGuard(FeatureId.EYE_ELDER_COLOR, "elderTone");
        return call(GmpfCall.GET_ELDER_COLOR_TONE, null, Parcel::readInt);
    }

    @Override public boolean elderToneSet(boolean on) throws RemoteException {
        extraGuard(FeatureId.EYE_ELDER_COLOR, "elderToneSet");
        return call(GmpfCall.SET_ELDER_COLOR_TONE, p -> p.writeInt(on ? 1 : 0), Parcel::readBoolean);
    }

    @Override public int elderLevel() throws RemoteException {
        extraGuard(FeatureId.EYE_ELDER_COLOR, "elderLevel");
        return call(GmpfCall.GET_ELDER_COLOR_LEVEL, null, Parcel::readInt);
    }

    @Override public boolean elderLevelSet(int level) throws RemoteException {
        extraGuard(FeatureId.EYE_ELDER_COLOR, "elderLevelSet");
        if (level < 0 || level > ElderColorRule.MAX_LEVEL) throw new IllegalArgumentException("senior colour " + level);
        return call(GmpfCall.SET_ELDER_COLOR_LEVEL, p -> p.writeInt(level), Parcel::readBoolean);
    }

    @Override public boolean pictureReset(int mode, int paramClass) throws RemoteException {
        boolean all = mode == -8 && paramClass == 0;
        if (!all && !(mode == 0 && (paramClass == 1 || paramClass == 2))) {
            throw new IllegalArgumentException("picture reset " + mode + "," + paramClass);
        }
        extraGuard(all ? FeatureId.PICTURE_RESET_ALL : FeatureId.PICTURE_RESET, "pictureReset");
        return call(GmpfCall.RESET_PICTURE_TO_DEFAULT, p -> { p.writeInt(W); p.writeInt(mode); p.writeInt(paramClass); },
                Parcel::readBoolean);
    }

    @Override public int imaxContent() throws RemoteException {
        return contentFlag(GmpfParcels.IMAX_KEY);
    }

    /** GmTvManager 163 getExtDecInfo(IMAX_KEY | FILMMAKER_KEY): 1 when the content has it. No other key here. */
    public int contentFlag(String key) throws RemoteException {
        if (!GmpfParcels.IMAX_KEY.equals(key) && !GmpfParcels.FILMMAKER_KEY.equals(key)) {
            throw new IllegalArgumentException("ext dec key " + key);
        }
        int[] w = GmpfParcels.string(key);
        return call(GmpfCall.GET_EXT_DEC_INFO, p -> write(p, w), Parcel::readInt);
    }
}
