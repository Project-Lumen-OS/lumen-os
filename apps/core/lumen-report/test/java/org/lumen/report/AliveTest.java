// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.report;

import static com.google.common.truth.Truth.assertWithMessage;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.TimeZone;

import org.junit.jupiter.api.Test;

/** The unexpected stop: every normal way out of a start against a freeze and a pulled plug. */
final class AliveTest {
    private static void check(boolean ok, String what) {
        assertWithMessage(what).that(ok).isTrue();
    }

    private static final String HOME = "org.lumen.home/org.lumen.home.HomeActivity";

    private static final TimeZone MSK = TimeZone.getTimeZone("GMT+03:00");

    private static final String[] CUT = {"reboot", "reboot", "reboot", ""};

    /** When the image was made: 2025-10-05 06:00:00 UTC, some weeks before anything here happens. */
    private static final long IMAGE = 1_759_644_000_000L;

    /** One projector over several starts: the files of AliveWatch and the state of its process, as AliveWatch runs them. */
    private static final class Unit {
        final File marker, pending;
        String boot = "", front = HOME;
        long up, clock = 1_763_100_000_000L;
        boolean interactive = true;
        int starts;
        AliveState st;

        Unit(File dir) {
            marker = new File(dir, "report_alive");
            pending = new File(dir, "report_stop");
        }

        /** A new start with these boot reasons (REASON_PROPS order); true when it noticed a stop. */
        boolean start(String... reasons) {
            boot = "boot-" + (++starts);
            up = 25_000;
            clock += 60_000;
            interactive = true;
            return process(reasons);
        }

        /** The app process starts (AliveWatch.check, then START). */
        boolean process(String... reasons) {
            Alive prev = Alive.parse(AliveFile.read(marker));
            boolean stop = Alive.bootCheck(marker, pending, boot, up, clock, IMAGE, reasons);
            st = new AliveState(prev, boot, up);
            ev(AliveState.START);
            return stop;
        }

        void ev(String e) {
            Alive a = st.on(e, interactive, front, boot, clock, up);
            if (a != null) AliveFile.write(marker, a.line());
        }

        void beats(int n) {
            for (int k = 0; k < n; k++) {
                up += AliveState.BEAT_MS;
                clock += AliveState.BEAT_MS;
                ev(AliveState.BEAT);
            }
        }

        Alive mark() {
            return Alive.parse(AliveFile.read(marker));
        }

        Incident take() {
            String stop = AliveFile.read(pending);
            pending.delete();
            return Alive.incident(stop, StartEnd.UNKNOWN, MSK);
        }
    }

    private static Unit unit(File dir, String name) {
        File d = new File(dir, name);
        d.mkdirs();
        return new Unit(d);
    }

