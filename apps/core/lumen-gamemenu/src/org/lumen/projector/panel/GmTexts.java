// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;

import org.lumen.projector.R;

/** The words of the game menu that depend on what is on: the value of an item ({@link GmItem} has them all), the text over it, the format of the picture. */
final class GmTexts {
    private GmTexts() {}

    /** The name of value {@code v} of item {@code k}, "" for none of its values. */
    static String option(Context c, GmItem k, int v) {
        if (v < 0 || v >= k.values.size()) return "";
        GmItem.Text t = k.values.get(v);
        return t.word() != null ? t.word() : c.getString(t.res());
    }

    /** What a tile says: {@code raw} is the frame of the vendor for one that the menu does not offer, {@code loaded} that the values were read. */
    static String value(Context c, GmItem k, int v, int raw, boolean loaded) {
        if (k == GmItem.AR && v < 0) {
            if (raw == GmModel.AR_4_3) return "4:3";
            if (raw == GmModel.AR_ORIGINAL) return c.getString(R.string.lumen_m_panel_aspect_original);
        }
        if (k == GmItem.SO) return option(c, k, 0);
        if (v == GmModel.BAD) return loaded ? "\u2014" : "\u2026";
        return option(c, k, v);
    }

    /** The text above the values of an open item, "" for one that the stock says nothing about. */
    static String about(Context c, GmItem k, int v) {
        if (v == GmModel.BAD || k.about.length == 0) return "";
        return c.getString(k.about[Math.max(0, Math.min(k.about.length - 1, v))]);
    }

    /** The format of the picture as the chip names it, null for none. */
    static String hdr(int t) {
        return switch (t) {
            case GmModel.HDR_SDR -> "SDR";
            case GmModel.HDR_HDR10 -> "HDR10";
            case GmModel.HDR_DOLBY_VISION -> "Dolby Vision";
            case GmModel.HDR_HLG -> "HLG";
            case GmModel.HDR_HDR10_PLUS -> "HDR10+";
            case GmModel.HDR_VIVID -> "HDR Vivid";
            default -> null;
        };
    }
}
