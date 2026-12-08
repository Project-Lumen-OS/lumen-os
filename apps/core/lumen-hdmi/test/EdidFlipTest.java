// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.hdmi;

import java.util.ArrayList;
import java.util.List;

/**
 * Host test of EdidFlip (apps/core/lumen-hdmi/test/run.sh): the relink's EDID flip and the write back of the user's
 * version, with the AVS report of 2026-12-07 replayed (after a few rounds of the lamp-only standby and reboots every
 * film played in SDR): a write back that fails, then the next session's relink, must never keep the flipped
 * Compatible (HDMI 1.4, no HDR in the EDID) as the user's version.
 */
public final class EdidFlipTest {
    /** X50 family and HB TV 39 / 40, Z9X 660 / 661: Compatible 0 (HDMI 1.4), Enhanced 1 (HDMI 2.0). */
    private static final int COMPATIBLE = 0, ENHANCED = 1;
    private static int checks, failures;

    private static void check(boolean ok, String what) {
        checks++;
        if (!ok) {
            failures++;
            System.out.println("FAIL " + what);
        }
    }

    /** The vendor's stored EDID version; {@code deaf}: writes change nothing (HAL gone, another input on screen). */
    static final class Vendor implements RelinkHost.Vendor {
        int raw;
        boolean deaf, unreadable;
        final List<Integer> writes = new ArrayList<>();

        Vendor(int raw) { this.raw = raw; }

        @Override public int signalStatus() { return HdmiLink.STABLE; }

        @Override public int edidVersion() throws Exception {
            if (unreadable) throw new IllegalStateException("HAL gone");
            return raw;
        }

        @Override public boolean setEdidVersion(int v) {
            writes.add(v);
            if (deaf) return false;
            raw = v;
            return true;
        }

        @Override public int[] edidVersions() { return new int[] {COMPATIBLE, ENHANCED}; }
    }

    /** The app's preferences: K_PENDING and K_USER. */
    static final class Store implements EdidFlip.Store {
        boolean pending;
        int user = -1;
        boolean refuse;

        @Override public boolean pending() { return pending; }

        @Override public int user() { return user; }

        @Override public boolean save(int u) {
            if (refuse) return false;
            pending = true;
            user = u;
            return true;
        }

        @Override public void clear() { pending = false; }
    }

    private static final List<String> LINES = new ArrayList<>();
    private static final EdidFlip.Log LOG = new EdidFlip.Log() {
        @Override public void info(String line) { LINES.add("I " + line); }

        @Override public void warn(String line) { LINES.add("W " + line); }
    };
    private static long paused;
    private static final EdidFlip.Pause PAUSE = ms -> paused += ms;

    private static int flip(Vendor v, Store s) {
        return EdidFlip.flip(v, s, LOG, PAUSE, COMPATIBLE, ENHANCED, 1);
    }

    private static boolean restore(Vendor v, Store s, String why) {
        return EdidFlip.restore(v, s, LOG, PAUSE, why);
    }

    public static void main(String[] args) {
        // one relink: Enhanced saved, Compatible written, Enhanced back after the hold
        Vendor v = new Vendor(ENHANCED);
        Store s = new Store();
        check(flip(v, s) == ENHANCED, "flip returns the user's version");
        check(v.raw == COMPATIBLE && s.pending && s.user == ENHANCED, "flipped to Compatible, Enhanced saved");
        check(restore(v, s, "relink") && v.raw == ENHANCED && !s.pending, "Enhanced back, nothing owed");

        // the user's own Compatible: flipped to Enhanced and back to Compatible
        v = new Vendor(COMPATIBLE);
        s = new Store();
        check(flip(v, s) == COMPATIBLE && v.raw == ENHANCED, "Compatible flips to Enhanced");
        check(restore(v, s, "relink") && v.raw == COMPATIBLE, "the user's Compatible back");

        // the AVS report: the write back fails (deaf vendor), the next session relinks while it is owed
        v = new Vendor(ENHANCED);
        s = new Store();
        flip(v, s);
        v.deaf = true;
        paused = 0;
        check(!restore(v, s, "relink"), "a deaf vendor: the write back stays owed");
        check(paused == EdidFlip.RETRY_MS, "one pause between the two attempts");
        check(s.pending && s.user == ENHANCED && v.raw == COMPATIBLE, "Enhanced still owed, the vendor on Compatible");
        int writes = v.writes.size();
        check(flip(v, s) < 0, "no flip while the write back still fails");
        check(s.pending && s.user == ENHANCED, "the saved Enhanced is never replaced by the flipped Compatible");
        check(v.writes.size() == writes + 2 && v.writes.get(writes) == ENHANCED,
                "the relink only tried the write back of Enhanced");
        v.deaf = false;                                  // the vendor answers again: the next session relinks
        check(flip(v, s) == ENHANCED, "the next relink first writes Enhanced back, then flips");
        check(v.raw == COMPATIBLE && s.user == ENHANCED, "flipped from the user's Enhanced again");
        check(restore(v, s, "relink") && v.raw == ENHANCED && !s.pending, "the film plays in HDR again: Enhanced kept");

        // a write back owed since the last boot: the start of an HDMI session writes it back
        v = new Vendor(COMPATIBLE);
        s = new Store();
        s.save(ENHANCED);
        check(restore(v, s, "HDMI 1 session") && v.raw == ENHANCED && !s.pending, "owed Enhanced back at the session");
        check(restore(v, s, "again") && v.writes.size() == 1, "nothing owed: no vendor write");

        // a version saved by an older build that is no stock value: dropped, nothing written
        v = new Vendor(ENHANCED);
        s = new Store();
        s.save(2);
        check(restore(v, s, "HAL connect") && !s.pending && v.writes.isEmpty(), "a foreign saved value is dropped");

        // nothing written when the version is unreadable, not a stock value, or cannot be saved
        v = new Vendor(ENHANCED);
        v.unreadable = true;
        s = new Store();
        check(flip(v, s) < 0 && !s.pending && v.writes.isEmpty(), "unreadable: nothing written");
        v = new Vendor(3);                               // a game mode EDID the vendor picked itself
        check(flip(v, s) < 0 && v.writes.isEmpty(), "a game mode EDID: nothing written");
        v = new Vendor(ENHANCED);
        s.refuse = true;
        check(flip(v, s) < 0 && v.writes.isEmpty(), "not saved: nothing written");

        System.out.println("EdidFlipTest: " + checks + " checks, " + failures + " failed");
        if (failures > 0) {
            for (String l : LINES) System.out.println("  " + l);
            System.exit(1);
        }
    }
}
