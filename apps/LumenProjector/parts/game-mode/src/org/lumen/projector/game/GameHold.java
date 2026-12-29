// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.game;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

/**
 * The game settings that Lumen itself puts on an HDMI input for a game console ("Auto game mode for consoles", "This input is a
 * console"), and what the user had before. One per process. Where the stock starts the game mode by itself, it does so for as long as
 * {@link #starts} is false.
 *
 * <h3>Why an input gets them</h3> The user marked it; a CEC console stands behind it ({@value #SETTLE_MS} ms after it came to the
 * window, one that only its maker's number tells after {@value #UNNAMED_MS} ms more, its name may still say otherwise); the source
 * asks for the game mode (ALLM: at once when the vendor's event says so, after {@value #ALLM_HOLD_MS} ms when a look finds it); or it
 * sends 100 Hz and more. All but the first only with the switch for consoles on. A game mode that the user has set to Off stays off,
 * but for a marked input, where Off holds until the input leaves the window.
 *
 * <h3>What it gets</h3> The game mode on (the type stays Auto where it is Auto), the option with a high frame rate with "120 Hz for
 * consoles", and top speed for a source of 100 Hz while the keystone is known to be the full frame, now or later ({@link #raise}).
 * What the user had is on the disk before the first call goes out ({@link Kept}), so a process that dies loses nothing.
 *
 * <h3>Until when</h3> The vendor keeps all of it for the input, so it stays while another input or an app is on the window: every
 * write makes the source connect again, and the console is mostly still there. An input that comes back with its reason keeps its
 * settings and is sent nothing. Without a reason for {@value #LOST_MS} ms under a stable picture ({@link #lost}), or with the switch
 * turned off, it gets back what it had, each value only if it is still the one that Lumen set: a change of the user leads.
 *
 * <h3>Ultra 120 Hz</h3> The vendor turns it off with every start of the game mode. When it was on (the output timing says so) it
 * comes back once no HDMI input is on the window.
 *
 * Everything runs on the thread of {@link GameTimer}, but for the vendor's calls. Plain Java.
 */
public final class GameHold {
    private static final long FIRST_LOOK_MS = 1_500, LOOK_MS = 3_000, HELD_LOOK_MS = 6_000, SLOW_LOOK_MS = 24_000, SOON_MS = 200;
    /** Undecided for this long, an input is looked at slowly; the vendor's events end that. */
    private static final long FAST_MS = 2 * 60_000L;
    private static final int NAME_EVERY = 4, NAME_EVERY_SLOW = 2;
    /** CEC names come late: they are read again this long after an input came, a picture came up or a device changed. */
    private static final long[] NAMES_MS = {1_000, 3_000, 6_000};
    static final long SETTLE_MS = 1_000, UNNAMED_MS = 2_000, ALLM_HOLD_MS = 2_000, LOST_MS = 8_000;
    /** The EDID that the vendor writes with the game mode takes the source and its CEC device away for a moment. */
    static final long OWN_WRITE_MS = 10_000;
    /** After the settings went because the console did, it does not get them again at once: a link that flaps would never end. */
    static final long FLAP_MS = 2 * 60_000L;
    static final long REFUSED_MS = 30_000, RAISE_AGAIN_MS = 5 * 60_000L;
    private static final int REFUSALS = 3, TRIES = 3, FAST_LOOKS = 2;
    static final long ULTRA_BACK_MS = 4_000;
    private static final long CUE_MS = 300, CUE_AGAIN_MS = 30 * 60_000L;
    /** 100 Hz (stock hdmi_game_bt_toast: top speed is meant for a source above it). */
    private static final int FAST_RATE_CENTI = 10_000;
    private static final long NEVER = Long.MAX_VALUE, NOT = -1;

    private enum Reason { MARK, CONSOLE, ALLM, RATE }

    /** What the user had on an input and what Lumen has set there. */
    public static final class Kept {
        /** GameState.OFF, ON or AUTO before. */
        public int mode;
        /** The speed before, and the one that Lumen set. */
        public int option, set;
        /** How often it could not be given back. */
        public int tries;

