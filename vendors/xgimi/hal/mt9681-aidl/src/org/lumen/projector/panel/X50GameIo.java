// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.os.SystemClock;
import android.util.Log;

import org.lumen.x50.projector.GameBridge;
import org.lumen.x50.projector.GameHal;
import org.lumen.x50.projector.GameSequences;

import java.util.function.Consumer;

/**
 * X50 Ultra (G0111) and Ultra Max (G0100): the X50 side of the shared game menu (apps/core/lumen-menu GameMenu.Io,
 * the design notes), the stock X50 game menu's calls (xhplayer; every call site in
 * devices/g0111/stock analysis), all on the lumen-hal thread through org.lumen.x50.projector.GameBridge:
 *  - speed (lat / hfr): DisplayManager 76, read back by 77; top speed runs the keystone reset first (stock
 *    seTopSpeedGameMode: AK.unAKMode = setIChipReset), 200 ms after a speed level change VRR and the game picture of the
 *    input are sent again (stock afterGameModeApi);
 *  - vrr: TV 145 / 146; pic: TV 147 / 148; dark: TV 149 / 150 with the game picture TV 148 reads; sr: TV 120 / 121;
 *    snd: GA 75 / 76 (off / surround / story / clarity / balanced, the stock X50 list); src = the HDMI port 1..3 (stock TV.inputToInt);
 *  - hdr (stock HDR_SETTINGS of getDianaConfigListV2): off / dynamic tone mapping / HGiG = TV 174(0, mode == 1) then TV
 *    191(mode == 2), read back by 192 and 175(0); only with an HDR10 signal (TV 78 reads 1, stock MutexManager);
 *  - cs (stock COLOR_SPACE_V2 / COLOR_SPACE): DisplayManager 102 switchDispColorSpace(wire), read back by 103
 *    getDispColorSpace(HDMI port, TV 34 picture mode), the picture page's gamut calls; wire by menu value (GmModel CS
 *    order) native 4, BT.2020 1, Adobe RGB 7, DCI-P3 2, Rec.709 3 (which of them a model offers: profile game_menu.cs);
 *  - fs (stock AMD_FREE_SYNC_PREMIUM): TV 172 setAmdFreeSyncState, read back by 173; the fresh read after it re-reads
 *    VRR and HFR as stock OtherViewModel.setAmdFreeSync;
 *  - running: DisplayManager 148 state 0; fps: DisplayManager 179 while VRR is on, else the TV 122 frame rate.
 * None of the item calls was sent by Lumen on an X50 before: GameSequences opens an item only after its getter answered
 * in range this boot and closes it when a read-back disagrees (sr has no gate in the module, so this is its only gate).
 * Refusals as HbGameIo (no HDMI port, TV 4 elsewhere, an item or value off the X50 list, a closed gate): nothing is
 * sent and the menu gets no read-back (its "could not" note). Aspect ratio (stock PICTURE_ASPECT_RATIO): TV 35 with the
 * module's wire (auto 2, 16:9 1, the profile's ar_wide 21:9 5 / 32:9 6), read back by 36, the HDMI row's calls. No console mark on the X50 (no GameProfile). The keystone is never read as full frame here
 * (no allowed panel-size read), so the menu asks before top speed every time, as the X50 game speed row does.
 * Screen shift (stock SCREEN_OFFSET, ScreenOffsetDialog): GameSequences.shift, TV 151 / 41 / 171 and DM 57, only with 21:9 / 32:9.
 */
public final class X50GameIo implements GameMenu.Io {
    private static final String TAG = "LumenGameIo";

    /** One job on the HAL thread with the game calls and the corner reset (GameBridge.Job on the device). */
    interface Job<T> {
        T run(GameHal h, GameSequences.CornerReset reset) throws Exception;
    }

    /** Where jobs run: GameBridge on the device, the calling thread in test/GameTest. */
    interface Runner {
        <T> void query(String what, Job<T> j, Consumer<T> cb);

        void later(String what, Job<?> j, long ms);

