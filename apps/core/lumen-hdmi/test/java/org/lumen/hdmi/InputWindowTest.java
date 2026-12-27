// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.hdmi;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.PriorityQueue;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

/** InputWindow in virtual time over a vendor with three HDMI ports (sources 1 to 3) and an HDMI app that the test drives. */
public final class InputWindowTest {
    private final InputWindow window = new InputWindow();
    private final Projector p = new Projector();
    private final List<Integer> heard = new ArrayList<>();

    /** The HAL thread, the vendor and the HDMI app of one projector. What it is told is kept with its time. */
    private static final class Projector implements InputWindow.Host, InputWindow.Vendor {
        private record Task(long at, int order, InputWindow.Job job) {}

        final PriorityQueue<Task> tasks = new PriorityQueue<>((a, b) -> a.at != b.at ? Long.compare(a.at, b.at) : a.order - b.order);
        final List<String> calls = new ArrayList<>();
        final List<String> log = new ArrayList<>();
        final List<Runnable> onConnect = new ArrayList<>();
        long now;
        int order, source, reads, asked, ports = 3;
        int[] shown = {};
        boolean connected = true, standby, deaf, unreadable, refuses, silent;

        @Override public int sourceOf(int port) { return port >= 1 && port <= ports ? port : -1; }

        @Override public void run(InputWindow.Job job, long ms) { tasks.add(new Task(now + ms, order++, job)); }

        @Override public void onConnect(Runnable r) { onConnect.add(r); }

        @Override public int[] shown() { asked++; return shown; }

        @Override public boolean standby() { return standby; }

        @Override public void log(String line, boolean problem) { log.add((problem ? "! " : "") + line); }

        @Override public int read() throws Exception {
            reads++;
            if (unreadable) throw new Exception("HAL gone");
            return source;
        }

        @Override public boolean switchTo(int to) throws Exception {
            if (deaf) throw new Exception("HAL gone");
            calls.add(now + " switch " + to);
            if (refuses) return false;
            source = to;
            return !silent;
        }

        @Override public void beforePort() { calls.add(now + " player starts"); }

        @Override public void beforeSwitch(int to) { calls.add(now + " before " + to); }

        @Override public void afterSwitch(int to, boolean accepted) { calls.add(now + " after " + to + " " + accepted); }

        void connect() {
            for (Runnable r : onConnect) r.run();
        }

        /** Runs what is due until {@code until}. */
        void to(long until) {
            while (!tasks.isEmpty() && tasks.peek().at <= until) {
                Task t = tasks.poll();
                now = Math.max(now, t.at);
                if (!connected) continue;
                try {
                    t.job.run(this);
                } catch (Exception e) {
                    throw new AssertionError(e);
                }
            }
            now = until;
        }

        /** The switches only. */
        List<String> switches() {
            List<String> out = new ArrayList<>();
            for (String c : calls) if (c.contains(" switch ")) out.add(c);
            return out;
        }
    }

    @BeforeEach
    void start() {
        window.install(p);
        assertThat(p.log).containsExactly("armed: the input window follows the sessions of the HDMI app");
        window.addListener(heard::add);
        p.connect();
        p.to(1_000);
        heard.clear();
        p.log.clear();
        assertThat(p.calls).isEmpty();                          // the apps are on the window and nothing is shown
    }

    /** The vendor says no: the port is not on the window, and it is tried once more, not for ever. */
    @Test void aRefusedSwitchIsTriedOnceMore() {
        p.refuses = true;
        open(1, 1);
        p.to(10_000);
        assertThat(p.switches()).hasSize(2);
        assertThat(window.port()).isEqualTo(InputWindow.NONE);
        p.refuses = false;
        window.onSession(1, true);
        p.to(12_000);
        assertThat(p.switches()).hasSize(3);
        assertThat(window.port()).isEqualTo(1);
    }

    /** It answers no and switches all the same: its own word about the input counts. */
    @Test void aSwitchThatReadsBackCounts() {
        p.silent = true;
        open(1, 1);
        p.to(10_000);
        assertThat(p.switches()).hasSize(1);
        assertThat(window.port()).isEqualTo(1);
    }

