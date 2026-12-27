// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import org.lumen.aipq.DynamicBlack;
import org.lumen.menu.FeatureId;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.projector.game.GameHdr;
import org.lumen.projector.game.GmpfGameHal;
import org.lumen.projector.hal.Gmpf2Client;
import org.lumen.projector.hal.GmpfClient;
import org.lumen.projector.hal.HsyType;
import org.lumen.projector.hal.NoiseReduction;
import org.lumen.projector.hal.WbItem;
import org.lumen.projector.picture.ContrastHold;

import java.util.function.Consumer;

/**
 * The professional picture settings: white balance, colour space, colour correction, gamma, the contrasts and the noise reduction. The vendor keeps each
 * of them for the input, the picture mode and the signal. The grey level and the colour that the sliders change are no setting of the vendor, they are
 * kept here as on the stock's pages.
 */
final class GmpfProRows extends GmpfRows {
    private volatile int level = GmpfTables.LEVELS.wires.values().iterator().next();
    private volatile int color;

    GmpfProRows(GmpfFeatures menu, GmpfOwnRows own) {
        super(menu);
        reads((in, g, g2) -> {
            in.professional = true;
            if (in.source == null || in.pictureMode == null || in.pictureMode < 0 || in.pictureMode > FamilyColorSpace.MODES) return;
            in.put(FeatureId.PICTURE_GAMUT, g.getColorSpaceRaw(FamilyColorSpace.source(in.source), in.pictureMode));
        });
        row(FeatureId.PICTURE_GAMUT, GmpfTables::colorSpace).writes((to, g, g2) -> own.colorSpace(to, g, g2));
        choice(GmpfTables.LOCAL_CONTRAST).reads((g, g2) -> g.getLocalContrast()).sends((to, g, g2) -> g.setLocalContrast(to) && chose(ContrastHold.LOCAL, g, g2));
        choice(GmpfTables.NOISE).reads((g, g2) -> g.getNoiseReduction()).sends((to, g, g2) -> g.setNoiseReduction(NoiseReduction.values()[to]));
        for (WbItem i : WbItem.values()) {
            slider(GmpfTables.GAINS.get(i.ordinal()), GmpfTables.PQ_MIN, GmpfTables.PQ_MAX).reads((g, g2) -> g.getWb(i)).alone().tries((to, g, g2) -> g.setWb(i, to));
        }
        row(FeatureId.PICTURE_GAMMA, this::curve).reads((g, g2) -> g2.getGamma()).sends((to, g, g2) -> g2.setGamma(to));
        choice(GmpfTables.GAMMA_INDEX).sends((to, g, g2) -> g2.setGamma(to));
        toggle(FeatureId.PICTURE_COLOR_OPT).reads((g, g2) -> g2.getColorOptimization()).sends((on, g, g2) -> g2.setColorOptimization(on));
        toggle(FeatureId.PICTURE_HDR_MAPPING).reads((g, g2) -> g2.getHdrDynamicToneMapping()).writes((on, g, g2) -> {
            took(g2.setHdrDynamicToneMapping(on));
            GameHdr.mappingWritten(new GmpfGameHal(app, g, g2));                 // chosen in a game it is the HDR of the game mode
            return null;
        });
        toggle(FeatureId.PICTURE_DYNAMIC_CONTRAST).reads((g, g2) -> g2.getDynamicContrast()).sends((on, g, g2) -> g2.setDynamicContrast(on) && chose(ContrastHold.DYNAMIC, g, g2));
        toggle(FeatureId.PICTURE_DYNAMIC_BLACK).reads((g, g2) -> g2.getDynamicBlack()).writes((on, g, g2) -> {
            Result no = own.beforeDynamicBlack(g);
            if (no != null) return no;
            // the Off of a stock with levels leaves 0 behind, which goes from there to low
            if (on && g2.hasDynamicBlackLevel() && !DynamicBlack.isLevel(g2.getDynamicBlackLevel())) took(g2.setDynamicBlackLevel(DynamicBlack.LOW));
            return took(g2.setDynamicBlack(on) && chose(ContrastHold.BLACK, g, g2));
        });
        row(FeatureId.PICTURE_DYNAMIC_BLACK_LEVEL, GmpfProRows::blackLevel).reads((g, g2) -> DynamicBlack.token(g2.getDynamicBlackLevel())).writes((to, g, g2) -> {
            Result no = own.beforeDynamicBlack(g);
            if (no != null) return no;
            took(g2.setDynamicBlackLevel(to));                                   // stock: the level, then that it is on
            took(g2.setDynamicBlack(true));
            return took(g2.getDynamicBlackLevel() == to && g2.getDynamicBlack() && chose(ContrastHold.BLACK, g, g2));
        });
        slider(FeatureId.PICTURE_BLACK_TUNING, DynamicBlack.TUNING_MIN, DynamicBlack.TUNING_MAX).reads((g, g2) -> DynamicBlack.tuning(g2.getBlackTuning()))
                .alone().looks((to, g, g2) -> g2.setBlackTuning(DynamicBlack.vendor(to)));
        reads((in, g, g2) -> in.canHoldContrast = ContrastHold.offered(g, g2));
        reads((in, g, g2) -> {
            for (HsyType t : HsyType.values()) in.put(GmpfTables.CORRECTION.get(t.ordinal()), g2.getHsyColorModel(t));     // the page needs all three
        });
        reads((in, g, g2) -> point(level).into(in, g, g2));
    }