        int activePort();

        /** This unit's stock rule "VRR only at top speed", null = not read (GameBridge.vrrTopSpeed on the device). */
        default Boolean vrrTopSpeed() { return null; }
    }

    private static final Runner BRIDGE = new Runner() {
        @Override public <T> void query(String what, Job<T> j, Consumer<T> cb) { GameBridge.query(what, j::run, cb); }

        @Override public void later(String what, Job<?> j, long ms) { GameBridge.later(what, j::run, ms); }

        @Override public int activePort() { return GameBridge.activePort(); }

        @Override public Boolean vrrTopSpeed() { return GameBridge.vrrTopSpeed(); }
    };

    /** The gates of this boot (one per process: the persistent projector app; GameSequences.boot). */
    private static final GameSequences SEQ = GameSequences.boot(new GameSequences.Clock() {
        @Override public long now() { return SystemClock.uptimeMillis(); }

        @Override public void sleep(long ms) { SystemClock.sleep(ms); }
    });

    private final Runner run;
    private final GameSequences seq;

    /** The gates of this boot, shared with the game picture re-send of the vendor events (X50GameAuto). */
    public static GameSequences gates() { return SEQ; }

    public X50GameIo() { this(BRIDGE, SEQ); }

    X50GameIo(Runner run, GameSequences seq) {
        this.run = run;
        this.seq = seq;
    }

    @Override public void read(int port, Consumer<GameMenu.Snap> cb) {
        run.query("game read", (h, k) -> snap(seq.read(h, port)), s -> cb.accept(s == null ? new GameMenu.Snap() : s));
    }

    @Override public void apply(String key, int value, int port, GameMenu.Snap now, GameMenu.ApplyResult cb) {
        final int[] back = {GmModel.BAD};
        run.query("game " + key, (h, k) -> {
            try {
                back[0] = write(h, k, key, value, port);
            } catch (Throwable t) {
                Log.w(TAG, "apply " + key + "=" + value + " on HDMI " + port + ": " + t);
            }
            GameSequences.Read after = seq.read(h, port);
            // the HDR item read back in game with HDR10: the pick for the next game mode starts (core GameHdr)
            if (GmModel.HDR.equals(key)) seq.hdrPicked(value, back[0] == GmModel.BAD ? GameSequences.NONE : back[0], after);
            return snap(after);
        }, s -> cb.done(back[0], s == null ? new GameMenu.Snap() : s));
    }

    /** HAL thread: one write and its raw read-back (BAD when none). */
    private int write(GameHal h, GameSequences.CornerReset k, String key, int value, int port) throws Exception {
        int raw;
        switch (key) {
            case GmModel.SPEED:
                raw = seq.speed(h, value, port, k,
                        () -> run.later("after speed", (h2, k2) -> { seq.afterSpeed(h2, port); return null; },
                                GameSequences.AFTER_SPEED_MS));
                break;
            case GmModel.VRR:
                raw = seq.write(h, GameSequences.VRR, value, port);
                break;
            case GmModel.PIC:
                raw = seq.write(h, GameSequences.PIC, value, port);
                break;
            case GmModel.DARK:
                raw = seq.write(h, GameSequences.DARK, value, port);
                break;
            case GmModel.SR:
                raw = seq.write(h, GameSequences.SR, value, port);
                break;
            case GmModel.SND:
                raw = seq.write(h, GameSequences.SND, GmModel.sndWire(value), port);
                break;
            case GmModel.HDR:
                raw = seq.write(h, GameSequences.HDR, value, port);
                break;
            case GmModel.CS:
                if (value < 0 || value >= CS_WIRE.length) throw new IllegalArgumentException("colour space " + value);
                raw = csMenu(seq.write(h, GameSequences.CS, CS_WIRE[value], port));
                break;
            case GmModel.FS:
                raw = seq.write(h, GameSequences.FS, value, port);
                break;
            case GmModel.AR:
                raw = seq.write(h, GameSequences.AR, GmModel.arWire(value), port);
                break;
            default:
                throw new IllegalArgumentException("item " + key + " is not on the X50");
        }
        Log.i(TAG, key + "=" + value + " on HDMI " + port + ": read back " + (raw == GameSequences.NONE ? "none" : raw));
        return raw == GameSequences.NONE ? GmModel.BAD : raw;
    }