    /** Only a refusal is a reason to decide once more: a port without a source, and one that is on the window already, are not. */
    @Test void whatIsDecidedIsNotAskedAgain() {
        p.asked = 0;
        open(p.ports + 1, p.ports + 1);
        p.to(10_000);
        assertThat(p.asked).isEqualTo(1);
        assertThat(p.log).hasSize(1);
        open(1, 1);
        p.to(20_000);
        p.asked = 0;
        window.onSession(1, true);
        p.to(30_000);
        assertThat(p.asked).isEqualTo(1);
        assertThat(p.switches()).hasSize(1);
    }

    private void open(int port, int... shown) {
        p.shown = shown;
        window.onSession(port, true);
    }

    private void close(int port, int... shown) {
        p.shown = shown;
        window.onSession(port, false);
    }

    @Test
    void sessionBringsItsPortAfterTheSettleTime() {
        open(1, 1);
        p.to(1_149);
        assertThat(p.calls).isEmpty();
        p.to(2_000);
        assertThat(p.calls).containsExactly("1150 player starts", "1150 before 1", "1150 switch 1", "1150 after 1 true").inOrder();
        assertThat(window.port()).isEqualTo(1);
        assertThat(window.session()).isEqualTo(1);
        assertThat(heard).containsExactly(1);

        p.calls.clear();
        close(1);
        p.to(3_000);
        assertThat(p.calls).containsExactly("2150 before 0", "2150 switch 0", "2150 after 0 true").inOrder();
        assertThat(window.port()).isEqualTo(InputWindow.NONE);
        assertThat(heard).containsExactly(1, InputWindow.NONE).inOrder();
    }

    /** One session hands its port to another: the HDMI app reports closed and opened within the settle time. */
    @Test
    void closeAndOpenWithinTheSettleTimeSwitchNothing() {
        open(1, 1);
        p.to(2_000);
        p.calls.clear();
        close(1);
        p.to(2_100);
        open(1, 1);
        p.to(5_000);
        assertThat(p.calls).isEmpty();
        assertThat(window.port()).isEqualTo(1);
    }

    @Test
    void fromPortToPortIsOneSwitchAndNoPlayerStart() {
        open(1, 1);
        p.to(2_000);
        p.calls.clear();
        open(2, 1, 2);
        close(1, 2);
        p.to(5_000);
        assertThat(p.calls).containsExactly("2150 before 2", "2150 switch 2", "2150 after 2 true").inOrder();
    }

    /** Two ports are shown: the one opened last. When it goes the other one comes back. */
    @Test
    void latestOfTwoPorts() {
        open(2, 2);
        p.to(2_000);
        open(1, 1, 2);
        p.to(3_000);
        close(1, 2);
        p.to(4_000);
        assertThat(p.switches()).containsExactly("1150 switch 2", "2150 switch 1", "3150 switch 2").inOrder();
    }

    /** The HDMI app lists its ports in any order. */
    @Test
    void latestOfTwoPortsIsNotTheFirstOfTheList() {
        open(1, 1);
        p.to(2_000);
        open(3, 1, 3);
        p.to(3_000);
        open(2, 1, 2, 3);
        close(1, 2, 3);
        p.to(4_000);
        close(3, 1, 2);
        p.to(5_000);
        assertThat(p.switches()).containsExactly("1150 switch 1", "2150 switch 3", "3150 switch 2").inOrder();
    }

    @Test
    void theFourthPortIsAPortToo() {
        p.ports = 4;
        open(4, 4);
        p.to(2_000);
        assertThat(p.switches()).containsExactly("1150 switch 4");
        assertThat(window.port()).isEqualTo(4);
    }

    /** The vendor is asked once: what went out after it is known. */
    @Test
    void whatWasSentIsNotReadAgain() {
        p.reads = 0;
        open(1, 1);
        p.to(2_000);
        close(1);
        p.to(3_000);
        open(2, 2);
        p.to(4_000);
        assertThat(p.switches()).hasSize(3);
        assertThat(p.reads).isEqualTo(0);
    }

