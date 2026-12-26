// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.graphics.drawable.Drawable;
import android.view.View;

import org.lumen.projector.R;

import java.util.HashMap;
import java.util.Map;

/**
 * The icon of each element of the game menu, made when it is first drawn: a tile {@code t:<item>}, a preset {@code p:<number>}, a computer
 * {@code pc:<theme>} and a few of the cards. Each has an animation of its own (tools/gm_icons.py) that runs when the focus comes.
 */
final class GmIcons {
    private final View owner;
    private final Map<String, MenuStyle.Icon> icons = new HashMap<>();

    GmIcons(View owner) { this.owner = owner; }

    /** The picture of {@code id} as it is now, null without one. */
    Drawable get(String id) {
        MenuStyle.Icon i = icon(id);
        return i == null ? null : i.drawable();
    }

    void start(String id) {
        MenuStyle.Icon i = icon(id);
        if (i != null) i.start();
    }

    void rest(String id) {
        MenuStyle.Icon i = icons.get(id);
        if (i != null) i.rest();
    }

    boolean has(Drawable who) {
        for (MenuStyle.Icon i : icons.values()) if (i.is(who)) return true;
        return false;
    }

    void release() {
        for (MenuStyle.Icon i : icons.values()) i.release();
        icons.clear();
    }

    private MenuStyle.Icon icon(String id) {
        MenuStyle.Icon i = icons.get(id);
        if (i != null) return i;
        int res = res(id);
        if (res == 0) return null;
        i = new MenuStyle.Icon(owner, res);
        icons.put(id, i);
        return i;
    }

    private static int res(String id) {
        switch (id) {
            case "t:lat": case "p:0": case "chip:zap": return R.drawable.lumen_gm_ic_zap;
            case "t:vrr": case "t:fs": return R.drawable.lumen_gm_ic_vrr;
            case "t:hfr": return R.drawable.lumen_gm_ic_hfr;
            case "t:pic": return R.drawable.lumen_gm_ic_pic;
            case "t:cs": return R.drawable.lumen_gm_ic_sliders;
            case "t:hdr": return R.drawable.lumen_gm_ic_sr;
            case "t:dark": return R.drawable.lumen_gm_ic_dark;
            case "t:sr": return R.drawable.lumen_gm_ic_sr;
            case "t:ar": return R.drawable.lumen_gm_ic_ar;
            case "t:so": case "move": return R.drawable.lumen_gm_ic_move;
            case "t:snd": return R.drawable.lumen_gm_ic_snd;
            case "t:aim": return R.drawable.lumen_gm_ic_aim;
            case "t:fps": return R.drawable.lumen_gm_ic_fps;
            case "t:theme": return R.drawable.lumen_gm_ic_theme;
            case "p:1": return R.drawable.lumen_gm_ic_sliders;
            case "p:2": return R.drawable.lumen_gm_ic_film;
            case "info": return R.drawable.lumen_qpd_ic_info;
            case "gear": return R.drawable.lumen_gm_ic_gear;
            case "pc:" + GmModel.TH_APPLE: return R.drawable.lumen_gm_ic_apple;
            case "pc:" + GmModel.TH_WINDOWS: return R.drawable.lumen_gm_ic_windows;
            case "pc:" + GmModel.TH_COMPUTER: return R.drawable.lumen_gm_ic_laptop;
            default: return 0;
        }
    }
}
