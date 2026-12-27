// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.eyeguard;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** Whether the mask over a person can be drawn, by what the image says about the stock's drawer. */
final class NuiStateTest {
    private static NuiState of(String nui, String service, boolean booted) { return NuiState.of(nui, service, "", booted); }

    @ParameterizedTest
    @CsvSource(value = {
        "ok, running, OK", "ok, stopped, DOWN", "down, stopped, DOWN", "down, '', DOWN", "down, running, DOWN", "missing, stopped, DOWN",
        "missing, '', MISSING", "missing:/system/bin/nativeui, '', MISSING", "bad:/system/bin/nativeui, '', BAD", "bad:tar, '', BAD", "bad:allow, '', BAD",
        "target:/system/bin/nativeui, '', SETUP", "noplaceholder:/system/bin/nativeui, '', SETUP", "option:/system/bin/nativeui, '', SETUP", "mount:/system/bin/nativeui, '', SETUP",
        "a word of a later image, '', SETUP", "OK, running, SETUP", "' ok', running, SETUP"})
    void theWordOfTheImageCountsBeforeAndAfterTheStart(String nui, String service, NuiKind kind) {
        for (boolean booted : new boolean[] {false, true}) {
            NuiState s = of(nui, service, booted);
            assertThat(s.kind()).isEqualTo(kind);
            assertThat(s.unsafe()).isEqualTo(kind != NuiKind.OK);
            assertThat(s.ready()).isEqualTo(kind == NuiKind.OK);
        }
    }

    /** The drawer starts late in a boot. What is missing then is a fault only afterwards. */
    @ParameterizedTest
    @CsvSource(value = {"ok, '', NOT_RUNNING", "ok, NULL, NOT_RUNNING", "ok, restarting, NOT_RUNNING", "'', '', UNKNOWN", "NULL, NULL, UNKNOWN", "NULL, running, UNKNOWN"}, nullValues = "NULL")
    void nothingIsDecidedBeforeTheProjectorHasStarted(String nui, String service, NuiKind afterwards) {
        NuiState early = of(nui, service, false), late = of(nui, service, true);
        assertThat(early.kind()).isEqualTo(NuiKind.PENDING);
        assertThat(early.unsafe()).isFalse();
        assertThat(early.ready()).isFalse();
        assertThat(late.kind()).isEqualTo(afterwards);
        assertThat(late.unsafe()).isTrue();
    }

    /** Every RS30: the image answers the vendor itself, and this app draws the window. */
    @Test
    void aProjectorWithTheWindowOfThisAppNeedsNoDrawer() {
        for (NuiState s : new NuiState[] {NuiState.of("ok", "", "ready", true), NuiState.of("", "", "ready", false), NuiState.of("missing", "stopped", "ready", true)}) {
            assertThat(s.kind()).isEqualTo(NuiKind.CARD);
            assertThat(s.unsafe()).isFalse();
            assertThat(s.ready()).isTrue();
        }
        assertThat(NuiState.of("ok", "", "refused", true).kind()).isEqualTo(NuiKind.NOT_RUNNING);
        assertThat(NuiState.of("ok", "", null, true).kind()).isEqualTo(NuiKind.NOT_RUNNING);
    }

    /** The window for a person is there while the vendor holds its light down, never against the switch of the user, and only where this app draws it. */
    @Test
    void theWindowForAPersonFollowsTheVendor() {
        assertThat(PersonCard.wanted(Given.CARD_MODEL, "1", false)).isTrue();
        for (String word : new String[] {"0", "", null, "2"}) assertWithMessage(word).that(PersonCard.wanted(Given.CARD_MODEL, word, false)).isFalse();
        assertThat(PersonCard.wanted(Given.CARD_MODEL, "1", true)).isFalse();
        assertThat(PersonCard.wanted(Given.DRAWER, "1", false)).isFalse();
        assertThat(PersonCard.wanted(null, "1", false)).isFalse();                 // before the first look
    }

    /** The log has a line for each change, and none for the same state again. */
    @Test
    void theSameWordsAreTheSameState() {
        assertThat(of("ok", "running", true)).isEqualTo(of("ok", "running", false));
        assertThat(of("ok", "running", true).hashCode()).isEqualTo(of("ok", "running", false).hashCode());
        assertThat(of("ok", "running", true).hashCode()).isNotEqualTo(of("down", "stopped", true).hashCode());
        assertThat(of("down", "stopped", true)).isNotEqualTo(of("down", "", true));
        assertThat(of("bad:tar", "", true)).isNotEqualTo(of("bad:allow", "", true));
        assertThat(of("ok", "", true)).isNotEqualTo(of("ok", "", false));
        assertThat(of("ok", "", true).equals("ok")).isFalse();
        assertThat(of("bad:tar", "", true).toString()).isEqualTo("BAD (sys.lumen.nui=bad:tar, init.svc.nativeui=)");
    }
}