    @Test
    void unknownPortsSendNothingAndAreAskedAgain() {
        p.shown = null;
        window.onSession(1, true);
        p.to(3_000);
        assertThat(p.calls).isEmpty();
        assertThat(heard).isEmpty();
        p.shown = new int[] {1};
        p.to(4_000);
        assertThat(p.switches()).containsExactly("3150 switch 1");
    }

    @Test
    void neverKnownPortsAreNotAskedForEver() {
        p.shown = null;
        p.asked = 0;
        window.onSession(1, true);
        p.to(600_000);
        assertThat(p.asked).isEqualTo(1 + InputWindow.ASK_AGAIN_MAX);
    }

    @Test
    void portWithoutAVendorSourceSendsNothing() {
        open(4, 4);
        p.to(5_000);
        assertThat(p.calls).isEmpty();
    }

    @Test
    void switchToAPortWaitsForTheEndOfTheStandby() {
        p.standby = true;
        open(1, 1);
        p.to(2_000);
        window.onScreenOn();
        p.to(3_000);
        assertThat(p.calls).isEmpty();
        assertThat(window.port()).isEqualTo(InputWindow.NONE);
        assertThat(window.session()).isEqualTo(1);              // the port is known, its picture is not on the window
        assertThat(heard).containsExactly(1);

        p.standby = false;
        window.onStandbyEnd();
        p.to(4_000);
        assertThat(p.switches()).containsExactly("3150 switch 1");
    }

    /** The standby became a sleep: the next screen on makes the decision that waited. */
    @Test
    void heldSwitchIsMadeAtTheScreenOn() {
        p.standby = true;
        open(1, 1);
        p.to(2_000);
        p.standby = false;
        window.onScreenOn();
        p.to(3_000);
        assertThat(p.switches()).containsExactly("2150 switch 1");
    }

    @Test
    void closeDuringTheStandbyIsSentAtOnce() {
        open(1, 1);
        p.to(2_000);
        p.calls.clear();
        p.standby = true;
        close(1);
        p.to(3_000);
        assertThat(p.switches()).containsExactly("2150 switch 0");
        p.standby = false;
        window.onStandbyEnd();
        p.to(4_000);
        assertThat(p.switches()).hasSize(1);
    }

    @Test
    void connectReadsTheVendorAgain() {
        open(1, 1);
        p.to(2_000);
        p.calls.clear();
        p.source = InputWindow.MEDIA;                           // the vendor restarted and forgot the input
        p.connect();
        p.to(3_000);
        assertThat(p.switches()).containsExactly("2000 switch 1");

        p.calls.clear();
        p.connect();                                            // a reconnect that kept it
        p.to(4_000);
        assertThat(p.calls).isEmpty();
    }

    /** The HDMI app died on HDMI while the HAL was away: the window goes back to the apps. */
    @Test
    void connectGivesTheWindowBack() {
        p.source = 2;
        p.connect();
        p.to(2_000);
        assertThat(p.switches()).containsExactly("1000 switch 0");
    }

    @Test
    void callThatDidNotArriveIsTriedAtTheNextEvent() {
        p.deaf = true;
        open(1, 1);
        p.to(2_000);
        assertThat(window.port()).isEqualTo(InputWindow.NONE);
        p.deaf = false;
        window.onSession(1, true);
        p.to(3_000);
        assertThat(p.switches()).containsExactly("2150 switch 1");
    }

    @Test
    void eventsBeforeTheConnectAreDecidedAtTheConnect() {
        p.connected = false;
        open(1, 1);
        p.to(2_000);
        assertThat(p.calls).isEmpty();
        p.connected = true;
        p.connect();
        p.to(3_000);
        assertThat(p.switches()).containsExactly("2000 switch 1");
    }

