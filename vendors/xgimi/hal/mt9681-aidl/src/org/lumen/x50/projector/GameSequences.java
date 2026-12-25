// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import org.lumen.projector.game.GameHdr;
import org.lumen.projector.game.GamePicture;

import java.util.HashMap;
import java.util.Map;

/**
 * X50 ONLY: the stock X50 game menu sequences (xhplayer, stock analysis) for the shared game
 * menu (apps/core/lumen-menu GameMenu.Io, adapter org.lumen.projector.panel.X50GameIo). Plain Java, host-tested by
 * test/GameTest. lumen-hal thread only (Gmpf refuses the main thread).
 *
 * None of the game calls (GmTvManager 120 / 121 / 122 / 145..150, GmAudioManager 75 / 76, DisplayManager 179) was ever
 * sent by Lumen on an X50, so every item they serve has its own gate for this boot (one instance per process):
 *  - read first: a setter is sent only after its getter answered a value inside the stock range on this unit;
 *  - read back: every write is polled with its getter; a read-back that disagrees (or no answer) closes the item for
 *    the rest of the boot, and a closed item never writes again;
 *  - refusals as HbGameIo: no HDMI port, TV 4 not reading that port, an item or value off the X50 list, a closed or
 *    unopened gate: {@link Refused}, nothing sent.
 * The module's GmModel.Caps hides vrr / pic / dark / snd on the same rule; sr is not gated in the module (proven on the
 * Z9X), so this class is its only gate on the X50.
 */
public final class GameSequences {
    public static final String VRR = "vrr", PIC = "pic", DARK = "dark", SR = "sr", SND = "snd", HDR = "hdr", CS = "cs",
            FS = "fs", AR = "ar";
    /** The items behind a gate (new vendor calls on the X50). Speed and HFR (DisplayManager 76 / 77) are proven. */
    public static final String[] GATED = {VRR, PIC, DARK, SR, SND, HDR, CS, FS, AR};
    /** HDR item values (stock OtherViewModel MODE_*): 0 off, 1 dynamic tone mapping, 2 HGiG. */
    public static final int HDR_OFF = 0, HDR_MAPPING = 1, HDR_HGIG = 2;
    /** getHdrType of an HDR10 signal (stock PictureUtils.isPlayingHDR10), the only one the HDR item takes. */
    public static final int HDR_TYPE_HDR10 = 1;
    /** No value (= GmModel.BAD). */
    public static final int NONE = Integer.MIN_VALUE;
    /** Stock GameModeApi.afterGameModeApi: VRR and the game picture sent again 200 ms after a speed level change. */
    public static final long AFTER_SPEED_MS = 200;
    static final long READ_BACK_MS = 1_500, READ_BACK_POLL_MS = 150, SPEED_WAIT_MS = 6_000;
    /** Gate states of an item this boot. */
    public static final int GATE_UNKNOWN = 0, GATE_OPEN = 1, GATE_CLOSED = 2;

    /** Time on the HAL thread (SystemClock on the device, a fake on the host). */
    public interface Clock {
        long now();

        void sleep(long ms);
    }

    /** The keystone reset of top speed (stock AK.unAKMode = setIChipReset = Sequences.cornerReset). */
    public interface CornerReset {
        boolean reset() throws Exception;
    }

    /** A write refused before anything was sent. */
    public static final class Refused extends Exception {
        Refused(String why) { super(why); }
    }

    /** One read of what the game menu shows; NONE / null = no answer in range. */
    public static final class Read {
        public int option = NONE;
        public boolean running;
        public int width, height, frameCenti;
        public int sr = NONE;
        public Integer vrr, pic, dark, snd;
        /** HDR item mode (0..2, null = no answer) and the signal's getHdrType (NONE = no answer). */
        public Integer hdrMode;
        public int hdrType = NONE;
        /** Colour space: the 103 reply (a PictureHal.GAMUT_ value); FreeSync: 173 as 0 / 1. null = no answer. */
        public Integer cs, fs;
        /** Aspect ratio: the 36 reply (4:3 0, 16:9 1, auto 2, original 4, 21:9 5, 32:9 6). null = no answer. */
        public Integer ar;
    }

    private interface IntRead {
        int read() throws Exception;
    }

