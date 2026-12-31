// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.signal;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * The one state of the signal against a simulated projector: what is read, when and for whom, what belongs to the signal
 * on screen, and what is not known. The clients are the panel and Lumen Core's.
 */
class SignalStateTest {
    private static final Object PANEL = "panel", CORE = "core", FEED = "feed";
    /** What Lumen Core's signal.info asks for. */
    private final Need whatCoreWants = Need.of(2_000, SignalItem.HDMI_INFO, SignalItem.HDR, SignalItem.VIDEO, SignalItem.PANEL)
            .and(4_000, SignalItem.VRR, SignalItem.ALLM, SignalItem.GAME)
            .and(10_000, SignalItem.RANGE, SignalItem.CHIP, SignalItem.SCREEN).and(60_000, SignalItem.HDMI_FORMAT).localHdr();

    private Sim sim;

    @BeforeEach
    void anInputWithAPicture() {
        sim = Sim.full().input(3840, 2160, 6000);
        sim.unit.hdrType = 0;
        sim.unit.allm = true;
        sim.unit.vrr = false;
        sim.unit.game = true;
        sim.unit.range = "auto";
        sim.report = Sim.report(2, 3840, 2160, HdmiRxInfo.RGB, 8);
    }

    private void open(PanelMode mode) { sim.state.want(PANEL, Need.panel(sim.state.items(), mode, SignalRefresh.NORMAL)); }

    private Signal now() { return sim.state.now(); }

    private String card() {
        return new SignalSheet(now(), null, sim.state.items(), SignalTest.WORDS).big;
    }

    /** A film plays in an app. */
    private void film() {
        sim.port = 0;
        sim.unit.videoRate = Rate.milli(24_000);
        sim.film = "org.example.player/1";
    }

    private Signal info() throws InterruptedException { return sim.state.follow(CORE, whatCoreWants, 1_500); }

    // ---- who asks for what

    @Test
    void withoutAClientNothingIsReadAndNothingIsKnown() {
        sim.run(60_000);
        assertThat(sim.calls).isEmpty();
        open(PanelMode.COMPACT);
        sim.run(1_000);
        assertThat(card()).isEqualTo("3840\u00d72160 @ hz|60");
        sim.state.leave(PANEL);
        assertWithMessage("a closed panel leaves no value behind").that(now().hasInput()).isFalse();
        long closed = sim.now() + 1;
        sim.run(60_000);
        assertThat(sim.read(closed)).isEmpty();
        assertThat(sim.dumps).hasSize(1);
        assertWithMessage("and no timer runs on").that(sim.idle()).isTrue();
    }

    @Test
    void aSingleQuestionNeedsNoOtherClient() throws Exception {
        sim.waits = 100;
        Signal s = sim.state.read(Need.of(1_000, SignalItem.HDMI_INFO, SignalItem.SCREEN), 1_500);
        assertThat(s.width).isEqualTo(3840);
        assertThat(s.screenRate.centi()).isEqualTo(6000);
        sim.port = 0;
        sim.unit.panelRate = Rate.wholeHz(119);
        s = sim.state.read(Need.of(1_000, SignalItem.HDMI_INFO, SignalItem.PANEL), 1_500);
        assertThat(s.port).isEqualTo(0);
        assertWithMessage("what only the apps have").that(s.panelRate.milli).isEqualTo(119_000);
        assertThat(s.width).isEqualTo(0);
    }

    @Test
    void theStateRestsSoonAfterASingleQuestion() {
        sim.state.ask(Need.of(1_000, SignalItem.HDR), 1_500, s -> {});
        sim.run(SignalState.KEEP_MS - 1);
        assertThat(sim.idle()).isFalse();
        sim.run(1);
        assertThat(sim.idle()).isTrue();
        assertThat(now().port).isEqualTo(0);
    }

    @Test
    void aClientThatDoesNotComeBackEndsWithItsLease() {
        sim.waits = 0;
        sim.unit.hdrType = 1;
        sim.state.lease(FEED, Need.of(2_000, SignalItem.HDR));
        sim.run(SignalState.LEASE_MS - 1);
        assertThat(now().vendorHdr).isEqualTo(1);
        sim.run(1);
        assertThat(now().vendorHdr).isNull();
        assertThat(sim.idle()).isTrue();
    }

    @Test
    void anAnswerAfterTheLastClientLeftIsForNobody() {
        sim.halMs = 700;
        sim.state.want(CORE, Need.of(2_000, SignalItem.GAME));
        sim.run(100);
        sim.state.leave(CORE);
        sim.run(5_000);
        sim.hangs = true;
        open(PanelMode.DETAIL);
        assertWithMessage("the panel opens later, the vendor has not answered it yet").that(now().game).isNull();
    }

    /** Lumen Core finds the state that the panel of this process runs. */
    @Test
    void oneStateForTheProcess() {
        SignalState.run(sim.state);
        try {
            assertThat(SignalState.running()).isSameInstanceAs(sim.state);
        } finally {
            SignalState.run(null);
        }
    }

    @Test
    void aNewSignalIsNamedFirstAndInOneTask() {
        open(PanelMode.DETAIL);
        sim.run(20);
        assertThat(sim.read(0)).containsExactly(SignalItem.HDMI_INFO, SignalItem.HDR).inOrder();
        assertThat(sim.calls.get(0).task).isEqualTo(sim.calls.get(1).task);
        assertThat(now().hdrType()).isEqualTo(0);
        sim.run(2_100);
        assertWithMessage("then what a console switches").that(sim.read(0).subList(2, 5))
                .containsExactly(SignalItem.VRR, SignalItem.ALLM, SignalItem.GAME).inOrder();
    }

