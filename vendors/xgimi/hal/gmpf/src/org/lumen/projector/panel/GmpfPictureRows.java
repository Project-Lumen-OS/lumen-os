// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import org.lumen.aipq.AutoSwitch;
import org.lumen.menu.FeatureId;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.menu.ResultKind;
import org.lumen.menu.utils.MenuValues;
import org.lumen.projector.AiScenePolicy;
import org.lumen.projector.game.PictureResets;
import org.lumen.projector.hal.MemcLevel;
import org.lumen.projector.hal.PictureReset;
import org.lumen.projector.hal.PqItem;
import org.lumen.projector.picture.PictureModes;

import java.util.function.Consumer;

/** Light, picture mode and its values, and the resets. */
final class GmpfPictureRows extends GmpfRows {
    private final GmpfOwnRows own;

    GmpfPictureRows(GmpfFeatures menu, GmpfOwnRows own) {
        super(menu);
        this.own = own;
    }

    @Override boolean set(FeatureId f, String v, boolean confirmed, Consumer<Result> cb) {
        if (f.parent == FeatureId.PICTURE_PQ) return slider(f, v, cb);
        switch (f) {
            case LAMP: return light(f, v, cb);
            case BOOST: {
                final boolean on = "on".equals(v);
                if (!on && !"off".equals(v)) return false;
                menu.write(f, "boost " + v, (g, g2) -> own.boost(on, g, g2), cb);
                return true;
            }
            case PICTURE_MODE: return mode(f, v, cb);
            case PICTURE_COLOR_TEMP: {
                final Integer w = PictureModes.model().wire(f, v);
                if (w == null) return false;
                menu.write(f, "colour temperature " + v + " " + w, (g, g2) -> own.change("panel_color_temp", g, g2, () -> g.setColorTemp(w)), cb);
                return true;
            }
            case PICTURE_MEMC: {
                final Integer w = GmpfTables.MEMC.wire(v);
                if (w == null) return false;
                menu.write(f, "memc " + v, (g, g2) -> g.setMemcLevel(MemcLevel.values()[w]) ? null : GmpfFeatures.SEE, in -> w.equals(in.memc), cb);
                return true;
            }
            case PICTURE_AUTO_SWITCH: {
                final Boolean on = onOff(v);
                if (on == null) return false;
                menu.write(f, "automatic picture mode " + v, (g, g2) -> {
                    if (on && !AutoSwitch.shown(g.getPictureModeRaw(), false, g.getHdrType())) return Result.refused(null, null);
                    g2.setAutoSwitch(on);
                    return GmpfFeatures.SEE;
                }, in -> on.equals(in.autoSwitch), cb);
                return true;
            }
            default:
                return false;
        }
    }

    private boolean slider(FeatureId f, String v, Consumer<Result> cb) {
        final PqItem item = MenuValues.ofToken(PqItem.values(), f.item);
        final Integer n = number(v, GmpfTables.PQ_MIN, GmpfTables.PQ_MAX);
        if (item == null || n == null) return false;
        menu.write(f, item + " " + n, (g, g2) -> g.setPq(item, n) ? null : GmpfFeatures.SEE, in -> n.equals(in.pq[item.ordinal()]), cb);
        return true;
    }

    private boolean light(FeatureId f, String v, Consumer<Result> cb) {
        final Integer n = number(v, GmpfTables.LIGHT_MIN, GmpfTables.LIGHT_MAX);
        if (n == null) return false;
        menu.write(f, "light " + n, (g, g2) -> {
            Result first = own.beforeLight(g, g2);
            if (first != null && first.kind != ResultKind.DONE) return first;
            Result said = own.change("panel_lamp", g, g2, () -> g.setLampLevel(n));
            return said != null ? said : first;
        }, cb);
        return true;
    }

    /** The modes that this content does not allow are greyed in the menu (SignalRule) and never come here. */
    private boolean mode(FeatureId f, String v, Consumer<Result> cb) {
        final Integer w = PictureModes.model().wire(f, v);
        if (w == null) return false;
        menu.write(f, "picture mode " + v + " " + w, (g, g2) -> {
            Result no = own.beforePictureMode(v, w, g, g2);
            if (no != null) return no;
            if (!g.setPictureMode(w)) throw new IllegalStateException("the vendor said no");
            AiScenePolicy.afterOwnWrite(g, w);
            return null;
        }, cb);
        return true;
    }

    @Override boolean run(FeatureId a, Consumer<Result> cb) {
        switch (a) {
            case PICTURE_RESET:
                if (stock.resetsProfessional()) reset(PictureResets.Part.MODE, cb, PictureReset.BASIC, PictureReset.PROFESSIONAL);
                else reset(PictureResets.Part.BASIC, cb, PictureReset.BASIC);
                return true;
            case PICTURE_PRO_RESET:
                reset(PictureResets.Part.PROFESSIONAL, cb, PictureReset.PROFESSIONAL);
                return true;
            case PICTURE_RESET_ALL:
                reset(PictureResets.Part.ALL, cb, PictureReset.ALL);
                return true;
            default:
                return false;
        }
    }
}