    private final Clock clock;
    private final Map<String, Integer> gate = new HashMap<>();
    /** The gates of this boot: one per process (the persistent projector app), whoever asks first makes them. */
    private static GameSequences sBoot;

    public GameSequences(Clock clock) {
        this.clock = clock;
        for (String g : GATED) gate.put(g, GATE_UNKNOWN);
    }

    /**
     * The gates of this boot, shared by the game menu, the vendor events' re-send and the game picture style after a
     * reset (core GamePicture.sendStyleWith, installed at app start): the first caller's clock makes them.
     */
    public static synchronized GameSequences boot(Clock clock) {
        if (sBoot == null) sBoot = new GameSequences(clock);
        return sBoot;
    }

    // ------------------------------------------------------------------ stock ranges

    public static boolean isGated(String item) {
        for (String g : GATED) if (g.equals(item)) return true;
        return false;
    }

    /** A getter's reply inside the stock range (GameModeApi maps 146 / 148 -1 to 0 and the sound getter's 0 to off). */
    static boolean readInRange(String item, int raw) {
        switch (item) {
            case VRR: return raw >= -1 && raw <= 1;
            case PIC: return raw >= -1 && raw <= GameHal.PICTURE_MAX;
            case DARK: return raw == 0 || raw == 1;
            case SR: return raw == GameHal.AISR_OFF || raw == GameHal.AISR_ON;
            case SND: return raw == 0 || (raw >= GameHal.SOUND_OFF && raw <= GameHal.SOUND_READ_MAX);
            case HDR: return raw >= HDR_OFF && raw <= HDR_HGIG;
            case CS: return isGamut(raw);
            case FS: return raw == 0 || raw == 1;
            case AR: return raw >= 0 && raw <= 6 && raw != 3;
            default: return false;
        }
    }

    /** The five stock colour space values of 102 / 103 (native 4, BT.2020 1, DCI-P3 2, Rec.709 3, Adobe RGB 7). */
    static boolean isGamut(int v) {
        return v == PictureHal.GAMUT_NATIVE || v == PictureHal.GAMUT_BT2020 || v == PictureHal.GAMUT_P3
                || v == PictureHal.GAMUT_BT709 || v == PictureHal.GAMUT_ADOBE;
    }

    /** The stock value of an in-range reply: 146 / 148 -1 is 0, the sound getter's 0 is 190. */
    static int plain(String item, int raw) {
        if ((VRR.equals(item) || PIC.equals(item)) && raw == -1) return 0;
        if (SND.equals(item) && raw == 0) return GameHal.SOUND_OFF;
        return raw;
    }

    /** A value Lumen may send for the item (the allow list's args, checked again by the transport). */
    static boolean writable(String item, int v) {
        switch (item) {
            case VRR:
            case DARK:
            case SR: return v == 0 || v == 1;
            case PIC: return v >= GameHal.PICTURE_MIN && v <= GameHal.PICTURE_MAX;
            case SND: return v >= GameHal.SOUND_OFF && v <= GameHal.SOUND_SEND_MAX;
            case HDR: return v >= HDR_OFF && v <= HDR_HGIG;
            case CS: return isGamut(v);
            case FS: return v == 0 || v == 1;
            case AR: return v == 1 || v == 2 || v == 5 || v == 6;
            default: return false;
        }
    }

    static boolean isSource(int port) {
        return port >= GameHal.SOURCE_MIN && port <= GameHal.SOURCE_MAX;
    }

    static boolean topSpeed(int option) {
        return option == HdmiHal.GAME_OPTION_TOP_HFR || option == HdmiHal.GAME_OPTION_TOP;
    }

    /** getVideoInfo answered with a picture: {1, w, h, frameRate (1/100 Hz), ...} within a real signal. */
    static boolean plausible(int[] v) {
        return v != null && v.length >= 4 && v[0] == 1 && v[1] > 0 && v[1] <= 7680 && v[2] > 0 && v[2] <= 4320
                && v[3] > 0 && v[3] <= 50_000;
    }

    // ------------------------------------------------------------------ gates

    public synchronized int gate(String item) {
        Integer g = gate.get(item);
        return g == null ? GATE_CLOSED : g;
    }