    /** D8: the card, the full panel, a module every second and the frames feed cost two calls a second together. */
    @Test
    void allClientsShareTheBudget() throws Exception {
        sim.waits = 200;
        open(PanelMode.DETAIL);
        info();
        long from = sim.now() + 10_000;                        // the first full answer is paid for by then
        for (int s = 0; s < 70; s++) {
            info();
            if (s % 2 == 0) sim.state.lease(FEED, Need.of(2_000, SignalItem.HDR).localHdr());
            sim.run(600);
        }
        long to = sim.now();
        for (long t = from; t + 1_000 <= to; t += 100) {
            int n = 0;
            for (Sim.Call c : sim.calls) if (c.at >= t && c.at < t + 1_000) n++;
            assertWithMessage("calls in the second from %s", t).that(n).isAtMost(SignalBudget.MAX_PER_SECOND);
        }
        assertWithMessage("a module that asks every second starts no read of its own")
                .that(sim.cost(from)).isAtMost((int) ((to - from) / 1_000 + 1) * SignalBudget.MAX_PER_SECOND);
        assertThat(sim.read(from)).contains(SignalItem.GAME);
    }

    @Test
    void aSingleQuestionIsAnsweredWholeAtOnce() throws Exception {
        sim.waits = 100;
        long asked = sim.now();
        Signal s = info();
        assertThat(List.of(s.port, s.width, s.rate.centi(), s.allm, s.game, s.range)).containsExactly(1, 3840, 6000, true, true, "auto")
                .inOrder();
        assertThat(s.screenRate.centi()).isEqualTo(6000);
        assertWithMessage("in one task").that(sim.calls.get(0).task).isEqualTo(sim.calls.get(sim.calls.size() - 1).task);
        int first = sim.calls.size();
        sim.run(SignalState.LEASE_MS + 1_000);
        long gone = sim.now() + 1;
        sim.run(60_000);
        assertWithMessage("who does not come back is no client any more").that(sim.read(gone)).isEmpty();
        assertThat(sim.asks.size()).isEqualTo(1);
        assertThat(first).isAtLeast(7);
        assertThat(sim.calls.get(0).at).isEqualTo(asked);
        // and again half a minute later: everything is new
        sim.unit.allm = false;
        assertThat(info().allm).isFalse();
    }

    @Test
    void aFreshLookReadsAgainWhatAnotherClientReadEarlier() throws Exception {
        sim.waits = 100;
        open(PanelMode.COMPACT);
        sim.run(1_500);
        sim.unit.hdrType = 1;
        assertWithMessage("the panel reads it in its own time").that(now().vendorHdr).isEqualTo(0);
        Signal s = sim.state.read(Need.of(400, SignalItem.HDMI_INFO, SignalItem.HDR), 1_500);
        assertThat(s.vendorHdr).isEqualTo(1);
        assertWithMessage("and everybody has it now").that(now().vendorHdr).isEqualTo(1);
    }

    @Test
    void aValueAsOldAsAllowedIsNotReadAgain() {
        open(PanelMode.COMPACT);
        sim.run(sim.halMs + 400);
        int calls = sim.calls.size();
        List<Signal> got = new ArrayList<>();
        sim.state.ask(Need.of(400, SignalItem.HDMI_INFO), 1_500, got::add);
        assertThat(got).hasSize(1);
        assertThat(sim.calls).hasSize(calls);
        sim.run(1);
        sim.state.ask(Need.of(400, SignalItem.HDMI_INFO), 1_500, got::add);
        assertWithMessage("a millisecond older: asked again").that(got).hasSize(1);
        assertThat(sim.calls).hasSize(calls + 1);
    }

    @Test
    void whatNobodyWantsAnyMoreIsNotKnownAnyMore() throws Exception {
        sim.waits = 100;
        open(PanelMode.DETAIL);
        sim.unit.tempSystem = 41;
        sim.run(12_000);
        assertThat(now().tempSystem).isEqualTo(41);
        open(PanelMode.COMPACT);
        assertWithMessage("a row of the full panel ends with it").that(now().tempSystem).isNull();
        assertWithMessage("the rest stays as it is").that(card()).isEqualTo("3840\u00d72160 @ hz|60");
    }

    /** Android's own items cost the vendor nothing; they are looked at once a period, not at every step. */
    @Test
    void androidsItemsFollowTheirPeriodToo() {
        open(PanelMode.COMPACT);
        sim.run(20_000);
        assertThat(sim.looks.size()).isAtLeast(10);
        for (int k = 1; k < sim.looks.size(); k++) {
            long gap = sim.looks.get(k) - sim.looks.get(k - 1);
            assertThat(gap).isAtMost(Need.FAST_MS);
            assertThat(gap).isGreaterThan(Need.FAST_MS - SignalState.TICK_MS);
        }
        sim.screen = Rate.centi(5000, 0);
        sim.run(Need.FAST_MS);
        assertThat(now().screenRate.centi()).isEqualTo(5000);
        assertThat(now().answered(SignalItem.SCREEN)).isTrue();
        sim.refused.add(SignalItem.SCREEN);
        sim.run(Need.FAST_MS);
        assertWithMessage("a refusal is no answer").that(now().answered(SignalItem.SCREEN)).isFalse();
        assertThat(now().screenRate).isEqualTo(Rate.NONE);
    }

