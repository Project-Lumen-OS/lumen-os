// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;

import org.lumen.projector.R;

/** What the game menu says about an item: its title, its values, the text above them, and the names of what is on the screen. */
final class GmTexts {
    private GmTexts() {}

    static int title(String k) {
        switch (k) {
            case GmModel.LAT: return R.string.lumen_gm_lat;
            case GmModel.VRR: return R.string.lumen_gm_vrr;
            case GmModel.HFR: return R.string.lumen_gm_hfr;
            case GmModel.PIC: return R.string.lumen_gm_pic;
            case GmModel.CS: return R.string.lumen_gm_cs;
            case GmModel.HDR: return R.string.lumen_gm_hdr;
            case GmModel.FS: return R.string.lumen_gm_fs;
            case GmModel.DARK: return R.string.lumen_gm_dark;
            case GmModel.SR: return R.string.lumen_gm_sr;
            case GmModel.AR: return R.string.lumen_gm_ar;
            case GmModel.SO: return R.string.lumen_gm_so;
            case GmModel.SND: return R.string.lumen_gm_snd;
            case GmModel.AIM: return R.string.lumen_gm_aim;
            case GmModel.TH: return R.string.lumen_theme;
            default: return R.string.lumen_gm_fps;
        }
    }

    /** Label of value {@code v} of item {@code k}. */
    static String option(Context c, String k, int v) {
        switch (k) {
            case GmModel.LAT: return c.getString(v == 1 ? R.string.lumen_gm_lat_1 : R.string.lumen_gm_lat_0);
            case GmModel.HFR: return c.getString(v == 1 ? R.string.lumen_gm_auto : R.string.lumen_gm_off);
            case GmModel.VRR: case GmModel.DARK: case GmModel.SR: case GmModel.AIM: case GmModel.FS:
                return c.getString(v == 1 ? R.string.lumen_gm_on : R.string.lumen_gm_off);
            case GmModel.PIC: {
                int[] p = {R.string.lumen_gm_pic_0, R.string.lumen_gm_pic_1, R.string.lumen_gm_pic_2, R.string.lumen_gm_pic_3, R.string.lumen_gm_pic_4};
                return v >= 0 && v < p.length ? c.getString(p[v]) : "";
            }
            case GmModel.AR: {
                if (v == 0) return c.getString(R.string.lumen_gm_auto);
                if (v == 1) return "16:9";
                if (v == 2) return "21:9";
                if (v == 3) return "32:9";
                return "";
            }
            case GmModel.CS: {
                int[] p = {R.string.lumen_gm_cs_0, R.string.lumen_gm_cs_1, R.string.lumen_gm_cs_2, R.string.lumen_gm_cs_3, R.string.lumen_gm_cs_4};
                return v >= 0 && v < p.length ? c.getString(p[v]) : "";
            }
            case GmModel.HDR: {
                int[] p = {R.string.lumen_gm_off, R.string.lumen_gm_hdr_1, R.string.lumen_gm_hdr_2};
                return v >= 0 && v < p.length ? c.getString(p[v]) : "";
            }
            case GmModel.SND: {
                int[] p = {R.string.lumen_gm_off, R.string.lumen_gm_snd_1, R.string.lumen_gm_snd_2, R.string.lumen_gm_snd_3,
                        R.string.lumen_gm_snd_4};
                return v >= 0 && v < p.length && v < GmModel.count(GmModel.SND) ? c.getString(p[v]) : "";
            }
            case GmModel.SO: return c.getString(R.string.lumen_gm_so_value);
            case GmModel.FPS: {
                int[] p = {R.string.lumen_gm_off, R.string.lumen_gm_fps_1, R.string.lumen_gm_fps_2, R.string.lumen_gm_fps_3};
                return v >= 0 && v < p.length ? c.getString(p[v]) : "";
            }
            case GmModel.TH: return theme(c, v);
            default: return "";
        }
    }

