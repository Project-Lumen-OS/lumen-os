// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

import static java.util.Map.entry;

import java.util.List;
import java.util.Map;

/**
 * The speech language tokens the shared settings rows write for the voice assistant.
 * Plain Java in the module, so each adapter suite checks its profile against the tokens the app really writes.
 */
public final class GeneralChoices {
    private GeneralChoices() {}

    /** The voice.language tokens, the first one is the system language, each with its speech language (BCP 47). The recogniser decides what it supports. */
    private static final List<Map.Entry<String, String>> VOICES = List.of(entry("system", ""), entry("ru", "ru-RU"), entry("en", "en-US"), entry("uk", "uk-UA"),
            entry("kk", "kk-KZ"), entry("de", "de-DE"), entry("fr", "fr-FR"), entry("es", "es-ES"), entry("it", "it-IT"), entry("pt", "pt-BR"), entry("pl", "pl-PL"),
            entry("tr", "tr-TR"), entry("zh", "zh-CN"), entry("ja", "ja-JP"), entry("ko", "ko-KR"), entry("ar", "ar-SA"));

    public static final String[] VOICE = VOICES.stream().map(Map.Entry::getKey).toArray(String[]::new);

    /** The speech language of a token, "" (the system language) for "system" and for a token that is not one. */
    public static String voiceTag(String token) {
        for (Map.Entry<String, String> v : VOICES) if (v.getKey().equals(token)) return v.getValue();
        return "";
    }

    /** The token of a stored speech language, "system" when it is unset or not one of the list. */
    public static String voiceToken(String tag) {
        for (Map.Entry<String, String> v : VOICES) if (v.getValue().equals(tag)) return v.getKey();
        return VOICE[0];
    }
}