        public Kept(int mode, int option, int set, int tries) {
            this.mode = mode;
            this.option = option;
            this.set = set;
            this.tries = tries;
        }
    }

    /** The preferences ({@link GamePrefs}). */
    public interface Store {
        /** Auto game mode for consoles. */
        boolean consoles();

        /** 120 Hz for consoles. */
        boolean fastConsoles();

        boolean topSpeed();

        /** This input is a console. */
        boolean marked(int port);

        /** The keystone has been the full frame since it was last changed. */
        boolean fullFrame();

        /** Null: Lumen has nothing on this input. */
        Kept load(int port);

        /** On the disk when it returns true; null: nothing is kept any more. */
        boolean save(int port, Kept k);

        /** Ultra 120 Hz was on before the game mode turned it off. */
        boolean owesUltra();
        /** As {@link #save}. */
        boolean oweUltra(boolean owed);
    }

    /** What the user is told of a start. */
    public static final class Cue {
        /** What to call the console; null without one. */
        public final String console;
        public final int rateCenti;
        public final boolean allm, topSpeed;

        Cue(String console, int rateCenti, boolean allm, boolean topSpeed) {
            this.console = console;
            this.rateCenti = rateCenti;
            this.allm = allm;
            this.topSpeed = topSpeed;
        }
    }

    /** The app around it. */
    public interface Host {
        /** Thread of the hold: what stands behind HDMI {@code port} now. */
        GamePeer peer(int port);

        /** The first setup is over. */
        boolean ready();

        /** HAL thread, HDMI {@code port} is on the window with its picture: what comes before the first read; a line for the log, or null. */
        String before(GameHal h, int port);

        /** Top speed with a high frame rate for HDMI {@code port}, as the menus write it; {@code done} hears the speed that the vendor reads then. */
        void topSpeed(int port, IntConsumer done);

        void started(Cue c);

        /** Its cue is out of place now. */
        void over();

        /** The vendor has refused {@value #REFUSALS} times, nothing more is tried on this input. */
        void refused();

        /** The menu shows other values now. */
        void changed();
    }

    /** What a look at the input told. */
    private static final class Look {
        GameLink link;
        Boolean allm;
    }

    /** What the vendor had right before a start; {@link #no}: why there is none. */
    private static final class Found {
        GameState now;
        int from, set;
        boolean ultra;
        String no, kind;

        Found no(String kind, String why) {
            this.kind = kind;
            this.no = why;
            return this;
        }
    }

    private static final class Sent {
        boolean on;
        int set;
        String no;
    }

    private final GameLane lane;
    private final GameTimer timer;
    private final Store store;
    private final Host host;
    private final Runnable tick = this::onTick, ultra = this::ultraBack;
    private final Runnable[] names = new Runnable[NAMES_MS.length];
    private final Map<String, Long> cued = new HashMap<>();

    // ---- the input on the window
    private int port;
    /** A number for each time that an input came to the window: what is late belongs to another one. */
    private volatile int turn;
    private boolean screen;
    /** A job of this class is on its way to the vendor; {@link #starting}: one that writes a start. */
    private boolean busy, starting;
    private Kept kept;
    /** The vendor has said, since the input came, that what Lumen set is still there. */
    private boolean proven;
    private Reason reason;
    private GamePeer peer = GamePeer.UNKNOWN;
    private long shownAt, namedAt, allmAt, lostAt, fastUntil, waitUntil, raiseAt, ownAt = -OWN_WRITE_MS;
    private boolean allmTold, allmSeen, linked;
    private int rate, looks, fastLooks;
    /** The {@link #turn} in which the user was told of a start, and of a refusal. */
    private int cuedIn, refusedIn;
    /** The user has set the game mode to Off; {@link #stopped}: refused too often. */
    private boolean off, stopped;
    private String refusal;
    private int refusals;

    /** {@code screen}: the projector is on. */
    public GameHold(GameLane lane, GameTimer timer, Store store, Host host, boolean screen) {
        this.lane = lane;
        this.timer = timer;
        this.store = store;
        this.host = host;
        this.screen = screen;
        for (int i = 0; i < names.length; i++) {
            final long at = NAMES_MS[i];
            names[i] = () -> onName(at);
        }
    }

