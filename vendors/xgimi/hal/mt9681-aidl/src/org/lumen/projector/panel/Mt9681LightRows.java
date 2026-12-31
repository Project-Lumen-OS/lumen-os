// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import org.lumen.aipq.DolbyMode;
import org.lumen.aipq.DynamicBlack;
import org.lumen.aipq.FormatIris;
import org.lumen.menu.CustomModes;
import org.lumen.menu.FeatureId;
import org.lumen.menu.IrisRule;
import org.lumen.menu.MenuState;
import org.lumen.menu.PictureNow;
import org.lumen.menu.ProjectorFeatures.Confirm;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.projector.R;
import org.lumen.projector.hal.ColorGmpf;
import org.lumen.projector.picture.Mt9681PictureNow;
import org.lumen.projector.picture.PictureChecks;
import org.lumen.projector.picture.PictureHal;
import org.lumen.projector.picture.PictureHoldTable;
import org.lumen.projector.picture.PictureHolds;
import org.lumen.projector.picture.PicturePageSequences;
import org.lumen.projector.picture.UnitIris;

import java.util.Set;

import static org.lumen.projector.panel.MenuTokens.*;

/**
 * Light level, iris, picture mode, dynamic contrast and dynamic black. The iris holds the light level as in the stock ({@link IrisRule}, DisplayMutexManager.setDlpLumenLevel)
 * unless the user's option frees it at f/5.5 and f/7 ({@code IrisLight}), and a picture mode may refuse the iris and the dynamic black. While Dolby Vision plays the picture
 * mode is its Bright or Dark (ColorGmpf 74 / 75) and the normal modes are refused, as the stock closes them.
 */
final class Mt9681LightRows extends Mt9681Rows {
    private final Mt9681CustomRows custom;
    private final FormatIris.Iris iris;
    /** The picture mode answer of the last read (34), null when it failed, and the Dolby Vision mode while it plays. HAL thread. */
    private Integer mode;
    private String dolby;

    Mt9681LightRows(RowsEnv env, Mt9681CustomRows custom) {
        super(env);
        this.custom = custom;
        this.iris = new UnitIris(picture, env.threeD, env.hdmi, env.bootModel);
        number(FeatureId.LAMP, PictureHal::isLight).readsInto(this::readLight).writes(this::light);
        row(FeatureId.PICTURE_IRIS, stop -> env.light.irisTokens().contains(stop) ? IRIS.number(stop) : null)   // a single iris never gets f/3.0, a dual one never f/3.5
                .readsInto(this::readIris)
                .refuses(stop -> PicturePageSequences.irisRefusal(picture.pictureMode(), stop, env.light))
                .sets(stop -> PictureHolds.iris().pick(iris, stop));
        toggle(FeatureId.PICTURE_IRIS_FORMAT)
                .readsInto(this::readIrisFormat)
                .refuses(want -> want ? PicturePageSequences.irisLock(picture.pictureMode(), env.light) : null)       // the stop of now is not the one of the user there
                .sends(want -> PictureHolds.iris().option(iris, want));
        toggle(FeatureId.PICTURE_IRIS_LIGHT)
                .reads(() -> env.narrow.on())
                .sends(want -> {
                    synchronized (PictureChecks.IRIS) {
                        return env.narrow.optionSet(picture, want, env.boost);
                    }
                });
        row(FeatureId.PICTURE_MODE, word -> word).readsInto(b -> readMode()).asks(this::question).writes(this::mode);
        toggle(FeatureId.PICTURE_DYNAMIC_CONTRAST)
                .reads(picture::dynamicContrast)
                .sets(want -> PicturePageSequences.dynamicContrastSet(picture, want))
                .then(() -> PictureHolds.chose(PictureHoldTable.dynamic(picture)));
        reads(this::readBlack, FeatureId.PICTURE_DYNAMIC_BLACK, FeatureId.PICTURE_BLACK_TUNING);
        toggle(FeatureId.PICTURE_DYNAMIC_BLACK)
                .refuses(want -> PicturePageSequences.dynamicBlackRefusal(picture.pictureMode()))
                .sets(this::black)
                .then(env::choseBlack);
        // the stock has one row of four steps (image_mode_set_dynamic_state: 173, then 172(1)), and here the level stands under the switch
        row(FeatureId.PICTURE_DYNAMIC_BLACK_LEVEL, word -> listed(DynamicBlack.level(word)))
                .refuses(level -> PicturePageSequences.dynamicBlackRefusal(picture.pictureMode()))
                .sends(level -> {
                    picture.dynamicBlackLevelSet(level);
                    return PicturePageSequences.dynamicBlackUserSet(picture, true) && picture.dynamicBlackLevel() == level;
                })
                .then(env::choseBlack);
        // stock VibrantCorrectDialog; the stock has no such row while the type of the dynamic black reads 0
        number(FeatureId.PICTURE_BLACK_TUNING, DynamicBlack::isTuning)
                .refuses(step -> picture.dynamicBlack() == 0 ? R_UNAVAILABLE : null)
                .sets(step -> PicturePageSequences.blackTuningSend(picture, step));
    }

