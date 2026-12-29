// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.signal;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import org.junit.jupiter.api.Test;

/** When the HDMI receiver is asked, by whom, and which of its answers may be shown. */
class ReceiverReportTest {
    private static final String RGB = HdmiRxInfo.RGB, YUV = HdmiRxInfo.YUV422;
    private static final String KEY = "1:7:3840x2160p@60000/0", HDR = "1:7:3840x2160p@60000/1";
    private static final long NORMAL = SignalRefresh.NORMAL.periodMs, FAST = SignalRefresh.FAST.periodMs;

    /** The bridge under the test's hand: the open question waits until the test answers it. */
    private static final class Bench implements ReceiverReport.Bridge {
        long now;
        final List<Long> asked = new ArrayList<>();
        final List<Integer> looks = new ArrayList<>();
        Consumer<ReceiverReport.Answer> open;
        int changes;
        final ReceiverReport r = new ReceiverReport(this, () -> now);

        @Override public void ask(int silent, Consumer<ReceiverReport.Answer> cb) {
            asked.add(now);
            looks.add(silent);
            open = cb;
        }

        /** One look of the state at {@code at}; true when it sent a question. */
        boolean step(long every, long at) {
            now = at;
            int n = asked.size();
            r.step(every, () -> changes++);
            return asked.size() > n;
        }

        void answer(HdmiRxInfo i) { open.accept(ReceiverReport.Answer.of(i)); }

        void busy() { open.accept(ReceiverReport.Answer.BUSY); }

        String shown() {
            HdmiRxInfo i = r.shown(3840, 2160);
            return i == null ? null : i.format;
        }
    }

    private static HdmiRxInfo info(int port, String format) { return Sim.report(port, 3840, 2160, format, 12); }

    /** {@code key} on MStar port 2, asked at once and answered RGB. */
    private static Bench open(long every) {
        Bench b = new Bench();
        b.r.signal(KEY, 2);
        assertWithMessage("nobody asked before: at once").that(b.step(every, 0)).isTrue();
        b.answer(info(2, RGB));
        return b;
    }

    @Test
    void theOpenPanelFollowsAFormatChangeAtTheSameTiming() {
        Bench b = new Bench();
        assertWithMessage("no signal yet").that(b.step(NORMAL, 0)).isFalse();
        b.r.signal(KEY, 2);
        assertThat(b.step(NORMAL, 0)).isTrue();
        assertWithMessage("one question at a time").that(b.step(NORMAL, 1_500)).isFalse();
        b.answer(info(2, RGB));
        assertThat(b.shown()).isEqualTo(RGB);
        assertThat(b.changes).isEqualTo(1);
        // the console switches RGB -> YUV 4:2:2 at the same timing: no event, no new signal
        assertWithMessage("Normal: not before 5 s").that(b.step(NORMAL, 4_999)).isFalse();
        assertThat(b.step(NORMAL, 5_000)).isTrue();
        assertWithMessage("the known report stays while it is asked").that(b.shown()).isEqualTo(RGB);
        b.answer(info(2, YUV));
        assertThat(b.shown()).isEqualTo(YUV);
        assertWithMessage("Fast: not before 1 s").that(b.step(FAST, 5_999)).isFalse();
        assertThat(b.step(FAST, 6_000)).isTrue();
    }

    @Test
    void nobodyWantsItNobodyAsks() {
        Bench b = new Bench();
        b.r.signal(KEY, 2);
        for (long t = 0; t <= 60_000; t += 100) assertThat(b.step(Need.NEVER, t)).isFalse();
    }

    @Test
    void anotherSignalDropsTheReportAndWaitsUntilItIsStable() {
        Bench b = open(NORMAL);
        assertThat(b.step(NORMAL, 5_000)).isTrue();
        b.now = 5_100;
        b.r.signal(HDR, 2);
        assertWithMessage("the old report is gone at once").that(b.shown()).isNull();
        b.answer(info(2, RGB));
        assertWithMessage("an answer to the old signal's question").that(b.shown()).isNull();
        assertWithMessage("not before 1 s of a stable new signal").that(b.step(NORMAL, 6_099)).isFalse();
        assertThat(b.step(NORMAL, 6_100)).isTrue();
        b.answer(info(2, YUV));
        assertThat(b.shown()).isEqualTo(YUV);
        b.r.signal(null, -1);
        assertWithMessage("the apps on screen").that(b.step(NORMAL, 40_000)).isFalse();
        assertThat(b.shown()).isNull();
    }

