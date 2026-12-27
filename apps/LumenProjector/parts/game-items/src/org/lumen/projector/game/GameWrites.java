// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.game;

import java.util.Arrays;
import java.util.EnumMap;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.function.Consumer;
import java.util.function.IntPredicate;
import java.util.function.IntUnaryOperator;

/**
 * Every write of the game mode, with the order of the stock ({@link GameSteps}) and its read-back: the rows of the projector menu
 * and the game menu both come here, so a speed is the same one whoever chose it. One per process.
 * <ul>
 *   <li>{@link #speed} is the option of response speed and high frame rate, {@link #item} the rest of the game menu, {@link #shift}
 *       the 21:9 picture. The game mode itself is {@link GameSwitch}.</li>
 *   <li>A write ends with the vendor's own answer to the getter, asked again until it agrees or its time is over. Each question is a
 *       job of its own ({@link GameLane}).</li>
 *   <li>An item is written only after its getter answered with a value of this projector in this boot. A read-back that disagrees
 *       closes it until the next boot ({@link GameSteps#proven} ones excepted), one that does not come says nothing about it. Every
 *       {@link #read} names the closed ones ({@link GameRead#closed}), so nobody keeps a list of his own.</li>
 *   <li>Nothing goes out for an input that is not on the window: the vendor keeps all of it per input.</li>
 * </ul>
 * What takes a {@link GameHal} is on the HAL thread, the rest is for any thread. Plain Java.
 */
public final class GameWrites {
    /** Instead of a vendor's answer: there is none, or nothing was sent. */
    public static final int NONE = Integer.MIN_VALUE;
    /** Nothing was sent: no HDMI input is on the window. */
    public static final int NO_HDMI = NONE + 1;
    /** For {@code port}: the HDMI input on the window. */
    public static final int WINDOW = Integer.MAX_VALUE;

    static final long AFTER_SPEED_MS = 200;
    /** The vendor stores a new speed at once and answers the old one until it has applied the picture again, about 4 s. */
    static final long SPEED_WAIT_MS = 6_000, SPEED_POLL_MS = 300;
    static final long ITEM_WAIT_MS = 1_500, ITEM_POLL_MS = 150;

    /** The aspect ratios whose picture can be shifted, 21:9 and 32:9. */
    private static final int WIDE_21_9 = 5, WIDE_32_9 = 6;
    /** What {@link #shift} does. */
    public static final int SHIFT_READ = 0, SHIFT_MOVE = 1, SHIFT_RESET = 2;
    /** More lines than any panel has. */
    private static final int PANEL_LINES_MAX = 2160;
    private static final int RATE_MAX = 500;

    /** The end of a write. */
    public interface Done {
        /**
         * On the HAL thread. {@code back}: the getter's last answer, {@link #NONE} or {@link #NO_HDMI}. {@code h}: null when the HAL
         * went away on the way, on any thread then.
         */
        void done(GameHal h, int back);
    }

    /** A write that is not sent. */
    static final class Refused extends Exception {
        final int back;

        Refused(String why) { this(why, NONE); }

        Refused(String why, int back) {
            super(why);
            this.back = back;
        }
    }

    enum Gate { UNKNOWN, OPEN, CLOSED }

    private interface Get {
        int read(GameHal h) throws Exception;
    }

    private final GameLane lane;
    private final GameSteps steps;
    private final GameStyles styles;
    private final Map<GameItem, Gate> gates = new EnumMap<>(GameItem.class);

    public GameWrites(GameLane lane, GameSteps steps, GameStyles styles) {
        this.lane = lane;
        this.steps = steps;
        this.styles = styles;
    }

    public GameLane lane() { return lane; }

    public GameSteps steps() { return steps; }

    // ================================================================== the speed

    /**
     * The speed of the input on {@code port}: {@code want} makes the option from the one that the vendor has now ({@link #NONE} on a
     * family that does not read it first). {@code done} gets the option read back; on a family that sends VRR and the style again,
     * that follows later.
     */
    public void speed(IntUnaryOperator want, int port, Done done) {
        step("game speed", 0, done, h -> {
            int src = source(h, port), now = steps.readsFirst ? h.gameOption() : NONE;
            if (steps.readsFirst && !GameState.isSpeed(now)) throw new Refused("the vendor reads speed " + now);
            int to = want.applyAsInt(now);
            if (!GameState.isSpeed(to)) throw new Refused("speed " + to);
            if (to == now) end(done, h, now);
            else speed(h, src, now, to, done);
        });
    }