    @Test
    void anItemThatCameWithAnotherIsNotReadAgain() {
        sim = new Sim(Sim.rows(EnumSet.of(SignalItem.HDMI_INFO, SignalItem.CHIP_RATE), "")).input(3840, 2160, 2400);
        sim.unit.chipRate = Rate.wholeHz(24);
        sim.also.add(SignalItem.CHIP_RATE);
        sim.cost.put(SignalItem.HDMI_INFO, 3);
        open(PanelMode.COMPACT);
        sim.run(60_000);
        assertThat(sim.read(0)).doesNotContain(SignalItem.CHIP_RATE);
        assertThat(now().chipRate.milli).isEqualTo(24_000);
        assertWithMessage("three calls each").that(sim.cost(0)).isAtMost(2 * 60 + 3);
        assertWithMessage("every 2 s").that(sim.read(0).size()).isAtLeast(28);
    }

    // ---- which signal

    @Test
    void anotherInputDropsEverythingTheOldOneTold() {
        sim.unit.hdrType = 1;
        sim.unit.edid = "2.1";
        sim.unit.cec = true;
        sim.unit.pictureMode = "sport";
        open(PanelMode.DETAIL);
        sim.run(12_000);
        assertThat(now().receiver).isNotNull();
        assertThat(List.of(now().edid, now().cec, now().pictureMode)).containsExactly("2.1", true, "sport").inOrder();
        long generation = now().generation;
        sim.port = 2;
        sim.input(1920, 1080, 5994);
        sim.unit.hdrType = 0;
        sim.unit.allm = false;
        sim.halMs = 400;
        List<Signal> seen = new ArrayList<>();
        sim.state.watch(() -> seen.add(now()));
        sim.run(500);
        assertThat(seen).isNotEmpty();
        for (Signal s : seen) {
            assertThat(s.port).isEqualTo(2);
            assertWithMessage("no size, HDR kind, flag or report of HDMI 1 under HDMI 2").that(s.width).isNotEqualTo(3840);
            assertThat(s.vendorHdr).isNotEqualTo(1);
            assertThat(s.allm).isNotEqualTo(true);
            assertThat(s.receiver).isNull();
            assertWithMessage("nor its port's mode and CEC").that(s.edid).isNull();
            assertThat(s.cec).isNull();
            assertWithMessage("the projector's own setting is the same on every input").that(s.pictureMode).isEqualTo("sport");
        }
        assertThat(now().generation).isGreaterThan(generation);
        sim.run(500);
        assertThat(card()).isEqualTo("1920\u00d71080 @ hz|59,94");
    }

    @Test
    void anAnswerForTheOldSourceIsNotTakenForTheNewOne() {
        sim.halMs = 700;                                      // the vendor's thread is busy: the answer comes late
        open(PanelMode.COMPACT);
        sim.port = 2;
        sim.unit = new SignalValues();
        sim.input(1280, 720, 5000);
        for (int k = 0; k < 20; k++) {
            sim.run(100);
            assertWithMessage("HDMI 1's 2160p on HDMI 2").that(now().port == 2 && now().width == 3840).isFalse();
        }
        assertThat(now().width).isEqualTo(1280);
    }

    /** D4, D6: the vendor's event, the same port: flags and the report go, the picture stays until the new one is read. */
    @Test
    void theVendorsEventBeginsANewSignalWithoutABlink() {
        sim.unit.pictureMode = "sport";
        open(PanelMode.DETAIL);
        sim.run(12_000);
        assertThat(now().allm).isTrue();
        assertThat(now().receiver).isNotNull();
        List<String> seen = new ArrayList<>();
        sim.state.watch(() -> seen.add(card()));
        sim.input(1920, 1080, 12000);
        sim.unit.allm = null;
        sim.halMs = 200;
        sim.state.event(SignalState.EVENT_SIGNAL, "status:3");
        assertWithMessage("nothing of the new signal is read yet").that(card()).isEqualTo("3840\u00d72160 @ hz|60");
        sim.run(250);
        assertThat(seen).isNotEmpty();
        assertThat(new java.util.HashSet<>(seen)).containsExactly("1920\u00d71080 @ hz|120");
        assertWithMessage("the old source's ALLM is gone with it").that(now().allm).isNull();
        assertWithMessage("the projector's own setting is not").that(now().pictureMode).isEqualTo("sport");
        assertThat(now().receiver).isNull();
        int dumps = sim.dumps.size();
        sim.report = Sim.report(2, 1920, 1080, HdmiRxInfo.YUV444, 10);
        sim.run(2_000);
        assertThat(sim.dumps).hasSize(dumps + 1);
        assertThat(now().receiver.format).isEqualTo(HdmiRxInfo.YUV444);
    }

    @Test
    void theOldPictureIsNotHeldForLong() {
        open(PanelMode.COMPACT);
        sim.run(1_000);
        sim.hangs = true;
        sim.state.event(SignalState.EVENT_SIGNAL, "status:3");
        sim.run(400);
        sim.state.event(SignalState.EVENT_SIGNAL, "status:3");  // a source that starts twice does not hold it longer
        sim.run(SignalState.HOLD_MS - 401);
        assertThat(card()).isEqualTo("3840\u00d72160 @ hz|60");
        sim.run(1);
        assertWithMessage("a vendor that does not answer: not known").that(card()).isEqualTo("unknown");
    }

