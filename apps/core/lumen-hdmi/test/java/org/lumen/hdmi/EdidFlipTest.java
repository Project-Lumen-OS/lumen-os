// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.hdmi;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

/**
 * Host test of EdidFlip: the relink's EDID flip and the write back of the user's version, over a vendor that keeps one version
 * for each input as the real one does. Two reports are replayed: after a few standbys and restarts every film played in SDR
 * (2026-12-07), and HDR10 played in SDR while Dolby Vision was fine, in Lumen OS and in the original system (2026-12-24).
 * Either way an input had kept the flipped Compatible (HDMI 1.4: no HDR in the EDID, but Dolby Vision).
 */
public final class EdidFlipTest {
    /** MT9681 projectors and HB TV 39 / 40, Z9X 660 / 661: Compatible 0 (HDMI 1.4), Enhanced 1 (HDMI 2.0). */
    private static final int COMPATIBLE = 0, ENHANCED = 1;
    private static final int APPS = InputWindow.MEDIA, HDMI_1 = 1, HDMI_2 = 2;

    /** The vendor's stored EDID versions. Its calls mean the input on the window, and with an app there they work as well. */
    private static class Vendor implements RelinkHost.Vendor {
        final Map<Integer, Integer> stored = new HashMap<>(Map.of(APPS, ENHANCED, HDMI_1, ENHANCED, HDMI_2, ENHANCED));
        final List<String> writes = new ArrayList<>();
        int source = HDMI_1;
        /** A write changes nothing, a write ends with an error, a call does not arrive, the source is not known, the version is not known. */
        boolean deaf, broken, gone, lost, unread;

        @Override public int signalStatus() { return HdmiLink.STABLE; }

        @Override public int inputSource() throws Exception {
            if (gone || lost) throw new IllegalStateException("HAL gone");
            return source;
        }

        @Override public int edidVersion() throws Exception {
            if (gone) throw new IllegalStateException("HAL gone");
            if (unread) throw new IllegalStateException("no answer");
            return stored.get(source);
        }

        @Override public boolean setEdidVersion(int v) {
            writes.add(source + "=" + v);
            if (broken) throw new IllegalStateException("write failed");
            if (!deaf) stored.put(source, v);
            return !deaf;
        }

        @Override public int[] edidVersions() { return new int[] {COMPATIBLE, ENHANCED}; }
    }

    /** The app's preferences: they outlive a restart of the app. */
    private static final class Store implements EdidFlip.Store {
        final Map<Integer, Integer> owed = new HashMap<>();
        boolean full;

        @Override public Integer owed(int port) { return owed.get(port); }

        @Override public boolean owe(int port, int user) {
            if (!full) owed.put(port, user);
            return !full;
        }

        @Override public void paid(int port) { owed.remove(port); }
    }

    /** Three ports, sources 1 to 3. */
    private static final InputWindow.Host PROJECTOR = new InputWindow.Host() {
        @Override public int sourceOf(int port) { return port <= 3 ? port : -1; }

        @Override public void run(InputWindow.Job job, long ms) {}

        @Override public void onConnect(Runnable r) {}

        @Override public int[] shown() { return null; }

        @Override public boolean standby() { return false; }

        @Override public void log(String line, boolean problem) {}
    };

    /** What a problem report shows of it, a warning with an exclamation mark. */
    private final List<String> log = new ArrayList<>();
    private final EdidFlip.Log lines = new EdidFlip.Log() {
        @Override public void info(String line) { log.add(line); }

        @Override public void warn(String line) { log.add("! " + line); }
    };

    private final Vendor v = new Vendor();
    private final Store s = new Store();
    private long paused;
    /** How many writes there were at each pause. */
    private final List<Integer> writesAtPause = new ArrayList<>();
    private EdidFlip edid;

    @BeforeEach
    void start() {
        InputWindow window = new InputWindow();
        window.install(PROJECTOR);
        edid = new EdidFlip(window, s, lines, ms -> {
            paused += ms;
            writesAtPause.add(v.writes.size());
        });
    }

    private boolean flip(int port) { return edid.flip(v, COMPATIBLE, ENHANCED, port); }

    private boolean restore() { return edid.restore(v, "test"); }

    @Test
    void oneRelink() {
        assertThat(flip(HDMI_1)).isTrue();
        assertThat(v.stored.get(HDMI_1)).isEqualTo(COMPATIBLE);
        assertThat(s.owed).containsExactly(HDMI_1, ENHANCED);
        assertThat(restore()).isTrue();
        assertThat(v.writes).containsExactly("1=0", "1=1").inOrder();
        assertThat(s.owed).isEmpty();
        assertThat(paused).isEqualTo(0);
    }