    /** Stock theme names: the console names as brands (stock "Switch", "Play Station", "Xbox"), the rest translated. */
    private static String theme(Context c, int v) {
        switch (v) {
            case GmTheme.THEME_DEFAULT: return c.getString(R.string.lumen_gm_theme_default);
            case GmTheme.THEME_SWITCH: return "Switch";
            case GmTheme.THEME_PS: return "PlayStation";
            case GmTheme.THEME_XBOX: return "Xbox";
            case GmTheme.THEME_MECHA: return c.getString(R.string.lumen_gm_theme_mecha);
            case GmTheme.THEME_AUTO: return c.getString(R.string.lumen_gm_auto);
            default: return "";
        }
    }

    /** What a tile says: {@code raw} is the frame of the vendor for one that the menu does not offer, {@code loaded} that the values were read. */
    static String value(Context c, String k, int v, int raw, boolean loaded) {
        if (GmModel.AR.equals(k) && v < 0) {
            if (raw == GmModel.AR_4_3) return "4:3";
            if (raw == GmModel.AR_ORIGINAL) return c.getString(R.string.lumen_m_panel_aspect_original);
        }
        if (GmModel.SO.equals(k)) return option(c, k, 0);   // stock: the button text Adjust, no value
        if (v == GmModel.BAD) return loaded ? "\u2014" : "\u2026";
        return option(c, k, v);
    }

    /** The text above the values of an open item, "" for one that the stock says nothing about. */
    static String description(Context c, String k, int v) {
        if (v == GmModel.BAD) return "";
        switch (k) {
            case GmModel.LAT: return c.getString(v == 1 ? R.string.lumen_gm_lat_d1 : R.string.lumen_gm_lat_d0);
            case GmModel.VRR: return c.getString(v == 1 ? R.string.lumen_gm_vrr_d1 : R.string.lumen_gm_vrr_d0);
            case GmModel.HFR: return c.getString(v == 1 ? R.string.lumen_gm_hfr_d1 : R.string.lumen_gm_hfr_d0);
            case GmModel.PIC: {
                int[] d = {R.string.lumen_gm_pic_d0, R.string.lumen_gm_pic_d1, R.string.lumen_gm_pic_d2, R.string.lumen_gm_pic_d3, R.string.lumen_gm_pic_d4};
                return c.getString(d[Math.max(0, Math.min(4, v))]);
            }
            case GmModel.DARK: return c.getString(v == 1 ? R.string.lumen_gm_dark_d1 : R.string.lumen_gm_dark_d0);
            case GmModel.SR: return c.getString(v == 1 ? R.string.lumen_gm_sr_d1 : R.string.lumen_gm_sr_d0);
            case GmModel.AR: return c.getString(v >= 2 ? R.string.lumen_gm_rule_ar_4k     // stock tips_aspect_ratio_adjustment_21_9
                    : v == 1 ? R.string.lumen_gm_ar_d1 : R.string.lumen_gm_ar_d0);
            case GmModel.SND: return c.getString(v == 0 ? R.string.lumen_gm_snd_d0 : R.string.lumen_gm_snd_d1);
            case GmModel.FPS: return c.getString(R.string.lumen_gm_fps_d);
            case GmModel.CS: case GmModel.HDR: case GmModel.FS: case GmModel.TH:
                return "";  // the stock bar has no description for these
            default: return c.getString(R.string.lumen_gm_aim_d);
        }
    }

    /** The format of the picture as the chip names it, null for none. */
    static String hdr(int t) {
        switch (t) {
            case GmModel.HDR_SDR: return "SDR";
            case GmModel.HDR_HDR10: return "HDR10";
            case GmModel.HDR_DOLBY_VISION: return "Dolby Vision";
            case GmModel.HDR_HLG: return "HLG";
            case GmModel.HDR_HDR10_PLUS: return "HDR10+";
            case GmModel.HDR_VIVID: return "HDR Vivid";
            default: return null;
        }
    }
}