    @Test void theRecordAndItsRules() throws Exception {
        String boot1 = "8c1e4f8a-0001", boot2 = "8c1e4f8a-0002";
        long t0 = 1_763_100_000_000L;
        Alive a = new Alive(Alive.UP, "beat", t0, 3_600_000L, boot1, Alive.HDMI_VIEWER, true);
        Alive b = Alive.parse(a.line());
        check(b != null && Alive.UP.equals(b.state) && "beat".equals(b.why) && b.time == t0 && b.up == 3_600_000L
                && boot1.equals(b.boot) && Alive.HDMI_VIEWER.equals(b.app) && b.hdmi && b.screensaver, "alive record round trip");
        check(a.line().startsWith("v=1 state=up why=beat ") && a.line().contains(" input=hdmi screensaver=1"), "alive line format");
        Alive e = Alive.parse(new Alive(Alive.CLEAN, "start", t0, 5, "", "", false).line() + "\nmore");
        check(e != null && e.boot.isEmpty() && e.app.isEmpty() && !e.hdmi && !e.screensaver, "empty fields survive, first line only");
        for (String bad : new String[] {null, "", "garbage", "v=2 state=up why=x time=1 up=1", "v=1 state=odd why=x time=1 up=1",
                "v=1 state=up time=1 up=1", "v=1 state=up why=x time=z up=1", "v=1 state=up why=x time=1",
                "v=1 state=up why=x time=1 up=-5", "v=1 state=up why= time=1 up=1"}) {
            check(Alive.parse(bad) == null, "damaged record: " + bad);
        }
        // boot reasons (bootstat): orderly = init carried out a request
        check(Alive.orderly("reboot,userrequested", "", "") && Alive.orderly("shutdown,userrequested", "", "")
                && Alive.orderly("reboot,lumen-ota", "", "") && Alive.orderly("reboot,adb", "", "reboot")
                && Alive.orderly("reboot,", "", "") && Alive.orderly("shutdown", "", "") && Alive.orderly("recovery", "", "")
                && Alive.orderly("bootloader", "", "") && Alive.orderly("fastboot", "", ""), "orderly init reasons");
        check(!Alive.orderly("reboot", "reboot", "reboot") && !Alive.orderly("kernel_panic", "", "")
                && !Alive.orderly("watchdog", "", "") && !Alive.orderly("cold,powerkey", "", "") && !Alive.orderly("", "", "")
                && !Alive.orderly(null, null, null) && !Alive.orderly("rebooting", "", ""), "power cut and kernel reasons");
        check(!Alive.orderly("reboot,powerloss", "", "smpl") && !Alive.orderly("reboot,longkey", "", "")
                && !Alive.orderly("reboot,undervoltage", "", "") && !Alive.orderly("shutdown,thermal", "", ""), "hardware sub reasons");
        check(!Alive.orderly("reboot,0xf1", "reboot,0xf1", "0xF1") && Alive.orderly("reboot,0xf1", "", ""),
                "an unknown bootloader reason that bootstat echoed");
        check(Alive.orderly("reboot,adb", "reboot,adb", "reboot,adb"), "a bootloader that passes the command on");
        check(Alive.orderly("", "reboot,userrequested", "") && !Alive.orderly("", "reboot", ""), "sys.boot.reason when .last is empty");
        check(!Alive.orderly("reboot", "reboot,userrequested", ""), "sys.boot.reason.last wins");
        check(Alive.orderly(" Reboot,UserRequested ", "", ""), "reasons are normalized like bootstat");
        // one start or another
        Alive up1 = new Alive(Alive.UP, "beat", t0, 7_200_000L, boot1, HOME, false);
        check(Alive.sameBoot(up1, boot1, 1) && !Alive.sameBoot(up1, boot2, 9_000_000L), "the boot id decides");
        Alive noId = new Alive(Alive.UP, "beat", t0, 100, "", "", false);
        check(Alive.sameBoot(noId, boot2, 200) && !Alive.sameBoot(noId, boot2, 50) && !Alive.sameBoot(up1, "", 60_000L),
                "without a boot id the time since the start decides");
        check(Alive.stopped(up1, boot2, 30_000, "reboot", "reboot", "reboot"), "UP, then a power cut = stop");
        check(!Alive.stopped(up1, boot1, 9_000_000L, "reboot", "", ""), "the same start = no stop");
        check(!Alive.stopped(up1, boot2, 30_000, "reboot,adb", "", ""), "an init reboot = no stop");
        check(!Alive.stopped(new Alive(Alive.CLEAN, "screen_off", t0, 1, boot1, "", false), boot2, 30_000, "reboot", "", ""),
                "CLEAN = no stop");
        check(!Alive.stopped(null, boot2, 30_000, "reboot", "", ""), "no record = no stop");
        check(AliveState.beats(true) && !AliveState.beats(false), "beats only while the screen is on");
        // the incident and its text
        String pending = a.line() + "\nfound=" + (t0 + 600_000) + "\nsys.boot.reason.last=reboot\nsys.boot.reason=reboot"
                + "\nro.boot.bootreason=reboot\npersist.sys.boot.reason=-\n";
        Incident i = Alive.incident(pending, StartEnd.UNKNOWN, MSK);
        check(i != null && Alive.STOP_TAG.equals(i.tag) && i.kind == ReportKind.BOOT && i.time == t0
                && "boot:unexpected_stop".equals(i.key()), "stop incident: kind boot, time of the last sign of life");
        String txt = i == null ? "" : i.detail;
        check(txt.contains("stopped without shutting down") && txt.contains("Last sign of life: 2025-11-14 06:00:00 UTC (09:00:00 local time, UTC+03:00), 1 h 0 min after that start")
                && txt.contains("Input: HDMI") && txt.contains("App in front: " + Alive.HDMI_VIEWER) && txt.contains("Screensaver: on")
                && txt.contains("Noticed at the next start: 2025-11-14 06:10:00 UTC")
                && txt.contains("sys.boot.reason.last=reboot sys.boot.reason=reboot ro.boot.bootreason=reboot persist.sys.boot.reason=none"),
                "stop text: time, app, input, screensaver, boot reasons\n" + txt);
        check(!txt.contains(";") && !txt.contains("\u2014") && !txt.contains("\u2013"), "stop text: plain, no semicolons or dashes");
        check(Alive.incident(null, StartEnd.UNKNOWN, MSK) == null && Alive.incident("garbage\nfound=1", StartEnd.UNKNOWN, MSK) == null, "no or damaged pending stop");
        Incident fromApp = Alive.incident(new Alive(Alive.UP, "beat", t0, 60_000, boot1, HOME, false).line() + "\nfound=x\n", StartEnd.UNKNOWN, MSK);
        check(fromApp != null && fromApp.detail.contains("Input: an app") && fromApp.detail.contains("Screensaver: off")
                && !fromApp.detail.contains("Noticed at"), "stop text of an app, damaged lines skipped");
        // consent and the clock (AutoReports.scan)
        check(AutoPolicy.withStop(true, i) && !AutoPolicy.withStop(false, i) && !AutoPolicy.withStop(true, null),
                "the stop goes in with consent only (switch off drops it)");
        check(!AutoPolicy.dropBoxScan(true, t0 + 1, t0) && !AutoPolicy.dropBoxScan(true, 0, t0)
                && !AutoPolicy.dropBoxScan(false, t0 - 1, t0) && AutoPolicy.dropBoxScan(true, t0 - 1, t0), "DropBox scan rules");
        long reset = 946_684_800_000L;                       // a clock back at 2000 after a power cut
        List<Incident> p = AutoPolicy.pick(Collections.singletonList(i), "", reset);
        check(!AutoPolicy.dropBoxScan(true, t0, reset) && p.size() == 1 && p.get(0) == i, "a reset clock still reports the stop");
        check(AutoPolicy.pick(Collections.singletonList(i), AutoPolicy.record("", p, t0), t0 + 1000).isEmpty(),
                "one stop report per day");
        // DropBox records after a stop
        List<String> stop = Arrays.asList(IncidentScan.autoTags(true, true)), restart = Arrays.asList(IncidentScan.autoTags(true, false));
        check(IncidentScan.autoTags(false, false).length == 9 && stop.contains("SYSTEM_BOOT") && !restart.contains("SYSTEM_BOOT")
                && stop.contains("SYSTEM_TOMBSTONE") && restart.contains("SYSTEM_TOMBSTONE"), "SYSTEM_BOOT only after a stop, native crashes after any restart");
        check(IncidentScan.bootRecord("SYSTEM_BOOT", t0, t0) && IncidentScan.bootRecord("SYSTEM_LAST_KMSG", t0 + 1, t0)
                && !IncidentScan.bootRecord("SYSTEM_BOOT", t0 - 1, t0) && !IncidentScan.bootRecord("system_app_crash", t0, t0),
                "start records of this start only");
        // the files
        File dir = Files.createTempDirectory("alive").toFile();
        try {
            File f = new File(dir, "x");
            check(AliveFile.read(f) == null, "missing file");
            check(AliveFile.write(f, "one") && AliveFile.write(f, "two") && "two".equals(AliveFile.read(f))
                    && !new File(dir, "x.tmp").exists(), "write replaces, no temp file left");
            Files.write(f.toPath(), new byte[70 * 1024]);
            check(AliveFile.read(f) == null, "an oversized file is not read");
        } finally {
            deleteTree(dir);
        }
    }