    @Test
    void theUsersCompatibleComesBackToo() {
        v.stored.put(HDMI_1, COMPATIBLE);
        assertThat(flip(HDMI_1)).isTrue();
        assertThat(v.stored.get(HDMI_1)).isEqualTo(ENHANCED);
        assertThat(restore()).isTrue();
        assertThat(v.stored.get(HDMI_1)).isEqualTo(COMPATIBLE);
    }

    /** Home, or a restart, within the two seconds: with the apps on the window the vendor answers Enhanced, and it is not HDMI 1. */
    @Test
    void anInputThatWasLeftGetsItsVersionWhenItIsBack() {
        flip(HDMI_1);
        v.source = APPS;
        assertThat(restore()).isFalse();
        assertWithMessage("nothing for the apps").that(v.writes).containsExactly("1=0");
        assertWithMessage("still owed").that(s.owed).containsExactly(HDMI_1, ENHANCED);
        v.source = HDMI_1;
        assertThat(restore()).isTrue();
        assertThat(v.stored.get(HDMI_1)).isEqualTo(ENHANCED);
        assertThat(s.owed).isEmpty();
    }

    @Test
    void anotherInputIsNotTheOne() {
        flip(HDMI_1);
        v.source = HDMI_2;
        assertWithMessage("nothing is owed to HDMI 2").that(restore()).isTrue();
        assertThat(s.owed).containsExactly(HDMI_1, ENHANCED);
        assertWithMessage("HDMI 2 has relinks of its own").that(flip(HDMI_2)).isTrue();
        assertThat(restore()).isTrue();
        assertThat(s.owed).containsExactly(HDMI_1, ENHANCED);
        v.source = HDMI_1;
        assertThat(restore()).isTrue();
        assertThat(v.stored).containsExactly(APPS, ENHANCED, HDMI_1, ENHANCED, HDMI_2, ENHANCED);
        assertThat(v.writes).containsExactly("1=0", "2=0", "2=1", "1=1").inOrder();
    }

    @Test
    void noFlipOfAnInputThatIsNotOnTheWindow() {
        v.source = APPS;
        assertThat(flip(HDMI_1)).isFalse();
        v.source = HDMI_2;
        assertThat(flip(HDMI_1)).isFalse();
        v.lost = true;
        assertThat(flip(HDMI_2)).isFalse();
        assertThat(flip(InputWindow.NONE)).isFalse();
        assertThat(v.writes).isEmpty();
        assertThat(s.owed).isEmpty();
    }

    /** The report of 2026-12-07: the write back fails, and the next session relinks while it is owed. */
    @Test
    void whatIsOwedIsNeverReplacedByTheFlippedVersion() {
        flip(HDMI_1);
        v.deaf = true;
        assertThat(restore()).isFalse();
        assertWithMessage("one pause between the two attempts").that(paused).isEqualTo(EdidFlip.RETRY_MS);
        assertThat(s.owed).containsExactly(HDMI_1, ENHANCED);
        v.writes.clear();
        log.clear();
        assertWithMessage("no flip while the write back still fails").that(flip(HDMI_1)).isFalse();
        assertThat(log).contains("! HDMI 1 relink: the user's EDID is still owed, no flip");
        assertWithMessage("only the write back was tried").that(v.writes).containsExactly("1=1", "1=1");
        v.deaf = false;
        assertThat(flip(HDMI_1)).isTrue();
        assertThat(s.owed).containsExactly(HDMI_1, ENHANCED);
        assertThat(restore()).isTrue();
        assertThat(v.stored.get(HDMI_1)).isEqualTo(ENHANCED);
    }

    @Test
    void aVendorThatDoesNotAnswerIsAskedAgainLater() {
        flip(HDMI_1);
        v.gone = true;
        assertThat(restore()).isFalse();
        v.gone = false;
        v.unread = true;                                          // the input is told, its version is not
        log.clear();
        assertThat(restore()).isFalse();
        assertThat(log).containsExactly("! HDMI 1: EDID 1 not written back (test, attempt 1): java.lang.IllegalStateException: no answer",
                "! HDMI 1: EDID 1 not written back (test, attempt 2): java.lang.IllegalStateException: no answer", "! HDMI 1: EDID 1 still owed").inOrder();
        v.unread = false;
        assertThat(restore()).isTrue();
        assertThat(v.stored.get(HDMI_1)).isEqualTo(ENHANCED);
    }

    @Test
    void nothingOwedAsksNothing() {
        v.gone = true;
        assertThat(edid.owes()).isFalse();
        assertThat(restore()).isTrue();
    }