    // ================================================================== what happens, any thread

    /** After every decision of the input window: HDMI {@code p} is on it, 0 for the apps. The same one again: the HAL came back. */
    public void shown(int p) { timer.later(() -> onShown(p), 0); }

    public void screen(boolean on) {
        timer.later(() -> {
            screen = on;
            if (!on) {
                host.over();
            } else if (port != 0) {
                wake(FIRST_LOOK_MS);
            } else {
                timer.later(ultra, ULTRA_BACK_MS);
            }
        }, 0);
    }

    /** A switch or the mark of an input has changed. */
    public void settings() {
        timer.later(() -> {
            off = false;
            again();
        }, 0);
    }

    /** The user has set the game mode of the input on the window (GameState.OFF .. AUTO) and the vendor has taken it. */
    public void chosen(int mode) {
        timer.later(() -> {
            if (port == 0) return;
            off = mode == GameState.OFF;
            if (kept != null && !off) {                             // this is what comes back now
                kept.mode = mode;
                store.save(port, kept);
            }
            again();
        }, 0);
    }

    /** A CEC device came or went. */
    public void devicesChanged() { timer.later(this::namesAgain, 0); }

    /** An event of the vendor's TV service. */
    public void onTvEvent(int type, String msg) {
        if (msg == null) return;
        if (type == AutoRule.SIGNAL) timer.later(() -> onSignal(msg.trim()), 0);
        else if (type == AutoRule.ALLM) timer.later(() -> onAllm(msg.contains("status:1")), 0);
    }

    /** Thread of the hold: this class starts the game mode of the input on the window, by the switch or by its mark. */
    public boolean starts() { return port != 0 && wanted(); }

    /** Thread of the hold: Lumen's settings are on the input on the window, or are on their way, or the user marked it. */
    public boolean leads() { return port != 0 && (kept != null || starting || store.marked(port)); }

    // ================================================================== events

    private void onShown(int p) {
        if (p == port) {
            proven = false;
            if (p != 0) wake(SOON_MS);
            else timer.later(ultra, ULTRA_BACK_MS);
            return;
        }
        turn++;
        port = p;
        host.over();
        kept = p == 0 ? null : store.load(p);
        proven = off = allmTold = allmSeen = linked = false;
        reason = null;
        peer = GamePeer.UNKNOWN;
        shownAt = lane.now();
        allmAt = lostAt = waitUntil = raiseAt = NOT;
        rate = looks = fastLooks = 0;
        heard();
        if (p == 0) {
            timer.later(ultra, ULTRA_BACK_MS);
            return;
        }
        lane.log("HDMI " + p + " is on the window" + (kept == null ? "" : ", it has the settings for a console"));
        namesAgain();
        wake(FIRST_LOOK_MS);
    }

    /** The picture came up, or it is gone: without one nothing is judged. */
    private void onSignal(String msg) {
        if (port == 0) return;
        if (AutoRule.SIGNAL_IN.equals(msg)) {
            linked = false;                                          // another picture: its rate is read before anything is judged
            rate = fastLooks = 0;
            heard();
            namesAgain();
            wake(NAMES_MS[0]);
            return;
        }
        if (!AutoRule.SIGNAL_OUT.contains(msg)) return;
        linked = false;
        rate = fastLooks = 0;
        allm(false, false);
        lostAt = NOT;
    }

    private void onAllm(boolean on) {
        if (port == 0) return;
        allm(on, on);
        wake(0);
    }

    private void allm(boolean on, boolean told) {
        if (on != (allmAt != NOT)) lane.log("HDMI " + port + " ALLM " + (on ? "on" : "off"));
        allmAt = !on ? NOT : allmAt != NOT ? allmAt : lane.now();
        allmTold = on && (told || allmTold);
        allmSeen |= on;
    }

    private void namesAgain() {
        if (port != 0) for (int i = 0; i < names.length; i++) timer.later(names[i], NAMES_MS[i]);
    }

