// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.model;

import static com.google.common.truth.Truth.assertWithMessage;

import java.io.FileNotFoundException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;

/**
 * Lumen Home before the user is unlocked (direct boot, model/BootGate): the unlock state machine, the start reads by
 * storage on a fake device that refuses credential protected reads while locked (as Android does), missing files.
 */
public final class BootGateTest {
    /** A device: device protected files always readable, credential protected ones only once unlocked. */
    static final class Device {
        boolean unlocked;
        final List<String> reads = new ArrayList<>();
        String saved = "last screen", weather = "+3";
        boolean ceFileMissing, deFileMissing;

        String readDe() throws Exception {
            reads.add("de");
            if (deFileMissing) return null; // SnapshotFile: no file = null
            return saved;
        }

        String readCe() throws Exception {
            reads.add("ce");
            if (!unlocked) {
                throw new IllegalStateException("SharedPreferences in credential encrypted storage are not available until after user is unlocked");
            }
            if (ceFileMissing) throw new FileNotFoundException("weather.xml");
            return weather;
        }
    }

    @Test
    void stateMachine() {
        List<String> ran = new ArrayList<>();
        List<String> errs = new ArrayList<>();
        BootGate g = new BootGate(false, (step, t) -> errs.add(step));
        assertWithMessage("locked at boot").that(g.unlocked()).isFalse();
        g.whenUnlocked("import", () -> ran.add("import"));
        g.whenUnlocked("image cache", () -> ran.add("image cache"));
        BootGate.Ticket gone = g.whenUnlocked("old activity", () -> ran.add("old activity"));
        g.whenUnlocked("missing file", () -> {
            throw new RuntimeException(new FileNotFoundException("crash"));
        });
        g.whenUnlocked("home", () -> {
            ran.add("home");
            // a step asked while the unlock runs (a new activity) runs at once
            g.whenUnlocked("late", () -> ran.add("late"));
        });
        gone.cancel();
        assertWithMessage("locked: nothing that needs the unlock runs").that(ran.isEmpty()).isTrue();
        g.unlock();
        assertWithMessage("unlocked after the broadcast").that(g.unlocked()).isTrue();
        assertWithMessage("unlock: the steps run once, in the order asked, the cancelled one never: " + ran)
                .that(ran.equals(Arrays.asList("import", "image cache", "home", "late"))).isTrue();
        assertWithMessage("unlock: a failing step is reported and the next ones still run").that(errs.equals(Arrays.asList("missing file"))).isTrue();
        g.unlock();
        assertWithMessage("a second unlock broadcast runs nothing again").that(ran.size()).isEqualTo(4);
        g.whenUnlocked("after", () -> ran.add("after"));
        assertWithMessage("asked after the unlock: runs at once").that(ran.size() == 5 && ran.get(4).equals("after")).isTrue();

        List<String> ran2 = new ArrayList<>();
        BootGate u = new BootGate(true, null);
        u.whenUnlocked("x", () -> ran2.add("x"));
        assertWithMessage("started unlocked: every step at once").that(u.unlocked() && ran2.equals(Arrays.asList("x"))).isTrue();
        u.whenUnlocked("throws", () -> {
            throw new IllegalStateException("no");
        });
        assertWithMessage("a failing step without an error sink does not throw").that(true).isTrue();
    }

    @Test
    void modes() {
        assertWithMessage("unlocked: full start")
                .that(BootGate.mode(true, false) == BootGate.FULL && BootGate.mode(true, true) == BootGate.FULL).isTrue();
        assertWithMessage("locked, Home is HOME after the unlock: the saved screen").that(BootGate.mode(false, true)).isEqualTo(BootGate.SAVED);
        assertWithMessage("locked, Setup or another launcher after the unlock: stand in")
                .that(BootGate.mode(false, false)).isEqualTo(BootGate.STAND_IN);
        assertWithMessage("unlock, Home is still HOME: stays").that(BootGate.handOver(BootGate.SAVED, true)).isFalse();
        assertWithMessage("unlock, HOME went to another app: hands over").that(BootGate.handOver(BootGate.SAVED, false)).isTrue();
        assertWithMessage("a stand in always hands over (the system resolves HOME again)")
                .that(BootGate.handOver(BootGate.STAND_IN, true) && BootGate.handOver(BootGate.STAND_IN, false)).isTrue();
        assertWithMessage("a full start never hands over by itself").that(BootGate.handOver(BootGate.FULL, false)).isFalse();
    }

    @Test
    void startReads() {
        Device d = new Device();
        List<String> errs = new ArrayList<>();
        BootGate.Start<String, String> s = BootGate.start(d.unlocked, d::readDe, d::readCe, (step, t) -> errs.add(step));
        assertWithMessage("locked: only the device protected snapshot is read: " + d.reads).that(d.reads.equals(Arrays.asList("de"))).isTrue();
        assertWithMessage("locked: the saved screen, no weather, no error")
                .that("last screen".equals(s.saved) && s.weather == null && errs.isEmpty()).isTrue();

        d = new Device();
        d.unlocked = true;
        s = BootGate.start(d.unlocked, d::readDe, d::readCe, null);
        assertWithMessage("unlocked: snapshot and stored weather")
                .that(d.reads.equals(Arrays.asList("de", "ce")) && "+3".equals(s.weather) && "last screen".equals(s.saved)).isTrue();

        d = new Device();
        d.unlocked = true;
        d.ceFileMissing = true;
        errs.clear();
        s = BootGate.start(d.unlocked, d::readDe, d::readCe, (step, t) -> errs.add(step));
        assertWithMessage("unlocked, credential protected file missing: the saved screen still comes, no crash")
                .that("last screen".equals(s.saved) && s.weather == null && errs.equals(Arrays.asList("stored weather"))).isTrue();

        d = new Device();
        d.deFileMissing = true;
        s = BootGate.start(false, d::readDe, d::readCe, null);
        assertWithMessage("locked, no snapshot yet (first boot of a new build): empty start, nothing else read")
                .that(s.saved == null && s.weather == null && d.reads.equals(Arrays.asList("de"))).isTrue();

        s = BootGate.start(false, () -> {
            throw new java.io.IOException("broken");
        }, d::readCe, null);
        assertWithMessage("a broken snapshot file leaves the start empty, no crash").that(s.saved).isNull();
    }

    /** One boot: Home before the unlock, the broadcast, the full start once (as HomeActivity drives it). */
    @Test
    void bootWalk() {
        Device d = new Device();
        BootGate g = new BootGate(false, null);
        List<String> log = new ArrayList<>();
        int mode = BootGate.mode(g.unlocked(), true);
        BootGate.Start<String, String> s = BootGate.start(g.unlocked(), d::readDe, d::readCe, null);
        log.add("show " + s.saved);
        final int[] loads = {0};
        g.whenUnlocked("home", () -> {
            if (BootGate.handOver(BootGate.SAVED, true)) {
                log.add("hand over");
                return;
            }
            loads[0]++;
            try {
                log.add("load " + d.readCe());
            } catch (Exception e) {
                log.add("load failed " + e);
            }
        });
        assertWithMessage("boot walk: the saved screen before the unlock, no credential protected read")
                .that(mode == BootGate.SAVED && log.equals(Arrays.asList("show last screen")) && !d.reads.contains("ce")).isTrue();
        d.unlocked = true;
        g.unlock();
        g.unlock();
        assertWithMessage("boot walk: one full load after the unlock: " + log)
                .that(loads[0] == 1 && log.equals(Arrays.asList("show last screen", "load +3"))).isTrue();
    }
}
