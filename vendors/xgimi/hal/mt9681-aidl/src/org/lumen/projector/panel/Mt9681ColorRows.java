// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import org.lumen.aipq.AutoSwitch;
import org.lumen.aipq.DolbyScreen;
import org.lumen.aipq.HdrScreen;
import org.lumen.aipq.StyleFilter;
import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuState;
import org.lumen.projector.game.PictureResets;
import org.lumen.projector.picture.ColorHal;
import org.lumen.projector.picture.ColorSequences;

import java.util.Arrays;
import java.util.function.IntPredicate;

import static org.lumen.projector.panel.MenuTokens.*;

/**
 * The family's stock colour and screen pages: the Dolby Vision screen, the auto mode switch, the 2-point and 11-point white balance, the colour correction, the HDR
 * enhancement page's screen size and gain and the style filter's way back to the original cube. The grey level and the colour the sliders edit are this adapter's own
 * state, as in stock's page (the level starts at 5 %, the colour at red; a reset brings both back).
 */
final class Mt9681ColorRows extends Mt9681Rows {
    private final ColorHal hal;
    private int level = ColorSequences.WB_LEVELS[0];
    private int color;

    Mt9681ColorRows(RowsEnv env) {
        super(env);
        hal = env.color;
        reads(b -> { if (!DolbyScreen.shown(hal.hdrType())) b.disable(FeatureId.PICTURE_DV_SCREEN); }, FeatureId.PICTURE_DV_SCREEN);
        dolbyScreen(FeatureId.PICTURE_DV_SCREEN_SIZE, DolbyScreen::isSize, hal::dvSize, v -> ColorSequences.dvSizeSet(hal, v));
        dolbyScreen(FeatureId.PICTURE_DV_SCREEN_GAIN, DolbyScreen::isGain, hal::dvGain, v -> ColorSequences.dvGainSet(hal, v));
        toggle(FeatureId.PICTURE_AUTO_SWITCH)
                .readsInto(b -> {
                    boolean on = hal.autoSwitch() == AutoSwitch.ON;
                    b.on(FeatureId.PICTURE_AUTO_SWITCH, on);
                    b.hideIf(FeatureId.PICTURE_AUTO_SWITCH, !AutoSwitch.shown(picture.pictureMode(), on, hal.hdrType()));
                })
                .refuses(want -> want && !AutoSwitch.shown(picture.pictureMode(), false, hal.hdrType()) ? R_UNAVAILABLE : null)
                .sets(want -> ColorSequences.autoSwitchSet(hal, want));
        whiteBalance();
        colorCorrection();
        hdrScreen();
        row(FeatureId.PICTURE_STYLE_FILTER, word -> StyleFilter.ORIGINAL.equals(word) || StyleFilter.FILTER.equals(word) ? word : null)
                .readsInto(b -> {
                    String t = StyleFilter.token(hal.lut(), env.bootModel);
                    b.put(FeatureId.PICTURE_STYLE_FILTER, word(t));
                    b.hideIf(FeatureId.PICTURE_STYLE_FILTER, StyleFilter.ORIGINAL.equals(t));
                })
                .refuses(word -> StyleFilter.FILTER.equals(word) ? R_UNAVAILABLE : StyleFilter.allowed(picture.pictureMode()) ? null : R_IMAX_FILTER)
                .sets(word -> ColorSequences.lutOriginalSet(hal, env.bootModel));
    }

    private interface Get { int value() throws Exception; }

    private void dolbyScreen(FeatureId f, IntPredicate own, Get get, Mt9681Row.Setter<Integer> set) {
        number(f, own)
                .reads(() -> {
                    int v = get.value();
                    return own.test(v) ? v : "";
                })
                .refuses(v -> DolbyScreen.shown(hal.hdrType()) ? null : R_UNAVAILABLE)
                .sets(set);
    }

