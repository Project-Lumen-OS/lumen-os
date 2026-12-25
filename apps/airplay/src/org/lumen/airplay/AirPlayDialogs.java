/*
 * What the casting screen asks: the projector's name, the fixed code and the licence texts, each on the shared question
 * card (lumen-ui Ask). The choice rows (code mode, quality, delay) are rows of the casting screen itself.
 *
 * Copyright (C) 2026 Z9X project
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package org.lumen.airplay;

import android.app.Activity;
import android.content.SharedPreferences;
import android.text.InputType;

import org.lumen.ui.LumenTheme;
import org.lumen.ui.page.Ask;
import org.lumen.ui.page.AskDialog;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.function.Consumer;

final class AirPlayDialogs {
    private final Activity a;
    private final SharedPreferences prefs;
    /** Saves an edit and lets the receiver pick it up (the screen's own refresh follows). */
    private final Consumer<SharedPreferences.Editor> changed;

    AirPlayDialogs(Activity a, Consumer<SharedPreferences.Editor> changed) {
        this.a = a;
        this.prefs = Prefs.get(a);
        this.changed = changed;
    }

    private Ask card() {
        return new Ask(a, LumenTheme.palette(a));
    }

    void editName(Consumer<String> typed) {
        Ask ask = card();
        String now = Prefs.name(a);
        ask.form(a.getText(R.string.set_name), null, new Ask.Field[] {new Ask.Field(null, now, null)
                .input(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS)},
                a.getText(android.R.string.ok), a.getText(android.R.string.cancel), v -> {
                    ask.hide();
                    typed.accept(Prefs.sanitizeName(v[0]));
                    return null;
                });
        ask.select(now.length());
        AskDialog.show(a, ask);
    }

    void editFixedPin(boolean selectMode) {
        Ask ask = card();
        String cur = prefs.getString(Prefs.FIXED_PIN, "");
        ask.form(a.getText(R.string.access_fixed), null, new Ask.Field[] {new Ask.Field(null, Prefs.validPin(cur) ? cur : "",
                a.getText(R.string.fixed_pin_hint)).input(InputType.TYPE_CLASS_NUMBER).max(4)},
                a.getText(android.R.string.ok), a.getText(android.R.string.cancel), v -> {
                    String p = v[0].trim();
                    if (!Prefs.validPin(p)) return a.getString(R.string.fixed_pin_invalid);
                    SharedPreferences.Editor e = prefs.edit().putString(Prefs.FIXED_PIN, p);
                    if (selectMode) e.putInt(Prefs.PIN_MODE, NativeBridge.PIN_FIXED);
                    ask.hide();
                    changed.accept(e);
                    return null;
                });
        AskDialog.show(a, ask);
    }

    void showLicences() {
        String[] names;
        try {
            names = a.getAssets().list("licenses");
        } catch (Exception e) {
            names = null;
        }
        if (names == null || names.length == 0) return;
        Arrays.sort(names);
        final String[] files = names;
        Ask ask = card();
        ask.choose(a.getText(R.string.set_licenses), files, a.getText(R.string.lumen_close), n -> showText(files[n], readAsset("licenses/" + files[n])));
        AskDialog.show(a, ask);
    }

    private void showText(String title, String body) {
        Ask ask = card();
        ask.read(title, body, true, a.getText(R.string.lumen_close));
        AskDialog.show(a, ask);
    }

    private String readAsset(String path) {
        try (InputStream in = a.getAssets().open(path)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return out.toString(StandardCharsets.UTF_8.name());
        } catch (Exception e) {
            return String.valueOf(e);
        }
    }
}