    @Test
    void whoAsksRightAfterTheEventGetsTheNewSignal() {
        open(PanelMode.COMPACT);
        sim.run(1_000);
        sim.halMs = 300;
        sim.input(1920, 1080, 5000);
        sim.state.event(SignalState.EVENT_SIGNAL, "status:3");
        List<Signal> got = new ArrayList<>();
        sim.state.ask(Need.of(1_000, SignalItem.SCREEN), 1_500, got::add);
        assertWithMessage("the old picture is only held for the eye").that(got).isEmpty();
        sim.run(300);
        assertThat(got).hasSize(1);
        assertThat(got.get(0).width).isEqualTo(1920);
    }

    /** A module's single look costs the calls of three seconds; a new signal then does not wait for them. */
    @Test
    void aNewSignalOwesNothingForTheOldOne() throws Exception {
        sim.waits = 100;
        info();
        sim.unit.allm = false;
        sim.state.event(SignalState.EVENT_SIGNAL, "status:3");
        sim.run(2_900);
        assertThat(now().allm).isFalse();
    }

    @Test
    void aReadThatWasUnderWayAtTheEventDoesNotCount() {
        open(PanelMode.COMPACT);
        sim.run(1_990);
        sim.halMs = 300;
        sim.run(20);                                          // the periodic read is out
        int task = sim.calls.get(sim.calls.size() - 1).task;
        sim.halMs = 10;
        sim.input(1920, 1080, 5000);
        sim.state.event(SignalState.EVENT_SIGNAL, "status:3");
        assertThat(sim.calls.get(sim.calls.size() - 1).task).isGreaterThan(task);
        sim.run(400);                                         // the old answer arrives last
        assertThat(card()).isEqualTo("1920\u00d71080 @ hz|50");
    }

    @Test
    void onlyAStableOrLostSignalIsANewOne() {
        open(PanelMode.COMPACT);
        sim.run(1_000);
        long g = now().generation;
        for (String s : new String[] {"status:2", "status", "", null}) sim.state.event(SignalState.EVENT_SIGNAL, s);
        sim.state.event(5, "status:3");
        sim.run(100);
        assertThat(now().generation).isEqualTo(g);
        sim.input(0, 0, 0);
        sim.state.event(SignalState.EVENT_SIGNAL, "status:1");
        sim.run(100);
        assertThat(card()).isEqualTo("no_signal");
        assertThat(now().hdrType()).isEqualTo(0);
    }

    @Test
    void anHdrEventReadsTheKindAtOnce() {
        open(PanelMode.COMPACT);
        sim.run(1_000);
        long g = now().generation;
        sim.unit.hdrType = 1;
        sim.state.event(SignalState.EVENT_HDR, "Hdrtype:1");
        sim.run(20);
        assertThat(now().vendorHdr).isEqualTo(1);
        assertWithMessage("the same signal").that(now().generation).isEqualTo(g);
    }

    /** The Play 6 hears no vendor events: another size says it as well. */
    @Test
    void anotherSizeIsAnotherSignalWithoutAnEvent() {
        open(PanelMode.DETAIL);
        sim.run(12_000);
        long g = now().generation;
        assertThat(now().allm).isTrue();
        sim.input(1920, 1080, 6000);
        sim.unit.allm = false;
        while (now().width != 1920) {
            sim.run(50);
            assertWithMessage("never the old flag beside the new size").that(now().width == 1920 && Boolean.TRUE.equals(now().allm))
                    .isFalse();
        }
        assertThat(now().generation).isGreaterThan(g);
        assertThat(now().receiver).isNull();
        sim.run(3_000);
        assertThat(now().allm).isFalse();
    }

    @Test
    void anotherSizeDropsWhatTheOldSourceTold() {
        sim.unit.pictureMode = "sport";
        sim.state.want(CORE, Need.of(2_000, SignalItem.HDMI_INFO).and(Need.ONCE, SignalItem.ALLM, SignalItem.PICTURE_MODE));
        sim.run(3_000);
        assertThat(now().allm).isTrue();
        sim.input(1920, 1080, 6000);
        sim.unit.allm = false;
        while (now().width != 1920) sim.run(sim.halMs);
        assertWithMessage("gone at the same moment").that(now().allm).isNull();
        assertWithMessage("the projector's own setting stays").that(now().pictureMode).isEqualTo("sport");
        sim.run(2_000);
        assertThat(now().allm).isFalse();
    }

    /** The log tells a tester which pictures there were, one line for each. */
    @Test
    void theLogHasOneLineForEachPicture() {
        open(PanelMode.COMPACT);
        sim.run(10_000);
        assertThat(sim.log).containsExactly("HDMI 1: 3840x2160 60 Hz, signal 1");
        sim.input(1920, 1080, 12000);
        sim.state.event(SignalState.EVENT_SIGNAL, "status:3");
        sim.run(10_000);
        assertThat(sim.log).containsExactly("HDMI 1: 3840x2160 60 Hz, signal 1", "HDMI 1: 1920x1080 120 Hz, signal 2").inOrder();
    }