    private synchronized void noteRead(String item, int raw) {
        if (gate(item) == GATE_CLOSED) return;
        gate.put(item, readInRange(item, raw) ? GATE_OPEN : GATE_UNKNOWN);
    }

    private synchronized void noteNoAnswer(String item) {
        if (gate(item) != GATE_CLOSED) gate.put(item, GATE_UNKNOWN);
    }

    private synchronized void close(String item) {
        gate.put(item, GATE_CLOSED);
    }

    // ------------------------------------------------------------------ reads

    /** One read of everything the menu shows; a getter that fails or answers out of range leaves its field empty. */
    public Read read(GameHal h, int port) {
        Read r = new Read();
        try {
            int o = h.gameOption();
            if (o >= HdmiHal.GAME_OPTION_BASIC && o <= HdmiHal.GAME_OPTION_MAX) r.option = o;
        } catch (Throwable t) { /* no option */ }
        try {
            int[] p = h.gameProp();
            r.running = p != null && p.length >= 1 && p[0] == 0;
        } catch (Throwable t) { /* not running */ }
        try {
            int[] v = h.videoInfo();
            if (plausible(v)) { r.width = v[1]; r.height = v[2]; r.frameCenti = v[3]; }
        } catch (Throwable t) { /* no signal */ }
        try {
            int t = h.hdrType();
            if (t >= 0) r.hdrType = t;
        } catch (Throwable t) { /* no HDR type */ }
        if (!isSource(port)) return r;
        try {
            int v = h.vrr(port);
            noteRead(VRR, v);
            if (readInRange(VRR, v)) r.vrr = v;
        } catch (Throwable t) { noteNoAnswer(VRR); }
        int pic = NONE;
        try {
            int v = h.gamePicture(port);
            noteRead(PIC, v);
            if (readInRange(PIC, v)) { r.pic = v; pic = plain(PIC, v); }
        } catch (Throwable t) { noteNoAnswer(PIC); }
        if (pic != NONE) {
            try {
                int d = h.darkBoost(pic, port) ? 1 : 0;
                noteRead(DARK, d);
                r.dark = d;
            } catch (Throwable t) { noteNoAnswer(DARK); }
        } else {
            noteNoAnswer(DARK);
        }
        try {
            int v = h.aisr();
            noteRead(SR, v);
            if (readInRange(SR, v)) r.sr = v;
        } catch (Throwable t) { noteNoAnswer(SR); }
        try {
            int v = h.gameSound();
            noteRead(SND, v);
            if (readInRange(SND, v)) r.snd = v;
        } catch (Throwable t) { noteNoAnswer(SND); }
        try {
            int v = hdrMode(h);
            noteRead(HDR, v);
            if (readInRange(HDR, v)) r.hdrMode = v;
        } catch (Throwable t) { noteNoAnswer(HDR); }
        try {
            int v = csRead(h, port);
            noteRead(CS, v);
            if (readInRange(CS, v)) r.cs = v;
        } catch (Throwable t) { noteNoAnswer(CS); }
        try {
            int v = h.freeSync() ? 1 : 0;
            noteRead(FS, v);
            r.fs = v;
        } catch (Throwable t) { noteNoAnswer(FS); }
        try {
            int v = h.aspect();
            noteRead(AR, v);
            if (readInRange(AR, v)) r.ar = v;
        } catch (Throwable t) { noteNoAnswer(AR); }
        return r;
    }

    /**
     * Stock OtherViewModel.getDisplayColorSpace: 103 getDispColorSpace(the HDMI port 1..3, getPictureMode()); -1 without
     * 103 when 34 reads no stock picture mode id. Callers pass an HDMI port (isSource).
     */
    static int csRead(GameHal h, int port) throws Exception {
        if (!isSource(port)) throw new Refused("no HDMI port");
        int mode = h.pictureMode();
        if (mode < PictureHal.PICTURE_MODE_MIN || mode > PictureHal.PICTURE_MODE_MAX) return -1;
        return h.gamut(port, mode);
    }

