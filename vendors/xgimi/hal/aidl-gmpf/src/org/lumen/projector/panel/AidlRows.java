// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.util.Log;

import org.lumen.menu.CustomModes;
import org.lumen.menu.ElderColorRule;
import org.lumen.menu.FeatureId;
import org.lumen.menu.PictureNow;
import org.lumen.menu.ProjectorFeatures.Note;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.projector.Family;
import org.lumen.projector.R;
import org.lumen.projector.game.GamePrefs;
import org.lumen.projector.game.GameSteps;
import org.lumen.projector.game.PictureResets;
import org.lumen.projector.hal.AidlFeatures;
import org.lumen.projector.hal.ColorSpace;
import org.lumen.projector.hal.Gmpf2Client;
import org.lumen.projector.hal.GmpfClient;
import org.lumen.projector.hal.PictureReset;
import org.lumen.projector.picture.ContrastHold;
import org.lumen.projector.picture.PictureModes;

import java.util.Collections;
import java.util.Set;
import java.util.function.Consumer;

/**
 * What only the AIDL gmpf projectors (Z9X HB, Z6X Pro Flagship) have in the menu: the user's own picture modes, the colours for
 * older eyes, the rainbow reduction, power saving and the resets of the white balance and the colour correction; and their stock's own calls
 * around the light, Boost, a picture mode, the colour space and the restore of the picture. Boost counts by what the vendor reads afterwards ({@link BoostRules}), never by its answer.
 */
public final class AidlRows extends GmpfOwnRows {
    /** getRainbowReductionStatus and DeleteCustomImageMode: yes. */
    private static final int YES = 1;
    /** The picture mode that this stock refuses in the user's Boost. */
    private static final String COLOR_ACCURACY = "color_accuracy";

    private static final Result BY_GAME = Result.refused("blocked_game", null);

    private AidlRows(GmpfFeatures menu) {
        super(menu);
        if (has(FeatureId.EYE_ELDER_COLOR)) {
            row(FeatureId.EYE_ELDER_COLOR, word -> word).reads((g, g2) -> ElderColorRule.read(elderPort(g))).writes((word, g, g2) ->
                    !ElderColorRule.allowed(g.getPictureModeRaw()) ? Result.refused(ElderColorRule.NOTE, null) : kept(word.equals(ElderColorRule.set(elderPort(g), word))));
        }
        if (has(FeatureId.PICTURE_ANTI_RBE)) {
            toggle(FeatureId.PICTURE_ANTI_RBE).reads((g, g2) -> g.getRainbowReductionStatus() == YES).writes((on, g, g2) -> {
                g.setRainbowReductionStatus(on);
                return kept(g.getRainbowReductionStatus() == YES == on);
            });
        }
        if (has(FeatureId.LAMP_ECO) && menu.has(FeatureId.LAMP_ECO)) toggle(FeatureId.LAMP_ECO).reads((g, g2) -> g.getEcoState()).looks((on, g, g2) -> g.setEcoState(on));
        // the user's own picture modes: a mode of the model is a common row
        row(FeatureId.PICTURE_MODE, this::userMode).writes((id, g, g2) -> {
            int now = g.getPictureModeRaw();
            if (now == id) return Result.done(null);
            if (gameHere(now, g)) return BY_GAME;
            selectUserMode(id, g);
            return null;
        });
        if (has(FeatureId.PICTURE_CUSTOM_BASE)) reads((in, g, g2) -> {
            if (in.picture.kind == PictureNow.Kind.USER) in.put(FeatureId.PICTURE_CUSTOM_BASE, PictureModes.model().token(FeatureId.PICTURE_CUSTOM_BASE, g.customPictureBase(in.pictureMode)));
        });
        row(FeatureId.PICTURE_CUSTOM_BASE, word -> PictureModes.model().wire(FeatureId.PICTURE_CUSTOM_BASE, word)).writes((base, g, g2) -> {
            int mode = userModeNow(g);
            g.setCustomPictureBase(mode, base);
            return kept(g.customPictureBase(mode) == base);
        });
        action(FeatureId.PICTURE_CUSTOM_NEW, calls("new picture mode of the user", (g, g2) -> {      // made from the mode in use, then chosen
            int id = g.createCustomPictureMode();
            if (!PictureNow.free(id, PictureModes.model()::mode)) throw new IllegalStateException("the vendor answered " + id);
            CustomPictures.made(id);
            selectUserMode(id, g);
            return null;
        }));
        action(FeatureId.PICTURE_CUSTOM_DELETE, calls("delete the picture mode of the user", (g, g2) -> {
            int mode = userModeNow(g), r = g.deleteCustomPictureMode(mode);
            if (r != YES) throw new IllegalStateException("the vendor answered " + r);
            Log.i(TAG, "picture mode " + mode + " is gone, now " + g.getPictureModeRaw());
            return null;
        }));
        // the resets at the end of a page of sliders, which this stock does not ask about
        action(FeatureId.PICTURE_WB2_RESET, reset(PictureResets.Part.WHITE, PictureReset.WB_2_POINT));
        action(FeatureId.PICTURE_WB11_RESET, reset(PictureResets.Part.POINTS, PictureReset.WB_11_POINT));
        action(FeatureId.PICTURE_CC_RESET, reset(PictureResets.Part.COLORS, PictureReset.COLOR_CORRECTION));
    }