    private void onName(long after) {
        if (port == 0 || !screen) return;
        if (after == NAMES_MS[0] || !peer.isConsole() || peer.name == null) name();
        decide();
    }

    private void name() {
        GamePeer now = host.peer(port);
        if (now.console == null) return;
        if (now.isConsole() ? !now.key.equals(peer.key) : peer.isConsole()) lane.log("HDMI " + port + ": " + now);
        if (now.isConsole() && !now.key.equals(peer.key)) namedAt = lane.now();
        peer = now;
    }

    /** What was refused before may be taken now. */
    private void heard() {
        refusal = null;
        refusals = 0;
        stopped = false;
    }

    private void again() {
        heard();
        waitUntil = raiseAt = NOT;
        if (port != 0) wake(SOON_MS);
    }

    // ================================================================== the looks

    /** The next look in {@code ms}, and the ones after it fast for a while. */
    private void wake(long ms) {
        fastUntil = lane.now() + FAST_MS;
        if (screen) timer.later(tick, ms);
    }

    private boolean wanted() { return store.consoles() || store.marked(port); }

    private void onTick() {
        if (port == 0 || !screen || idle()) return;
        boolean slow = (kept == null || !linked) && lane.now() >= fastUntil;
        timer.later(tick, slow ? SLOW_LOOK_MS : kept == null || lostAt != NOT ? LOOK_MS : HELD_LOOK_MS);
        looks++;
        if (!peer.isConsole() && (kept != null || looks % (slow ? NAME_EVERY_SLOW : NAME_EVERY) == 0)) name();
        look();
    }

    /** Nothing that a look could find: an event, a change of the user or another input goes on ({@link #wake}). */
    private boolean idle() {
        if (kept == null) return !wanted() || off || stopped;
        return linked && lasting() != null && lostAt == NOT && (stopped || proven && !mayRaise());
    }

    private void look() {
        if (busy) return;
        final int p = port, t = turn;
        final boolean ask = !allmTold && store.consoles() && (kept == null || !proven || lostAt != NOT);
        job("console look", h -> {
            if (h.currentInputSource() != p) return null;
            Look l = new Look();
            l.link = h.link();
            if (ask) {
                try {
                    l.allm = h.allmStatus(p);
                } catch (Exception e) {
                    lane.log("ALLM of HDMI " + p + ": " + e);
                }
            }
            return l;
        }, l -> {
            if (l == null || t != turn) return;
            boolean ready = l.link == null || l.link.ready;
            if (ready != linked) lane.log("HDMI " + p + (ready ? " has a picture: " : " waits for a stable HDMI picture: ") + l.link);
            linked = ready;
            rate = l.link == null || !ready ? 0 : l.link.rateCenti;
            fastLooks = rate >= FAST_RATE_CENTI ? fastLooks + 1 : 0;
            if (l.allm != null) allm(l.allm, false);
            decide();
        });
    }

    // ================================================================== the decision

    private Reason reason() {
        if (off) return null;
        if (store.marked(port)) return Reason.MARK;
        if (!store.consoles() || kept != null && kept.mode == GameState.OFF) return null;       // Off is the user's, only the mark led over it
        long now = lane.now();
        if (peer.isConsole() && now - shownAt >= SETTLE_MS && (peer.name != null || now - namedAt >= UNNAMED_MS)) return Reason.CONSOLE;
        if (allmAt != NOT && (allmTold || now - allmAt >= ALLM_HOLD_MS)) return Reason.ALLM;
        return rate >= FAST_RATE_CENTI ? Reason.RATE : null;
    }

    /** {@link #reason}, and a source that began at 100 Hz goes on being one while it is on the window: its menus may run at 60. */
    private Reason lasting() {
        Reason r = reason();
        return r == null && proven && reason == Reason.RATE && !off && store.consoles() ? reason : r;
    }

    private void decide() {
        if (port == 0 || !screen || busy || !linked) return;
        Reason r = lasting();
        if (r == null) {
            if (kept != null) lost();
            return;
        }
        lostAt = NOT;
        if (kept != null && proven) raise();
        else if (!stopped && lane.now() >= waitUntil && host.ready()) start(r);
    }