    private void whiteBalance() {
        for (int i = 0; i < ColorSequences.WB2_ROWS.length; i++) {
            int item = i;
            number(ColorSequences.WB2_ROWS[i], ColorSequences::inRange)
                    .reads(() -> ColorSequences.slider(hal.wb2(item)))
                    .sets(v -> ColorSequences.wb2Set(hal, item, v));
        }
        number(FeatureId.PICTURE_WB11_LEVEL, v -> ColorSequences.contains(ColorSequences.WB_LEVELS, v))
                .reads(() -> level)
                .sets(v -> level = v);
        reads(b -> {
            int[] point = hal.wbPoint(level);
            for (int i = 0; point != null && i < ColorSequences.WB11_ROWS.length; i++) b.number(ColorSequences.WB11_ROWS[i], ColorSequences.slider(point[i]));
        }, ColorSequences.WB11_ROWS);
        for (int i = 0; i < ColorSequences.WB11_ROWS.length; i++) {
            int item = i;
            number(ColorSequences.WB11_ROWS[i], ColorSequences::inRange).sets(v -> ColorSequences.wbPointSet(hal, level, item, v));
        }
        action(FeatureId.PICTURE_WB2_RESET, () -> reset(PictureResets.Part.WHITE, () -> hal.colorReset(ColorSequences.RESET_WB2)));
        action(FeatureId.PICTURE_WB11_RESET, () -> {
            level = ColorSequences.WB_LEVELS[0];
            return reset(PictureResets.Part.POINTS, () -> hal.colorReset(ColorSequences.RESET_WB11));
        });
    }

    private void colorCorrection() {
        choice(FeatureId.PICTURE_CC_COLOR, ColorSequences.CC_COLORS)
                .reads(() -> ColorSequences.CC_COLORS.word(color))
                .sets(v -> color = v);
        for (int i = 0; i < ColorSequences.CC_ROWS.length; i++) {
            int type = i;
            number(ColorSequences.CC_ROWS[i], ColorSequences::inRange)
                    .reads(() -> {
                        byte[] all = hal.hsy(type);
                        return all == null ? null : ColorSequences.slider(all[color]);
                    })
                    .sets(v -> ColorSequences.hsySet(hal, type, color, v));
        }
        action(FeatureId.PICTURE_CC_RESET, () -> {
            color = 0;
            return reset(PictureResets.Part.COLORS, () -> hal.colorReset(ColorSequences.RESET_CC));
        });
    }

    /** The page is there while HDR plays, and its picture mode says which sizes it has; IMAX Enhanced has one gain. */
    private void hdrScreen() {
        reads(this::readHdrScreen, FeatureId.PICTURE_HDR);
        number(FeatureId.PICTURE_HDR_SCREEN_SIZE, ColorSequences.SCREEN::isSize)
                .refuses(size -> ColorSequences.hdrPageShown(hal.hdrType())
                        && ColorSequences.contains(ColorSequences.SCREEN.sizes(picture.pictureMode()), size) ? null : R_UNAVAILABLE)
                .sets(size -> ColorSequences.SCREEN.size(hal, size));
        number(FeatureId.PICTURE_HDR_SCREEN_GAIN, DolbyScreen::isGain)
                .refuses(gain -> !ColorSequences.hdrPageShown(hal.hdrType()) ? R_UNAVAILABLE : HdrScreen.gainAllowed(picture.pictureMode()) ? null : R_IMAX_GAIN)
                .sets(gain -> ColorSequences.SCREEN.gain(hal, gain));
    }

    private void readHdrScreen(MenuState.Builder b) throws Exception {
        b.hideIf(FeatureId.PICTURE_HDR, !ColorSequences.hdrPageShown(hal.hdrType()));
        int mode = picture.pictureMode();
        b.options(FeatureId.PICTURE_HDR_SCREEN_SIZE, Arrays.stream(ColorSequences.SCREEN.sizes(mode)).mapToObj(String::valueOf).toList());
        int[] screen = hal.screen();
        if (screen == null) return;
        int gain = screen[0], size = screen[1];
        b.put(FeatureId.PICTURE_HDR_SCREEN_SIZE, ColorSequences.SCREEN.isSize(size) ? String.valueOf(size) : "");
        b.put(FeatureId.PICTURE_HDR_SCREEN_GAIN, !HdrScreen.gainAllowed(mode) ? String.valueOf(DolbyScreen.GAIN_DEFAULT) : DolbyScreen.isGain(gain) ? String.valueOf(gain) : "");
    }
}
