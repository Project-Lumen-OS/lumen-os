// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.util.Log;

import java.util.List;
import java.util.Locale;

import org.lumen.menu.FeatureId;
import org.lumen.menu.HdrFormat;
import org.lumen.menu.MenuProfile;
import org.lumen.menu.MenuState;
import org.lumen.menu.sound.SoundOutputs;
import org.lumen.projector.R;
import org.lumen.system.ScreensaverDelay;

/**
 * The words for a value, the same on a row, a tile, the bar of a remote key and in a question. A value that was read always has
 * words: a token without a label of its own is "Other", never the token. Null means that nothing was read.
 */
final class ValueText {
    private final Context app;
    private final MenuProfile profile;

    ValueText(Context app, MenuProfile profile) {
        this.app = app;
        this.profile = profile;
    }

    /** The value of the choice {@code f} in {@code st}, one of its options or not (the vendor's game picture is none). */
    CharSequence now(FeatureId f, MenuState st) {
        String v = st == null ? null : st.get(f);
        String said = st == null ? null : st.placeholder(f);      // the device's own words for a value outside the list
        return said != null && (v == null || !options(f, st).contains(v)) ? said : v == null ? null : option(f, v, st);
    }

    /** The same in the short form that fits a square tile. */
    CharSequence tile(FeatureId f, MenuState st) {
        String v = st == null ? null : st.get(f);
        int brief = v == null ? 0 : MenuLabels.tileValue(f, v);
        return brief != 0 ? app.getString(brief) : now(f, st);
    }

    /** What is on screen and the format of its signal ("HDMI 1  ·  HDR10"), null while neither was read. */
    CharSequence input(MenuState st) {
        String v = st == null ? null : st.get(FeatureId.INPUT), name = v == null ? null : st.label(FeatureId.INPUT, v);
        CharSequence format = format(st);
        if (name == null) return format.length() == 0 ? null : format;
        return format.length() == 0 ? name : name + "  \u00B7  " + format;
    }

    /** The game mode; {@code closed} on what is no HDMI input it is no mode that says anything, but that it needs one. */
    CharSequence game(MenuState st, boolean closed) {
        String v = st == null ? null : st.get(FeatureId.INPUT);
        if (closed && ModuleScreens.HOME.equals(v)) return app.getString(R.string.lumen_hdmi_only);
        return now(FeatureId.GAME_MODE, st);
    }

    /** The sound output that is chosen; none stored is the automatic choice. */
    CharSequence output(MenuState st) {
        if (st == null) return null;
        String v = st.get(FeatureId.SOUND_OUTPUT);
        return option(FeatureId.SOUND_OUTPUT, v == null || v.isEmpty() ? SoundOutputs.AUTO : v, st);
    }

    /** The label of the option {@code token}. */
    CharSequence option(FeatureId f, String token, MenuState st) {
        String own = st == null ? null : st.label(f, token);
        if (own != null) return own;
        int r = MenuLabels.option(f, token);
        if (r != 0) return app.getString(r);
        if (MenuLabels.ownLabels(f.id)) return token.toUpperCase(Locale.ROOT);
        Integer minutes = MenuLabels.times(f.id) ? ScreensaverDelay.minutes(token) : null;
        if (minutes != null) return time(minutes);
        if (token.matches("[0-9]{1,6}")) {
            int format = MenuLabels.optionFormat(f.id);
            return format == 0 ? token : app.getString(format, Integer.parseInt(token));
        }
        Log.w(MenuController.TAG, "no label for " + f + " option " + token);
        return app.getString(R.string.lumen_other);
    }

    private CharSequence time(int minutes) {
        if (minutes < 0) return app.getString(R.string.lumen_m_dream_never);
        return minutes % 60 == 0 ? app.getString(R.string.lumen_m_dream_hours, minutes / 60) : app.getString(R.string.lumen_m_dream_minutes, minutes);
    }

    /**
     * The label in a list the user picks from: the profile's factory option (MenuProfile.stockOption, a value the projector's
     * own system keeps with no row of its own) says that it is the way back to it.
     */
    CharSequence listed(FeatureId f, String token, MenuState st) {
        CharSequence l = option(f, token, st);
        return token.equals(profile.stockOption(f)) ? app.getString(R.string.lumen_m_option_factory, l) : l;
    }

    CharSequence[] options(FeatureId f, List<String> tokens, MenuState st) {
        CharSequence[] out = new CharSequence[tokens.size()];
        for (int i = 0; i < out.length; i++) out[i] = option(f, tokens.get(i), st);
        return out;
    }

    /** The options a choice lists now: the device's runtime subset, else the profile's. */
    List<String> options(FeatureId f, MenuState st) {
        return st == null || st.options(f) == null ? profile.options(f) : st.options(f);
    }

    /** The signal format, "" while the device has not read it. */
    CharSequence format(MenuState st) { return st == null ? "" : format(st.format()); }

    CharSequence format(HdrFormat f) { return f == null ? "" : named(app, f.label); }

    /** A string of the app or the module by resource name ("" when it does not exist). */
    static String named(Context c, String name) {
        int id = name == null ? 0 : c.getResources().getIdentifier(name, "string", c.getPackageName());
        if (id == 0 && name != null) Log.w(MenuController.TAG, "no string " + name);
        return id == 0 ? "" : c.getString(id);
    }
}