    private void speed(GameHal h, int src, int now, int to, Done done) throws Exception {
        boolean top = GameState.topSpeed(to), level = now == NONE || GameState.topSpeed(now) != top;      // into top speed or out of it
        if (steps.vrrOffFirst && !top) vrrOff(h, src);
        if (steps.cornerFirst && top && level) corner(h);
        boolean took = h.gameOptionSet(to);
        if (took && steps.stateAgain && Boolean.TRUE.equals(ask(() -> runs(h)))) h.gameStateSet(true);
        poll("game speed", h, GameHal::gameOption, back -> back == to, lane.now() + SPEED_WAIT_MS, SPEED_POLL_MS, (h2, back) -> {
            lane.log("speed " + to + " on HDMI " + src + " -> " + took + ", reads " + shown(back));
            boolean set = h2 != null && back == to, corner = set && top && !steps.cornerFirst;
            if (corner && !steps.resends) cornerOrLog(h2);
            end(done, h2, back);
            if (set && steps.resends && level) step("after the game speed", AFTER_SPEED_MS, (h3, b) -> { }, h3 -> afterSpeed(h3, src, corner));
        });
    }

    /** What the stock sends again while a game runs, and the keystone reset last. */
    private void afterSpeed(GameHal h, int src, boolean corner) throws Exception {
        source(h, src);
        Line last = (h2, line) -> { if (corner && h2 != null) cornerOrLog(h2); };
        if (Boolean.TRUE.equals(ask(() -> runs(h)))) resend(h, src, last);
        else last.line(h, "no game");
    }

    /** VRR runs at top speed only; the vendor's refusal to switch it off holds nothing up. */
    private void vrrOff(GameHal h, int src) {
        if (!steps.has(GameItem.VRR)) return;
        try {
            if (GameSteps.plain(GameItem.VRR, h.vrr(src)) == 1) h.vrrSet(false, src);
        } catch (Exception e) {
            lane.log("VRR before the game speed: " + e);
        }
    }

    /** The keystone back to the full frame; a model whose stock does not have the call goes on without it. */
    private void corner(GameHal h) throws Exception {
        try {
            h.cornerReset();
        } catch (UnsupportedOperationException e) {
            lane.log("top speed without the keystone reset: " + e.getMessage());
        }
    }

    private void cornerOrLog(GameHal h) {
        try {
            corner(h);
        } catch (Exception e) {
            lane.log("keystone reset after top speed: " + e);
        }
    }

    // ================================================================== the items

    /** {@code i} of the input on {@code port} set to the vendor's {@code value}; never {@link GameItem#SPEED}. */
    public void item(GameItem i, int value, int port, Done done) {
        step(i + "=" + value, 0, done, h -> {
            if (!steps.writes(i, value)) throw new Refused("no value of this projector");
            if (gate(i) != Gate.OPEN) throw new Refused(gate(i) == Gate.CLOSED ? "a read-back disagreed in this boot" : "its getter has not answered in this boot");
            final int src = source(h, port);
            if (i == GameItem.HDR && h.hdrType() != GameHdr.HDR10) throw new Refused("the signal is not HDR10");
            Get back = send(h, i, value, src);
            if (i == GameItem.PICTURE) contrastAgain(h);
            readBack(h, i, value, back, (h2, raw) -> {
                lane.log(i + "=" + value + " on HDMI " + src + ": reads " + shown(raw));
                if (h2 != null && agrees(i, raw, value)) picked(h2, i, value, src);
                end(done, h2, raw);
            });
        });
    }