    /** Lumen's settings are on the input and nothing speaks for them. */
    private void lost() {
        long now = lane.now();
        if (!wanted()) { giveBack("the switch is off"); return; }
        if (lostAt == NOT) {
            lostAt = now;
            lane.log("HDMI " + port + ": " + (off ? "the user has set the game mode to Off" : "no console any more") + ", its settings go in " + LOST_MS + " ms");
            timer.later(tick, LOOK_MS);
        }
        if (now - lostAt >= LOST_MS && now - ownAt >= OWN_WRITE_MS) giveBack(off ? "the user's Off" : "no console");
    }

    // ================================================================== the start

    private static boolean ours(Kept k, GameState now) { return now.running && now.auto == (k.mode == GameState.AUTO); }

    /** What the settings start from, with the frame rate that the user wants for consoles. */
    private int base(int from) { return from == GameState.BASIC && store.fastConsoles() ? GameState.BASIC_HFR : from; }

    private void start(Reason r) {
        final int p = port, t = turn;
        final Kept old = kept;
        final boolean top = store.topSpeed() && rate >= FAST_RATE_CENTI;
        job("console check", h -> {
            Found f = new Found();
            int source = h.currentInputSource();
            if (t != turn || source != p) return f.no(null, "source " + source + " is on the window");
            GameLink link = h.link();
            if (link != null && !link.ready) return f.no(null, "no stable HDMI picture: " + link);
            if (h.stereo()) return f.no("3d", "3D is on, the vendor has no game mode then");
            String moved = host.before(h, p);
            if (moved != null) lane.log("HDMI " + p + " game mode type: " + moved);
            f.now = h.gameNow();
            if (f.now == null) return f.no("state", "the vendor's answers about the game mode do not fit");
            f.ultra = Boolean.TRUE.equals(quiet(h::ultra120));
            f.from = old != null && f.now.option == old.set ? old.option : f.now.option;
            f.set = base(f.from);
            if (f.set == GameState.BASIC_HFR && top && neutral(h)) f.set = GameState.TOP_HFR;
            return f;
        }, f -> {
            if (t == turn) found(r, old, f);
        });
    }

    private void found(Reason r, Kept old, Found f) {
        if (f == null) { refuse("read", "the vendor did not answer"); return; }
        if (f.no != null) { refuse(f.kind, f.no); return; }
        if (f.now.mode() == GameState.OFF && r != Reason.MARK) {
            lane.log("HDMI " + port + ": a console, but the user has set the game mode to Off");
            off = true;
            if (kept != null) lost();
            return;
        }
        boolean ours = old != null && ours(old, f.now);
        if (ours) {
            boolean same = old.set == base(old.option) || old.set == GameState.TOP_HFR && base(old.option) == GameState.BASIC_HFR;
            if (same || f.now.option != old.set) {
                lane.log("HDMI " + port + " keeps its settings for a console (" + r + ", " + peer + "): " + f.now);
                proven = true;
                reason = r;
                heard();
                cue();
                return;
            }
        }
        send(r, new Kept(ours ? old.mode : f.now.mode(), f.from, f.set, 0), old, f);
    }

    private void send(Reason r, Kept k, Kept old, Found f) {
        final int p = port, t = turn;
        if (!store.save(p, k)) {
            refuse("disk", "what the user had is not on the disk");
            return;
        }
        final boolean owes = f.ultra && !store.owesUltra();
        if (owes && !store.oweUltra(true)) {                              // like the rest before the start: after a power cut nobody knows it any more
            store.save(p, old);
            refuse("disk", "Ultra 120 Hz, which the user had, is not on the disk");
            return;
        }
        lane.log("HDMI " + p + " gets the settings for a console (" + r + ", " + peer + "): " + f.now + " -> speed " + k.set);
        starting = true;
        job("console start", h -> sent(h, p, t, k, f.now.option), s -> {
            starting = false;
            if (owes && s != null && !s.on) store.oweUltra(false);
            if (s != null && s.no != null) {                              // nothing went out
                store.save(p, old);
                if (t == turn) refuse(null, s.no);
                return;
            }
            if (s != null) {
                k.set = s.set;
                store.save(p, k);
            }
            if (t != turn) return;
            kept = k;
            ownAt = lane.now();
            wake(HELD_LOOK_MS);
            if (s == null) { refuse("write", "the vendor did not answer"); return; }
            proven = true;
            reason = r;
            lostAt = raiseAt = NOT;
            heard();
            host.changed();
            if (s.on) cue();
        });
    }