    @Test void severalStartsOfOneProjector() throws Exception {
        File dir = Files.createTempDirectory("alivestarts").toFile();
        try {
            // the freeze: UP with beats, then nothing, then the plug (X50: bare "reboot" everywhere)
            Unit u = new Unit(new File(dir, "freeze"));
            new File(dir, "freeze").mkdirs();
            check(!u.start(CUT) && !u.pending.exists(), "first start ever: nothing to report");
            check(Alive.UP.equals(u.mark().state) && "start".equals(u.mark().why), "UP from the start");
            u.beats(3);
            long lastBeat = u.mark().time;
            check(Alive.UP.equals(u.mark().state) && "beat".equals(u.mark().why) && u.mark().up == 25_000 + 3 * AliveState.BEAT_MS,
                    "beats refresh the record");
            check(u.start(CUT) && u.pending.exists(), "freeze and power pull: noticed at the next start");
            check(!u.process(CUT), "the app process again in the same start: no second stop");
            Incident i = u.take();
            check(i != null && i.time == lastBeat && i.detail.contains("App in front: " + HOME) && i.detail.contains("Input: an app"),
                    "the stop holds the last beat and the app");
            check(!u.process(CUT) && !u.pending.exists(), "max one per start");
            u.ev(AliveState.SCREEN_OFF);
            check(!u.start(CUT) && !u.pending.exists(), "a start after a normal standby: nothing");
            // the record of the look itself: a process that dies right after the check still counts the start as seen
            Unit k = unit(dir, "look");
            k.start(CUT);
            k.beats(1);
            k.boot = "boot-x";
            k.up = 20_000;
            check(Alive.bootCheck(k.marker, k.pending, k.boot, k.up, k.clock, IMAGE, CUT), "check of a new start");
            check(!Alive.bootCheck(k.marker, k.pending, k.boot, k.up, k.clock, IMAGE, CUT), "a second look in that start (process died before START)");
            Unit same = unit(dir, "same");
            same.start(CUT);
            same.beats(1);
            Alive before = same.mark();
            check(!Alive.bootCheck(same.marker, same.pending, same.boot, same.up, same.clock, IMAGE, CUT) && same.mark() != null
                    && same.mark().line().equals(before.line()), "a look in the same start leaves the record alone");
            // standby by screen off (sleep, STR): CLEAN, a power pull in standby is no stop
            Unit s = unit(dir, "standby");
            s.start(CUT);
            s.beats(1);
            s.interactive = false;
            s.ev(AliveState.SCREEN_OFF);
            check(Alive.CLEAN.equals(s.mark().state) && "screen_off".equals(s.mark().why), "screen off: CLEAN");
            check(!s.start(CUT), "standby, then the plug: no stop");
            // lamp-only standby (Z9X, HB, Play 6: Android stays awake, STANDBY_CHANGED true)
            Unit l = unit(dir, "lamp");
            l.start(CUT);
            l.ev(AliveState.STANDBY_ON);
            Alive lamp = l.mark();
            check(Alive.CLEAN.equals(lamp.state) && "standby".equals(lamp.why), "lamp-only standby: CLEAN");
            l.beats(3);
            check(l.mark().line().equals(lamp.line()), "no writes while in lamp-only standby");
            l.ev(AliveState.SCREEN_ON);
            check(Alive.CLEAN.equals(l.mark().state), "screen on during lamp-only standby stays CLEAN");
            check(!l.process(CUT) && Alive.CLEAN.equals(l.mark().state) && "standby".equals(l.mark().why),
                    "the app process again during lamp-only standby: still CLEAN");
            check(!l.start(CUT), "lamp-only standby, then the plug: no stop");
            l.ev(AliveState.STANDBY_ON);
            l.ev(AliveState.STANDBY_OFF);
            check(Alive.UP.equals(l.mark().state) && "standby_off".equals(l.mark().why), "standby ends: UP");
            l.ev(AliveState.STANDBY_ON);
            l.interactive = false;
            l.ev(AliveState.SCREEN_OFF);
            l.interactive = true;
            l.ev(AliveState.SCREEN_ON);
            check(Alive.UP.equals(l.mark().state), "a real screen off ends a lamp-only standby");
            // boot dark (Z9X and HB after an update restart): the standby screen is in front before this process listens
            Unit d = unit(dir, "dark");
            d.front = Alive.STANDBY_ACTIVITY;
            d.start(CUT);
            check(Alive.CLEAN.equals(d.mark().state) && AliveState.STANDBY_SCREEN.equals(d.mark().why), "standby screen in front: CLEAN");
            d.beats(2);
            check(Alive.CLEAN.equals(d.mark().state), "still CLEAN while it stays");
            check(!d.start(CUT), "standby screen, then the plug: no stop");
            d.front = HOME;
            d.beats(1);
            check(Alive.UP.equals(d.mark().state), "the standby screen went away: the next beat says UP");
            // update reboot (lumen-updater: PowerManager.reboot, ACTION_SHUTDOWN), then Play 6 ends its standby quietly
            Unit o = unit(dir, "ota");
            o.start(CUT);
            o.beats(2);
            o.ev(AliveState.SHUTDOWN);
            o.ev(AliveState.STANDBY_OFF);
            o.ev(AliveState.SCREEN_ON);
            check(Alive.CLEAN.equals(o.mark().state) && "shutdown".equals(o.mark().why), "update reboot: CLEAN, and it stays CLEAN");
            check(!o.start(CUT), "update reboot: no stop even with a bare reboot reason");
            // user restart and menu power off (both ShutdownThread), and their init reasons
            Unit r = unit(dir, "restart");
            r.start(CUT);
            r.ev(AliveState.SHUTDOWN);
            check(!r.start("reboot,userrequested", "reboot,userrequested", "reboot", ""), "user restart: no stop");
            r.ev(AliveState.REBOOT);
            check(Alive.CLEAN.equals(r.mark().state) && !r.start(CUT), "ACTION_REBOOT: CLEAN");
            r.ev(AliveState.SHUTDOWN);
            check(!r.start("shutdown,userrequested", "shutdown,userrequested", "", ""), "menu power off: no stop");
            // an init reboot without ShutdownThread (adb reboot, the boot gates): the record says UP, the reason saves it
            Unit n = unit(dir, "init");
            n.start(CUT);
            n.beats(1);
            check(!n.start("reboot,adb", "reboot,adb", "reboot", "") && !n.pending.exists(), "init reboot: no stop");
            n.beats(1);
            check(!n.start("reboot,lumen-ota-rollback", "", "", ""), "boot gate rollback: no stop");
            n.beats(1);
            check(n.start("kernel_panic", "kernel_panic", "kernel_panic", ""), "kernel panic while UP: stop");
            // screensaver and HDMI
            Unit h = unit(dir, "hdmi");
            h.front = Alive.HDMI_VIEWER;
            h.start(CUT);
            h.ev(AliveState.DREAM_ON);
            check(Alive.UP.equals(h.mark().state) && h.mark().screensaver && h.mark().hdmi, "screensaver: UP, flag on");
            check(h.start(CUT), "freeze in the screensaver: stop");
            Incident hi = h.take();
            check(hi != null && hi.detail.contains("Input: HDMI") && hi.detail.contains("Screensaver: on"), "HDMI and screensaver in the text");
            h.ev(AliveState.DREAM_ON);
            h.ev(AliveState.DREAM_OFF);
            check(!h.mark().screensaver, "screensaver off again");
            // damaged or missing record: nothing
            Unit g = unit(dir, "garbled");
            Files.write(g.marker.toPath(), "v=1 state=up why=beat time=x".getBytes(StandardCharsets.UTF_8));
            check(!g.start(CUT) && !g.pending.exists(), "damaged record: no stop");
            g.marker.delete();
            check(!g.start(CUT) && Alive.UP.equals(g.mark().state), "missing record: no stop, a new one");
            // a clock reset by the power cut: the stop is still noticed, its time is the last beat
            Unit c = unit(dir, "clock");
            c.start(CUT);
            c.beats(1);
            long beat = c.mark().time;
            c.clock = 946_684_800_000L;
            check(c.start(CUT), "a reset clock at the next start: stop");
            Incident ci = c.take();
            check(ci != null && ci.time == beat && ci.time > c.clock, "the stop keeps the time of the last beat");
        } finally {
            deleteTree(dir);
        }
    }

