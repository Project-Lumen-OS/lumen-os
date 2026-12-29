// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.remote;

import static com.google.common.truth.Truth.assertThat;

import org.junit.jupiter.api.Test;

/** Was a bonded remote reset, is an address left alone, is the remote lost. */
final class RemoteRulesTest {
    private static final String A = "F4:22:7A:00:00:01", B = "F4:22:7A:00:00:02";
    private static final long MINUTE = 60_000;

    // ------------------------------------------------------------------ SilentLinks
    @Test void twoSilentLinksInARowSayThatTheKeysAreThoseOfAnotherSystem() {
        SilentLinks l = new SilentLinks();
        assertThat(l.dead(A, false)).isFalse();
        assertThat(l.dead(A, true)).isFalse();
        assertThat(l.dead(A, false)).isFalse();
        assertThat(l.dead(B, false)).isFalse();
        assertThat(l.dead(A, false)).isFalse();
        assertThat(l.dead(A, false)).isTrue();
        l.forget();
        assertThat(l.dead(A, false)).isFalse();
        assertThat(l.dead(A, false)).isTrue();
    }

    // ------------------------------------------------------------------ RepairCandidate
    /** The pairing advertisement of the stock: a link that comes and breaks is no sign of a waking remote. */
    @Test void aMarkedOneIsPairedThoughItsLinksCome() {
        RepairCandidate c = new RepairCandidate(A, 10_000, true, false);
        c.linked();
        c.seen(12_500);
        assertThat(c.waking(13_000, false)).isNotNull();
        assertThat(c.certain()).isFalse();
        c.marked();
        assertThat(c.waking(13_000, false)).isNull();
        assertThat(c.certain()).isTrue();
        assertThat(c.waking(20_000, false)).isNotNull();                  // it has stopped
    }

    @Test void aRemoteThatKeepsAdvertisingWasReset() {
        RepairCandidate c = new RepairCandidate(A, 10_000, true, false);
        assertThat(c.confirmMs).isEqualTo(3_000);
        for (long t = 10_100; t <= 12_900; t += 100) c.seen(t);
        assertThat(c.waking(13_000, false)).isNull();
        assertThat(c.seenForMs()).isEqualTo(2_900);
    }

    @Test void aRemoteThatStopsWasOnlyWaking() {
        RepairCandidate c = new RepairCandidate(A, 10_000, true, false);
        c.seen(11_400);
        assertThat(c.waking(13_000, false)).contains("stopped advertising");
        c.seen(11_500);
        assertThat(c.waking(13_000, false)).isNull();
        assertThat(c.waking(13_001, false)).contains("within 3 s");
    }

    /** Its name is the only sign that its keys are held, so it has to say it for longer. */
    @Test void aNameAloneTakesLonger() {
        RepairCandidate c = new RepairCandidate(A, 10_000, true, true);
        assertThat(c.confirmMs).isEqualTo(6_000);
        c.marked();
        c.seen(14_400);
        assertThat(c.waking(16_000, false)).contains("within 6 s");
        c.seen(14_500);
        assertThat(c.waking(16_000, false)).isNull();
        assertThat(c.waking(16_000 + c.settleMs(), false)).contains("stopped advertising");    // the link came up at the last moment
        assertThat(new RepairCandidate(A, 10_000, false, true).confirmMs).isEqualTo(11_000);
    }

    /** With a slow scan the adverts come seconds apart. */
    @Test void aSlowScanTakesLonger() {
        RepairCandidate c = new RepairCandidate(A, 10_000, false, false);
        assertThat(c.confirmMs).isEqualTo(11_000);
        c.seen(14_000);
        assertThat(c.waking(21_000, false)).isNotNull();
        c.seen(16_000);
        assertThat(c.waking(21_000, false)).isNull();
    }

    /** The user holds Back and Home while the old link comes and goes: that is no waking remote. */
    @Test void aLinkCountsUnlessTheUserAsked() {
        RepairCandidate c = new RepairCandidate(A, 10_000, true, false);
        c.seen(12_900);
        c.linked();
        assertThat(c.waking(13_000, false)).contains("ACL connected");
        assertThat(c.waking(13_000, true)).isNull();
    }