    int color() { return color; }

    /** The user's own write is what the option Same contrast and DBLE everywhere holds from now on. */
    private static boolean chose(String held, GmpfClient g, Gmpf2Client g2) {
        ContrastHold.chose(held, g, g2);
        return true;
    }

    /** One of the curves of the signal, or Manual. */
    private Integer curve(String word) {
        Snapshot shown = menu.last();
        return shown != null && !GmpfRules.curves(stock, shown).contains(word) ? null : GmpfTables.GAMMA.wire(word);
    }

    private static Integer blackLevel(String word) {
        int level = DynamicBlack.level(word);
        return level < 0 ? null : level;
    }

    /** The 11-point white balance at one grey level: the level, and its red, green and blue. */
    private static Reading point(int level) {
        return (in, g, g2) -> {
            in.put(FeatureId.PICTURE_WB11, null);
            int[] rgb = g2.getMultiPointWb(level);
            in.put(FeatureId.PICTURE_WB11, new int[] {level, rgb[0], rgb[1], rgb[2]});
        };
    }

    @Override boolean set(FeatureId f, String v, boolean confirmed, Consumer<Result> cb) {
        int channel = GmpfTables.POINT.indexOf(f), type = GmpfTables.CORRECTION.indexOf(f);
        if (channel >= 0) return point(f, channel, number(v, GmpfTables.PQ_MIN, GmpfTables.PQ_MAX), cb);
        if (type >= 0) return correction(f, HsyType.values()[type], number(v, GmpfTables.PQ_MIN, GmpfTables.PQ_MAX), cb);
        switch (f) {
            case PICTURE_WB11_LEVEL: {
                final Integer to = GmpfTables.LEVELS.wire(v);
                if (to == null) return false;
                level = to;
                menu.write(null, "white balance at " + to, (g, g2) -> null, point(to), null, cb);
                return true;
            }
            case PICTURE_CC_COLOR: {
                final Integer to = GmpfTables.COLORS.wire(v);
                if (to == null) return false;
                color = to;
                menu.answer(null, menu.last(), cb);              // the last read has the values of every colour
                return true;
            }
            case PICTURE_KEEP_CONTRAST: {
                final Boolean on = onOff(v);
                if (on == null) return false;
                menu.answer(kept(ContrastHold.option(on)), menu.last(), cb);
                return true;
            }
            default: return super.set(f, v, confirmed, cb);
        }
    }

    /** The other two colours of the grey level go out as the vendor has them. */
    private boolean point(FeatureId f, int channel, Integer to, Consumer<Result> cb) {
        if (to == null) return false;
        final int at = level;
        menu.write(f, "white balance at " + at + ", colour " + channel + " " + to, (g, g2) -> {
            int[] rgb = g2.getMultiPointWb(at);
            rgb[channel] = to;
            return took(g2.setMultiPointWb(at, rgb[0], rgb[1], rgb[2]));
        }, point(at), null, cb);
        return true;
    }

    /** The other six colours go out as the vendor has them. */
    private boolean correction(FeatureId f, HsyType t, Integer to, Consumer<Result> cb) {
        if (to == null) return false;
        final int of = color;
        menu.write(f, "colour correction " + t + ", colour " + of + " " + to, (g, g2) -> {
            int[] all = g2.getHsyColorModel(t);
            all[of] = to;
            return took(g2.setHsyColorModel(t, all));
        }, (in, g, g2) -> {
            in.put(f, null);
            in.put(f, g2.getHsyColorModel(t));
        }, null, cb);
        return true;
    }
}
