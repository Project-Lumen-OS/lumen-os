// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.util.Log;

import org.lumen.menu.CustomModes;
import org.lumen.menu.FeatureId;
import org.lumen.menu.PictureNow;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.projector.R;
import org.lumen.projector.Ui;
import org.lumen.projector.hal.Gmpf2Client;
import org.lumen.projector.hal.GmpfClient;
import org.lumen.projector.hal.MemcLevel;
import org.lumen.projector.hal.PictureReset;
import org.lumen.projector.hal.PqItem;
import org.lumen.projector.picture.PictureModes;
import org.lumen.projector.ui.Notify;

import java.util.function.Consumer;

import static org.lumen.projector.panel.AidlMenuFeatures.EXPLAINED;
import static org.lumen.projector.utils.HbHalReads.dynamicBlack;
import static org.lumen.projector.utils.HbHalReads.safeBoost;

/** Light level and Boost, picture mode and sliders, colour temperature, MEMC, picture resets. */
final class HbPictureRows extends HbRows {
    /** Picture slider range (stock 0..100). */
    private static final int PQ_MIN = 0, PQ_MAX = 100;
    /** The picture mode that the stock refuses in the user's Boost. */
    private static final String COLOR_ACCURACY = "color_accuracy";

    HbPictureRows(AidlMenuFeatures menu) { super(menu); }

    /** This model's stock has the Boost step (feature.xml support_brightness_boost 1 / 2). */
    private static boolean boostStep() { return org.lumen.projector.Family.boostStep(); }

    @Override
    String writeHal(FeatureId feature, String value, boolean on, GmpfClient g, Gmpf2Client g2) throws Exception {
        switch (feature) {
            case LAMP: {
                int v = Integer.parseInt(value.trim());
                if (!HbMenuGates.lampValue(v)) throw new IllegalArgumentException("lamp " + v);
                if (BoostRules.lightStepLeavesBoost(safeBoost(g2), boostStep())) {
                    // a light step in the user's Boost leaves Boost first (BoostRules: never against a picture mode that
                    // holds it); a model without the step (support_brightness_boost 0) never gets 151, as its stock
                    String r = setBoost(false, g, g2);
                    if (r != null) return r;
                }
                Boolean db = dynamicBlack(g2);
                g.setLampLevel(v);                                              // DISPLAY 6
                dynamicBlackOff(g, g2, db, R.string.panel_lamp);
                return null;
            }
            case BOOST:
                return setBoost(on, g, g2);
            case PICTURE_MODE:
                return setPictureMode(value, g, g2);
            case PICTURE_COLOR_TEMP: {
                Integer w = PictureModes.model().wire(feature, value);
                if (w == null) throw new IllegalArgumentException("colour temperature " + value);
                Boolean db = dynamicBlack(g2);
                g.setColorTemp(w);                                              // DISPLAY 4
                dynamicBlackOff(g, g2, db, R.string.panel_color_temp);
                return null;
            }
            case PICTURE_MEMC: {
                Integer w = HbMenuGates.MEMC.wire(value);
                if (w == null) throw new IllegalArgumentException("memc " + value);
                if (!g.setMemcLevel(MemcLevel.values()[w])) throw new IllegalStateException("TV 31 false");
                return null;
            }
            case PICTURE_CUSTOM_BASE: {                                         // stock PictureRepository.setCustomBasePictureMode
                Integer w = PictureModes.model().wire(feature, value);
                if (w == null) throw new IllegalArgumentException("custom base " + value);
                int mode = userModeNow(g);
                g.setCustomPictureBase(mode, w);                                // TV 197
                if (g.customPictureBase(mode) != w) throw new IllegalStateException("198 read back differs");
                return null;
            }
            case PICTURE_ANTI_RBE:                                              // stock dapengfhm picture_anti_rbe
                g.setRainbowReductionStatus(on);                                // DISPLAY 205
                if ((g.getRainbowReductionStatus() == AidlMenuFeatures.ON) != on) throw new IllegalStateException("203 read back differs");
                return null;
            default:
                return OTHER;
        }
    }