    /**
     * Stock OtherViewModel.getCurrentHdrMode: 192 true = HGiG (2), else 175(0) == 1 = dynamic tone mapping (1), else off
     * (0). A 175 reply other than 0 / 1 gives -1 (out of range: the item stays unproven).
     */
    static int hdrMode(GameHal h) throws Exception {
        if (h.hgig()) return HDR_HGIG;
        int m = h.hdrMapping();
        return m == 1 ? HDR_MAPPING : m == 0 ? HDR_OFF : -1;
    }

    /** Stock FpsCell (every 2 s): DisplayManager 179 while 146 reads VRR on, else the 122 frame rate / 100 rounded. */
    public int fps(GameHal h, int port) {
        if (isSource(port)) {
            try {
                int v = h.vrr(port);
                noteRead(VRR, v);
                if (readInRange(VRR, v) && plain(VRR, v) == 1) {
                    int f = h.outputFps();
                    return f > 0 && f <= 500 ? f : -1;
                }
            } catch (Throwable t) { noteNoAnswer(VRR); }
        }
        try {
            int[] v = h.videoInfo();
            return plausible(v) ? Math.round(v[3] / 100f) : -1;
        } catch (Throwable t) {
            return -1;
        }
    }

    // ------------------------------------------------------------------ screen shift (stock SCREEN_OFFSET)

    /** The 36 values of 21:9 and 32:9 on this line (TV 35 wire; stock isSupportScreenOffsetRatio: common 6 / 7). */
    public static final int AR_21_9 = 5, AR_32_9 = 6;
    /** The screen shift's ops (GameMenu.Io.shift, GmModel.SHIFT_*). */
    public static final int SHIFT_READ = 0, SHIFT_MOVE = 1, SHIFT_RESET = 2;

    /**
     * Stock ScreenOffsetDialog, one op on the HDMI input on screen while 36 reads 21:9 or 32:9 (MutexManager refuses the
     * item otherwise, toast_not_support_screen_offset): read = 151 then 57; move = 41(left, top, width, height) with
     * left, width and height of a fresh 151 read (stock setDisplayArea), top kept inside the panel, then the read; reset
     * = 171(the 36 value) then the read (stock resetDisplayArea). Returns {left, top, width, height, panel lines}.
     */
    public int[] shift(GameHal h, int op, int port, int top) throws Exception {
        needSource(h, port);
        int ar = h.aspect();
        noteRead(AR, ar);
        if (gate(AR) != GATE_OPEN) throw new Refused("aspect ratio not proven this boot");
        if (ar != AR_21_9 && ar != AR_32_9) throw new Refused("36 reads " + ar + ": screen shift only with 21:9 / 32:9");
        if (op == SHIFT_MOVE) {
            int[] a = h.displayArea();
            if (a == null) throw new Refused("151 answered false");
            int panel = h.panelHeight();
            if (top < 0 || top > panel - a[3]) throw new Refused("top " + top + " outside 0.." + (panel - a[3]));
            h.displayAreaSet(a[0], top, a[2], a[3]);
        } else if (op == SHIFT_RESET) {
            h.restoreWin(ar);
        } else if (op != SHIFT_READ) {
            throw new IllegalArgumentException("shift op " + op);
        }
        int[] a = h.displayArea();
        if (a == null) throw new Refused("151 answered false");
        int panel = h.panelHeight();
        if (panel > 2160 || a[3] < 1 || a[3] > panel) throw new Refused("area " + a[3] + " of panel " + panel);
        return new int[] {a[0], a[1], a[2], a[3], panel};
    }

    // ------------------------------------------------------------------ writes

    /** The game session's HDMI port must be the input on screen (TV 4), as HbGameIo.onPort. */
    static int needSource(GameHal h, int port) throws Exception {
        if (!isSource(port)) throw new Refused("no HDMI port");
        int s = h.currentInputSource();
        if (s != port) throw new Refused("TV 4 reads " + s + ", not HDMI " + port);
        return port;
    }