    /** The module's snapshot of one read (NONE = BAD, no answer = null). */
    static GameMenu.Snap snap(GameSequences.Read r) {
        GameMenu.Snap s = new GameMenu.Snap();
        if (r == null) return s;
        s.opt = r.option == GameSequences.NONE ? GmModel.BAD : r.option;
        s.running = r.running;
        s.width = r.width;
        s.height = r.height;
        s.frameCenti = r.frameCenti;
        s.sr = r.sr == GameSequences.NONE ? GmModel.BAD : r.sr;
        s.vrr = r.vrr;
        s.pic = r.pic;
        s.dark = r.dark;
        s.snd = r.snd;
        s.hdr = r.hdrType == GameSequences.NONE ? -1 : r.hdrType;
        s.hdrMode = r.hdrMode;
        s.cs = r.cs == null ? null : csMenu(r.cs);
        s.fs = r.fs;
        s.ar = r.ar == null ? GmModel.BAD : r.ar;
        return s;
    }

    /** Wire value of 102 / 103 per GmModel colour space menu value (Native, BT.2020, Adobe RGB, DCI-P3, Rec.709). */
    static final int[] CS_WIRE = {4, 1, 7, 2, 3};

    /** Menu value of a 103 reply, NONE kept, an unknown value as BAD (out of range for the module). */
    static int csMenu(int wire) {
        if (wire == GameSequences.NONE) return GameSequences.NONE;
        for (int i = 0; i < CS_WIRE.length; i++) if (CS_WIRE[i] == wire) return i;
        return GmModel.BAD;
    }

    /** Screen shift (stock ScreenOffsetDialog): GameSequences.shift on the HAL thread, null when refused or unanswered. */
    @Override public void shift(int op, int port, int top, Consumer<int[]> cb) {
        run.query("game shift " + op, (h, k) -> {
            try {
                int[] a = seq.shift(h, op, port, top);
                Log.i(TAG, "shift " + op + " (" + top + ") on HDMI " + port + ": area " + java.util.Arrays.toString(a));
                return a;
            } catch (GameSequences.Refused r) {
                Log.i(TAG, "shift " + op + " refused: " + r.getMessage());
                return null;
            }
        }, cb::accept);
    }

    @Override public void fullFrame(Consumer<Boolean> cb) { cb.accept(null); }

    @Override public int activePort() { return run.activePort(); }

    /** HDMI 1..3 (stock xhplayer TV.inputToInt HDMI1..3). */
    @Override public int hdmiPorts() { return 3; }

    @Override public boolean isConsolePort(int port) { return false; }

    /**
     * VRR only at top speed (stock xhplayer MutexManager: VRR and FreeSync refused below Turbo; the vendor's game mode
     * refuses setVRRModeEnable(1) there too and closes VRR when Turbo ends): the unit's own feature.xml decides, read
     * once at start as stock reads it, since the stock files differ by version under one image (the RS30 Ultra Max
     * Flagship says true on v1.1.42 and false from v1.1.66, with the same xhplayer and vendor code); null when the file
     * cannot be read (the profile's game_menu.vrr_top_speed then).
     */
    @Override public Boolean vrrTopSpeed() { return run.vrrTopSpeed(); }

    @Override public void gameRunning(Consumer<Boolean> cb) {
        run.query("game running", (h, k) -> {
            int[] p = h.gameProp();
            return p != null && p.length >= 1 && p[0] == 0;
        }, cb::accept);
    }

    @Override public void fps(Consumer<Integer> cb) {
        final int port = run.activePort();
        run.query("game fps", (h, k) -> seq.fps(h, port), f -> cb.accept(f == null ? -1 : f));
    }
}