    @Override
    boolean run(FeatureId action, Consumer<Result> cb) {
        switch (action) {
            case PICTURE_RESET:
                write("TV 164 reset basic + professional", cb, (g, g2) -> {
                    if (!g2.resetPicture(PictureReset.BASIC)) throw new IllegalStateException("164 basic false");
                    if (!g2.resetPicture(PictureReset.PROFESSIONAL)) throw new IllegalStateException("164 professional false");
                    return null;
                });
                return true;
            case PICTURE_CUSTOM_NEW:                                            // stock picture_customize: create, select
                write("TV 195 new user picture mode", cb, (g, g2) -> {
                    int id = g.createCustomPictureMode();                       // TV 195 (-1: from the mode in use)
                    if (!PictureNow.free(id, PictureModes.model()::mode)) throw new IllegalStateException("195 returned " + id);
                    CustomPictures.made(id);
                    selectUserMode(id, g);
                    return null;
                });
                return true;
            case PICTURE_CUSTOM_DELETE:                                         // stock delete_image_mode_user_setting
                write("TV 196 delete the user picture mode", cb, (g, g2) -> {
                    int mode = userModeNow(g);
                    int r = g.deleteCustomPictureMode(mode);                    // TV 196, stock: 1 = deleted
                    if (r != 1) throw new IllegalStateException("196 returned " + r);
                    Log.i(TAG, "196(" + mode + ") -> 1, picture mode now " + g.getPictureModeRaw());
                    return null;
                });
                return true;
            case PICTURE_RESET_ALL:
                write("TV 164 reset all picture modes", cb, (g, g2) -> {
                    if (!g2.resetPicture(PictureReset.ALL)) throw new IllegalStateException("164 all false");
                    return null;
                });
                return true;
            default:
                return false;
        }
    }

    /** HAL thread. Boost by the 152 read-back (BoostRules); refused without a call where the picture mode holds it. */
    private String setBoost(boolean on, GmpfClient g, Gmpf2Client g2) throws Exception {
        Integer pm;
        try { pm = g.getPictureModeRaw(); } catch (Throwable t) { pm = null; }
        Boolean cur = safeBoost(g2);
        if (!on && BoostRules.onLeavePress(cur, pm) == BoostLeave.EXPLAIN_PICTURE_MODE) return boostLocked(pm);
        Boolean db = dynamicBlack(g2);
        boolean ret = g2.setBoost(on);                                          // DISPLAY 151
        int lensAfter;
        try { lensAfter = g2.isBoost() ? 1 : 0; } catch (Throwable t) { lensAfter = -1; }
        Integer pmAfter;
        try { pmAfter = g.getPictureModeRaw(); } catch (Throwable t) { pmAfter = null; }
        BoostOutcome o = BoostRules.judge(on, ret, lensAfter, pmAfter);
        Log.i(TAG, "151(" + (on ? 1 : 0) + ") -> " + ret + ", 152 -> " + lensAfter + ", picture mode " + pmAfter + ": " + o);
        if (o == BoostOutcome.LOCKED_BY_PICTURE_MODE) return boostLocked(pmAfter);
        if (o == BoostOutcome.FAILED) throw new IllegalStateException("151 returned " + ret + ", 152 reads " + lensAfter);
        dynamicBlackOff(g, g2, db, R.string.panel_boost);
        return null;
    }

    /** HAL thread: setPictureMode(0, id) of a user mode, read back by TV 34. */
    private static void selectUserMode(int id, GmpfClient g) throws Exception {
        if (!g.setCustomPictureMode(id)) Log.w(TAG, "33(" + id + ") returned false");    // TV 33
        int now = g.getPictureModeRaw();
        if (now != id) throw new IllegalStateException("34 reads " + now + ", not " + id);
    }

    /** HAL thread: the user picture mode in use; the rows of one are shown only then. */
    private int userModeNow(GmpfClient g) throws Exception {
        int mode = g.getPictureModeRaw();
        if (AidlMenuFeatures.pictureNow(app, mode).kind != PictureNow.Kind.USER) throw new IllegalStateException("picture mode " + mode + " is not a user mode");
        return mode;
    }