    /** One 152 read for the level and the Boost, which is on or off only when it answered. */
    private void readLight(MenuState.Builder b) throws Exception {
        int v = PicturePageSequences.lightRead(picture, env.boost);
        if (env.boost) b.on(FeatureId.BOOST, v == PictureHal.LIGHT_BOOST);
        if (PictureHal.isLight(v)) b.number(FeatureId.LAMP, v);
    }

    private Result light(int level) throws Exception {
        synchronized (PictureChecks.IRIS) {
            int stop = has(FeatureId.PICTURE_IRIS) ? picture.irisLevel() : NO_IRIS;
            if (narrowFree(stop)) {
                int most = Math.min(level, env.narrow.top(stop));                // never above the stock light there
                return lightAnswer(most, env.narrow.lightSend(picture, most, env.boost));
            }
            String held = IrisRule.heldNote(IRIS.word(stop));
            return held != null ? refused(held) : lightAnswer(level, PicturePageSequences.lightSend(picture, level, env.boost));
        }
    }

    private Result lightAnswer(int want, int back) { return back == PictureHal.LIGHT_BOOST ? refused(R_BOOST) : check(back == want); }

    private static final int NO_IRIS = -1;

    /** The user's option frees the light level at this stop. */
    private boolean narrowFree(int stop) throws Exception { return has(FeatureId.PICTURE_IRIS_LIGHT) && env.narrow.on() && env.narrow.free(picture, stop); }

    /**
     * With the option on at f/5.5 or f/7 also the user's narrow level (the stored one read before is not what the light does) and the top level there,
     * never above the stock light (IrisLight.top).
     */
    private void readIris(MenuState.Builder b) throws Exception {
        int stop = picture.irisLevel();
        b.put(FeatureId.PICTURE_IRIS, word(IRIS.word(stop)));
        if (narrowFree(stop)) b.number(FeatureId.LAMP, env.narrow.shown(stop)).top(FeatureId.LAMP, env.narrow.top(stop));
    }

    /** The switch, and under it the stop that comes with a picture of the other group. */
    private void readIrisFormat(MenuState.Builder b) throws Exception {
        FormatIris stops = PictureHolds.iris();
        b.on(FeatureId.PICTURE_IRIS_FORMAT, stops.on());
        FormatIris.Group here = stops.on() && host != null ? FormatIris.Group.of(picture.hdrType()) : null;
        if (here == null) return;
        int stop = FeatureId.PICTURE_IRIS.choices.text(IRIS.word(stops.stop(here.other())));
        if (stop == 0) return;
        int line = here.other() == FormatIris.Group.HDR ? R.string.lumen_m_iris_format_hdr : R.string.lumen_m_iris_format_sdr;
        b.note(FeatureId.PICTURE_IRIS_FORMAT, String.format(host.text(line), host.text(stop)));
    }