    /** An older build noted the version and not the input: the one that has another version now is it. */
    @Test
    void whatAnOlderBuildOwes() {
        s.owed.put(EdidFlip.UNNAMED, ENHANCED);
        v.stored.put(HDMI_2, COMPATIBLE);
        assertThat(edid.owes()).isTrue();
        v.source = APPS;
        assertThat(restore()).isFalse();
        v.source = HDMI_1;
        assertWithMessage("HDMI 1 has its version").that(restore()).isTrue();
        assertWithMessage("and a relink is free there").that(flip(HDMI_1)).isTrue();
        assertThat(restore()).isTrue();
        assertThat(s.owed).containsExactly(EdidFlip.UNNAMED, ENHANCED);
        v.source = HDMI_2;
        assertThat(restore()).isTrue();
        assertThat(v.stored.get(HDMI_2)).isEqualTo(ENHANCED);
        assertThat(s.owed).isEmpty();
        assertThat(v.writes).containsExactly("1=0", "1=1", "2=1").inOrder();
    }

    @Test
    void aSavedVersionThatIsNoStockValueIsDropped() {
        s.owed.put(EdidFlip.UNNAMED, 2);
        assertThat(restore()).isTrue();
        assertThat(log).containsExactly("! EDID 2 saved by an older build is no stock value here: not written back (test)");
        assertThat(s.owed).isEmpty();
        assertThat(v.writes).isEmpty();
    }

    @Test
    void nothingIsWrittenThatCouldNotGoBack() {
        v.stored.put(HDMI_1, 3);                                  // an EDID of the game mode, which the vendor picks itself
        assertThat(flip(HDMI_1)).isFalse();
        v.stored.put(HDMI_1, ENHANCED);
        s.full = true;
        assertThat(flip(HDMI_1)).isFalse();
        s.full = false;
        v.unread = true;
        assertThat(flip(HDMI_1)).isFalse();
        assertThat(log).containsExactly("! HDMI 1 relink: EDID version 3 is not one to write back, nothing written",
                "! HDMI 1 relink: the user's EDID version not saved, nothing written",
                "! HDMI 1 relink: EDID version unreadable, nothing written: java.lang.IllegalStateException: no answer").inOrder();
        assertThat(v.writes).isEmpty();
        assertThat(s.owed).isEmpty();
    }

    /** The vendor may have taken a write that ended with an error, so the user's version is owed all the same. */
    @Test
    void aWriteThatEndsWithAnErrorIsOwedToo() {
        v.broken = true;
        assertThat(flip(HDMI_1)).isTrue();
        assertThat(log).containsExactly("! HDMI 1 relink: EDID 0 not written: java.lang.IllegalStateException: write failed");
        assertThat(s.owed).containsExactly(HDMI_1, ENHANCED);
        v.stored.put(HDMI_1, COMPATIBLE);
        v.writes.clear();
        writesAtPause.clear();
        assertThat(restore()).isFalse();
        assertThat(v.writes).containsExactly("1=1", "1=1");
        assertWithMessage("the pause is between the two attempts").that(writesAtPause).containsExactly(1);
        assertThat(s.owed).containsExactly(HDMI_1, ENHANCED);
        v.broken = false;
        assertThat(restore()).isTrue();
        assertThat(v.stored.get(HDMI_1)).isEqualTo(ENHANCED);
    }

    @Test
    void theLastPortIsAskedForItsDebtToo() {
        s.owed.put(InputWindow.MAX_PORT, ENHANCED);
        assertThat(edid.owes()).isTrue();
    }

    /** With these lines a problem report says which input has another version than its user chose, and why. */
    @Test
    void theLogSaysWhatHappenedToWhichInput() {
        flip(HDMI_1);
        assertThat(log).containsExactly("HDMI 1 relink: EDID 1 -> 0 (true), back in " + HdmiLink.FLIP_HOLD_MS + " ms");
        log.clear();
        v.source = APPS;
        restore();
        assertThat(log).containsExactly("an EDID version is owed, and no HDMI input is on the window (test)");
        log.clear();
        v.source = HDMI_1;
        v.deaf = true;
        restore();
        assertThat(log).containsExactly("! HDMI 1: EDID reads 0 after writing 1 (test, attempt 1)", "! HDMI 1: EDID reads 0 after writing 1 (test, attempt 2)",
                "! HDMI 1: EDID 1 still owed").inOrder();
        log.clear();
        v.deaf = false;
        restore();
        assertThat(log).containsExactly("HDMI 1: EDID 1 back (test, was 0)");
        log.clear();
        flip(HDMI_2);
        assertThat(log).containsExactly("! HDMI 2 relink: it is not on the window, nothing written");
    }
}