    /** The calls of one item, and the getter that answers them. */
    private Get send(GameHal h, GameItem i, int value, int src) throws Exception {
        switch (i) {
            case VRR:
                h.vrrSet(value == 1, src);
                return x -> x.vrr(src);
            case PICTURE:
                h.gamePictureSet(value, src);
                return x -> x.gamePicture(src);
            case DARK: {
                final int style = style(h, src);
                if (style == NONE) throw new Refused("the style of the game picture is not known");
                h.darkBoostSet(value == 1, style, src);
                return x -> x.darkBoost(style, src) ? 1 : 0;
            }
            case SUPER_RESOLUTION:
                h.aisrSet(value == 1);
                return GameHal::aisr;
            case SOUND:
                h.gameSoundSet(value);
                return GameHal::gameSound;
            case HDR:                                            // stock setHdrMode: the tone mapping, then HGiG
                h.hdrMappingSet(value == GameHdr.MAPPING);
                h.hgigSet(value == GameHdr.HGIG);
                steps.afterHdr.run(h);
                return GameWrites::hdrMode;
            case COLOR_SPACE:
                h.gamutSet(value);
                return x -> x.colorSpace(src);
            case FREE_SYNC:
                h.freeSyncSet(value == 1);
                return x -> x.freeSync() ? 1 : 0;
            case ASPECT:
                h.aspectGameSet(value);
                return GameHal::aspect;
            default:
                throw new Refused("no item");
        }
    }

    /** The user's own pick, read back. */
    private void picked(GameHal h, GameItem i, int value, int src) {
        if (i == GameItem.PICTURE) {
            GamePicture.styled(src);
            keep(h, value, src);
        }
        if (i != GameItem.HDR) return;
        try {
            GameHdr.chose(runs(h), h.hdrType(), value);
        } catch (Exception e) {
            lane.log("the HDR pick is not kept: " + e);
        }
    }

    private void readBack(GameHal h, GameItem i, int want, Get back, Done done) {
        poll(i.key, h, back, raw -> agrees(i, raw, want), lane.now() + ITEM_WAIT_MS, ITEM_POLL_MS, (h2, raw) -> {
            if (h2 != null && raw != NONE && !agrees(i, raw, want) && !steps.proven(i)) gates.put(i, Gate.CLOSED);
            done.done(h2, raw);
        });
    }

    /** The vendor has taken {@code value}: {@code back} is what a write of it ended with. */
    public boolean took(GameItem i, int value, int back) { return i == GameItem.SPEED ? back == value : agrees(i, back, value); }

    private boolean agrees(GameItem i, int raw, int want) { return steps.reads(i, raw) && GameSteps.plain(i, raw) == want; }

    // ================================================================== reads

    /** Everything that the game menu shows of the input on {@code port}. */
    public GameRead read(GameHal h, int port) {
        GameRead r = new GameRead();
        Integer speed = ask(h::gameOption);
        if (speed != null && GameState.isSpeed(speed)) r.raw.put(GameItem.SPEED, speed);
        r.running = Boolean.TRUE.equals(ask(() -> runs(h)));
        int[] signal = ask(h::signal);
        if (signal != null) {
            r.width = signal[0];
            r.height = signal[1];
            r.rateCenti = signal[2];
        }
        Integer hdr = ask(h::hdrType);
        if (hdr != null) r.hdr = hdr;
        if (!steps.port(port)) return r;
        if (steps.allm) r.allm = ask(() -> h.allmStatus(port));
        read(r, h, GameItem.VRR, x -> x.vrr(port));
        read(r, h, GameItem.PICTURE, x -> x.gamePicture(port));
        Integer style = r.value(GameItem.PICTURE);
        read(r, h, GameItem.DARK, x -> {
            if (style == null) throw new Refused("no style");
            return x.darkBoost(style, port) ? 1 : 0;
        });
        read(r, h, GameItem.SUPER_RESOLUTION, GameHal::aisr);
        read(r, h, GameItem.SOUND, GameHal::gameSound);
        read(r, h, GameItem.HDR, GameWrites::hdrMode);
        read(r, h, GameItem.COLOR_SPACE, x -> x.colorSpace(port));
        read(r, h, GameItem.FREE_SYNC, x -> x.freeSync() ? 1 : 0);
        read(r, h, GameItem.ASPECT, GameHal::aspect);
        return r;
    }