    @Test
    void onlyAReportOfThisPortAndThisSizeShows() {
        Bench b = open(NORMAL);
        long t = 5_000;
        assertThat(b.step(NORMAL, t)).isTrue();
        b.answer(null);
        assertWithMessage("no answer").that(b.shown()).isNull();
        assertThat(b.step(NORMAL, t += 5_000)).isTrue();
        b.answer(info(0, RGB));
        assertWithMessage("another port's report").that(b.shown()).isNull();
        assertThat(b.step(NORMAL, t += 5_000)).isTrue();
        b.answer(Sim.report(2, 1920, 1080, RGB, 12));
        assertWithMessage("another size").that(b.shown()).isNull();
        assertThat(b.step(NORMAL, t += 5_000)).isTrue();
        HdmiRxInfo nothing = new HdmiRxInfo();
        nothing.port = 2; nothing.width = 3840; nothing.height = 2160;
        b.answer(nothing);
        assertWithMessage("a report that tells nothing").that(b.shown()).isNull();
        b.r.signal(KEY, -1);
        assertThat(b.step(NORMAL, t += 5_000)).isTrue();
        b.answer(info(2, RGB));
        assertWithMessage("an HDMI input missing in the model's port map").that(b.shown()).isNull();
    }

    /** The Z9X HB has HDMI 1 at the receiver's port 0. */
    @Test
    void portZeroIsAPort() {
        Bench b = new Bench();
        b.r.signal(KEY, 0);
        assertThat(b.step(NORMAL, 0)).isTrue();
        b.answer(info(0, YUV));
        assertThat(b.shown()).isEqualTo(YUV);
    }

    /** A look at every input goes out on port 0 too, without anybody who wants the report. */
    @Test
    void portZeroIsLookedAt() {
        Bench b = new Bench();
        b.r.signal(KEY, 0);
        b.r.look();
        assertThat(b.step(Need.NEVER, 0)).isTrue();
        assertWithMessage("once").that(b.r.awaited()).isFalse();
    }

    /** D5: "busy" says nothing about the signal: the rows stay, the question goes out again after the gap. */
    @Test
    void busyIsNoReportAboutTheSignal() {
        Bench b = open(NORMAL);
        assertThat(b.step(NORMAL, 5_000)).isTrue();
        b.busy();
        assertWithMessage("what is known stays").that(b.shown()).isEqualTo(RGB);
        assertWithMessage("not within the gap").that(b.step(NORMAL, 5_000 + ReceiverReport.GAP_MS - 1)).isFalse();
        assertWithMessage("then again, not a period later").that(b.step(NORMAL, 5_000 + ReceiverReport.GAP_MS)).isTrue();
        b.answer(info(2, YUV));
        assertThat(b.shown()).isEqualTo(YUV);
    }

    /** D4: one failed answer does not end it for a client that wants one report per signal. */
    @Test
    void onceMeansOneGoodAnswer() {
        Bench b = new Bench();
        b.r.signal(KEY, 2);
        assertThat(b.step(Need.ONCE, 0)).isTrue();
        b.answer(null);
        assertWithMessage("5 s after the first failure").that(b.step(Need.ONCE, 4_999)).isFalse();
        assertThat(b.step(Need.ONCE, 5_000)).isTrue();
        b.answer(info(0, RGB));
        assertWithMessage("then 10 s").that(b.step(Need.ONCE, 14_999)).isFalse();
        assertThat(b.step(Need.ONCE, 15_000)).isTrue();
        b.answer(info(2, RGB));
        assertThat(b.shown()).isEqualTo(RGB);
        for (long t = 15_000; t <= 600_000; t += 500) assertThat(b.step(Need.ONCE, t)).isFalse();
        // a bridge that never answers is asked once a minute, not more
        b.r.signal(HDR, 2);
        long t = 601_000;
        for (int k = 0; k < 8; k++) {
            while (!b.step(Need.ONCE, t)) t += 500;
            b.answer(null);
        }
        int n = b.asked.size();
        assertThat(b.asked.get(n - 1) - b.asked.get(n - 2)).isEqualTo(ReceiverReport.RETRY_MAX_MS);
    }

    @Test
    void whoAsksGetsAYoungReportOrANewOne() {
        Bench b = open(NORMAL);
        List<HdmiRxInfo> got = new ArrayList<>();
        b.r.ask(1_000, got::add);
        assertWithMessage("1 s old is at most 1 s old").that(b.step(Need.NEVER, 1_000)).isFalse();
        assertThat(got).hasSize(1);
        assertThat(got.get(0).format).isEqualTo(RGB);
        b.r.ask(1_000, got::add);
        assertWithMessage("2 s old is not, and it goes out at once").that(b.step(Need.NEVER, 2_000)).isTrue();
        assertThat(b.r.awaited()).isTrue();
        b.r.ask(1_000, got::add);                             // a second one shares the answer
        b.now = 3_700;                                        // the HB takes its time: the answer is new all the same
        b.answer(info(2, YUV));
        assertThat(got).hasSize(3);
        assertThat(got.get(2).format).isEqualTo(YUV);
        assertThat(b.r.awaited()).isFalse();
        // the gap of the bridge holds for them too
        b.r.ask(0, got::add);
        assertThat(b.step(Need.NEVER, 3_710)).isTrue();
        b.busy();
        assertThat(got).hasSize(3);
        assertThat(b.step(Need.NEVER, 3_800)).isFalse();
        assertThat(b.step(Need.NEVER, 3_710 + ReceiverReport.GAP_MS)).isTrue();
        b.answer(null);
        assertWithMessage("no answer is told too").that(got).hasSize(4);
        assertThat(got.get(3)).isNull();
    }