    /** Two of three automatic reports of a start were about a plug that somebody had pulled. */
    @Test void aPulledPlugIsNoFault() throws Exception {
        String ends = "boot-1 power\nboot-2 asleep\nboot-3 silent\nboot-4 kept\nboot-5 unknown\nboot-6 odd\nboot-10 kept\n";
        check(StartEnd.of(ends, "boot-1") == StartEnd.POWER && StartEnd.of(ends, "boot-2") == StartEnd.ASLEEP && StartEnd.of(ends, "boot-3") == StartEnd.SILENT
                && StartEnd.of(ends, "boot-10") == StartEnd.KEPT, "the word of the very start");
        for (String boot : new String[] {"boot-5", "boot-6", "boot-7", "", null}) check(StartEnd.of(ends, boot) == StartEnd.UNKNOWN, "nothing is known about " + boot);
        check(StartEnd.of(null, "boot-1") == StartEnd.UNKNOWN, "an image without the file");
        check(!StartEnd.POWER.fault() && !StartEnd.ASLEEP.fault() && StartEnd.SILENT.fault() && StartEnd.KEPT.fault() && StartEnd.UNKNOWN.fault(), "what gets a report");

        File dir = Files.createTempDirectory("plug").toFile();
        try {
            Unit u = new Unit(dir);
            u.start(CUT);
            u.beats(2);
            check(u.start(CUT), "the record still says UP");
            // it is on for a moment and goes off in the usual way before anybody looks, so two starts lie behind the look
            u.ev(AliveState.SHUTDOWN);
            check(!u.start("shutdown,userrequested", "", "", ""), "the start between ended in order");
            String pending = AliveFile.read(u.pending);
            Alive stopped = Alive.parse(pending);
            check(stopped != null && "boot-1".equals(stopped.boot), "it is still about the first of the three");
            check(!Alive.fault(pending, StartEnd.of("boot-1 power\nboot-2 kept\n", stopped.boot)), "the plug, whatever the start between left in memory");
            check(Alive.fault(pending, StartEnd.of("boot-1 kept\nboot-2 power\n", stopped.boot)), "a freeze");
            check(Alive.fault(pending.replace("sys.boot.reason=reboot", "sys.boot.reason=kernel_panic,null"), StartEnd.POWER), "a panic that the boot reason names");
            Incident i = Alive.incident(pending, StartEnd.KEPT, MSK);
            check(i != null && "boot-1".equals(i.boot) && i.ofAnEarlierStart() && i.detail.contains("the power was never gone"), "the report knows the start and that it had power");
            Incident silent = Alive.incident(pending, StartEnd.SILENT, MSK);
            check(silent != null && silent.detail.contains("Android stopped writing its log"), "a freeze, and then the plug");
        } finally {
            deleteTree(dir);
        }
    }