    /**
     * One gated item (vrr, pic, dark, sr, snd, hdr, cs, fs) with its stock call, then the read-back: the raw getter reply after
     * the write (NONE when it never answered), the item closed for this boot when it disagrees. snd takes the wire value
     * (190..194). dark sends the game picture TV 148 reads right now (stock OtherViewModel.setDarkEnhance). hdr is
     * refused unless TV 78 reads HDR10 (stock MutexManager) and sends 174 then 191 (stock setHdrMode).
     */
    public int write(GameHal h, String item, int value, int port) throws Exception {
        if (!isGated(item)) throw new Refused("item " + item + " is not a game item of the X50");
        if (!writable(item, value)) throw new Refused(item + " " + value + " is not a value Lumen sends");
        int g = gate(item);
        if (g == GATE_CLOSED) throw new Refused(item + ": a read-back disagreed earlier this boot");
        if (g != GATE_OPEN) throw new Refused(item + ": its getter has not answered in range this boot");
        final int src = needSource(h, port);
        switch (item) {
            case VRR:
                h.vrrSet(value == 1, src);
                return readBack(VRR, value, () -> h.vrr(src));
            case PIC: {
                h.gamePictureSet(value, src);
                contrastAsSet(h);
                int back = readBack(PIC, value, () -> h.gamePicture(src));
                // the user picked a style: it leads again over the user's own values of the game picture (core GamePicture)
                if (back != NONE && readInRange(PIC, back) && plain(PIC, back) == value) GamePicture.styled(src);
                return back;
            }
            case DARK: {
                int v = h.gamePicture(src);
                noteRead(PIC, v);
                if (!readInRange(PIC, v)) throw new Refused("dark scenes: TV 148 reads " + v);
                final int pic = plain(PIC, v);
                h.darkBoostSet(value == 1, pic, src);
                return readBack(DARK, value, () -> h.darkBoost(pic, src) ? 1 : 0);
            }
            case SR:
                h.aisrSet(value == GameHal.AISR_ON);
                return readBack(SR, value, h::aisr);
            case HDR: {
                // stock MutexManager: the HDR item only with an HDR10 signal (toast hdr_settings_mutex); then
                // setHdrMode: ToggleHDRDyToneMapping(0, mode == 1) and setHGiGMode(mode == 2), in that order
                int t = h.hdrType();
                if (t != HDR_TYPE_HDR10) throw new Refused("hdr: TV 78 reads " + t + ", not HDR10");
                h.hdrMappingSet(value == HDR_MAPPING);
                h.hgigSet(value == HDR_HGIG);
                // the vendor link tone mapping -> AI contrast: the user's option Same contrast and DBLE everywhere (off = stock)
                PictureHolds.after(PictureHolds.aiIfOffered(h::hdrType, h::aiContrast, v -> h.aiContrastSet(v == 1)));
                return readBack(HDR, value, () -> hdrMode(h));
            }
            case SND:
                h.gameSoundSet(value);
                return readBack(SND, value, h::gameSound);
            case CS:
                // stock OtherViewModel.setColorSpace: switchDispColorSpace(value), no refusal in the game menu
                h.gamutSet(value);
                return readBack(CS, value, () -> csRead(h, src));
            case FS:
                // stock OtherViewModel.setAmdFreeSync: setAmdFreeSyncState(on); the menu re-reads VRR and HFR after it
                h.freeSyncSet(value == 1);
                return readBack(FS, value, () -> h.freeSync() ? 1 : 0);
            case AR:
                // stock OtherViewModel.setPictureRatio: setVideoRatioCommon = TV 35 with the GMPF2 value, read 36
                h.aspectGameSet(value);
                return readBack(AR, value, h::aspect);
            default:
                throw new Refused("item " + item + " has no write");
        }
    }

    /** Polls the getter until it reads {@code want} or READ_BACK_MS passed; disagreeing or silent closes the item. */
    private int readBack(String item, int want, IntRead r) {
        long end = clock.now() + READ_BACK_MS;
        int raw = NONE;
        try {
            raw = r.read();
            while (!(readInRange(item, raw) && plain(item, raw) == want) && clock.now() < end) {
                clock.sleep(READ_BACK_POLL_MS);
                raw = r.read();
            }
        } catch (Throwable t) {
            close(item);
            return NONE;
        }
        if (!(readInRange(item, raw) && plain(item, raw) == want)) close(item);
        return raw;
    }