    /** The calls of a start in the order of the stock's game mode On: the speed, the type but for Auto, the state, the keystone. */
    private Sent sent(GameHal h, int p, int t, Kept k, int now) throws Exception {
        Sent s = new Sent();
        int source = h.currentInputSource();
        if (t != turn || source != p) s.no = "source " + source + " is on the window";
        else if (h.gameOption() != now) s.no = "the speed has changed";
        if (s.no != null) return s;
        s.set = k.set;
        boolean took = s.set == now || h.gameOptionSet(s.set);
        if (!took && GameState.topSpeed(s.set)) {
            s.set = GameState.withTopSpeed(s.set, false);
            took = s.set == now || h.gameOptionSet(s.set);
        }
        if (!took) s.set = now;
        if (k.mode != GameState.AUTO) h.gameTypeSet(false);
        s.on = h.gameStateSet(true);
        if (GameState.topSpeed(s.set) && !GameState.topSpeed(now)) {
            try {
                h.cornerReset();
            } catch (Exception e) {
                lane.log("no keystone reset, so no top speed: " + e);
                int slower = GameState.withTopSpeed(s.set, false);
                if (h.gameOptionSet(slower)) s.set = slower;
            }
        }
        lane.log("HDMI " + p + ": speed " + s.set + (took ? "" : " (the vendor said no)") + ", game mode on -> " + s.on);
        return s;
    }

    /** The keystone reset of top speed would take nothing from the user. */
    private boolean neutral(GameHal h) { return store.fullFrame() && Boolean.TRUE.equals(quiet(h::fullFrame)); }

    private void refuse(String kind, String why) {
        lane.log("HDMI " + port + " gets no settings for a console: " + why);
        if (kind == null) return;
        refusals = kind.equals(refusal) ? refusals + 1 : 1;
        refusal = kind;
        waitUntil = lane.now() + REFUSED_MS;
        if (refusals < REFUSALS) return;
        stopped = true;
        if (refusedIn != turn) host.refused();
        refusedIn = turn;
    }

    // ================================================================== top speed later

    private boolean mayRaise() { return kept.set == GameState.BASIC_HFR && raiseAt != NEVER && store.topSpeed(); }

    private void raise() {
        if (!mayRaise() || fastLooks < FAST_LOOKS || lane.now() < raiseAt) return;
        final int p = port, t = turn;
        final Kept k = kept;
        job("top speed check", h -> {
            if (t != turn || h.currentInputSource() != p) return null;
            GameState now = h.gameNow();
            if (now == null) return null;
            if (!now.running || now.option != GameState.BASIC_HFR || h.stereo()) return NEVER;
            return neutral(h) ? 0 : RAISE_AGAIN_MS;
        }, wait -> {
            if (t != turn || wait == null) return;
            if (wait != 0) {
                raiseAt = wait == NEVER ? NEVER : lane.now() + wait;
                return;
            }
            k.set = GameState.TOP_HFR;
            if (!store.save(p, k)) {                                      // a later start would take it for the user's, and never give back what he had
                lane.log("HDMI " + p + " gets no top speed: it is not on the disk");
                k.set = GameState.BASIC_HFR;
                raiseAt = lane.now() + RAISE_AGAIN_MS;
                return;
            }
            lane.log("HDMI " + p + " sends 100 Hz or more: top speed");
            busy = true;
            host.topSpeed(p, back -> timer.later(() -> {
                busy = false;
                k.set = GameState.isSpeed(back) ? back : GameState.BASIC_HFR;      // without an answer it is the one before, or the user's would not come back
                store.save(p, k);
                ownAt = lane.now();
                if (t == turn && !GameState.topSpeed(k.set)) raiseAt = NEVER;
                host.changed();
            }, 0));
        });
    }