    /** A start can end before anybody has looked, or while the report about the one before is made. */
    @Test void aStopWaitsBehindThoseThatNobodyHasReported() throws Exception {
        File dir = Files.createTempDirectory("stops").toFile();
        try {
            Unit u = new Unit(dir);
            u.start(CUT);
            u.beats(1);
            u.start(CUT);
            String first = AliveFile.read(u.pending);
            u.ev(AliveState.SHUTDOWN);
            u.start("shutdown,userrequested", "", "", "");
            check(first.equals(AliveFile.read(u.pending)), "a start that ended in order leaves it alone");
            u.start("kernel_panic", "kernel_panic", "", "");
            List<String> all = Alive.stops(AliveFile.read(u.pending));
            check(all.size() == 2 && all.get(0).equals(first) && "boot-3".equals(Alive.parse(all.get(1)).boot), "each with what belongs to it, oldest first\n" + all);
            check(Alive.incident(all.get(0), StartEnd.KEPT, MSK).detail.contains("sys.boot.reason.last=reboot ")
                    && Alive.incident(all.get(1), StartEnd.KEPT, MSK).detail.contains("sys.boot.reason.last=kernel_panic "), "the reasons of its own");
            for (int k = 0; k < 9; k++) u.start(CUT);
            all = Alive.stops(AliveFile.read(u.pending));
            check(all.size() == Alive.MAX_STOPS && "boot-12".equals(Alive.parse(all.get(all.size() - 1)).boot), "the newest of a projector that never gets so far");
            check(Alive.stops(null).isEmpty() && Alive.stops("").isEmpty() && Alive.stops("garbage\nfound=1\n").isEmpty(), "nothing there");
            check(Alive.stops("v=1 state=up why=beat time=x\nfound=1\n" + first).equals(List.of(first)), "a damaged one takes no other with it");
        } finally {
            deleteTree(dir);
        }
    }