    /** "Boost belongs to <picture mode>: choose another picture mode" (Performance / Office), stock HB text. */
    private String boostLocked(Integer pictureModeWire) {
        String tok = AidlMenuFeatures.pictureNow(app, pictureModeWire).token;
        int label = tok == null ? 0 : MenuLabels.option(FeatureId.PICTURE_MODE, tok);
        String mode = app.getString(label != 0 ? label : R.string.panel_picture_mode);
        String text = app.getString(R.string.hb_boost_locked, mode);
        Ui.main().post(() -> Notify.show(app, app.getString(R.string.panel_boost), text));
        return EXPLAINED;
    }

    /**
     * HAL thread: picture mode with the stock refusals (game mode, Colour accuracy in the user's Boost). The modes this
     * content does not allow are greyed by the profile's support lists (SignalRule) and never reach here.
     */
    private String setPictureMode(String value, GmpfClient g, Gmpf2Client g2) throws Exception {
        Integer user = CustomModes.value(value);
        if (user != null) {                                                     // stock picture_customize_<id>
            if (!AidlMenuFeatures.userModes(app).contains(user)) throw new IllegalArgumentException("picture mode " + value);
            Integer raw = g.getPictureModeRaw();
            if (raw != null && raw.equals(user)) return null;
            if (gameModeOn(g, raw)) return "blocked_game";
            selectUserMode(user, g);
            return null;
        }
        Integer w = PictureModes.model().wire(FeatureId.PICTURE_MODE, value);
        if (w == null) throw new IllegalArgumentException("picture mode " + value);
        int raw = g.getPictureModeRaw();
        if (PictureNow.plain(raw) == w) return null;
        if (gameModeOn(g, raw)) return "blocked_game";
        if (COLOR_ACCURACY.equals(value) && BoostRules.blocksColorAccuracy(safeBoost(g2), raw, boostStep())) {
            return "boost_blocks_change";
        }
        if (!g.setPictureMode(w)) throw new IllegalStateException("TV 33 false");
        org.lumen.projector.AiScenePolicy.afterOwnWrite(g, w);
        return null;
    }

    /** Picture sliders: the menu's slider commits the final value 200 ms after the last step; one write, read back. */
    void setPq(String item, String value, Consumer<Result> cb) {
        PqItem it;
        switch (item) {
            case "brightness": it = PqItem.BRIGHTNESS; break;
            case "contrast": it = PqItem.CONTRAST; break;
            case "saturation": it = PqItem.SATURATION; break;
            case "sharpness": it = PqItem.SHARPNESS; break;
            default: refuse(cb, null); return;
        }
        final int v;
        try { v = Integer.parseInt(value.trim()); } catch (NumberFormatException e) { refuse(cb, null); return; }
        if (v < PQ_MIN || v > PQ_MAX) { refuse(cb, null); return; }
        write("pq " + it + " " + v, cb, (g, g2) -> {
            if (!g.setPq(it, v)) throw new IllegalStateException("pq " + it + " false");
            return null;
        });
    }

    /**
     * HAL thread: game mode on for the picture rules (stock isGameModeBasic): the game picture (TV 34 reads
     * PictureNow.GAME_ID), or 148 state on HDMI.
     */
    private boolean gameModeOn(GmpfClient g, Integer pictureMode) {
        if (pictureMode != null && pictureMode == PictureNow.GAME_ID) return true;
        Snapshot sn = last();
        if (sn != null && sn.gameActive55 != null) return sn.gameActive55 && hdmiNow(g);
        return prefs.getInt(QuickPanel.KEY_GAME_MODE, -1) == 1 && hdmiNow(g);
    }

    /**
     * HAL thread, after our setter of the light, the colour temperature or Boost: the dynamic black on screen is the one
     * the user's option Same contrast and DBLE everywhere holds now (the vendor's DB_OFF wins, as stock), then the stock
     * notice when the vendor turned dynamic black off (event 19 DB_OFF).
     */
    private void dynamicBlackOff(GmpfClient g, Gmpf2Client g2, Boolean before, int causeRes) {
        org.lumen.projector.picture.ContrastHold.mutex(g, g2);
        if (!Boolean.TRUE.equals(before)) return;
        if (!Boolean.FALSE.equals(dynamicBlack(g2))) return;
        Log.i(TAG, "dynamic black turned off by the vendor after " + app.getString(causeRes));
        Ui.main().post(() -> Notify.show(app, app.getString(R.string.pro_dynamic_black_off_hb, app.getString(causeRes))));
    }
}