    @Test
    void screenOnOnlyRepairs() {
        p.source = 1;                                           // HDMI on the window, nobody shows it
        window.onScreenOn();
        p.to(2_000);
        assertThat(p.switches()).containsExactly("1000 switch 0");
        assertThat(heard).containsExactly(InputWindow.NONE);

        p.calls.clear();
        p.shown = new int[] {1};                                // shown, the vendor on the apps: the session's own event switches
        window.onScreenOn();
        p.to(3_000);
        assertThat(p.calls).isEmpty();

        p.source = 1;
        p.shown = null;                                         // not known: left alone
        window.onScreenOn();
        p.to(4_000);
        assertThat(p.calls).isEmpty();
        assertThat(window.port()).isEqualTo(1);
    }

    /** The vendor went to the apps by itself, in a sleep: the window is known to be empty then, and the next session gets it. */
    @Test
    void screenOnReadsWhatTheVendorHasNow() {
        open(1, 1);
        p.to(2_000);
        p.calls.clear();
        p.source = InputWindow.MEDIA;
        window.onScreenOn();
        p.to(3_000);
        assertThat(p.calls).isEmpty();
        assertThat(window.port()).isEqualTo(InputWindow.NONE);
        window.onSession(1, true);
        p.to(4_000);
        assertThat(p.switches()).containsExactly("3150 switch 1");
    }

    /** A projector whose HDMI app tells the ports: the new one of two is the latest. */
    @Test
    void shownPorts() {
        p.shown = new int[] {2};
        window.onShown(p.shown);
        p.to(2_000);
        p.shown = new int[] {1, 2};
        window.onShown(p.shown);
        p.to(3_000);
        p.shown = new int[] {};
        window.onShown(p.shown);
        p.to(4_000);
        assertThat(p.switches()).containsExactly("1150 switch 2", "2150 switch 1", "3150 switch 0").inOrder();
    }

    @Test
    void lateListenerHearsThePortThatIsShown() {
        open(3, 3);
        p.to(2_000);
        List<Integer> late = new ArrayList<>();
        window.addListener(late::add);
        assertThat(late).containsExactly(3);
    }

    @Test
    void failingListenerDoesNotStopTheOthers() {
        window.addListener(port -> { throw new IllegalStateException("not ready"); });
        List<Integer> last = new ArrayList<>();
        window.addListener(last::add);
        open(1, 1);
        p.to(2_000);
        assertThat(last).containsExactly(1);
    }

    /** The last moment for a write that the vendor keeps for the input: before the vendor's switch, on every way out. */
    @Test
    void whoeverOwesAnInputSomethingHearsOfItBeforeItLeaves() {
        window.addListener(new InputWindow.Listener() {
            @Override public void onPort(int port) {}

            @Override public void beforeLeave(int port) {
                p.calls.add("leaves " + port + ", the vendor has " + p.source);
                throw new IllegalStateException("it does not stop the switch");
            }
        });
        open(1, 1);
        p.to(2_000);
        assertWithMessage("no input was there").that(p.calls).containsExactly("1150 player starts", "1150 before 1", "1150 switch 1", "1150 after 1 true").inOrder();
        p.calls.clear();
        open(2, 2);
        p.to(3_000);
        close(2);
        p.to(4_000);
        assertThat(p.calls).containsExactly("leaves 1, the vendor has 1", "2150 before 2", "2150 switch 2", "2150 after 2 true",
                "leaves 2, the vendor has 2", "3150 before 0", "3150 switch 0", "3150 after 0 true").inOrder();
        p.calls.clear();
        p.source = 3;                                           // left over by a dead app
        window.onScreenOn();
        p.to(5_000);
        assertThat(p.calls).containsExactly("leaves 3, the vendor has 3", "4000 before 0", "4000 switch 0", "4000 after 0 true").inOrder();
    }

    @Test
    void theVendorsOwnAnswerForThePortOnTheWindow() {
        assertThat(window.port(() -> 2)).isEqualTo(2);
        assertThat(window.port(() -> InputWindow.MEDIA)).isEqualTo(InputWindow.NONE);
        assertThat(window.port(() -> 28)).isEqualTo(InputWindow.NONE);
        assertThat(window.port(() -> { throw new Exception("HAL gone"); })).isEqualTo(InputWindow.NONE);
    }

