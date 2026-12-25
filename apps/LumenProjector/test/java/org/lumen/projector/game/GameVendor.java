// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.game;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The vendor of a projector as the game mode sees it: it writes down every call, keeps what it is sent, and is as slow, as deaf or as
 * silent as a test wants.
 */
final class GameVendor implements GameHal {
    /** "vrr?" is a getter, "vrr=1" a setter. */
    final List<String> calls = new ArrayList<>();
    final Map<String, Integer> has = new HashMap<>();
    /** Getters that do not answer, and setters whose value the vendor does not take. */
    final Set<String> silent = new HashSet<>(), deaf = new HashSet<>();
    /** What the vendor says to a write. */
    boolean yes = true;
    /** A new speed is read after this time only: the vendor applies the picture again first. */
    long speedTakes;
    boolean runs = true, auto;
    int[] signal = {3840, 2160, 11988}, area = {0, 257, 3840, 1646};
    private final Lane lane;
    private int coming = -1;
    private long since;

    GameVendor(Lane lane) {
        this.lane = lane;
        lane.vendor = this;
        has.put("source", 1);
        has.put("hdr", 1);
        has.put("lines", 2160);
    }

    /** The HAL thread with a clock that jumps from job to job. */
    static final class Lane implements GameLane {
        private static final class Waiting {
            final long at;
            final Job job;
            final Runnable lost;

            Waiting(long at, Job job, Runnable lost) {
                this.at = at;
                this.job = job;
                this.lost = lost;
            }
        }

        private final List<Waiting> queue = new ArrayList<>();
        GameVendor vendor;
        long now;
        boolean away;

        @Override public void post(String what, long ms, Job job, Runnable lost) { queue.add(new Waiting(now + ms, job, lost)); }

        @Override public long now() { return now; }

        @Override public void log(String line) {}

        /** Everything that is due until {@code ms} from now, in its order. */
        void run(long ms) {
            long end = now + ms;
            while (true) {
                Waiting next = null;
                for (Waiting w : queue) if (w.at <= end && (next == null || w.at < next.at)) next = w;
                if (next == null) break;
                queue.remove(next);
                now = Math.max(now, next.at);
                if (away) { next.lost.run(); continue; }
                try {
                    next.job.run(vendor);
                } catch (Exception e) {
                    throw new AssertionError(e);
                }
            }
            now = end;
        }
    }

    /** The calls since the last look. */
    List<String> calls() {
        List<String> out = new ArrayList<>(calls);
        calls.clear();
        return out;
    }

    /** The setters among them. */
    List<String> writes() {
        List<String> out = calls();
        out.removeIf(c -> c.endsWith("?"));
        return out;
    }

    private int get(String what) {
        calls.add(what + "?");
        if (silent.contains(what)) throw new IllegalStateException(what + " does not answer");
        return has.getOrDefault(what, 0);
    }

    private boolean set(String what, int value) {
        calls.add(what + "=" + value);
        if (!deaf.contains(what)) has.put(what, value);
        return yes;
    }

    private static int bit(boolean on) { return on ? 1 : 0; }

    @Override public int currentInputSource() { return get("source"); }

    @Override public int gameOption() {
        if (coming >= 0 && lane.now - since >= speedTakes) {
            has.put("speed", coming);
            coming = -1;
        }
        return get("speed");
    }

    @Override public boolean gameOptionSet(int option) {
        calls.add("speed=" + option);
        if (!deaf.contains("speed")) {
            coming = option;
            since = lane.now;
        }
        return yes;
    }

    @Override public int[] gameProp() {
        calls.add("game?");
        if (silent.contains("game")) throw new IllegalStateException("the game mode does not answer");
        return new int[] {runs ? 0 : 1, bit(auto), has.getOrDefault("speed", 0)};
    }

    @Override public boolean gameStateSet(boolean on) {
        calls.add("game=" + (on ? "on" : "off"));
        runs = on;
        return yes;
    }

    @Override public boolean gameTypeSet(boolean auto) {
        calls.add("type=" + (auto ? "auto" : "manual"));
        this.auto = auto;
        return yes;
    }

    @Override public void cornerReset() {
        calls.add("keystone reset");
        if (silent.contains("keystone")) throw GameHal.none("setIChipReset");
    }

    @Override public boolean allmStatus(int port) { return get("allm") == 1; }
    @Override public int[] signal() { calls.add("signal?"); return signal; }
    @Override public int hdrType() { return get("hdr"); }
    @Override public int outputFps() { return get("output rate"); }
    @Override public int vrr(int port) { return get("vrr"); }
    @Override public int vrrSet(boolean on, int port) { set("vrr", bit(on)); return 0; }
    @Override public int gamePicture(int port) { return get("pic"); }

    /** A style brings a dynamic contrast of its own, whatever the user's switch says. */
    @Override public int gamePictureSet(int style, int port) {
        set("pic", style);
        has.put("contrast in the picture", 1);
        return 0;
    }

    @Override public boolean darkBoost(int style, int port) { return get("dark of " + style) == 1; }
    @Override public int darkBoostSet(boolean on, int style, int port) { set("dark of " + style, bit(on)); return 0; }
    @Override public int aisr() { return get("sr"); }
    @Override public boolean aisrSet(boolean on) { return set("sr", bit(on)); }
    @Override public int gameSound() { return get("snd"); }
    @Override public boolean gameSoundSet(int mode) { return set("snd", mode); }
    @Override public int hdrMapping() { return get("mapping"); }
    @Override public boolean hdrMappingSet(boolean on) { return set("mapping", bit(on)); }
    @Override public boolean hgig() { return get("hgig") == 1; }
    @Override public boolean hgigSet(boolean on) { return set("hgig", bit(on)); }
    @Override public int colorSpace(int port) { return get("cs"); }
    @Override public int gamutSet(int value) { set("cs", value); return 0; }
    @Override public boolean freeSync() { return get("fs") == 1; }
    @Override public boolean freeSyncSet(boolean on) { return set("fs", bit(on)); }
    @Override public int aspect() { return get("ar"); }
    @Override public boolean aspectGameSet(int value) { return set("ar", value); }
    @Override public boolean dynamicContrast() { return get("contrast") == 1; }

    @Override public boolean dynamicContrastSet(boolean on) {
        has.put("contrast in the picture", bit(on));
        return set("contrast", bit(on));
    }

    @Override public int[] displayArea() { calls.add("area?"); return area == null ? null : area.clone(); }

    @Override public boolean displayAreaSet(int left, int top, int width, int height) {
        calls.add("area=" + left + "," + top + "," + width + "," + height);
        area = new int[] {left, top, width, height};
        return yes;
    }

    @Override public boolean restoreWin(int aspect) {
        calls.add("area of " + aspect);
        area = new int[] {0, 257, 3840, 1646};
        return yes;
    }

    @Override public int panelHeight() { return get("lines"); }
}