    // ================================================================== back

    private void giveBack(String why) {
        if (busy) return;                                               // the next look comes here again
        final int p = port, t = turn;
        final Kept k = kept;
        final boolean flaps = reason == Reason.CONSOLE && !off;
        lane.log("HDMI " + p + " gets back what it had (" + why + ")");
        host.over();
        job("console end", h -> t != turn || h.currentInputSource() != p ? null : Boolean.TRUE.equals(quiet(() -> back(h, k))), done -> {
            if (t != turn || done == null) return;
            ownAt = lane.now();
            lostAt = NOT;
            boolean over = done || ++k.tries >= TRIES;
            if (over && !done) lane.log("HDMI " + p + ": not taken " + k.tries + " times, left as it is");
            store.save(p, over ? null : k);
            if (!over) return;
            kept = null;
            proven = false;
            reason = null;
            if (flaps) waitUntil = lane.now() + FLAP_MS;
            host.changed();
            wake(LOOK_MS);
        });
    }

    /** Each value back only while it is the one that Lumen set. */
    private boolean back(GameHal h, Kept k) throws Exception {
        GameState now = h.gameNow();
        if (now == null) return false;
        boolean ok = true;
        if (!ours(k, now)) lane.log("the game mode has been changed since: " + now);
        else if (k.mode == GameState.AUTO) ok = h.gameStateSet(false);
        else if (k.mode != GameState.ON) ok = h.gameTypeSet(false) & h.gameStateSet(false);
        if (k.set == k.option) return ok;
        if (now.option != k.set) {
            lane.log("the speed has been changed since: " + now.option);
            return ok;
        }
        if (!h.gameOptionSet(k.option)) return false;
        if (GameState.topSpeed(k.option)) h.cornerReset();                  // stock: after every change to top speed
        return ok;
    }

    private void ultraBack() {
        if (port != 0 || !screen || !store.owesUltra()) return;
        final int t = turn;
        lane.post("Ultra 120 Hz back", 0, h -> {
            if (t != turn || h.currentInputSource() != 0) return;             // after the next input
            Boolean on = quiet(h::ultra120);
            if (on == null) return;
            if (!on && !h.stereo()) {
                boolean back = h.ultra120On();
                lane.log("Ultra 120 Hz back after the game mode -> " + back);
                if (!back) return;                                        // still owed: the next time that no input is on the window
            }
            store.oweUltra(false);
        }, () -> { });
    }

    // ================================================================== the cue

    private void cue() {
        final int t = turn;
        timer.later(() -> {
            if (t != turn || t == cuedIn || kept == null || !screen || !host.ready()) return;
            String key = peer.isConsole() ? peer.key : "HDMI " + port + " " + reason;
            Long last = cued.get(key);
            if (last != null && lane.now() - last < CUE_AGAIN_MS) return;
            cuedIn = t;
            cued.put(key, lane.now());
            host.started(new Cue(peer.label, rate, allmSeen, GameState.topSpeed(kept.set)));
        }, CUE_MS);
    }

    // ================================================================== the jobs

    private interface Ask<T> {
        T run(GameHal h) throws Exception;
    }

    /** Null without an answer. */
    private <T> T quiet(Callable<T> g) {
        try {
            return g.call();
        } catch (Exception e) {
            lane.log("not answered: " + e);
            return null;
        }
    }

    /** One job on the HAL thread; {@code then} runs here again, with null when it failed or the HAL is away. */
    private <T> void job(String what, Ask<T> ask, Consumer<T> then) {
        busy = true;
        lane.post(what, 0, h -> {
            T v = null;
            try {
                v = ask.run(h);
            } catch (Exception e) {
                lane.log(what + ": " + e);
            }
            end(then, v);
        }, () -> end(then, null));
    }

    private <T> void end(Consumer<T> then, T v) {
        timer.later(() -> {
            busy = false;
            then.accept(v);
        }, 0);
    }
}
