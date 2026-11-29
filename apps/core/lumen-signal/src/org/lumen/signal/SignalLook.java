// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.signal;

import org.lumen.ui.Palette;
import org.lumen.ui.theme.Theme;

/**
 * Colours of the panel from the shared Lumen 2.0 palette (lumen-ui Palette, picked by the one theme switch
 * LumenTheme: Светлая, Тёмная, Авто): the panel colours, its texts and lines, the accent, the ok and the warning
 * colour. Pure.
 */
public final class SignalLook {
    public final boolean dark;
    public final int card, ink, mute, line, chip, chipInk, accent, onAccent, ok, warn, okBg, warnBg, key;

    private SignalLook(Palette p) {
        dark = p.dark;
        card = Palette.alpha(p.panel, Theme.Alpha.CARD_OVER_VIDEO);
        ink = p.ptext1;
        mute = p.ptext3;
        line = p.panelLine;
        chip = p.dark ? Theme.Color.WHITE_TINT_OVERLAY_SIGNAL_LOOK : p.pill;
        chipInk = p.ptext1;
        accent = p.accent;
        onAccent = p.onPfocus;
        ok = p.okPanel;
        warn = p.warn;
        okBg = Palette.alpha(ok, Theme.Alpha.TINT);
        warnBg = Palette.alpha(warn, Theme.Alpha.TINT_OVERLAY_WARN_BG);
        key = chip;
    }

    public static SignalLook of(Palette p) { return new SignalLook(p); }

    public int tone(RowTone t) { return t == RowTone.OK ? ok : t == RowTone.WARN ? warn : ink; }
}