    /** A timing that lacks its width, its height or its rate is no picture, and no reason to ask the receiver. */
    @Test
    void halfATimingIsNoPicture() {
        int[][] halves = {{0, 2160, 6000}, {3840, 0, 6000}, {3840, 2160, 0}};
        for (int[] h : halves) {
            sim = Sim.full().input(h[0], h[1], h[2]);
            open(PanelMode.COMPACT);
            sim.run(3_000);
            assertThat(now().hasInput()).isFalse();
            assertThat(sim.asks).isEmpty();
        }
    }

    @Test
    void theScreenGoesOff() {
        open(PanelMode.COMPACT);
        sim.run(1_000);
        sim.hangs = true;
        sim.state.screenOff();
        assertThat(now().hasInput()).isFalse();
        assertThat(now().receiver).isNull();
    }

    @Test
    void theScreenGoesOffDuringAFilm() {
        film();
        open(PanelMode.COMPACT);
        for (int k = 0; k < 100 && !now().videoRate.known(); k++) sim.run(100);
        assertThat(now().videoRate.milli).isEqualTo(24_000);
        sim.state.screenOff();
        assertThat(now().videoRate).isEqualTo(Rate.NONE);
    }

    // ---- the rates

    /** A new rate waits for a second read that agrees, but not for a whole period of the card. */
    @Test
    void aNewRateAtTheSameSizeIsConfirmedSoon() {
        sim.state.want(CORE, Need.of(Need.FAST_MS, SignalItem.HDMI_INFO));
        sim.run(5_000);
        sim.input(3840, 2160, 5000);
        while (now().measuredRate.centi() != 5000) sim.run(sim.halMs);
        assertWithMessage("one read is no proof").that(card()).isEqualTo("3840\u00d72160 @ hz|60");
        sim.run(SteadyRate.CONFIRM_MS + SignalState.TICK_MS);
        assertThat(card()).isEqualTo("3840\u00d72160 @ hz|50");
    }

    /** D3: what a source sends at a rate, as the two vendors read it, is one rate for everybody. */
    @Test
    void theNominalRateOnBothVendors() throws Exception {
        sim.waits = 100;
        // {source, read of the gmpf families (cut to 0.1 Hz), read of the MT9681 projectors (rounded), its chip read}
        int[][] rates = {{2397, 2390, 2400, 23}, {2400, 2400, 2400, 24}, {5994, 5990, 5990, 59}, {6000, 6000, 6000, 60},
                {2997, 2990, 3000, 29}, {5000, 5000, 5000, 50}, {11988, 11980, 11990, 119}, {12000, 12000, 12000, 120}};
        for (int[] r : rates) {
            sim.input(3840, 2160, r[1]);
            assertWithMessage("gmpf reads %s", r[1]).that(info().rate.centi()).isEqualTo(r[0]);
            sim.run(20_000);
            sim.unit.rate = Rate.centi(r[2], Rate.TENTH_HZ).narrowed(Rate.wholeHz(r[3]));
            assertWithMessage("X50 reads %s with %s on the chip", r[2], r[3]).that(info().rate.centi()).isEqualTo(r[0]);
            sim.run(20_000);
        }
    }

    /** D2: over the apps the timing call answers in mHz: it is never read there, the film has its own field. */
    @Test
    void aFilmsRateNeverLooksLikeAnInputs() throws Exception {
        sim.waits = 100;
        sim.port = 0;
        sim.input(3840, 2160, 24000);                         // what the call would say: "240 Hz"
        sim.unit.videoRate = Rate.milli(24000);
        sim.unit.panelRate = Rate.wholeHz(119);
        sim.unit.hdrType = 1;
        sim.film = "org.example.player/1";
        Signal s = info();
        assertThat(s.port).isEqualTo(0);
        assertThat(s.width).isEqualTo(0);
        assertThat(s.rate).isEqualTo(Rate.NONE);
        assertWithMessage("one read is no proof").that(s.videoRate).isEqualTo(Rate.NONE);
        assertThat(s.panelRate.milli).isEqualTo(119_000);
        assertWithMessage("a local film's HDR kind").that(s.hdrType()).isEqualTo(1);
        for (int k = 0; k < 3; k++) {
            sim.run(900);
            s = info();
        }
        assertThat(s.videoRate.milli).isEqualTo(24_000);
        assertThat(sim.read(0)).containsNoneOf(SignalItem.HDMI_INFO, SignalItem.ALLM, SignalItem.VRR, SignalItem.RANGE);
        assertThat(sim.asks).isEmpty();
        sim.state.event(SignalState.EVENT_SIGNAL, "status:3"); // some input behind the film
        assertThat(info().videoRate.milli).isEqualTo(24_000);
        // the film is paused, then an input comes on screen
        sim.film = null;
        sim.run(600);
        assertThat(info().videoRate).isEqualTo(Rate.NONE);
        sim.port = 1;
        sim.input(3840, 2160, 5994);
        s = info();
        assertThat(s.rate.centi()).isEqualTo(5994);
        assertThat(s.panelRate).isEqualTo(Rate.NONE);
    }

    @Test
    void foldingThePanelKeepsTheFilmsRate() {
        film();
        sim.unit.tempSystem = 41;
        open(PanelMode.DETAIL);
        sim.run(12_000);
        for (int k = 0; k < 100 && !now().videoRate.known(); k++) sim.run(100);
        assertThat(now().videoRate.milli).isEqualTo(24_000);
        assertThat(now().tempSystem).isEqualTo(41);
        open(PanelMode.COMPACT);
        assertThat(now().tempSystem).isNull();
        assertThat(now().videoRate.milli).isEqualTo(24_000);
    }