    private void readMode() throws Exception {
        mode = null;
        dolby = null;
        int now = picture.pictureMode();
        dolby = Mt9681PictureNow.dolby(env.menu, env.color);
        mode = now;
    }

    /** HAL thread, after the rows of one read pass: the picture mode on screen. */
    PictureNow now(boolean gameRuns, Set<Integer> userIds) { return Mt9681PictureNow.of(env.menu, mode, gameRuns, userIds, dolby); }

    /** HAL thread, after the rows of one read pass: why its picture mode keeps the iris row closed (PicturePageSequences.irisLock), null when open or unread. */
    String irisLock() { return has(FeatureId.PICTURE_IRIS) && mode != null ? PicturePageSequences.irisLock(mode, env.light) : null; }

    /** The performance picture mode (RS30): the stock warns of the heat, on its Switch button, unless the vendor already reports that mode. */
    private Confirm question(String word) {
        if (!PM_PERFORMANCE.equals(word)) return null;
        try {
            if (picture.pictureMode() == PicturePageSequences.PERFORMANCE_MODE) return null;
        } catch (Exception e) {
            // not read: asked
        }
        return new Confirm("pm_performance", "pm_performance_desc", "pm_performance_confirm", true);
    }

    /** A mode of the user, one of the two of Dolby Vision while it plays (stock image_mode_picture_dolby_bright / _soft), or a mode of the model's list. */
    private Result mode(String word) throws Exception {
        Integer user = CustomModes.value(word);
        if (user != null) return custom.choose(user);
        int dolbyMode = env.menu.dolbyModes ? DolbyMode.mode(word) : -1;
        int id = env.menu.pictureId(word);
        if (dolbyMode < 0 && id < 0) throw new IllegalArgumentException("picture mode " + word);
        boolean plays = Mt9681PictureNow.dolbyPlays(env.menu, env.color);
        if (plays != dolbyMode >= 0) return refused(R_UNAVAILABLE);              // stock: each list is closed while the other one is open
        return check(plays ? DolbyMode.set(env.color, dolbyMode) : PicturePageSequences.pictureModeChoose(picture, env.menu, id, host::pause) == id);
    }

    /** The switch, the level under it and the tuning, which is gone while the type reads 0 (stock PictureFactory.bindPicture vibrant_correct). */
    private void readBlack(MenuState.Builder b) throws Exception {
        int type = picture.dynamicBlack();
        boolean on = PicturePageSequences.dynamicBlackOn(type);
        if (has(FeatureId.PICTURE_DYNAMIC_BLACK)) b.on(FeatureId.PICTURE_DYNAMIC_BLACK, on);
        if (has(FeatureId.PICTURE_DYNAMIC_BLACK_LEVEL)) {
            if (on) b.put(FeatureId.PICTURE_DYNAMIC_BLACK_LEVEL, word(DynamicBlack.token(picture.dynamicBlackLevel())));
            else b.hide(FeatureId.PICTURE_DYNAMIC_BLACK_LEVEL);
        }
        if (has(FeatureId.PICTURE_BLACK_TUNING)) {
            if (type == 0) b.hide(FeatureId.PICTURE_BLACK_TUNING);
            else b.number(FeatureId.PICTURE_BLACK_TUNING, DynamicBlack.tuning(picture.blackTuning()));
        }
    }

    /** Off leaves level 0 behind on a stock with four steps, which goes from there to low. */
    private boolean black(boolean want) throws Exception {
        if (want && has(FeatureId.PICTURE_DYNAMIC_BLACK_LEVEL) && picture.dynamicBlackLevel() < DynamicBlack.LOW) picture.dynamicBlackLevelSet(DynamicBlack.LOW);
        return PicturePageSequences.dynamicBlackUserSet(picture, want);
    }
}
