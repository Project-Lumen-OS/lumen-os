// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu.sound;

import java.util.Locale;

import org.lumen.projector.R;

/** Where the sound can go: the options of sound.output in menu.json, and the kinds of org.lumen.audio.OutputDevice. */
public enum Output {
    /** the projector picks one of the others */
    AUTO(R.drawable.lumen_ic_auto),
    SPEAKER(R.drawable.lumen_ic_speaker),
    OPTICAL(R.drawable.lumen_ic_auto),
    /** a soundbar on HDMI ARC or eARC */
    ARC(R.drawable.lumen_ic_soundbar),
    BT(R.drawable.lumen_ic_bluetooth),
    /** the 3.5 mm jack */
    WIRED(R.drawable.lumen_ic_headphones),
    USB(R.drawable.lumen_ic_usb);

    public final String token = name().toLowerCase(Locale.ROOT);
    public final int icon;

    Output(int icon) { this.icon = icon; }

    /** The output of a token or of a device's kind, null for neither. A device's runtime token may carry a number (bt2). */
    public static Output of(String token) {
        String plain = token == null ? null : token.toLowerCase(Locale.ROOT).replaceAll("[0-9]+$", "");
        for (Output o : values()) if (o.token.equals(plain)) return o;
        return null;
    }
}
