// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

import static com.google.common.truth.Truth.assertWithMessage;

import java.util.Arrays;
import java.util.HashSet;

import org.junit.jupiter.api.Test;

/** GeneralChoices: the language of the voice as it is stored, and back. */
final class GeneralChoicesTest {
    @Test void everyLanguageOfTheVoiceComesBack() {
        assertWithMessage("system = the system language").that(GeneralChoices.VOICE[0].equals("system") && GeneralChoices.voiceTag("system").isEmpty()).isTrue();
        assertWithMessage("voice tokens unique").that(new HashSet<>(Arrays.asList(GeneralChoices.VOICE)).size() == GeneralChoices.VOICE.length).isTrue();
        HashSet<String> tags = new HashSet<>();
        for (String t : GeneralChoices.VOICE) {
            String tag = GeneralChoices.voiceTag(t);
            assertWithMessage("one speech language per token: " + t).that(tags.add(tag)).isTrue();
            assertWithMessage("round trip " + t + " = " + tag).that(GeneralChoices.voiceToken(tag)).isEqualTo(t);
            assertWithMessage("token " + t + " is the language of " + tag).that(t.equals("system") || tag.startsWith(t + "-")).isTrue();
        }
        assertWithMessage("en-US, pt-BR").that(GeneralChoices.voiceTag("en").equals("en-US") && GeneralChoices.voiceTag("pt").equals("pt-BR")).isTrue();
    }

    @Test void whatIsUnknownIsTheSystem() {
        assertWithMessage("unknown token = system language").that(GeneralChoices.voiceTag("xx").isEmpty() && GeneralChoices.voiceTag(null).isEmpty()).isTrue();
        assertWithMessage("unknown stored language reads as system")
                .that(GeneralChoices.voiceToken("xx-XX").equals("system") && GeneralChoices.voiceToken(null).equals("system")).isTrue();
    }
}