    @Test
    void thePanelNamesNoHdrKindOverTheApps() {
        sim.port = 0;
        open(PanelMode.DETAIL);
        sim.run(20_000);
        assertThat(sim.read(0)).doesNotContain(SignalItem.HDR);
        assertThat(sim.asks).isEmpty();
    }

    @Test
    void thePanelTimingIsForgottenWhenItIsNotReadAnyMore() {
        sim.port = 0;
        sim.unit.panelRate = Rate.wholeHz(119);
        open(PanelMode.COMPACT);
        sim.run(3_000);
        assertThat(now().panelRate.milli).isEqualTo(119_000);
        sim.hangs = true;
        sim.run(SignalState.PANEL_MS + 3_000);
        assertThat(now().panelRate).isEqualTo(Rate.NONE);
    }

    @Test
    void aPanelTimingLivesFiveSeconds() {
        sim.port = 0;
        sim.unit.panelRate = Rate.wholeHz(119);
        Need panel = Need.of(2_000, SignalItem.PANEL);
        sim.state.want(CORE, panel);
        sim.run(sim.halMs);
        sim.hangs = true;
        sim.run(SignalState.PANEL_MS);
        sim.state.want(CORE, panel);                          // somebody looks at this very moment
        assertThat(now().panelRate.milli).isEqualTo(119_000);
        sim.run(1);
        sim.state.want(CORE, panel);
        assertThat(now().panelRate).isEqualTo(Rate.NONE);
    }

    /** D7: moving reads under VRR on the small card: "VRR", not the first rate it saw. */
    @Test
    void theSmallCardKnowsVrr() {
        sim.unit.vrr = true;
        sim.input(3840, 2160, 12000);
        open(PanelMode.COMPACT);
        int[] moving = {11300, 9700, 10700, 9100, 11600, 9400, 10800, 9300, 11200, 9500};
        for (int c : moving) {
            sim.input(3840, 2160, c);
            sim.run(1_500);
        }
        assertThat(now().vrrMoving).isTrue();
        assertThat(card()).isEqualTo("3840\u00d72160 @ VRR");
        SignalSheet s = new SignalSheet(now(), null, sim.state.items(), SignalTest.WORDS);
        assertThat(s.chips.toString()).contains("VRR");
    }

    // ---- what is not known

    /** D6: with a dead vendor service the card said the old format for ever. */
    @Test
    void aDeadVendorServiceIsUnknownNotOld() {
        open(PanelMode.COMPACT);
        sim.run(1_000);
        sim.dead = true;
        sim.run(4_000);
        assertThat(now().answered(SignalItem.HDMI_INFO)).isFalse();
        assertThat(now().rate).isEqualTo(Rate.NONE);
        assertThat(card()).isEqualTo("unknown");
        sim.dead = false;
        sim.run(4_000);
        assertThat(card()).isEqualTo("3840\u00d72160 @ hz|60");
    }

    /** Whatever was asked when the service died: no rate stays, over HDMI or of a film. */
    @Test
    void aDeadServiceTakesTheRatesWithIt() {
        sim.state.want(CORE, Need.of(60_000, SignalItem.HDMI_INFO).and(2_000, SignalItem.GAME));
        sim.run(1_500);
        assertThat(now().rate.centi()).isEqualTo(6000);
        sim.dead = true;
        long from = sim.now();
        sim.run(2_000);
        assertThat(sim.read(from)).containsExactly(SignalItem.GAME);
        assertThat(now().rate).isEqualTo(Rate.NONE);

        anInputWithAPicture();
        film();
        sim.state.want(CORE, Need.of(4_000, SignalItem.VIDEO).and(1_000, SignalItem.GAME));
        sim.run(1_100);
        assertThat(now().videoRate.milli).isEqualTo(24_000);
        sim.dead = true;
        from = sim.now();
        sim.run(1_000);
        assertThat(sim.read(from)).containsExactly(SignalItem.GAME);
        assertThat(now().videoRate).isEqualTo(Rate.NONE);
    }

    /** The panel over an app: the size out of the same answer, without a call of its own. */
    @Test
    void aFilmHasItsSizeWhateverItsRate() {
        film();
        sim.unit.videoRate = Rate.milli(59_940);
        sim.unit.videoWidth = 3840;
        sim.unit.videoHeight = 2176;
        sim.state.want(CORE, Need.of(2_000, SignalItem.VIDEO));
        sim.run(1_500);
        assertThat(now().videoSize).isEqualTo(new FilmSize(3840, 2160));
        assertThat(now().videoRate).isEqualTo(Rate.NONE);
        assertThat(sim.read(0)).containsExactly(SignalItem.VIDEO, SignalItem.VIDEO);
        sim.film = null;
        sim.run(1_000);
        assertThat(now().videoSize).isNull();
    }

    @Test
    void aRefusedReadOfTheFilmTakesItsRate() {
        film();
        sim.state.want(CORE, Need.of(2_000, SignalItem.VIDEO));
        sim.run(1_500);
        assertThat(now().videoRate.milli).isEqualTo(24_000);
        sim.refused.add(SignalItem.VIDEO);
        sim.run(2_000);
        assertThat(now().videoRate).isEqualTo(Rate.NONE);
    }

