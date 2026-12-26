// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import org.lumen.aipq.DynamicBlack;
import org.lumen.menu.FeatureId;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.projector.game.GameHdr;
import org.lumen.projector.game.GmpfGameHal;
import org.lumen.projector.hal.ColorSpace;
import org.lumen.projector.hal.HsyType;
import org.lumen.projector.hal.NoiseReduction;
import org.lumen.projector.hal.WbItem;
import org.lumen.projector.picture.ContrastHold;

import java.util.function.Consumer;

/**
 * The professional picture settings: white balance, colour space, colour correction, gamma, the contrasts and the noise
 * reduction. The vendor keeps each of them for the input, the picture mode and the signal. The grey level and the colour that
 * the sliders change are no setting of the vendor, they are kept here as on the stock's pages.
 */
final class GmpfProRows extends GmpfRows {
    private final GmpfOwnRows own;
    private volatile int level = GmpfTables.LEVELS.wires.values().iterator().next();
    private volatile int color;

    GmpfProRows(GmpfFeatures menu, GmpfOwnRows own) {
        super(menu);
        this.own = own;
    }

    int level() { return level; }

    int color() { return color; }

    @Override boolean set(FeatureId f, String v, boolean confirmed, Consumer<Result> cb) {
        int gain = GmpfTables.GAINS.indexOf(f), channel = GmpfTables.POINT.indexOf(f), type = GmpfTables.CORRECTION.indexOf(f);
        if (gain >= 0) return gain(f, WbItem.values()[gain], v, cb);
        if (channel >= 0) return point(f, channel, v, cb);
        if (type >= 0) return correction(f, HsyType.values()[type], v, cb);
        switch (f) {
            case PICTURE_WB11_LEVEL: {
                final Integer to = GmpfTables.LEVELS.wire(v);
                if (to == null) return false;
                level = to;
                menu.step(null, "white balance at " + to, (g, g2) -> null, (p, g, g2) -> SnapshotReader.point(p, to, g2), cb);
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
                menu.answer(ContrastHold.option(on) ? null : Result.failed(null), menu.last(), cb);
                return true;
            }
            case PICTURE_BLACK_TUNING: return blackTuning(f, v, cb);
            default: return setting(f, v, cb);
        }
    }

    private boolean notNow(FeatureId f, Consumer<Result> cb) {
        Snapshot in = menu.last();
        if (in == null || GmpfRules.fits(stock, f, in)) return false;
        cb.accept(Result.refused(null, null));
        return true;
    }

    /** A row that the vendor answers yes or no to. */
    private boolean setting(FeatureId f, String v, Consumer<Result> cb) {
        GmpfFeatures.Write w = write(f, v);
        if (w == null) return false;
        if (!notNow(f, cb)) menu.write(f, f + " " + v, w, cb);      // no such row for this signal
        return true;
    }