    /** Without power the clock falls back to the time of the image. That tells a plug from a freeze where the image itself does not know. */
    @Test void theClockOfTheImageIsASecondWitness() throws Exception {
        check(Alive.clockOfImage(IMAGE, 1, IMAGE) && Alive.clockOfImage(IMAGE + 20_000, 25_000, IMAGE), "the clock has gone on since that start alone");
        check(!Alive.clockOfImage(IMAGE - 1, 25_000, IMAGE) && !Alive.clockOfImage(IMAGE + 25_001, 25_000, IMAGE), "a clock that somebody has set");
        check(!Alive.clockOfImage(IMAGE, 25_000, 0), "the time of the image is not known");

        File dir = Files.createTempDirectory("clock").toFile();
        try {
            // the first plug of a new installation, after an evening with the right time
            Unit u = unit(dir, "evening");
            u.start(CUT);
            u.beats(6);
            u.clock = IMAGE - 60_000 + 9_000;                               // start() lets a minute go by
            check(u.start(CUT), "the record says UP");
            String pending = AliveFile.read(u.pending);
            check(!Alive.fault(pending, StartEnd.UNKNOWN) && !Alive.fault(pending, StartEnd.POWER), "the power was gone");
            check(Alive.fault(pending, StartEnd.SILENT) && Alive.fault(pending, StartEnd.KEPT), "a freeze that somebody ended with the plug, and one that was seen");
            for (String panic : new String[] {"kernel_panic", "watchdog"})
                for (StartEnd end : StartEnd.values())
                    check(Alive.fault(pending.replace("sys.boot.reason=reboot", "sys.boot.reason=" + panic), end), panic + " and " + end);
            String txt = Alive.incident(pending, StartEnd.SILENT, MSK).detail;
            check(txt.contains("Last sign of life: 2025-11-14 07:01:00 UTC (10:01:00 local time, UTC+03:00), 1 h 0 min after that start"), "that day is known\n" + txt);
            check(txt.contains("Noticed at the next start: date not known\n") && txt.contains("its image was made, 2025-10-05 06:00:00 UTC"), "this one is not\n" + txt);

            // a socket that is switched off after use: both starts begin with the clock of the image
            Unit s = unit(dir, "socket");
            s.clock = IMAGE - 60_000 + 9_000;
            s.start(CUT);
            s.clock = IMAGE - 60_000 + 8_000;
            check(s.start(CUT), "the clock is even a second behind that of the start before");
            pending = AliveFile.read(s.pending);
            check(!Alive.fault(pending, StartEnd.UNKNOWN), "the power was gone");
            txt = Alive.incident(pending, StartEnd.KEPT, MSK).detail;
            check(txt.contains("Last sign of life: date not known, 0 h 0 min after that start\n") && !txt.contains("2025-10-05 06:00:09"), "no date that is none\n" + txt);

            // a freeze that restarted by itself keeps the clock, and nobody can tell where nothing else is known
            Unit f = unit(dir, "freeze");
            f.start(CUT);
            f.beats(1);
            check(f.start(CUT) && Alive.fault(AliveFile.read(f.pending), StartEnd.UNKNOWN), "the clock is right: a report, as before");
            check(!Alive.incident(AliveFile.read(f.pending), StartEnd.UNKNOWN, MSK).detail.contains("not known"), "and it has its date");
        } finally {
            deleteTree(dir);
        }
    }

    private static void deleteTree(File f) {
        File[] fs = f.listFiles();
        if (fs != null) for (File x : fs) deleteTree(x);
        f.delete();
    }
}
