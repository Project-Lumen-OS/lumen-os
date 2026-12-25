// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import org.lumen.menu.FeatureId;
import org.lumen.menu.ProjectorFeatures.Note;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.projector.hal.AspectRatio;
import org.lumen.projector.hal.HdmiRange;

import java.util.function.Consumer;

/** Colour range, HDMI mode and aspect ratio: the vendor keeps them for the input on the window, which is asked right before. */
final class GmpfHdmiRows extends GmpfRows {
    GmpfHdmiRows(GmpfFeatures menu) { super(menu); }

    @Override boolean set(FeatureId f, String v, boolean confirmed, Consumer<Result> cb) {
        switch (f) {
            case HDMI_RANGE: {
                final Integer w = GmpfTables.HDMI_RANGE.wire(v);
                if (w == null) return false;
                menu.write(f, "hdmi range " + v, (g, g2) -> {
                    if (!onHdmi(g, "hdmi range")) return HDMI_ONLY;
                    if (!g.setHdmiRange(HdmiRange.values()[w])) throw new IllegalStateException("the vendor said no");
                    return null;
                }, cb);
                return true;
            }
            case HDMI_EDID: {
                final Integer w = GmpfTables.EDID.wire(v);
                if (w == null) return false;
                menu.write(f, "hdmi mode " + v, (g, g2) -> {
                    if (!onHdmi(g, "hdmi mode")) return HDMI_ONLY;
                    if (!g.setEdidVersion(w)) throw new IllegalStateException("the vendor said no");
                    return Result.done(null, Note.titled("hdmi_mode_note"));
                }, cb);
                return true;
            }
            case PICTURE_ASPECT: {
                final Integer w = GmpfTables.ASPECT.wire(v);
                final AspectRatio a = w == null ? null : ratio(w);
                if (a == null) return false;
                menu.write(f, "aspect ratio " + v, (g, g2) -> !onHdmi(g, "aspect ratio") ? HDMI_ONLY : g.setAspectRatio(a) ? null : GmpfFeatures.SEE,
                        in -> w.equals(in.aspect), cb);
                return true;
            }
            default:
                return false;
        }
    }

    private static AspectRatio ratio(int wire) {
        for (AspectRatio a : AspectRatio.values()) if (a.wire == wire) return a;
        return null;
    }
}
