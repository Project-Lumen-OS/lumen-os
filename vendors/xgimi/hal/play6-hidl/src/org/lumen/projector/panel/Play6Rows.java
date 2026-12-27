// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.util.Log;

import org.lumen.control.Words;
import org.lumen.hdmi.InputWindow;
import org.lumen.menu.FeatureId;
import org.lumen.menu.PictureNow;
import org.lumen.menu.ProjectorFeatures.Note;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.menu.ResultKind;
import org.lumen.menu.utils.MenuValues;
import org.lumen.projector.AiScenePolicy;
import org.lumen.projector.Device;
import org.lumen.projector.Hal;
import org.lumen.projector.Ui;
import org.lumen.projector.audio.Play6Peq;
import org.lumen.projector.game.GameHal;
import org.lumen.projector.game.GameState;
import org.lumen.projector.game.GameSwitch;
import org.lumen.projector.game.Play6Game;
import org.lumen.projector.game.Play6GameHal;
import org.lumen.projector.hal.Play6Gmpf;
import org.lumen.projector.hal.Play6Values;
import org.lumen.projector.hal.PqItem;
import org.lumen.projector.hal.WbItem;
import org.lumen.projector.picture.ContrastHold;
import org.lumen.projector.picture.PictureModes;
import org.lumen.projector.power.LampOffHal;

import java.util.Arrays;
import java.util.EnumMap;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.IntPredicate;
import java.util.function.Predicate;

/** What the rows and the actions of the Play 6 menu send, each in one place: its words, what is asked again right before the call, the call. */
final class Play6Rows {
    private static final String TAG = Play6Features.TAG;
    /** What the stock's light_reset sends. */
    private static final int LIGHT_DEFAULT = 10;

    /** Asked again: the picture mode, whether it is Custom or one of those with motion compensation, and the input on screen. */
    private static final Play6Row.Check<Object> CUSTOM = (v, g, g2) -> Play6MenuGates.custom(g.getPictureModeRaw()) ? null : "",
            MEMC_MODES = (v, g, g2) -> Play6MenuGates.memcMode(g.getPictureModeRaw()) ? null : "",
            CUSTOM_GMPF2 = (v, g, g2) -> g2.isIdentityOpen() ? CUSTOM.refusal(v, g, g2) : "",
            ON_HDMI = (v, g, g2) -> InputWindow.get().onHdmi(g::getCurrentInputSource, "menu") ? null : "panel_game_hdmi_only";

    private final Play6Features menu;
    private final Map<FeatureId, Play6Row<?>> rows = new EnumMap<>(FeatureId.class);
    private final Map<FeatureId, Consumer<Consumer<Result>>> actions = new EnumMap<>(FeatureId.class);

    Play6Rows(Play6Features menu) {
        this.menu = menu;
        general();
        picture();
        professional();
        hdmi();
    }

    Play6Row<?> row(FeatureId f) { return rows.get(f); }

    /** Runs an action on the main thread; null for a feature that is none. */
    Consumer<Consumer<Result>> action(FeatureId f) { return actions.get(f); }

    // ------------------------------------------------------------------ the shape of a row

    private <T> Play6Row<T> row(FeatureId f, Function<String, T> values, Play6Row.Call<T> call) {
        Play6Row<T> r = new Play6Row<>(f, values, call);
        rows.put(f, r);
        return r;
    }

    private Play6Row<Boolean> toggle(FeatureId f, Play6Row.Call<Boolean> call) { return row(f, MenuValues::onOff, call); }

    private Play6Row<Integer> choice(FeatureId f, Words words, Play6Row.Call<Integer> call) { return row(f, words::number, call); }

    private Play6Row<Integer> number(FeatureId f, IntPredicate own, Play6Row.Call<Integer> call) {
        return row(f, word -> {
            int v = Integer.parseInt(word.trim());
            return own.test(v) ? v : null;
        }, call);
    }

    /** The answer of a setter: false is a failure. */
    private static void took(boolean yes) { if (!yes) throw new IllegalStateException("the vendor said no"); }

    // ------------------------------------------------------------------ light, focus, keystone, sound