    /**
     * Response speed and HFR = one DisplayManager 76 option (0..3), as stock GameModeApi: top speed
     * (seTopSpeedGameMode) runs the keystone reset (AK.unAKMode = setIChipReset) BEFORE 76; standard (setStandardMode)
     * and the HFR switch (setHighFrameRate) send 76 alone. Read back by 77 (up to 6 s). When the speed level changed and
     * 77 reads it, {@code levelChanged} runs (the caller schedules {@link #afterSpeed} 200 ms later). Returns the raw 77.
     */
    public int speed(GameHal h, int want, int port, CornerReset reset, Runnable levelChanged) throws Exception {
        if (want < HdmiHal.GAME_OPTION_BASIC || want > HdmiHal.GAME_OPTION_MAX) throw new Refused("option " + want);
        needSource(h, port);
        int cur = h.gameOption();
        if (cur < HdmiHal.GAME_OPTION_BASIC || cur > HdmiHal.GAME_OPTION_MAX) throw new Refused("77 reads " + cur);
        if (cur == want) return cur;
        boolean topNow = topSpeed(cur), topNew = topSpeed(want);
        if (topNew && !topNow) reset.reset();
        h.gameOptionSet(want);
        long end = clock.now() + SPEED_WAIT_MS;
        int back;
        try {
            back = h.gameOption();
            while (back != want && clock.now() < end) {
                clock.sleep(READ_BACK_POLL_MS);
                back = h.gameOption();
            }
        } catch (Throwable t) {
            return NONE;
        }
        if (back == want && topNew != topNow && levelChanged != null) levelChanged.run();
        return back;
    }

    /**
     * Stock GameModeApi.afterGameModeApi: setVrr(getVrrState()) and setPictureMode(getPictureMode()) for the input on
     * screen; here only for an item whose gate is open, each read back, and the game picture style only while it leads
     * over the user's own values of the game picture (core GamePicture.styleMay: the style's table would undo them).
     */
    public void afterSpeed(GameHal h, int port) {
        try {
            needSource(h, port);
        } catch (Throwable t) {
            return;
        }
        resend(h, port, GamePicture.styleMay(port, h::hdrType));
    }

    /** The VRR and, with {@code style}, the game picture style sent again with the values their getters read, then the contrast. */
    private void resend(GameHal h, int port, boolean style) {
        if (gate(VRR) == GATE_OPEN) {
            try {
                int v = h.vrr(port);
                noteRead(VRR, v);
                if (readInRange(VRR, v)) {
                    final int want = plain(VRR, v);
                    h.vrrSet(want == 1, port);
                    readBack(VRR, want, () -> h.vrr(port));
                }
            } catch (Throwable t) { noteNoAnswer(VRR); }
        }
        if (gate(PIC) == GATE_OPEN && style) {
            try {
                int v = h.gamePicture(port);
                noteRead(PIC, v);
                if (readInRange(PIC, v)) {
                    final int want = plain(PIC, v);
                    h.gamePictureSet(want, port);
                    readBack(PIC, want, () -> h.gamePicture(port));
                }
            } catch (Throwable t) { noteNoAnswer(PIC); }
        }
        contrastAsSet(h);                                                // without the style too: the vendor's own start has put it on
    }

    /**
     * The user's dynamic contrast switch sent again as it reads. The vendor's table of the game picture styles has a dynamic contrast
     * of its own (level 2 in every one) and puts it on without asking the switch, which the menu goes on showing as off: with a style
     * sent by Lumen (TITAN 1.3.38: Msrv_Tv_Control::setGamePictureMode calls setDlcLevel; a picture mode does ask it) and with each
     * game mode start of its own (RS30 v1.2.28, the vendor log of 2026-12-25: SetDLC bDlcEnable[1] with the switch off), so also where
     * the user's own values of the game picture lead and Lumen sends no style. Everything else is sent all the same when this fails.
     */
    private static void contrastAsSet(GameHal h) {
        try {
            h.dynamicContrastSet(h.dynamicContrast());
        } catch (Throwable t) {
            // the contrast stays as the style has left it
        }
    }