    @Test
    void afterARefusalTheOldRateIsNotShownForTheNewOne() {
        open(PanelMode.COMPACT);
        sim.run(1_000);
        sim.refused.add(SignalItem.HDMI_INFO);
        sim.run(4_000);
        assertThat(card()).isEqualTo("unknown");
        sim.refused.clear();
        sim.input(3840, 2160, 5000);
        while (!now().hasInput()) sim.run(sim.halMs);
        assertThat(card()).isEqualTo("3840\u00d72160 @ hz|50");
    }

    @Test
    void aVendorThatNeverAnswersIsAskedAgainAfterFiveSeconds() {
        sim.hangs = true;
        open(PanelMode.COMPACT);
        sim.run(SignalState.READ_MS - 1);
        assertThat(sim.calls.get(sim.calls.size() - 1).task).isEqualTo(1);
        sim.run(1);
        assertThat(sim.calls.get(sim.calls.size() - 1).task).isEqualTo(2);
    }

    @Test
    void aVendorThatHangsIsGivenUpAndItsLateAnswerDropped() {
        open(PanelMode.COMPACT);
        sim.run(1_000);
        sim.halMs = 9_000;
        sim.run(4_000);
        assertWithMessage("it was asked and does not answer yet").that(card()).isEqualTo("3840\u00d72160 @ hz|60");
        sim.run(3_000);
        assertThat(card()).isEqualTo("unknown");
        sim.halMs = 10;
        sim.input(1920, 1080, 5000);
        sim.run(20_000);
        assertThat(card()).isEqualTo("1920\u00d71080 @ hz|50");
    }

    @Test
    void oneRefusedCallHidesOneRow() {
        sim.refused.add(SignalItem.HDR);
        open(PanelMode.COMPACT);
        sim.run(1_000);
        assertThat(now().vendorHdr).isNull();
        assertThat(card()).isEqualTo("3840\u00d72160 @ hz|60");
        sim.input(0, 0, 0);
        sim.run(4_000);
        assertWithMessage("no signal is an answer").that(card()).isEqualTo("no_signal");
        sim.refused.add(SignalItem.HDMI_INFO);
        sim.run(4_000);
        assertWithMessage("a refusal is none").that(card()).isEqualTo("unknown");
    }

    @Test
    void whoWaitsIsAnsweredEvenWhenTheVendorIsNot() throws Exception {
        sim.hangs = true;
        Signal s = info();
        assertThat(s.port).isEqualTo(1);
        assertThat(s.hasInput()).isFalse();
        assertThat(s.answered(SignalItem.HDMI_INFO)).isFalse();
        sim = Sim.full();
        sim.hangs = true;
        List<Signal> got = new ArrayList<>();
        sim.state.ask(whatCoreWants, 1_000, got::add);
        sim.run(999);
        assertThat(got).isEmpty();
        sim.run(1);
        assertWithMessage("not later than asked for").that(got).hasSize(1);
    }

    // ---- the receiver

    /** D5: the panel and Core share one report, and a busy bridge takes nothing away. */
    @Test
    void oneReportForAllAndBusyHidesNothing() throws Exception {
        sim.waits = 100;
        open(PanelMode.COMPACT);
        sim.run(600);
        Signal s = info();
        assertThat(s.receiver.format).isEqualTo(HdmiRxInfo.RGB);
        assertThat(sim.state.readReceiver(2_000, 9_000).depth).isEqualTo(8);
        assertThat(sim.dumps).hasSize(1);
        for (int k = 0; k < 40; k++) {
            if (k % 3 == 0) sim.foreignDump();
            sim.run(500);
            assertWithMessage("the rows stay (%s)", k).that(now().receiver).isNotNull();
        }
        assertWithMessage("the panel still reads it").that(sim.dumps.size()).isAtLeast(3);
    }

    /** The colour space facts look twice, half a second apart. Where a report stalls the picture both looks share one. */
    @Test
    void twoLooksInARowShareOneReport() throws Exception {
        sim.waits = 500;
        Need look = Need.of(400, SignalItem.HDMI_INFO, SignalItem.HDR);
        for (int k = 0; k < 2; k++) {
            assertThat(sim.state.read(look, 1_500).width).isEqualTo(3840);
            assertThat(sim.state.readReceiver(2_000, 9_000).format).isEqualTo(HdmiRxInfo.RGB);
        }
        assertThat(sim.dumps).hasSize(1);
        sim.run(SignalState.KEEP_MS);
        assertThat(sim.idle()).isTrue();
    }

    @Test
    void aPanelOpenedAgainHasTheReceiversRowsAtOnce() {
        open(PanelMode.COMPACT);
        sim.run(2_000);
        assertThat(now().receiver).isNotNull();
        sim.state.leave(PANEL);
        sim.run(10_000);
        open(PanelMode.COMPACT);
        sim.run(sim.halMs + sim.bridgeMs);
        assertThat(now().receiver).isNotNull();
    }

    /** A game switches to HDR at the same timing: the report of the SDR picture does not stand beside the new kind. */
    @Test
    void anotherHdrKindNeedsANewReport() {
        open(PanelMode.COMPACT);
        sim.run(1_000);
        assertThat(now().receiver.format).isEqualTo(HdmiRxInfo.RGB);
        sim.unit.hdrType = 1;
        sim.report = Sim.report(2, 3840, 2160, HdmiRxInfo.YUV422, 10);
        sim.state.event(SignalState.EVENT_HDR, "Hdrtype:1");
        sim.run(20);
        assertThat(now().vendorHdr).isEqualTo(1);
        assertThat(now().receiver).isNull();
        sim.run(2_000);
        assertThat(now().receiver.format).isEqualTo(HdmiRxInfo.YUV422);
    }