    private void read(GameRead r, GameHal h, GameItem i, Get get) {
        int raw = read(h, i, get);
        if (raw != NONE) r.raw.put(i, raw);
        if (gate(i) == Gate.CLOSED) r.closed.add(i);
    }

    /** One getter: its answer opens the item or not. {@link #NONE}: none, or not one of this projector. */
    private int read(GameHal h, GameItem i, Get get) {
        if (!steps.has(i)) return NONE;
        Integer raw = ask(() -> get.read(h));
        boolean ok = raw != null && steps.reads(i, raw);
        if (gate(i) != Gate.CLOSED) gates.put(i, ok ? Gate.OPEN : Gate.UNKNOWN);
        return ok ? raw : NONE;
    }

    Gate gate(GameItem i) {
        if (!steps.has(i)) return Gate.UNKNOWN;
        if (steps.proven(i)) return Gate.OPEN;
        return gates.getOrDefault(i, Gate.UNKNOWN);
    }

    /** Null when the vendor does not answer. */
    private static <T> T ask(Callable<T> a) {
        try {
            return a.call();
        } catch (Exception e) {
            return null;
        }
    }

    private static String shown(int back) { return back == NONE ? "nothing" : String.valueOf(back); }

    /** The style of the game picture on HDMI {@code src} now, {@link #NONE} when it is not known. */
    private int style(GameHal h, int src) {
        int raw = read(h, GameItem.PICTURE, x -> x.gamePicture(src));
        return raw == NONE ? NONE : GameSteps.plain(GameItem.PICTURE, raw);
    }

    /** Stock getCurrentHdrMode: HGiG first, then the tone mapping; -1 for an answer that is neither on nor off. */
    static int hdrMode(GameHal h) throws Exception {
        return h.hgig() ? GameHdr.HGIG : mapping(h);
    }

    private static int mapping(GameHal h) throws Exception {
        int m = h.hdrMapping();
        return m == 1 ? GameHdr.MAPPING : m == 0 ? GameHdr.OFF : -1;
    }

    /** The whole frames that the frame counter shows, -1 for none: stock asks the panel while VRR runs, else the signal. */
    public int fps(GameHal h, int port) {
        if (steps.outputRate && steps.port(port)) {
            int vrr = read(h, GameItem.VRR, x -> x.vrr(port));
            if (vrr != NONE && GameSteps.plain(GameItem.VRR, vrr) == 1) {
                Integer f = ask(h::outputFps);
                return f != null && f > 0 && f <= RATE_MAX ? f : -1;
            }
        }
        int[] signal = ask(h::signal);
        return signal == null ? -1 : Math.round(signal[2] / 100f);
    }

    // ================================================================== sent again

    /** What {@link #resend} did, for the log. */
    private interface Line {
        void line(GameHal h, String line);
    }

    /**
     * Stock afterGameModeApi: VRR and the style of the game picture sent again as their getters read, the style only where the user's own values
     * of the game picture do not lead ({@link GamePicture}).
     */
    private void resend(GameHal h, int src, Line then) {
        again(h, GameItem.VRR, x -> x.vrr(src), src, (h2, vrr) -> {
            if (h2 == null) { then.line(null, "the HAL went away"); return; }
            String sent = vrr == NONE ? "sent" : "sent vrr";
            if (GamePicture.styleMay(src, h2::hdrType)) {
                style(h2, src, sent, then);
                return;
            }
            contrastAgain(h2);
            then.line(h2, sent + " (the user's own values of the game picture lead, no pic)");
        });
    }

    /** The style of the game picture on HDMI {@code src} as its getter reads, with what belongs to it. {@code sent}: the line so far. */
    private void style(GameHal h, int src, String sent, Line then) {
        again(h, GameItem.PICTURE, x -> x.gamePicture(src), src, (h2, pic) -> {
            if (h2 != null) {
                contrastAgain(h2);
                if (pic != NONE && steps.reads(GameItem.PICTURE, pic)) keep(h2, GameSteps.plain(GameItem.PICTURE, pic), src);
            }
            then.line(h2, pic == NONE ? sent : sent + " pic");
        });
    }

    /** What the style on HDMI {@code src} puts on the screen ({@link GameStyles#values}), null when it is not known. */
    int[] styleValues(GameHal h, int src) {
        int style = style(h, src);
        return style == NONE ? null : styles.values(style, src);
    }