    /**
     * The stock afterGameModeApi calls again now, the game picture style among them (a reset of the picture mode in game
     * mode: the vendor refuses its own picture reload there, "Independent Game mode should NOT use this API", so the
     * hardware keeps the old values until the style's table goes out): only while 148 reads game mode on and TV 4 reads
     * {@code port}, through the gates. Returns the log line.
     */
    public String styleAgain(GameHal h, int port) {
        try {
            int[] p = h.gameProp();
            if (p == null || p.length < 1 || p[0] != 0) return "game mode off, no style sent";
            needSource(h, port);
            noteRead(PIC, h.gamePicture(port));
        } catch (Throwable t) {
            return "nothing sent: " + t.getMessage();
        }
        if (gate(PIC) != GATE_OPEN) return "nothing sent: the game picture getter is out of range";
        resend(h, port, true);
        try {
            return "sent pic | game picture=" + h.gamePicture(port);
        } catch (Throwable t) {
            return "sent pic | read-back: " + t.getMessage();
        }
    }

    /**
     * Lumen's game picture re-send (core AllmGame.reasserts: a vendor game mode event, a stable signal, an HDR type
     * change; and after a start): only while 148 reads game mode on and TV 4 reads {@code port}, one read of the VRR and
     * game picture getters (an item whose getter answers in range now opens, so this works before the game menu was
     * opened this boot), then the stock afterGameModeApi calls ({@link #afterSpeed}); the style not over the user's own
     * values of the game picture. Returns the read-back line: what was sent, then 148, the picture mode and the game
     * picture after the writes.
     */
    public String reassert(GameHal h, int port) {
        try {
            int[] p = h.gameProp();
            if (p == null || p.length < 1 || p[0] != 0) return "game mode off, nothing sent";
            needSource(h, port);
        } catch (Throwable t) {
            return "nothing sent: " + t.getMessage();
        }
        try { noteRead(VRR, h.vrr(port)); } catch (Throwable t) { noteNoAnswer(VRR); }
        try { noteRead(PIC, h.gamePicture(port)); } catch (Throwable t) { noteNoAnswer(PIC); }
        boolean style = GamePicture.styleMay(port, h::hdrType);
        resend(h, port, style);
        StringBuilder s = new StringBuilder("sent");
        if (gate(VRR) == GATE_OPEN) s.append(" vrr");
        if (gate(PIC) == GATE_OPEN) s.append(style ? " pic" : " (the user's own values of the game picture lead, no pic)");
        try {
            s.append(" | 148=").append(java.util.Arrays.toString(h.gameProp())).append(" picture mode=")
                    .append(h.pictureMode()).append(" game picture=").append(h.gamePicture(port));
        } catch (Throwable t) {
            s.append(" | read-back: ").append(t.getMessage());
        }
        return s.toString();
    }

    // ------------------------------------------------------------------ the game mode's HDR pick (core GameHdr)

    /**
     * After a game menu HDR write: {@code value} is the user's pick for the next game mode starts when the write read
     * back as it ({@code raw}) and the read after it ({@code after}) has game mode on and HDR10.
     */
    public void hdrPicked(int value, int raw, Read after) {
        if (raw == NONE || !readInRange(HDR, raw) || plain(HDR, raw) != value || after == null) return;
        GameHdr.chose(after.running, after.hdrType, value);
    }

    /**
     * The kept HDR pick at a re-send moment (core GameHdr.apply, after the vendor's own game mode start): nothing read
     * without a pick; else 148, 78, then the item's read (192, 175), and when it differs the HDR item's stock write
     * ({@link #write}: TV 4 on the port, HDR10, 174 then 191, read back, the item's gate). Returns the log line.
     */
    public String hdrKeep(final GameHal h, final int port) {
        try {
            return GameHdr.apply(new GameHdr.Vendor() {
                @Override public int[] prop() throws Exception { return h.gameProp(); }
                @Override public int hdrType() throws Exception { return h.hdrType(); }
                @Override public int mode() throws Exception {
                    int m = hdrMode(h);
                    noteRead(HDR, m);
                    return m;
                }
                @Override public boolean offers(int mode) { return true; }              // off, tone mapping, HGiG
                @Override public boolean write(int mode) throws Exception {
                    int back = GameSequences.this.write(h, HDR, mode, port);
                    return back != NONE && readInRange(HDR, back) && plain(HDR, back) == mode;
                }
            });
        } catch (Throwable t) {
            return "nothing sent: " + t.getMessage();
        }
    }
}
