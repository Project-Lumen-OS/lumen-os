// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.audio;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.lumen.audio.OutputDevice.ARC;
import static org.lumen.audio.OutputDevice.AUTO;
import static org.lumen.audio.OutputDevice.BT;
import static org.lumen.audio.OutputDevice.OPTICAL;
import static org.lumen.audio.OutputDevice.SPEAKER;
import static org.lumen.audio.OutputDevice.USB;
import static org.lumen.audio.OutputDevice.WIRED;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;

/** What the sound output rows of every projector say (OutputRules), with the states of the device logs behind the rules. */
final class OutputRulesTest {
    /** The facts of one read; a test changes what it is about. */
    private static final class Facts {
        List<OutputDevice> connected = new ArrayList<>();
        String chosen = AUTO, addr = "", routed = SPEAKER, format = OutputRules.PCM;
        boolean cecSoundbar, seen, settling, optical;
        Jack jack = Jack.SENSED;

        Facts with(String... kinds) {
            for (String k : kinds) connected.add(new OutputDevice(k, k + "-addr", k + " name", false, true));
            return this;
        }

        Facts chosen(String kind, String routed) {
            chosen = kind;
            this.routed = routed;
            return this;
        }

        OutputState state() {
            return OutputRules.state(new OutputDevice.Scan(connected, null, routed, "", cecSoundbar, null), chosen, addr, settling, seen, jack,
                    optical, format);
        }

        List<String> rows() {
            List<String> out = new ArrayList<>();
            for (OutputDevice d : state().rows) out.add(d.kind);
            return out;
        }
    }

    @Test
    void autoAndSpeakerAlways_theOthersWhileConnected() {
        assertThat(new Facts().rows()).containsExactly(AUTO, SPEAKER).inOrder();
        assertThat(new Facts().with(USB, BT, WIRED, ARC).rows()).containsExactly(AUTO, SPEAKER, ARC, BT, WIRED, USB).inOrder();
    }

    /** Android names ARC and SPDIF beside every other output, in any order. */
    @Test
    void ofARouteWithSeveralOutputsTheListenerHearsTheNearestOne() {
        String[] nearest = {BT, WIRED, USB, ARC, SPEAKER, OPTICAL};
        for (int i = 0; i < nearest.length; i++) {
            for (int j = i; j < nearest.length; j++) {
                assertWithMessage(nearest[i] + " and " + nearest[j]).that(OutputRules.heard(Arrays.asList(null, nearest[i], nearest[j]))).isEqualTo(nearest[i]);
                assertWithMessage(nearest[j] + " and " + nearest[i]).that(OutputRules.heard(Arrays.asList(nearest[j], nearest[i], null))).isEqualTo(nearest[i]);
            }
        }
        assertThat(OutputRules.heard(Arrays.asList(null, "HDMI"))).isNull();
        assertThat(OutputRules.heard(new ArrayList<>())).isNull();
    }

    @Test
    void theSoundbarStaysWhileArcIsAway() {
        // HB 2026-11-01 16:48:52: the panel read AudioManager in the gap before ARC came back and lost the soundbar
        Facts cec = new Facts(), seen = new Facts();
        cec.cecSoundbar = true;
        seen.seen = true;
        assertWithMessage("in the CEC list").that(cec.rows()).containsExactly(AUTO, SPEAKER, ARC).inOrder();
        assertWithMessage("seen since the start").that(seen.rows()).containsExactly(AUTO, SPEAKER, ARC).inOrder();
        assertThat(seen.state().row(ARC).connected).isFalse();
    }

    @Test
    void theChosenOutputKeepsItsRowAndItsDevice() {
        Facts f = new Facts().chosen(BT, SPEAKER);
        f.addr = "AA:BB";
        assertThat(f.rows()).containsExactly(AUTO, SPEAKER, BT).inOrder();
        assertThat(f.state().row(BT).addr).isEqualTo("AA:BB");
        assertThat(f.with(BT).state().row(BT).addr).isEqualTo("BT-addr");
    }

