// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.voice;

import android.app.Activity;
import android.content.Context;
import android.text.InputType;

import org.lumen.menu.FeatureId;
import org.lumen.menu.GeneralChoices;
import org.lumen.projector.R;
import org.lumen.projector.panel.VoiceRows;
import org.lumen.ui.LumenTheme;
import org.lumen.ui.page.Ask;
import org.lumen.ui.page.AskDialog;

import java.util.Arrays;

/**
 * The assistant's rows of the menu (All settings, General): the speech language as option tokens (lumen-menu
 * GeneralChoices), spoken answers, and the card of the optional Gemini key for the voice (Speaker). They are there
 * while the projector has a speech recogniser.
 */
final class VoiceSettings implements VoiceRows.Owner {
    private static final String ON = "on", OFF = "off";

    @Override public boolean available(Context c) { return SystemRecognizer.available(c); }

    @Override public String get(Context c, FeatureId f) {
        switch (f) {
            case VOICE_LANGUAGE: return GeneralChoices.voiceToken(Assistant.prefs(c).getString(Assistant.K_LANG, ""));
            case VOICE_SPEAK: return Speaker.speakReplies(c) ? ON : OFF;
            case VOICE_KEY: return keyValue(c);
            default: return null;
        }
    }

    @Override public boolean set(Context c, FeatureId f, String value) {
        if (f == FeatureId.VOICE_LANGUAGE && Arrays.asList(GeneralChoices.VOICE).contains(value)) {
            Assistant.setLanguage(c, GeneralChoices.voiceTag(value));
        } else if (f == FeatureId.VOICE_SPEAK && (ON.equals(value) || OFF.equals(value))) {
            Speaker.setSpeakReplies(c, ON.equals(value));
        } else {
            return false;
        }
        return value.equals(get(c, f));
    }

    @Override public boolean openKey(Context c) { return VoiceKeyActivity.open(c); }

    /** The voice key row's value: the device voice, Gemini, or why Gemini does not speak now. */
    private static String keyValue(Context c) {
        String e = Speaker.lastError();
        if (Speaker.key(c).isEmpty()) return c.getString(R.string.lumen_voice_key_off);
        if ("region".equals(e)) return c.getString(R.string.lumen_voice_key_region);
        if ("quota".equals(e)) return c.getString(R.string.lumen_voice_key_quota);
        if ("bad key".equals(e)) return c.getString(R.string.lumen_voice_key_bad);
        return c.getString(R.string.lumen_voice_key_on);
    }

    /** The key's text field; {@code done} runs when the card goes, whatever the answer. */
    static void editKey(Activity a, Runnable done) {
        Ask ask = new Ask(a, LumenTheme.palette(a));
        String now = Speaker.key(a);
        ask.form(a.getText(R.string.lumen_gemini_voice), a.getText(R.string.lumen_voice_key_hint), new Ask.Field[] {new Ask.Field(null, now, null)
                .input(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD)},
                a.getText(android.R.string.ok), a.getText(android.R.string.cancel), v -> {
                    Speaker.setKey(a, v[0]);
                    ask.hide();
                    return null;
                });
        ask.select(now.length());
        ask.whenClosed(done);
        AskDialog.show(a, ask);
    }
}