    /** D4: RGB becomes YUV at the same timing, and nothing says so. */
    @Test
    void aFormatChangeAtTheSameTimingIsSeen() throws Exception {
        sim.waits = 100;
        info();
        sim.run(500);
        assertThat(info().receiver.format).isEqualTo(HdmiRxInfo.RGB);
        sim.report = Sim.report(2, 3840, 2160, HdmiRxInfo.YUV422, 10);
        for (int k = 0; k < 65; k++) {
            sim.run(900);
            info();
        }
        assertWithMessage("by a module's own reads within a minute").that(info().receiver.format).isEqualTo(HdmiRxInfo.YUV422);
        assertWithMessage("two reports in a minute, not one a second").that(sim.dumps).hasSize(2);
        sim.report = Sim.report(2, 3840, 2160, HdmiRxInfo.RGB, 12);
        open(PanelMode.COMPACT);
        sim.run(6_000);
        assertWithMessage("with the panel open within its period, for the module too").that(info().receiver.depth).isEqualTo(12);
    }

    /** D4 on the bridge: a failed answer is asked again. */
    @Test
    void aFailedReportComesLater() throws Exception {
        sim.waits = 100;
        HdmiRxInfo good = sim.report;
        sim.report = null;
        info();
        sim.run(500);
        assertThat(info().receiver).isNull();
        sim.report = good;
        for (int k = 0; k < 6; k++) {
            sim.run(900);
            info();
        }
        assertThat(info().receiver).isNotNull();
    }

    @Test
    void noReportOverTheAppsAndNoneWithoutTheModelsRow() throws Exception {
        sim.port = 0;
        assertThat(sim.state.readReceiver(1_000, 9_000)).isNull();
        assertThat(sim.asks).isEmpty();
        Sim plain = new Sim(Sim.rows(EnumSet.of(SignalItem.HDMI_INFO), ""));
        plain.report = sim.report;
        assertThat(plain.state.hasReceiver()).isFalse();
        assertThat(plain.state.readReceiver(1_000, 9_000)).isNull();
        assertThat(plain.asks).isEmpty();
    }

    /** The Z9X HB: a report stalls its picture, and whoever asks on a timer has to know. */
    @Test
    void theModelsRowSaysThatAReportIsCostly() {
        assertThat(new Sim("hdmi_info\tx\tn\nhdmi_format\tbridge costly ports=1:0\tn\n").state.costlyReceiver()).isTrue();
        assertThat(sim.state.costlyReceiver()).isFalse();
    }

    /** The 3D facts alone: no vendor call for them, and a timing larger than the picture is no other signal's. */
    @Test
    void theReceiverAloneCostsNoVendorCall() throws Exception {
        sim.report = Sim.report(2, 1920, 2205, HdmiRxInfo.RGB, 8);
        assertThat(sim.state.readReceiver(1_000, 9_000).height).isEqualTo(2205);
        assertThat(sim.calls).isEmpty();
        sim.report = Sim.report(0, 1920, 2205, HdmiRxInfo.RGB, 8);
        sim.run(3_000);
        assertWithMessage("another port's report").that(sim.state.readReceiver(1_000, 9_000)).isNull();
    }

    /** Nothing comes from the source: the receiver looks once, no vendor call is made for it, and then everything rests again. */
    @Test
    void theReceiverLooksOnceAtASilentInput() {
        sim.input(0, 0, 0);
        sim.report = null;
        sim.state.lookAtInputs();
        sim.run(SignalState.KEEP_MS - 500);
        assertWithMessage("it stays up for a client that comes right after").that(sim.idle()).isFalse();
        sim.run(20_000);
        assertThat(sim.dumps).hasSize(1);
        assertWithMessage("HDMI 1 of this model").that(sim.silent).containsExactly(2);
        assertThat(sim.calls).isEmpty();
        assertThat(sim.idle()).isTrue();
        sim.port = 0;
        sim.state.lookAtInputs();
        sim.run(20_000);
        assertWithMessage("over the apps").that(sim.dumps).hasSize(1);
        Sim plain = new Sim(Sim.rows(EnumSet.of(SignalItem.HDMI_INFO), ""));
        plain.state.lookAtInputs();
        plain.run(20_000);
        assertWithMessage("no receiver on this model").that(plain.asks).isEmpty();
    }

    // ---- the model's rows

    @Test
    void aModelReadsOnlyItsOwnRows() {
        Set<SignalItem> rows = EnumSet.of(SignalItem.HDMI_INFO, SignalItem.HDR, SignalItem.EDID);
        sim = new Sim(Sim.rows(rows, "")).input(3840, 2160, 6000);
        open(PanelMode.DETAIL);
        sim.run(30_000);
        assertThat(EnumSet.copyOf(sim.read(0))).isEqualTo(rows);
        long edid = sim.read(0).stream().filter(i -> i == SignalItem.EDID).count();
        assertWithMessage("the port's mode once per signal").that(edid).isEqualTo(1);
        sim.unit.edid = "2.1";
        sim.state.event(SignalState.EVENT_SIGNAL, "status:3");
        sim.run(2_500);
        assertWithMessage("a relink writes another EDID: read again").that(now().edid).isEqualTo("2.1");
    }
}
