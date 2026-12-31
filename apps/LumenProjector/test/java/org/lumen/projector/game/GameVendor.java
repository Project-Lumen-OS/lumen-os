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
    /** What the vendor says to a write, setters to which it says no, and setters that get lost on the way. */
    boolean yes = true;
    final Set<String> refuses = new HashSet<>(), lost = new HashSet<>();
    /** Right after every setter. */
    Runnable written = () -> { };
    /** A new speed is read after this time only: the vendor applies the picture again first. */
    long speedTakes;
    boolean runs = true, auto;
    /** The speed that getGameModeProp tells, when it is another one than getGameModeOption's. */
    int otherSpeed = -1;
    /** The keystone is the full frame, 3D is on, the picture of the input is up. */
    boolean fullFrame = true, stereo, ready = true, noLink;
    /** Once, right after this getter has answered: what happens in the middle of a job. */
    final Map<String, Runnable> then = new HashMap<>();
    /** 1/100 Hz of the input. */
    int rate = 6_000;
    /** A start of the game mode turns Ultra 120 Hz off; the game mode does not go off. */
    boolean gameEndsUltra, stays;
    int[] signal = {3840, 2160, 11988}, area = {0, 257, 3840, 1646};
    final Picture picture = new Picture();
    private final Map<Integer, int[]> inputs = new HashMap<>();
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

    /** The table of the styles in this vendor's file: the four sliders, the gains and the offsets of the white balance. */
    static final int[][] STYLES = {{50, 50, 55, 30, 50, 50, 50, 50, 50, 50}, {50, 53, 55, 50, 36, 40, 50, 50, 50, 50}, {50, 50, 50, 30, 50, 36, 34, 50, 50, 50},
            {50, 50, 50, 50, 50, 50, 50, 50, 50, 50}, {50, 53, 50, 50, 50, 50, 50, 50, 50, 50}};

    static int[] styles(int style, int port) { return STYLES[style]; }

    /** The picture settings: what the vendor keeps for the picture mode on screen, which the rows read, and what the picture has. */
    static final class Picture implements PictureValues {
        static final int NO_STYLE = -1;
        int[] defaults = {50, 50, 50, 50, 50, 50, 50, 50, 50, 50}, kept = defaults.clone(), screen = defaults.clone();
        final Map<Integer, int[]> points = new HashMap<>(), colors = new HashMap<>();
        /** The dynamic black and its level; null: a projector without it. */
        int[] black = {1, 3};
        /** The style that the vendor put on the screen last; it does not take the same one twice. */
        int last = NO_STYLE;
        boolean hdrScreen = true, noWhite;
        /** Where nothing of the dynamic black is owed to the user any more. */
        final List<String> settled = new ArrayList<>();
        final List<String> calls = new ArrayList<>();

        /** The vendor loads the picture mode: what it keeps is on the screen. */
        void load() { screen = kept.clone(); }

        /** Another input and back. */
        void leaves() {
            last = NO_STYLE;
            load();
        }

        /** setGamePictureMode: the table of the style on the screen, and nothing kept. */
        private void style(int style) {
            if (style == last) return;
            last = style;
            screen = STYLES[style].clone();
        }

        /** ResetPictureToDefault of the values {@code from} .. {@code to}: the dynamic black goes with it, in a game the picture does not follow. */
        boolean reset(int from, int to, boolean game) {
            calls.add("reset");
            if (black != null) black = new int[] {0, 1};
            for (int i = from; i < to; i++) kept[i] = defaults[i];
            if (!game) load();
            hdrScreen = false;
            return true;
        }

        List<String> calls() {
            List<String> out = new ArrayList<>(calls);
            calls.clear();
            return out;
        }

        @Override public int single(int item) {
            if (noWhite && item >= WHITE) throw new IllegalStateException("no such row on this model");
            return kept[item];
        }

        @Override public void setSingle(int item, int value) {
            calls.add(item + "=" + value);
            kept[item] = screen[item] = value;
        }

        @Override public int[] levels() { return new int[] {5, 100}; }
        @Override public int[] point(int level) { return points.getOrDefault(level, new int[] {50, 50, 50}); }
        @Override public void setPoint(int level, int red, int green, int blue) { calls.add(level + "%=" + red + "," + green + "," + blue); }
        @Override public int[] colors(int kind) { return colors.getOrDefault(kind, new int[] {50, 50, 50, 50, 50, 50, 50}); }
        @Override public void setColors(int kind, int[] all) { calls.add("colours " + kind + "=" + java.util.Arrays.toString(all)); }
        @Override public int[] black() { return black == null ? null : black.clone(); }
        @Override public void setBlack(int[] was) { black = was.clone(); }
        @Override public void blackReset(boolean everywhere) { settled.add(everywhere ? "everywhere" : "on screen"); }
        @Override public void screenAgain() { hdrScreen = true; }
    }

    @Override public PictureValues picture() { return picture; }

    /** The vendor keeps the game mode for each input: {@code port} is on the window now, 0 for the apps. */
    void shows(int port) {
        inputs.put(has.get("source"), new int[] {bit(runs), bit(auto), has.getOrDefault("speed", 0)});
        int[] i = inputs.getOrDefault(port, new int[] {0, 1, 0});
        has.put("source", port);
        runs = i[0] == 1;
        auto = i[1] == 1;
        has.put("speed", i[2]);
    }

    /** The HAL thread and the thread of the session, with a clock that jumps from job to job. */
    static final class Lane implements GameLane, GameTimer {
        private static final class Waiting {
            final long at;
            final Job job;
            final Runnable lost;
            /** Of the other thread, which does not need the HAL. */
            final Runnable own;

            Waiting(long at, Job job, Runnable lost, Runnable own) {
                this.at = at;
                this.job = job;
                this.lost = lost;
                this.own = own;
            }
        }

        private final List<Waiting> queue = new ArrayList<>();
        GameVendor vendor;
        long now;
        boolean away;

        @Override public void post(String what, long ms, Job job, Runnable lost) { queue.add(new Waiting(now + ms, job, lost, null)); }

        @Override public void later(Runnable r, long ms) {
            queue.removeIf(w -> w.own == r);
            queue.add(new Waiting(now + ms, null, null, r));
        }

        @Override public long now() { return now; }

        private final List<String> log = new ArrayList<>();

        @Override public void log(String line) { log.add(line); }

        /** The lines since the last look. */
        List<String> log() {
            List<String> out = new ArrayList<>(log);
            log.clear();
            return out;
        }

        /** How often a menu was told to read again. */
        int moved;

        @Override public void moved() { moved++; }

        /** Everything that is due until {@code ms} from now, in its order. */
        void run(long ms) {
            long end = now + ms;
            while (true) {
                Waiting next = null;
                for (Waiting w : queue) if (w.at <= end && (next == null || w.at < next.at)) next = w;
                if (next == null) break;
                queue.remove(next);
                now = Math.max(now, next.at);
                if (next.own != null) { next.own.run(); continue; }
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
        int answer = has.getOrDefault(what, 0);
        answered(what);
        return answer;
    }

    private void answered(String what) {
        Runnable r = then.remove(what);
        if (r != null) r.run();
    }

    private boolean set(String what, int value) {
        calls.add(what + "=" + value);
        arrives(what);
        if (!deaf.contains(what)) has.put(what, value);
        written.run();
        return takes(what);
    }

    private void arrives(String what) { if (lost.contains(what)) throw new IllegalStateException(what + " got lost"); }

    private boolean takes(String what) { return yes && !refuses.contains(what); }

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
        arrives("speed");
        if (!deaf.contains("speed")) {
            coming = option;
            since = lane.now;
        }
        return takes("speed");
    }

    @Override public int[] gameProp() {
        calls.add("game?");
        if (silent.contains("game")) throw new IllegalStateException("the game mode does not answer");
        int[] answer = {runs ? 0 : 1, bit(auto), otherSpeed >= 0 ? otherSpeed : has.getOrDefault("speed", 0)};
        answered("game");
        return answer;
    }

    @Override public boolean gameStateSet(boolean on) {
        calls.add("game=" + (on ? "on" : "off"));
        arrives("game");
        if (on || !stays) runs = on;
        if (on && gameEndsUltra) has.put("ultra", 0);
        written.run();
        return takes("game");
    }

    @Override public boolean gameTypeSet(boolean auto) {
        calls.add("type=" + (auto ? "auto" : "manual"));
        this.auto = auto;
        return takes("type");
    }

    @Override public void cornerReset() {
        calls.add("keystone reset");
        if (silent.contains("keystone")) throw GameHal.none("setIChipReset");
        arrives("keystone");
    }

    @Override public Boolean fullFrame() { return fullFrame; }

    @Override public GameLink link() {
        calls.add("link?");
        GameLink answer = noLink ? null : new GameLink(ready, ready ? rate : 0, "test");
        answered("link");
        return answer;
    }

    @Override public boolean stereo() { return stereo; }
    @Override public Boolean ultra120() { return get("ultra") == 1; }
    @Override public boolean ultra120On() { return set("ultra", 1); }
    @Override public boolean allm() { return get("switch") == 1; }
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
        picture.style(style);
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