    /** {@code then} gets {@link #NONE} when nothing was sent. */
    private void again(GameHal h, GameItem i, Get get, int src, Done then) {
        int raw = gate(i) == Gate.CLOSED ? NONE : read(h, i, get);
        if (raw == NONE) { then.done(h, NONE); return; }
        int value = GameSteps.plain(i, raw);
        try {
            readBack(h, i, value, send(h, i, value, src), then);
        } catch (Exception e) {
            lane.log(i.key + " again: " + e);
            then.done(h, NONE);
        }
    }

    /** The values of {@code style}, which is on the screen of HDMI {@code src} now, become those of the rows ({@link GameStyles}). */
    private void keep(GameHal h, int style, int src) {
        int n;
        try {
            n = GameStyles.keep(styles.values(style, src), h.picture());
        } catch (Exception e) {
            lane.log("the values of the style: " + e);
            return;
        }
        if (n == 0) return;
        lane.log(n + " values of the picture settings are those of style " + style);
        lane.moved();
    }

    /**
     * The user's dynamic contrast switch sent again as it reads. The vendor's table of the styles has a dynamic contrast of its own
     * and puts it on without asking the switch, which the menu goes on showing as off (setGamePictureMode calls setDlcLevel in every
     * vendor library): with a style that Lumen sends and with every start of the game mode by the vendor, so also
     * where the user's own values lead and no style is sent.
     */
    private void contrastAgain(GameHal h) {
        if (!steps.has(GameItem.PICTURE)) return;
        try {
            h.dynamicContrastSet(h.dynamicContrast());
        } catch (Exception e) {
            lane.log("dynamic contrast after the style: " + e);
        }
    }

    /**
     * After the vendor's own start of the game mode, a stable signal or another HDR type ({@link GameKeep}): VRR and the
     * style again, while a game runs on HDMI {@code port}. {@code then}: on the HAL thread, what was sent and what the vendor reads.
     */
    public void reassert(int port, Consumer<String> then) {
        ingame("game picture", port, then, h -> resend(h, port, (h2, line) -> then.accept(line + " | " + facts(h2, port))));
    }

    /** The style again, whatever leads: after a reset of the picture mode in a game ({@link PictureResets}). */
    void styleAgain(int port, Consumer<String> then) {
        ingame("game picture style", port, then, h -> style(h, port, "sent", (h2, line) -> then.accept(line + " | " + facts(h2, port))));
    }

    private void ingame(String what, int port, Consumer<String> then, GameLane.Job job) {
        lane.post(what, 0, h -> {
            String no = null;
            try {
                if (!runs(h)) no = "game mode off, nothing sent";
                else source(h, port);
            } catch (Exception e) {
                no = "nothing sent: " + e.getMessage();
            }
            if (no != null) then.accept(no);
            else job.run(h);
        }, () -> then.accept("nothing sent: the HAL is away"));
    }

    private String facts(GameHal h, int port) {
        if (h == null) return "not read";
        int[] prop = ask(h::gameProp);
        return "game mode " + Arrays.toString(prop) + ", style " + ask(() -> h.gamePicture(port));
    }

    /**
     * The user's HDR pick of the game mode back after the vendor's own start, which writes its own ({@link GameHdr}): nothing is read
     * without a pick. Where the game menu has no HDR item the pick is the row of the tone mapping. {@code then}: on the HAL thread, what
     * became of it.
     */
    public void hdrKeep(int port, Consumer<String> then) {
        if (!GameHdr.picked()) { then.accept("kept: no HDR pick in game yet"); return; }
        final boolean item = steps.has(GameItem.HDR);
        lane.post("HDR pick", 0, h -> {
            GameHdr.Due due;
            try {
                due = GameHdr.due(h, steps.writes(GameItem.HDR, GameHdr.HGIG), item ? () -> read(h, GameItem.HDR, GameWrites::hdrMode) : () -> mapping(h));
                if (due.mode != GameHdr.NONE && !item) {
                    h.hdrMappingSet(due.mode == GameHdr.MAPPING);
                    then.accept(due.line(mapping(h) == due.mode));
                    return;
                }
            } catch (Exception e) {
                then.accept("nothing sent: " + e.getMessage());
                return;
            }
            if (due.mode == GameHdr.NONE) then.accept(due.line);
            else item(GameItem.HDR, due.mode, port, (h2, back) -> then.accept(due.line(h2 != null && agrees(GameItem.HDR, back, due.mode))));
        }, () -> then.accept("nothing sent: the HAL is away"));
    }