    private void general() {
        toggle(FeatureId.EYE, (on, g, g2) -> took(g.setEyeProtection(on)))                                   // 152
                .checked((on, g, g2) -> Device.hasEyeProtection() ? null : "");                                 // no NUI reader: nothing sent
        number(FeatureId.LAMP, Play6MenuGates::lampValue, (v, g, g2) -> g.setLampLevel(v));                  // 176
        // stock eco_mode_switch, battery model only; the vendor changes the light with it
        toggle(FeatureId.LAMP_ECO, (on, g, g2) -> g.setEcoState(on)).unlessNow((on, last) -> !Device.hasBattery());      // 328
        actions.put(FeatureId.LAMP_OFF, cb -> LampOffHal.get(menu.app).run(cb));                            // org.lumen.menu.LampOff, the one rule of every projector

        toggle(FeatureId.FOCUS_SMART, (on, g, g2) -> Hal.setSmartAutofocus(g, g2, on))                      // IGmpf2 64, then 587
                .checked((on, g, g2) -> g2.isIdentityOpen() ? null : "toast_not_ready");
        toggle(FeatureId.KEYSTONE_REALTIME, (on, g, g2) -> g.setMoveAk(on));                                // 585
        toggle(FeatureId.KEYSTONE_ON_POWER, (on, g, g2) -> g.setPowerOnAk(on));                             // 552
        startsMotor(FeatureId.FOCUS_AF_NOW, () -> Hal.requestAutofocus(menu.app));                          // 307(44)
        startsMotor(FeatureId.KEYSTONE_AK_NOW, () -> Hal.requestKeystone(menu.app));                        // 326 on p6-long
        actions.put(FeatureId.KEYSTONE_RESTORE, cb -> menu.change("207 keystone reset", r -> cb.accept(r.kind == ResultKind.DONE
                ? Result.done(r.after, Note.of("panel_reset_keystone_done")) : r), (g, g2) -> {
            Log.i(TAG, "keystone reset: 207(0), 130 -> " + g.resetKeystone());
            return null;
        }));

        choice(FeatureId.SOUND_MODE, Play6MenuGates.SOUND_MODE, (mode, g, g2) -> {
            g.setSoundEffect(Play6Values.soundEffect(mode));                                                 // 61
            Play6Peq.afterSoundMode();
        });
        toggle(FeatureId.SOUND_EARC, (on, g, g2) -> took(g.setEarc(on)));                                   // 633
    }

    /** An action that goes to the motors by itself; the menu has closed first. */
    private void startsMotor(FeatureId f, Runnable start) {
        actions.put(f, cb -> {
            start.run();
            Ui.main().post(() -> cb.accept(Result.done(menu.state())));
        });
    }

    // ------------------------------------------------------------------ picture mode, the items of Custom, motion

    private void picture() {
        // locked in Game; Performance was asked by the menu
        row(FeatureId.PICTURE_MODE, word -> PictureModes.model().wire(FeatureId.PICTURE_MODE, word), (mode, g, g2) -> {
            took(g.setPictureMode(mode));                                                                    // 667
            AiScenePolicy.afterOwnWrite(g, mode);
        }).unlessNow((mode, last) -> last.pictureMode != null && PictureNow.plain(last.pictureMode) == mode)
                .checked((mode, g, g2) -> Play6MenuGates.gamePicture(g.getPictureModeRaw()) ? "p6_pic_game_hint" : null);
        for (PqItem item : PqItem.values()) {
            number(Play6MenuGates.SLIDERS.get(item.ordinal()), Play6MenuGates::percent, (v, g, g2) -> took(g.setPq(item, v))).checked(CUSTOM);      // 693 695 691 689
        }
        row(FeatureId.PICTURE_COLOR_TEMP, word -> PictureModes.model().wire(FeatureId.PICTURE_COLOR_TEMP, word), (t, g, g2) -> g.setColorTemperature(t)).checked(CUSTOM);   // 685
        choice(FeatureId.PICTURE_MEMC, Play6MenuGates.MEMC, (level, g, g2) -> took(g.setMemcLevel(Play6Values.memc(level)))).checked(MEMC_MODES);    // 669
        toggle(FeatureId.PICTURE_DYNAMIC_CONTRAST, (on, g, g2) -> {
            g2.setDynamicContrast(on);                                                                       // IGmpf2 231
            ContrastHold.chose(ContrastHold.DYNAMIC, g, g2);                                                 // held by Same contrast and DBLE everywhere
        }).checked(CUSTOM_GMPF2);
        action(FeatureId.PICTURE_RESET, r -> Play6MenuGates.custom(r.pictureMode), (g, g2) -> {
            if (!Play6MenuGates.custom(g.getPictureModeRaw())) return Result.refused(null, null);
            g.resetCustomPicture();                                                                          // 658
            return null;
        });
        action(FeatureId.PICTURE_LIGHT_RESET, Play6MenuGates::customLight, (g, g2) -> {
            g.setLampLevel(LIGHT_DEFAULT);                                                                   // 176
            return null;
        });
    }