    // ------------------------------------------------------------------ BondPause
    @Test void threeFailuresAreAPause() {
        BondPause p = new BondPause();
        assertThat(p.failed(A, 1_000)).isFalse();
        assertThat(p.failed(A, 2_000)).isFalse();
        assertThat(p.failed(B, 2_500)).isFalse();
        assertThat(p.pauses(A, 2_500)).isFalse();
        assertThat(p.failed(A, 3_000)).isTrue();
        assertThat(p.pauses(A, 3_000 + 10 * MINUTE - 1)).isTrue();
        assertThat(p.pauses(B, 3_000)).isFalse();
        assertThat(p.pauses(A, 3_000 + 10 * MINUTE)).isFalse();
        assertThat(p.failed(A, 20 * MINUTE)).isFalse();         // it counts from the start again
    }

    @Test void aBondEndsTheCountAndIsLeftAloneForAMinute() {
        BondPause p = new BondPause();
        p.failed(A, 1_000);
        p.failed(A, 2_000);
        p.bonded(A, 3_000);
        assertThat(p.pauses(A, 62_999)).isTrue();
        assertThat(p.pauses(A, 63_000)).isFalse();
        assertThat(p.failed(A, 64_000)).isFalse();
        p.bonded(B, 64_000);
        p.clear();
        assertThat(p.pauses(B, 64_001)).isFalse();
    }

    // ------------------------------------------------------------------ LostRemote
    @Test void aBondedRemoteIsLostAMinuteAfterTheWake() {
        LostRemote l = new LostRemote();
        l.woke(5_000);
        assertThat(l.look(25_000, true, false)).isEqualTo(40_000);
        assertThat(l.look(65_000, true, false)).isEqualTo(LostRemote.LOST);
        assertThat(l.sinceWake(65_000)).isEqualTo(60_000);
        assertThat(l.look(6_000, false, false)).isEqualTo(LostRemote.LOST);      // no bond left: at once
    }

    @Test void aRemoteThatWasUsedMaySleep() {
        LostRemote l = new LostRemote();
        l.woke(5_000);
        l.back();
        assertThat(l.look(500_000, true, false)).isEqualTo(LostRemote.FINE);
        assertThat(l.look(500_000, false, false)).isEqualTo(LostRemote.LOST);
        l.woke(600_000);
        assertThat(l.look(660_000, true, false)).isEqualTo(LostRemote.LOST);
    }

    /** Its link stays up, but Android shows no input device that is known: it is back after half a minute, and nobody looks on. */
    @Test void aLinkWithoutKeysIsBackInTheEnd() {
        LostRemote l = new LostRemote();
        l.woke(5_000);
        for (int i = 0; i < 6; i++) assertThat(l.look(65_000 + i * 5_000, true, true)).isEqualTo(5_000);
        assertThat(l.look(95_000, true, true)).isEqualTo(LostRemote.FINE);
        assertThat(l.look(300_000, true, false)).isEqualTo(LostRemote.FINE);
    }

    @Test void theLooksAtALinkBeginAnewWhenItWasGone() {
        LostRemote l = new LostRemote();
        l.woke(5_000);
        for (int i = 0; i < 6; i++) l.look(10_000, true, true);
        assertThat(l.look(12_000, true, false)).isEqualTo(53_000);
        assertThat(l.look(13_000, true, true)).isEqualTo(5_000);
    }

    @Test void nobodyIsAskedTwiceInAWakeButForANewReason() {
        LostRemote l = new LostRemote();
        l.woke(5_000);
        assertThat(l.settled()).isFalse();
        l.settle();
        assertThat(l.settled()).isTrue();
        l.unbonded();
        assertThat(l.settled()).isFalse();
        l.settle();
        l.woke(9_000);
        assertThat(l.settled()).isFalse();
    }

    @Test void notNowCountsLongerEachTime() {
        assertThat(LostRemote.snoozeMs(1)).isEqualTo(30 * MINUTE);
        assertThat(LostRemote.snoozeMs(2)).isEqualTo(4 * 60 * MINUTE);
        assertThat(LostRemote.snoozeMs(3)).isEqualTo(24 * 60 * MINUTE);
        assertThat(LostRemote.snoozeMs(7)).isEqualTo(24 * 60 * MINUTE);
        assertThat(LostRemote.quiet(0, 0, 1_000)).isFalse();
        assertThat(LostRemote.quiet(1, 2_000, 1_999)).isTrue();
        assertThat(LostRemote.quiet(1, 2_000, 2_000)).isFalse();
        assertThat(LostRemote.quiet(3, 0, 1_000)).isTrue();
    }
}