    @Test
    void whoWantsANewerReportWaitsForTheGapOfTheBridge() {
        Bench b = open(NORMAL);
        List<HdmiRxInfo> got = new ArrayList<>();
        b.r.ask(0, got::add);
        assertThat(b.step(Need.NEVER, ReceiverReport.GAP_MS - 1)).isFalse();
        assertThat(got).isEmpty();
        assertThat(b.step(Need.NEVER, ReceiverReport.GAP_MS)).isTrue();
    }

    @Test
    void whoAsksWithoutAnInputHearsNothingAtOnce() {
        Bench b = new Bench();
        List<HdmiRxInfo> got = new ArrayList<>();
        b.r.ask(1_000, got::add);
        assertThat(b.step(Need.NEVER, 0)).isFalse();
        assertThat(got).containsExactly((HdmiRxInfo) null);
    }

    /** A frame packed 3D timing is larger than the picture the vendor names: who asks gets it, the panel's rows do not. */
    @Test
    void aReportOfAnotherSizeIsForWhoAsked() {
        Bench b = new Bench();
        b.r.signal(KEY, 2);
        List<HdmiRxInfo> got = new ArrayList<>();
        b.r.ask(1_000, got::add);
        assertThat(b.step(Need.NEVER, 0)).isTrue();
        HdmiRxInfo packed = Sim.report(2, 1920, 2205, RGB, 8);
        packed.structure = 0;
        b.answer(packed);
        assertThat(got).containsExactly(packed);
        assertThat(b.shown()).isNull();
    }

    @Test
    void theSignalChangesWhileSomebodyWaits() {
        Bench b = new Bench();
        b.r.signal(KEY, 2);
        List<HdmiRxInfo> got = new ArrayList<>();
        b.r.ask(1_000, got::add);
        assertThat(b.step(Need.NEVER, 0)).isTrue();
        b.r.signal(HDR, 2);
        b.answer(info(2, RGB));
        assertWithMessage("the old signal's report is not the answer").that(got).isEmpty();
        assertWithMessage("the new one is asked").that(b.step(Need.NEVER, 1_000)).isTrue();
        b.answer(info(2, YUV));
        assertThat(got.get(0).format).isEqualTo(YUV);
    }

    @Test
    void aLostOrLateAnswerBlocksNothing() {
        Bench b = open(NORMAL);
        assertThat(b.step(NORMAL, 5_000)).isTrue();
        Consumer<ReceiverReport.Answer> lost = b.open;
        assertWithMessage("no answer for 10 s: not known").that(b.step(NORMAL, 5_000 + ReceiverReport.LOST_MS)).isTrue();
        assertThat(b.shown()).isNull();
        lost.accept(ReceiverReport.Answer.of(info(2, RGB)));
        assertWithMessage("it comes too late").that(b.shown()).isNull();
        b.r.reset();
        b.answer(info(2, RGB));
        assertWithMessage("closed meanwhile").that(b.shown()).isNull();
        b.r.signal(KEY, 2);
        assertWithMessage("opened again: at once").that(b.step(NORMAL, 15_100)).isTrue();
    }

    @Test
    void refreshChoice() {
        assertThat(SignalRefresh.of("fast")).isEqualTo(SignalRefresh.FAST);
        assertThat(SignalRefresh.of(null)).isEqualTo(SignalRefresh.NORMAL);
    }

    /** What the ports see when nothing comes is written down by a request of its own: the panel's and Core's never do it. */
    @Test
    void aLookIsARequestOfItsOwn() {
        Bench b = open(NORMAL);
        b.step(NORMAL, 5_000);
        b.r.look();
        assertWithMessage("the panel's question is still open").that(b.step(NORMAL, 5_100)).isFalse();
        b.answer(info(2, RGB));
        assertWithMessage("not within the gap").that(b.step(NORMAL, 5_200)).isFalse();
        assertThat(b.step(NORMAL, 6_000)).isTrue();
        b.busy();
        assertWithMessage("it did not look: once more").that(b.step(NORMAL, 7_000)).isTrue();
        b.answer(null);
        assertThat(b.r.awaited()).isFalse();
        b.step(NORMAL, 60_000);
        assertThat(b.looks).containsExactly(ReceiverReport.NO_PORT, ReceiverReport.NO_PORT, 2, 2, ReceiverReport.NO_PORT).inOrder();
    }

    @Test
    void onlyAPortOfTheMapIsLookedAt() {
        Bench b = new Bench();
        for (int port : new int[] {ReceiverReport.NO_PORT, 2}) {
            b.r.signal(port == 2 ? null : KEY, port);                         // an input that the model's row does not name, then the apps
            b.r.look();
            assertThat(b.step(Need.NEVER, b.now + 2_000)).isFalse();
            assertThat(b.r.awaited()).isFalse();
        }
    }
}