    /** The unit has the row by the feature table of its stock. */
    private boolean has(FeatureId f) { return stock.features().contains(f); }

    private Integer userMode(String word) {
        Integer id = CustomModes.value(word);
        return id != null && userModes(app).contains(id) ? id : null;
    }

    private static AidlStock stockOfUnit() { return new AidlStock(f -> AidlFeatures.on(AidlFeatures.F.valueOf(f))); }

    /** The menu of these projectors. */
    public static GmpfFeatures menu(Context c) { return new GmpfFeatures(c, stockOfUnit(), AidlRows::new); }

    /** The items of the game menu on this unit; none: it has no game menu. */
    public static Set<String> gameItems() { return stockOfUnit().gameItems(); }

    /** The calls of the game mode on this unit. */
    public static GameSteps gameSteps() { return stockOfUnit().gameSteps(); }

    /** The ids of the user's picture modes; none on a unit whose stock has no such modes. */
    public static Set<Integer> userModes(Context c) {
        return AidlFeatures.on(AidlFeatures.F.CUSTOM_PICTURE_MODE) ? CustomPictures.ids(c) : Collections.emptySet();
    }

    @Override PictureNow picture(Snapshot in, GmpfClient g) { return now(in.pictureMode); }

    @Override PlacementRows placement() { return new PlacementRows(AidlFeatures::asksForCeiling); }

    /** Power saving is asked about once each way. */
    @Override boolean set(FeatureId f, String v, boolean confirmed, Consumer<Result> cb) {
        final Boolean on = onOff(v);
        if (f == FeatureId.LAMP_ECO && menu.has(f) && on != null) {
            if (!confirmed && !prefs.getBoolean(EcoQuestion.answered(on), false)) {
                cb.accept(Result.ask(EcoQuestion.of(on), null));
                return true;
            }
            if (confirmed) prefs.edit().putBoolean(EcoQuestion.answered(on), true).apply();
        }
        return super.set(f, v, confirmed, cb);
    }

    private static void selectUserMode(int id, GmpfClient g) throws Exception {
        if (!g.setCustomPictureMode(id)) Log.w(TAG, "picture mode " + id + ": the vendor said no");
        int now = g.getPictureModeRaw();
        if (now != id) throw new IllegalStateException("the picture mode reads " + now + ", not " + id);
    }

    /** The user's picture mode in use; the rows of one are there only then. */
    private int userModeNow(GmpfClient g) throws Exception {
        int mode = g.getPictureModeRaw();
        if (now(mode).kind != PictureNow.Kind.USER) throw new IllegalStateException("picture mode " + mode + " is none of the user");
        return mode;
    }

    private PictureNow now(Integer raw) { return pictureNow(app, raw); }

    /** What an answer of getPictureMode is, a mode of the user too. */
    public static PictureNow pictureNow(Context c, Integer raw) { return GmpfRules.pictureNow(raw, userModes(c), null); }

    private static ElderColorRule.Port elderPort(GmpfClient g) {
        return new ElderColorRule.Port() {
            @Override public int elderTone() throws Exception { return g.getElderColorTone(); }
            @Override public boolean elderToneSet(boolean on) throws Exception { return g.setElderColorTone(on); }
            @Override public int elderLevel() throws Exception { return g.getElderColorLevel(); }
            @Override public boolean elderLevelSet(int level) throws Exception { return g.setElderColorLevel(level); }
        };
    }

    // ------------------------------------------------------------------ the calls of this stock around the common rows

    /** Colour accuracy does not go with the user's Boost; the game picture keeps its place. */
    @Override Result beforePictureMode(int mode, GmpfClient g, Gmpf2Client g2) throws Exception {
        int now = g.getPictureModeRaw();
        if (PictureNow.plain(now) == mode) return Result.done(null);
        if (gameHere(now, g)) return BY_GAME;
        if (COLOR_ACCURACY.equals(PictureModes.model().mode(mode)) && BoostRules.blocksColorAccuracy(boost(g2), now, Family.boostStep())) {
            return Result.refused("boost_blocks_change", null);
        }
        return null;
    }

    /** The picture belongs to the game: the vendor's game picture, or the game mode ran at the last read and HDMI is still there. */
    private boolean gameHere(int pictureMode, GmpfClient g) {
        if (pictureMode == PictureNow.GAME_ID) return true;
        Snapshot in = menu.last();
        return in != null && Boolean.TRUE.equals(in.gameRuns) && onHdmi(g, "picture mode");
    }