    /** A reset that the last read allows. */
    private void action(FeatureId f, Predicate<Play6MenuGates.Read> allowed, Play6Features.Change change) {
        actions.put(f, cb -> {
            Play6MenuGates.Read last = menu.last();
            if (last == null || !allowed.test(last)) menu.refuse(cb, null);
            else menu.change(f.id, cb, change);
        });
    }

    // ------------------------------------------------------------------ the professional settings

    private void professional() {
        choice(FeatureId.PICTURE_NOISE, Play6MenuGates.NOISE, (level, g, g2) -> g.setNoiseReduction(Play6Values.noiseReduction(level))).checked(CUSTOM);     // 671
        choice(FeatureId.PICTURE_GAMMA_INDEX, Play6MenuGates.GAMMA, (index, g, g2) -> g2.setGamma(index)).checked(CUSTOM_GMPF2);      // IGmpf2 229
        choice(FeatureId.PICTURE_LOCAL_CONTRAST, Play6MenuGates.LOCAL_CONTRAST, (level, g, g2) -> {
            g.setLocalContrast(level);                                                                       // 655
            ContrastHold.chose(ContrastHold.LOCAL, g, g2);
        }).checked(MEMC_MODES);
        // stock PictureViewModel: no change on the HDMI input in HDMI 1.4 mode (EDID 1), a notice instead
        toggle(FeatureId.PICTURE_HDR_AUTO, (on, g, g2) -> g.setHdrAuto(on))                                  // 650
                .checked((on, g, g2) -> g.getCurrentInputSource() == Play6Gmpf.SOURCE_HDMI1 && g.getEdidVersion() == Play6Gmpf.EDID_V14 ? "p6_hdr_hdmi_compat" : null);
        choice(FeatureId.PICTURE_STYLE, Play6MenuGates.STYLE, (style, g, g2) -> g.setColorTemp(style)).checked(CUSTOM);      // 174
        for (WbItem item : WbItem.values()) {                                                                // 683 681 679, 677 675 673
            number(Play6MenuGates.GAINS.get(item.ordinal()), Play6MenuGates::percent, (v, g, g2) -> took(g.setWb(item, v))).checked(CUSTOM);
        }
        for (int i = 0; i < Play6MenuGates.LIGHTS.size(); i++) {
            int color = i;
            number(Play6MenuGates.LIGHTS.get(i), v -> v >= Play6MenuGates.COLOR_MIN && v <= Play6MenuGates.COLOR_MAX, (v, g, g2) -> {
                int[] rgb = g.getRgbLevels();                                                                // the other two as 179 has them, then 178 with all three (stock)
                if (!Play6MenuGates.lights(rgb)) throw new IllegalStateException("179 reply " + Arrays.toString(rgb));
                rgb[color] = v;
                g.setRgbLevels(rgb[0], rgb[1], rgb[2]);
            });
        }
    }

    // ------------------------------------------------------------------ the HDMI input on screen

    private void hdmi() {
        choice(FeatureId.HDMI_RANGE, Play6MenuGates.HDMI_RANGE, (range, g, g2) -> took(g.setHdmiRange(Play6Values.hdmiRange(range))))      // 635
                .checked(ON_HDMI);
        // asked by the menu: the source reconnects
        choice(FeatureId.HDMI_EDID, Play6MenuGates.EDID, (version, g, g2) -> took(g.setEdidVersion(version)))                              // 660
                .unlessNow((version, last) -> version.equals(last.edid)).checked(ON_HDMI);
        choice(FeatureId.PICTURE_ASPECT, Play6MenuGates.ASPECT, (ratio, g, g2) -> took(g.setAspectRatio(Play6Values.aspectRatio(ratio))))      // 665
                .checked((ratio, g, g2) -> {
                    String no = ON_HDMI.refusal(ratio, g, g2);
                    return no == null && ratio == Play6MenuGates.ASPECT_ORIGINAL && !Play6MenuGates.originalFits(g.getHdmiInfo()) ? "" : no;
                });
        choice(FeatureId.GAME_MODE, Play6MenuGates.GAME_MODE, (mode, g, g2) -> {
            GameHal h = new Play6GameHal(g, g2);
            // what the vendor reads afterwards counts more than its answer
            took(GameSwitch.set(h, mode) || GameState.mode(h.gameNow()) == mode);
            Play6Game.chosen(mode);
        }).checked((mode, g, g2) -> {
            String no = ON_HDMI.refusal(mode, g, g2);
            return no != null || g2.isIdentityOpen() ? no : "toast_not_ready";
        });
    }
}
