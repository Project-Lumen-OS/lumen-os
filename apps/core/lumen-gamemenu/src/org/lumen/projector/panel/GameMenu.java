// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.content.SharedPreferences;
import android.hardware.hdmi.HdmiControlManager;
import android.hardware.hdmi.HdmiDeviceInfo;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;

import org.lumen.hdmiports.GameDevices;
import org.lumen.menu.GameProfile;
import org.lumen.menu.MenuProfile;
import org.lumen.projector.R;
import org.lumen.projector.SafeHandler;
import org.lumen.projector.Ui;
import org.lumen.projector.ui.OverlayHost;
import org.lumen.projector.ui.OverlayPanelHost;
import org.lumen.projector.ui.Panel;
import org.lumen.projector.ui.PanelHost;
import org.lumen.projector.ui.Stay;

import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Lumen game menu: a bottom dock over the game with the live status card, the
 * three presets and the tiles in their groups (GmModel / GmView), opened by a LONG press of the gear while game mode
 * runs on HDMI (instead of Android settings, as the stock xhplayer: gear long press = KEYCODE_MENU -> GameMenuActivity),
 * and once by itself on the first entry into game mode (stock isFirstShowGameMenu), then it hides 30 s after the last
 * key; opened by the key it hides after 10 s.
 *
 * Game mode running = IGmpf2 55 state 0 (stock GameModeApi.isGameModeRunning) while org.lumen.tvinput shows an HDMI
 * session (Io.activePort). The watcher polls 55 every 3 s only while an HDMI session is on screen and the
 * screen is on; it also keeps our own crosshair and frame counter windows (GmOverlays) up only during a game.
 *
 * The projector is behind {@link Io}: this module makes no vendor call and knows no family. An item that its getter has never
 * answered is not shown (GmModel.Caps), one that does not answer now has a dash, and every write is read back.
 *
 * <p>Windows: through the PanelHost given to {@link #install}, the overlay host unless the
 * device gives its activity host; the crosshair and frame counter layers need a host with static layers (an
 * activity host can have them through CoverLayers, off while the eye protection's cover is in front).
 *
 * <p>Only the app of a model whose profile has game_menu takes this module (README.md). The projector menu knows it as
 * {@link GameMenuEntry}, and nothing else of the module is named there.
 */
public final class GameMenu {
    static final String TAG = "LumenGameMenu";
    static final String PREFS = "lumen_gamemenu";
    static final String K_FIRST_SHOWN = "first_shown";

    private GameMenu() {}

    /** Which tiles this unit has, learned from every read since the start (shared by every show). */
    static final GmModel.Caps CAPS = new GmModel.Caps();

    // ================================================================== HAL side
    /** What one read of the HAL found (lumen-hal thread); fields stay at their defaults when a call failed. */
    static final class Snap {
        int opt = GmModel.BAD;               // 647
        boolean running;                     // 55 state 0
        int width, height, frameCenti;       // 662 when plausible
        int hdr = -1;                        // 620
        Boolean allm;                        // 310
        int sr = GmModel.BAD;                // 321
        int ar = GmModel.BAD;                // 664 raw
        Integer vrr, pic, dark, snd;         // raw replies of the gated getters, null = no answer
        Integer cs, hdrMode;                 // menu values (GmItem.CS / HDR), null = no answer or not offered now
        Integer fs;                          // AMD FreeSync Premium 0 / 1, null = no answer
        /** The items that the projector takes no write of in this boot any more, null = it did not answer. */
        Set<String> closed;
    }

    /** The menu's access to the projector (panel/GameMenuIo of the app; a test gives its own). Callbacks on main. */
    interface Io {
        void read(int port, Consumer<Snap> cb);

        /** Writes {@code key}, the token of a GmItem or GmModel.SPEED, and returns the raw read-back (BAD = none) and a fresh read. */
        void apply(String key, int value, int port, ApplyResult cb);

        /** Keystone is the full frame (186 within 4 px), null = unknown. */
        void fullFrame(Consumer<Boolean> cb);

        /** The HDMI port (1, 2) of the open game-mode session, or -1 (stock: the TIF session of org.lumen.tvinput). */
        int activePort();

        /** True when the user marked the device on this HDMI port as a console. */
        boolean isConsolePort(int port);

        /** Game mode runs right now (stock 55 state 0); cb on the main thread, null = no answer. */
        void gameRunning(Consumer<Boolean> cb);

        /** The frame rate the overlay shows (GmModel.fpsShown of the HDMI signal), -1 = none; cb on the main thread. */
        void fps(Consumer<Integer> cb);

        /** HDMI ports 1..n of this projector (stock TV.inputToInt HDMI1..3). */
        default int hdmiPorts() { return 2; }

        /**
         * Screen shift (stock SCREEN_OFFSET, ScreenOffsetDialog): {@code op} GmShift.READ, MOVE to panel line
         * {@code top}, RESET; cb on the main thread with {left, top, width, height, panel lines} after it, null when
         * refused or unanswered (a device without the item: always null).
         */
        default void shift(int op, int port, int top, Consumer<int[]> cb) { cb.accept(null); }

        /**
         * The stock rule "VRR only at top speed" as this unit's own stock files say it (stock reads it there at run time,
         * so one image follows every stock version of its model), null when the device does not read it here: then the
         * profile's game_menu.vrr_top_speed. Called once by {@link #install}.
         */
        default Boolean vrrTopSpeed() { return null; }
    }

    /** The device's game menu access, given by the projector app at start (install). */
    static Io sIo;
    /** Where the menu's windows live (install; the overlay host unless the device gives another). */
    static PanelHost sHost;

    /**
     * The menu theme picked on each HDMI port (GmTheme.THEMES tokens, null = never picked: Auto). Stock keeps it per
     * HDMI input name in its own storage (GameMenuUtils menuTheme_<hdmi name>); here the menu's preferences.
     */
    interface Themes {
        String get(int port);

        void put(int port, String token);
    }

    /** Until install: kept for this process only. */
    static Themes sThemes = new Themes() {
        private final String[] t = new String[8];

        @Override public String get(int port) { return port >= 0 && port < t.length ? t[port] : null; }

        @Override public void put(int port, String token) { if (port >= 0 && port < t.length) t[port] = token; }
    };

    /** The menu theme of every HDMI port in the menu's preferences (install; the render harness). */
    static Themes prefThemes(Context c) {
        final SharedPreferences prefs = c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        return new Themes() {
            @Override public String get(int port) { return prefs.getString(themeKey(port), null); }

            @Override public void put(int port, String token) { prefs.edit().putString(themeKey(port), token).apply(); }
        };
    }

    /** The preferences key of the theme of HDMI {@code port}. */
    static String themeKey(int port) { return "theme_hdmi" + port; }

    /** {@code port} is an HDMI port of this projector (1..Io.hdmiPorts). */
    static boolean hdmiPort(int port) { return port >= 1 && port <= (sIo == null ? 2 : sIo.hdmiPorts()); }

    interface ApplyResult {
        void done(int rawBack, Snap after);
    }

    private static MenuPanel sPanel;

    /** The overlay window of the menu: full screen, transparent, keys go to the controller. */
    static final class MenuPanel extends Panel {
        final GmController ctl;

        MenuPanel(GmController ctl) { this.ctl = ctl; }

        @Override protected View onCreateView(Context c) { return ctl.view(); }

        @Override protected WindowManager.LayoutParams onCreateLayoutParams(Context c) {
            return OverlayHost.params(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT,
                    Gravity.TOP | Gravity.START);
        }

        @Override protected Stay stay() { return ctl.first ? Stay.GAME_MENU_FIRST : Stay.GAME_MENU; }

        @Override protected boolean onBack() { return ctl.back(); }

        @Override protected boolean onKeyEvent(KeyEvent ev) { return ctl.key(ev); }

        @Override protected void onShown(View root) {
            ctl.onShown();
            if (ctl.overlays != null) ctl.overlays.menuChanged();
        }

        @Override protected void animateOut(View root, Runnable end) { ctl.animateOut(end); }

        @Override protected void onDismissed() {
            ctl.onDismissed();
            if (sPanel == this) sPanel = null;
            if (ctl.overlays != null) ctl.overlays.menuChanged();
        }
    }

    /** The menu is on screen. Main thread. */
    static boolean isShowing() { return sPanel != null && sPanel.isShowing(); }

    /** The open menu draws again (its bottom layer changed: GmOverlays' frame rate). Main thread. */
    static void redraw() {
        MenuPanel p = sPanel;
        if (p != null && p.isShowing()) p.ctl.invalidate();
    }

    /** Shows the menu on HDMI {@code port}. Main thread. */
    static void show(Context c, int port, boolean first) {
        Context app = c.getApplicationContext();
        if (sPanel != null && sPanel.isShowing()) return;
        Watch w = Watch.sInstance;
        GmTheme.Source src = w == null ? GmTheme.Source.NONE : w.source(port);
        boolean marked = false;
        try { marked = sIo.isConsolePort(port); } catch (Throwable t) { Log.d(TAG, "console mark: " + t); }
        GmController ctl = new GmController(app, sIo, port, first, src, marked);
        ctl.overlays = GmOverlays.get(app);
        MenuPanel p = new MenuPanel(ctl);
        sPanel = p;
        Log.i(TAG, "show on HDMI " + port + (first ? " (first game mode entry)" : "") + ", device " + src + ": " + ctl.theme);
        if (!sHost.show(p)) { sPanel = null; return; }
        // the device list may be older than this menu (or empty: the first show comes in the tick that reads it):
        // read it now, the answer reaches the open menu (Watch.readCec -> GmController.onSource)
        if (w != null) w.refreshCec(port);
    }

    /**
     * Gear held (KeyReceiver, first repeated DOWN). While game mode runs on the HDMI input on screen: the game menu
     * (a second long press closes it); otherwise {@code fallback} (Android settings, as before). Main thread.
     */
    private static void onGearLong(Context c, Runnable fallback) {
        try {
            Context app = c.getApplicationContext();
            if (sPanel != null && sPanel.isShowing()) {
                sHost.dismissAll();
                return;
            }
            final int port = sIo.activePort();
            if (!hdmiPort(port)) { fallback.run(); return; }
            sIo.gameRunning(running -> {
                if (runs(running) && sIo.activePort() == port) show(app, port, false);
                else fallback.run();
            });
        } catch (Throwable t) {
            Log.e(TAG, "gear long press", t);
            fallback.run();
        }
    }

    /**
     * A remote key given "Game menu" (stock custom-key function 1013, rmanager starts GameMenuActivity; its stock
     * description: on a signal source with the game mode on = the game menu, on a source with it off = "turn on the
     * game mode and try again", no source = "connect a signal source and try again"). Main thread.
     */
    private static void onRequest(Context c) {
        try {
            Context app = c.getApplicationContext();
            if (isShowing()) return;
            final int port = sIo.activePort();
            if (!hdmiPort(port)) { sHost.note(app.getString(R.string.lumen_gm_need_source)); return; }
            sIo.gameRunning(running -> {
                if (runs(running) && sIo.activePort() == port) show(app, port, false);
                else sHost.note(app.getString(R.string.lumen_gm_need_game_mode));
            });
        } catch (Throwable t) {
            Log.e(TAG, "game menu key", t);
        }
    }

    /** The game menu for the projector menu: its held gear and the key of the remote. */
    private static final GameMenuEntry ENTRY = new GameMenuEntry() {
        @Override void onGearLong(Context c, Runnable fallback) { GameMenu.onGearLong(c, fallback); }

        @Override void onRequest(Context c) { GameMenu.onRequest(c); }
    };

    /**
     * App.onCreate, on every unit whose app has this module: the credits of its pictures, and where the profile has the game
     * menu and the unit can show it ({@code io}, null: not on this unit) the way in from the projector menu and the game
     * mode watcher (no HAL call while no HDMI session is on screen). The menu's windows are in {@code host}, null: the
     * overlay host.
     */
    public static void install(Context c, Io io, PanelHost host) {
        try {
            LicencesPage.credit(R.string.lumen_gm_credits_intro, GmLicences.CREDITS);
            MenuProfile p = MenuController.profile(c);
            GameProfile game = p.game();
            boolean on = io != null && game.on && "game_menu".equals(p.gearLong());
            Log.i(TAG, "game menu " + (on ? "on" : "off on this unit"));
            if (!on) return;
            sHost = host != null ? host : OverlayPanelHost.get(c);
            sIo = io;
            sThemes = prefThemes(c);
            CAPS.allow(items(game.items, sHost.hasStaticLayers())); // only the items of devices/<c>/menu.json
            CAPS.gate(GmItem.of(game.gated));          // and those its game_menu.gated names only once their getter answers
            GmModel.setSounds(game.sounds.size());       // the stock game sound values of this model
            GmModel.setVrrTopSpeed(vrrTopSpeed(io, game.vrrTopSpeed));   // VRR only at top speed where the stock says so
            GmModel.setCsOptions(game.colourSpaces);                // the stock colour space list of this model
            GmModel.setWideWire(game.wide);             // 21:9 / 32:9 where the profile names their wire values
            if (Watch.sInstance == null) Watch.sInstance = new Watch(c.getApplicationContext());
            GameMenuEntry.set(ENTRY);
        } catch (Throwable t) {
            Log.e(TAG, "install", t);
        }
    }

    /**
     * The VRR speed rule of this unit (install): its own stock value where the io reads one, else the profile's
     * ({@code profile}); a failed read counts as none.
     */
    static boolean vrrTopSpeed(Io io, boolean profile) {
        Boolean unit = null;
        try {
            unit = io.vrrTopSpeed();
        } catch (Throwable t) {
            Log.e(TAG, "the VRR rule of this unit", t);
        }
        boolean on = GmModel.vrrRule(unit, profile);
        Log.i(TAG, "VRR only at top speed: " + on + (unit != null ? " (this unit's stock)" : " (the profile)"));
        return on;
    }

    /**
     * The tiles of the profile this host can serve: the crosshair and the frame counter are layers over the game
     * (PanelHost.addStatic), so a host without such layers never shows those two tiles.
     */
    static Set<GmItem> items(List<String> profile, boolean staticLayers) {
        Set<GmItem> out = GmItem.of(profile);
        if (!staticLayers && out.removeAll(Set.of(GmItem.AIM, GmItem.FPS))) {
            Log.i(TAG, "no layers over the game in this host: crosshair and frame counter not offered");
        }
        return out;
    }

    /** What the vendor has just answered; without an answer what the watcher knows. */
    private static boolean runs(Boolean answer) { return answer == null ? gameRunning() : answer; }

    /** Game mode is running on the HDMI input on screen (last watcher read, at most a few seconds old). Main. */
    static boolean gameRunning() {
        Watch w = Watch.sInstance;
        return w != null && w.running && sIo.activePort() == w.runningPort;
    }

    // ================================================================== watcher
    static final class Watch {
        static Watch sInstance;
        private static final long TICK_MS = 3_000, CEC_EVERY_MS = 12_000, CEC_MENU_MS = 2_500;

        private final Context app;
        private final SafeHandler main = Ui.main();
        private final SafeHandler worker = SafeHandler.newThread("lumen-gm");
        private final SharedPreferences prefs;
        volatile boolean running;
        volatile int runningPort;
        private boolean firstPending;
        private long cecAt;
        private final GmTheme.Source[] sources = {GmTheme.Source.NONE, GmTheme.Source.NONE, GmTheme.Source.NONE,
                GmTheme.Source.NONE};                  // index = HDMI port 1..3
        private final String[] logged = new String[sources.length];   // index = HDMI port 1..3
        private final Runnable tick = this::tick;

        Watch(Context app) {
            this.app = app;
            prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            main.postDelayed(tick, TICK_MS);
        }

        GmTheme.Source source(int port) { return hdmiPort(port) && port < sources.length ? sources[port] : GmTheme.Source.NONE; }

        /** A CEC read of {@code port} now (the menu just opened). Main thread. */
        void refreshCec(int port) {
            if (!hdmiPort(port) || port >= sources.length) return;
            cecAt = SystemClock.uptimeMillis();
            worker.post(() -> readCec(port));
        }

        private void tick() {
            try {
                tickInner();
            } catch (Throwable t) {
                Log.w(TAG, "watch: " + t);
            }
            main.removeCallbacks(tick);
            main.postDelayed(tick, TICK_MS);
        }

        private void tickInner() {
            final int port = sIo.activePort();
            boolean screen = true;
            try {
                PowerManager pm = app.getSystemService(PowerManager.class);
                screen = pm == null || pm.isInteractive();
            } catch (Throwable ignored) {
                // not known: the menu only skips its work on a dark projector
            }
            if (!hdmiPort(port) || !screen) {
                if (running) Log.i(TAG, "game mode left (no HDMI session or screen off)");
                running = false;
                firstPending = false;
                GmOverlays.get(app).setGame(false);
                return;
            }
            long now = SystemClock.uptimeMillis();
            // while the menu is open every tick: a console's name arrives after its placeholder (PS5: Playback_1)
            if (now - cecAt > (isShowing() ? CEC_MENU_MS : CEC_EVERY_MS)) {
                cecAt = now;
                worker.post(() -> readCec(port));
            }
            sIo.gameRunning(r -> {
                boolean was = running;
                if (r != null) running = r && sIo.activePort() == port;
                else running = gameRunning();                  // no answer says nothing: the game of before runs on, on its own input
                if (running) runningPort = port;
                if (running && !was) {
                    Log.i(TAG, "game mode runs on HDMI " + port);
                    if (!prefs.getBoolean(K_FIRST_SHOWN, false)) firstPending = true;
                }
                if (!running) firstPending = false;
                if (firstPending && sHost.current() == null) {
                    firstPending = false;
                    prefs.edit().putBoolean(K_FIRST_SHOWN, true).apply();
                    show(app, port, true);
                }
                GmOverlays.get(app).setGame(running);
            });
        }

        /**
         * lumen-gm thread: the first CEC source device behind {@code port} (lumen-hdmiports GameDevices). The result goes to
         * the open menu of that port at once.
         */
        private void readCec(int port) {
            GmTheme.Source src = null;                          // Android did not say: the device of before stays
            StringBuilder all = new StringBuilder();
            try {
                HdmiControlManager m = app.getSystemService(HdmiControlManager.class);
                List<HdmiDeviceInfo> list = m == null ? null : m.getConnectedDevices();
                if (list != null) {
                    for (HdmiDeviceInfo d : list) if (d != null && d.isCecDevice()) all.append(" [").append(GameDevices.describe(d)).append(']');
                    List<HdmiDeviceInfo> sources = GameDevices.sources(list, port);
                    HdmiDeviceInfo d = sources.isEmpty() ? null : sources.get(0);
                    src = d == null ? GmTheme.Source.NONE : new GmTheme.Source(d.getDisplayName(), d.getVendorId(),
                            d.getDeviceType() == HdmiDeviceInfo.DEVICE_PLAYBACK);
                } else {
                    all.append(m == null ? " no HdmiControlManager" : " no list");
                }
            } catch (Throwable t) {
                all.append(' ').append(t);
            }
            // one line per change: what the CEC list really says on this unit (names and vendors are unverified)
            String line = "HDMI " + port + " CEC:" + all + " -> " + src;
            if (!line.equals(logged[port])) {
                logged[port] = line;
                Log.i(TAG, line);
            }
            if (src == null) return;
            final GmTheme.Source s = src;
            main.post(() -> {
                sources[port] = s;
                MenuPanel p = sPanel;
                if (p != null && p.isShowing() && p.ctl.port == port) p.ctl.onSource(s);
            });
        }
    }
}