    /** A light level leaves the user's Boost first, never the one that a picture mode holds. */
    @Override Result beforeLight(GmpfClient g, Gmpf2Client g2) throws Exception {
        return BoostRules.lightStepLeavesBoost(boost(g2), Family.boostStep()) ? boost(false, g, g2) : null;
    }

    @Override Result boost(boolean on, GmpfClient g, Gmpf2Client g2) throws Exception {
        Integer mode = pictureMode(g);
        Boolean before = boost(g2);
        if (!on && BoostRules.onLeavePress(before, mode) == BoostLeave.EXPLAIN_PICTURE_MODE) return heldBy(mode);
        Boolean black = black(g2);
        boolean said = g2.setBoost(on);
        Boolean read = boost(g2);
        mode = pictureMode(g);
        BoostOutcome o = BoostRules.judge(on, said, read == null ? -1 : read ? 1 : 0, mode);
        Log.i(TAG, "boost " + on + " -> " + said + ", reads " + read + ", picture mode " + mode + ": " + o);
        if (o == BoostOutcome.LOCKED_BY_PICTURE_MODE) return heldBy(mode);
        if (o == BoostOutcome.FAILED) return Result.failed(null);
        return blackAfter("panel_boost", black, g, g2);
    }

    private static Boolean boost(Gmpf2Client g2) {
        try { return g2.isBoost(); } catch (Exception e) { return null; }
    }

    private static Integer pictureMode(GmpfClient g) {
        try { return g.getPictureModeRaw(); } catch (Exception e) { return null; }
    }

    /** Null where the stock has no dynamic black: nothing is said about it then. */
    private static Boolean black(Gmpf2Client g2) {
        try { return g2.hasDynamicBlack() ? g2.getDynamicBlack() : null; } catch (Exception e) { return null; }
    }

    /** Boost belongs to the picture mode in use: only another picture mode ends it. */
    private Result heldBy(Integer mode) {
        String token = now(mode).token;
        int name = token == null ? 0 : MenuLabels.option(FeatureId.PICTURE_MODE, token);
        String text = app.getString(R.string.hb_boost_locked, app.getString(name != 0 ? name : R.string.panel_picture_mode));
        return Result.refusedWith(Note.text(app.getString(R.string.panel_boost), text), null);
    }

    @Override Result change(String cause, GmpfClient g, Gmpf2Client g2, Change c) throws Exception {
        Boolean black = black(g2);
        c.send();
        return blackAfter(cause, black, g, g2);
    }

    /** The stock says so when the vendor turned dynamic black off after a change of the light or the colours. */
    private static Result blackAfter(String cause, Boolean before, GmpfClient g, Gmpf2Client g2) {
        ContrastHold.mutex(g, g2);
        if (!Boolean.TRUE.equals(before) || !Boolean.FALSE.equals(black(g2))) return null;
        return Result.done(null, Note.of("pro_dynamic_black_off_hb", "@" + cause));
    }

    /** The user's Boost keeps its colour space; under HDR the vendor may not take the new one, and the stock says so. */
    @Override Result colorSpace(ColorSpace cs, GmpfClient g, Gmpf2Client g2) throws Exception {
        if (FamilyColorSpace.boostRefused(g2)) return Result.refusedWith(Note.titled("boost_blocks_change"), null);
        Boolean black = black(g2);
        g.setColorSpace(cs);
        Result said = blackAfter("lumen_m_gamut", black, g, g2);
        return keptByHdr(cs, g) ? GmpfFeatures.KEPT_BY_HDR : said;
    }

    private static boolean keptByHdr(ColorSpace cs, GmpfClient g) {
        try {
            return g.getHdrType() != GmpfClient.HDR_SDR && ColorSpaceRule.hdrRefused(true, cs.wire, g.getColorSpaceRaw(FamilyColorSpace.source(g.getCurrentInputSource()), g.getPictureModeRaw()));
        } catch (Exception e) {
            Log.d(TAG, "colour space under HDR: " + e);
            return false;
        }
    }

    /** The stock's reset, and the lens at home where it has the optical zoom. */
    @Override Result restoreKeystone(GmpfClient g, Gmpf2Client g2) throws Exception {
        Log.i(TAG, "restore: keystone -> " + g.resetKeystoneStock());
        if (AidlFeatures.on(AidlFeatures.F.OPTICAL_ZOOM)) {
            try { Log.i(TAG, "restore: lens home -> " + g.zoomHome()); } catch (Exception e) { Log.w(TAG, "lens home: " + e); }
        }
        GamePrefs.keystoneFullFrame(app, "menu restore");
        return Result.done(null, Note.of("kst_restore_done_hb"));
    }
}