    @Test
    void theOpticalJackAlwaysAndOnlyWhereTheModelHasIt() {
        Facts f = new Facts().with(ARC);
        f.optical = true;
        assertThat(f.rows()).containsExactly(AUTO, SPEAKER, OPTICAL, ARC).inOrder();
        assertThat(new Facts().with(OPTICAL).rows()).doesNotContain(OPTICAL);
    }

    @Test
    void theHeadphoneJack() {
        Facts manual = new Facts(), none = new Facts().with(WIRED);
        manual.jack = Jack.MANUAL;
        none.jack = Jack.NONE;
        assertWithMessage("no plug sensed: always there").that(manual.rows()).contains(WIRED);
        assertWithMessage("no jack: a phantom output is no row").that(none.rows()).doesNotContain(WIRED);
        assertWithMessage("sensed: with the plug").that(new Facts().with(WIRED).rows()).contains(WIRED);
        assertWithMessage("sensed: without it").that(new Facts().rows()).doesNotContain(WIRED);
    }

    @Test
    void theMarkedRowIsWhatPlays() {
        assertWithMessage("plays there").that(new Facts().with(BT).chosen(BT, BT).state().shown).isEqualTo(BT);
        assertWithMessage("the framework refused it").that(new Facts().with(BT).chosen(BT, SPEAKER).state().shown).isEqualTo(AUTO);
        assertWithMessage("it is away").that(new Facts().chosen(BT, SPEAKER).state().shown).isEqualTo(AUTO);
        assertWithMessage("the choice stays stored").that(new Facts().chosen(BT, SPEAKER).state().chosen).isEqualTo(BT);
        assertWithMessage("an unread route says nothing").that(new Facts().with(BT).chosen(BT, null).state().shown).isEqualTo(BT);
        assertWithMessage("Auto is Auto wherever it plays").that(new Facts().with(BT).chosen(AUTO, BT).state().shown).isEqualTo(AUTO);
        Facts fresh = new Facts().chosen(ARC, SPEAKER);
        fresh.settling = true;
        assertWithMessage("the soundbar is on its way back").that(fresh.state().shown).isEqualTo(ARC);
    }

    @Test
    void theFormatOnlyWhereItMatters() {
        assertWithMessage("ARC up").that(new Facts().with(ARC).state().formatShown).isTrue();
        assertWithMessage("nothing digital").that(new Facts().with(BT).state().formatShown).isFalse();
        Facts gap = new Facts();
        gap.seen = true;
        assertWithMessage("Auto while ARC is away").that(gap.state().formatShown).isFalse();
        assertWithMessage("the soundbar chosen while ARC is away").that(gap.chosen(ARC, SPEAKER).state().formatShown).isTrue();
        Facts optical = new Facts().chosen(OPTICAL, OPTICAL);
        optical.optical = true;
        assertWithMessage("the optical jack chosen").that(optical.state().formatShown).isTrue();
    }

    @Test
    void bothSpellingsOfTheStoredFormat() {
        for (String[] s : new String[][] {{"PCM", "pcm"}, {"PASSTHROUGH", "bypass"}, {"AUTO", "auto"}, {"pcm", "pcm"}, {"bypass", "bypass"}, {"auto", "auto"}}) {
            assertWithMessage(s[0]).that(OutputRules.format(s[0])).isEqualTo(s[1]);
        }
        assertThat(OutputRules.format(null)).isNull();
        assertThat(OutputRules.format("dts")).isNull();
    }

    @Test
    void aStoredChoiceThisProjectorDoesNotHaveIsAuto() {
        for (String k : Arrays.asList(null, "", "HDMI")) assertThat(OutputRules.kind(k, Jack.SENSED, true)).isEqualTo(AUTO);
        assertThat(OutputRules.kind(OPTICAL, Jack.SENSED, true)).isEqualTo(OPTICAL);
        assertThat(OutputRules.kind(OPTICAL, Jack.SENSED, false)).isEqualTo(AUTO);
        assertThat(OutputRules.kind(WIRED, Jack.MANUAL, false)).isEqualTo(WIRED);
        assertThat(OutputRules.kind(WIRED, Jack.NONE, false)).isEqualTo(AUTO);
    }
}