    /** The calls for {@code v}, null when it is no row or no value of this section. */
    private GmpfFeatures.Write write(FeatureId f, String v) {
        final Boolean on = onOff(v);
        switch (f) {
            case PICTURE_GAMUT: {
                final ColorSpace to = GmpfTables.colorSpace(v);
                return to == null ? null : (g, g2) -> own.colorSpace(to, g, g2);
            }
            case PICTURE_GAMMA: {
                Snapshot in = menu.last();
                if (in != null && !GmpfRules.curves(stock, in).contains(v)) return null;
                final Integer to = GmpfTables.GAMMA.wire(v);
                return to == null ? null : (g, g2) -> took(g2.setGamma(to));
            }
            case PICTURE_GAMMA_INDEX: {
                final Integer to = GmpfTables.GAMMA_INDEX.wire(v);
                return to == null ? null : (g, g2) -> took(g2.setGamma(to));
            }
            case PICTURE_LOCAL_CONTRAST: {
                final Integer to = GmpfTables.LOCAL_CONTRAST.wire(v);
                return to == null ? null : (g, g2) -> {
                    took(g.setLocalContrast(to));
                    ContrastHold.chose(ContrastHold.LOCAL, g, g2);
                    return null;
                };
            }
            case PICTURE_NOISE: {
                final Integer to = GmpfTables.NOISE.wire(v);
                return to == null ? null : (g, g2) -> took(g.setNoiseReduction(NoiseReduction.values()[to]));
            }
            case PICTURE_COLOR_OPT: return on == null ? null : (g, g2) -> took(g2.setColorOptimization(on));
            case PICTURE_HDR_MAPPING: return on == null ? null : (g, g2) -> {
                took(g2.setHdrDynamicToneMapping(on));
                GameHdr.mappingWritten(new GmpfGameHal(app, g, g2));     // chosen in a game it is the HDR of the game mode
                return null;
            };
            case PICTURE_DYNAMIC_CONTRAST: return on == null ? null : (g, g2) -> {
                took(g2.setDynamicContrast(on));
                ContrastHold.chose(ContrastHold.DYNAMIC, g, g2);
                return null;
            };
            case PICTURE_DYNAMIC_BLACK: return on == null ? null : (g, g2) -> {
                Result no = own.beforeDynamicBlack(g);
                if (no != null) return no;
                // the Off of a stock with levels leaves 0 behind, which goes from there to low
                if (on && g2.hasDynamicBlackLevel() && !DynamicBlack.isLevel(g2.getDynamicBlackLevel())) took(g2.setDynamicBlackLevel(DynamicBlack.LOW));
                took(g2.setDynamicBlack(on));
                ContrastHold.chose(ContrastHold.BLACK, g, g2);
                return null;
            };
            case PICTURE_DYNAMIC_BLACK_LEVEL: {                                                   // stock: the level, then that it is on
                final int level = DynamicBlack.level(v);
                return level < 0 ? null : (g, g2) -> {
                    Result no = own.beforeDynamicBlack(g);
                    if (no != null) return no;
                    took(g2.setDynamicBlackLevel(level));
                    took(g2.setDynamicBlack(true));
                    if (g2.getDynamicBlackLevel() != level || !g2.getDynamicBlack()) return Result.failed(null);
                    ContrastHold.chose(ContrastHold.BLACK, g, g2);
                    return null;
                };
            }
            default: return null;
        }
    }

    // ------------------------------------------------------------------ sliders

    private boolean blackTuning(FeatureId f, String v, Consumer<Result> cb) {
        final Integer n = number(v, DynamicBlack.TUNING_MIN, DynamicBlack.TUNING_MAX);
        if (n == null) return false;
        if (!notNow(f, cb)) menu.step(f, "black tuning " + n, (g, g2) -> {
            g2.setBlackTuning(DynamicBlack.vendor(n));
            return GmpfFeatures.SEE;
        }, (p, g, g2) -> p.blackTuning = SnapshotReader.blackTuning(g2), in -> in.pro != null && n.equals(in.pro.blackTuning), cb);
        return true;
    }

    private boolean gain(FeatureId f, WbItem i, String v, Consumer<Result> cb) {
        final Integer n = number(v, GmpfTables.PQ_MIN, GmpfTables.PQ_MAX);
        if (n == null) return false;
        menu.step(f, "white balance " + i + " " + n, (g, g2) -> g.setWb(i, n) ? null : GmpfFeatures.SEE,
                (p, g, g2) -> p.wb(i, SnapshotReader.gain(i, g)), in -> in.pro != null && n.equals(in.pro.wb(i)), cb);
        return true;
    }

    /** The other two colours of the grey level go out as the vendor has them. */
    private boolean point(FeatureId f, int channel, String v, Consumer<Result> cb) {
        final Integer n = number(v, GmpfTables.PQ_MIN, GmpfTables.PQ_MAX);
        if (n == null) return false;
        final int at = level;
        menu.step(f, "white balance at " + at + ", colour " + channel + " " + n, (g, g2) -> {
            int[] rgb = g2.getMultiPointWb(at);
            rgb[channel] = n;
            return took(g2.setMultiPointWb(at, rgb[0], rgb[1], rgb[2]));
        }, (p, g, g2) -> SnapshotReader.point(p, at, g2), cb);
        return true;
    }

    /** The other six colours go out as the vendor has them. */
    private boolean correction(FeatureId f, HsyType t, String v, Consumer<Result> cb) {
        final Integer n = number(v, GmpfTables.PQ_MIN, GmpfTables.PQ_MAX);
        if (n == null) return false;
        final int of = color;
        menu.step(f, "colour correction " + t + ", colour " + of + " " + n, (g, g2) -> {
            int[] all = g2.getHsyColorModel(t);
            all[of] = n;
            return took(g2.setHsyColorModel(t, all));
        }, (p, g, g2) -> p.colors(t, SnapshotReader.colors(t, g2)), cb);
        return true;
    }
}