    /** A write for the input on the window: the vendor's answer counts, the HDMI app's only without one. */
    @Test
    void onHdmi() {
        assertThat(window.onHdmi(() -> 2)).isTrue();
        assertThat(window.onHdmi(() -> 2, "HDMI range")).isTrue();
        assertThat(p.log).isEmpty();
        assertThat(window.onHdmi(() -> InputWindow.MEDIA, "HDMI range")).isFalse();
        assertThat(p.log).containsExactly("HDMI range refused: no HDMI input on the window");
        p.shown = new int[] {1};
        assertThat(window.onHdmi(() -> InputWindow.MEDIA)).isFalse();
        assertThat(window.onHdmi(() -> { throw new Exception("HAL gone"); })).isTrue();
        p.shown = new int[] {};
        assertThat(window.onHdmi(() -> { throw new Exception("HAL gone"); })).isFalse();
        p.shown = null;
        assertThat(window.onHdmi(() -> { throw new Exception("HAL gone"); })).isFalse();
    }

    @Test
    void oneWindowAProcess() {
        assertThat(InputWindow.get()).isNotNull();
        assertThat(InputWindow.get()).isSameInstanceAs(InputWindow.get());
    }

    @Test
    void theLineOfTheDiagnosticsPage() {
        assertThat(window.describe()).isEqualTo("source 0, the HDMI app shows no port");
        assertThat(window.standby()).isFalse();
        p.standby = true;
        assertThat(window.standby()).isTrue();
        open(2, 2);
        p.to(2_000);
        assertThat(window.describe()).isEqualTo("source 0, the HDMI app shows HDMI 2, the switch waits for the end of the standby");
    }

    /** With these lines a problem report says what was on the window, why it changed and what did not work. */
    @Test
    void theLogSaysWhyTheWindowChangedOrDidNot() {
        boolean[] fails = {false};
        window.addListener(new InputWindow.Listener() {
            @Override public void onPort(int port) { if (fails[0]) throw new IllegalStateException("not ready"); }

            @Override public void beforeLeave(int port) { if (fails[0]) throw new IllegalStateException("not written"); }
        });
        open(1, 1);
        p.to(2_000);
        close(1);
        p.to(3_000);
        assertThat(p.log).containsExactly("source 1 -> true (session HDMI 1 opened, was 0)", "source 0 -> true (session HDMI 1 closed, was 1)").inOrder();
        p.log.clear();
        open(4, 4);
        p.to(4_000);
        p.shown = null;
        window.onSession(1, true);
        p.to(4_500);
        p.standby = true;
        open(1, 1);
        p.to(5_000);
        assertThat(p.log).containsExactly("! HDMI 4 has no vendor source (session HDMI 4 opened): nothing sent",
                "! ports of the HDMI app unknown (session HDMI 1 opened): nothing sent",
                "HDMI 1 shown during the standby (session HDMI 1 opened): the switch waits until it ends").inOrder();
        p.log.clear();
        p.standby = false;
        p.deaf = true;
        p.unreadable = true;
        p.connect();
        p.to(6_000);
        assertThat(p.log).containsExactly("! input source not read: java.lang.Exception: HAL gone",
                "! source 1 not delivered (HAL connect): java.lang.Exception: HAL gone").inOrder();
        p.log.clear();
        p.deaf = p.unreadable = false;
        fails[0] = true;
        p.source = 2;
        p.connect();
        p.to(7_000);
        assertThat(p.log).containsExactly("! step beside the switch: java.lang.IllegalStateException: not written",
                "source 1 -> true (HAL connect, was 2)", "! listener: java.lang.IllegalStateException: not ready").inOrder();
    }

    @Test
    void withoutAProjectorNothingHappens() {
        InputWindow idle = new InputWindow();
        idle.onSession(1, true);
        idle.onScreenOn();
        idle.onStandbyEnd();
        assertThat(idle.port()).isEqualTo(InputWindow.NONE);
        assertThat(idle.standby()).isFalse();
        assertThat(idle.onHdmi(() -> 1, "HDMI range")).isFalse();
        assertThat(idle.port(() -> 1)).isEqualTo(InputWindow.NONE);
    }
}