    // ================================================================== the screen shift

    /**
     * Stock ScreenOffsetDialog, on the HAL thread: the 21:9 or 32:9 picture of HDMI {@code port} read, moved to the line {@code top} of
     * the panel (its left side, width and height as the vendor has them now), or put back. {left, top, width, height, lines of the
     * panel}, null when it was refused or not answered.
     */
    public int[] shift(GameHal h, int op, int port, int top) {
        try {
            if (!steps.shift) throw new Refused("no call of this projector");
            source(h, port);
            int ratio = read(h, GameItem.ASPECT, GameHal::aspect);
            if (gate(GameItem.ASPECT) != Gate.OPEN) throw new Refused("the aspect ratio is not known");
            if (ratio != WIDE_21_9 && ratio != WIDE_32_9) throw new Refused("only with 21:9 and 32:9, not with " + ratio);
            if (op == SHIFT_MOVE) {
                int[] a = area(h);
                int most = h.panelHeight() - a[3];
                if (top < 0 || top > most) throw new Refused("line " + top + " is not in 0.." + most);
                h.displayAreaSet(a[0], top, a[2], a[3]);
            } else if (op == SHIFT_RESET) {
                h.restoreWin(ratio);
            }
            int[] a = area(h);
            int panel = h.panelHeight();
            if (panel > PANEL_LINES_MAX || a[3] < 1 || a[3] > panel) throw new Refused("the picture has " + a[3] + " lines of " + panel);
            return new int[] {a[0], a[1], a[2], a[3], panel};
        } catch (Exception e) {
            lane.log("screen shift " + op + ": " + e.getMessage());
            return null;
        }
    }

    private static int[] area(GameHal h) throws Exception {
        int[] a = h.displayArea();
        if (a == null) throw new Refused("the vendor does not know where the picture is");
        return a;
    }

    // ================================================================== the thread

    private static boolean runs(GameHal h) throws Exception { return GameState.running(h.gameProp()); }

    /** The input on the window, which has to be HDMI {@code port} or, for {@link #WINDOW}, any. */
    private int source(GameHal h, int port) throws Exception {
        if (port != WINDOW && !steps.port(port)) throw new Refused("no HDMI port " + port, NO_HDMI);
        int s = h.currentInputSource();
        if (!steps.port(s)) throw new Refused("no HDMI input on the window", NO_HDMI);
        if (port != WINDOW && s != port) throw new Refused("HDMI " + s + " is on the window, not HDMI " + port);
        return s;
    }

    /** One job of a write. Whatever stops it ends the write, so nobody waits for one that is over. */
    private void step(String what, long ms, Done end, GameLane.Job job) {
        lane.post(what, ms, h -> {
            int back;
            try {
                job.run(h);
                return;
            } catch (Refused r) {
                lane.log(what + ": not sent, " + r.getMessage());
                back = r.back;
            } catch (Exception e) {
                lane.log(what + ": " + e);
                back = NONE;
            }
            end(end, h, back);
        }, () -> end(end, null, NONE));
    }

    private void end(Done d, GameHal h, int back) {
        try {
            d.done(h, back);
        } catch (RuntimeException e) {
            lane.log("after a write: " + e);
        }
    }

    /** Asks {@code get} until {@code ok} takes its answer or {@code until} is there, each time in a job of its own. */
    private void poll(String what, GameHal h, Get get, IntPredicate ok, long until, long every, Done done) {
        Integer raw = ask(() -> get.read(h));
        int back = raw == null ? NONE : raw;
        if (raw != null && ok.test(raw) || lane.now() >= until) end(done, h, back);
        else step(what, every, done, h2 -> poll(what, h2, get, ok, until, every, done));
    }
}
