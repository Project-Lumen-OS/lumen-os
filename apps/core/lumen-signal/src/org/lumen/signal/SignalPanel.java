// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.signal;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.Locale;

/**
 * The signal panel of every Lumen projector (README.md): what {@link SignalState} knows, drawn as a small card or the full
 * panel. The projector app installs its {@link SignalReader} at start, the remote action and the menu's row call
 * {@link #press}. While it is open it is a client of the state, it reads and keeps nothing itself. Main thread, except
 * {@link #onTvEvent}.
 */
public final class SignalPanel {
    static final String TAG = "LumenSignal";
    /** The intent of the remote action (lumen-remote key_actions.tsv \"signal\") and of the menu's round button. */
    public static final String ACTION = "org.lumen.projector.action.SIGNAL_PANEL";
    private static final String PREFS = "lumen_signal", POPUP = "popup", PIN = "pin", REFRESH = "refresh";
    private static final long PIN_MS = 1_000L;
    /** stock TvHandler: event 0 "status:3" = the HDMI signal is stable (a new input, a new format) */
    private static final String STABLE = "status:3";
    /** The panel as a client of the state. */
    private static final Object CLIENT = "signal panel";

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final PanelToggle TOGGLE = new PanelToggle();
    private static Context sApp;
    /** the one owner of the signal's values, null = this model has no reader */
    private static SignalState sState;
    private static SignalWindow sWindow;
    private static String sDrawn;
    /** Another developer overlay that closes when the panel opens (lumen-sensors: the two never show together). */
    private static Runnable sOnOpen;
    /** the menu's words for the rows shared with it (picture mode, motion smoothing), null = those rows stay hidden */
    private static MenuWords sMenu;

    /** Holding OK or BACK on the card (CardHold): open, fold back, the panel's own OK, hide. */
    private static final CardHold.Card CARD = new CardHold.Card() {
        @Override public PanelMode mode() { return TOGGLE.mode(); }

        @Override public void expand() { apply(TOGGLE.expand()); }

        @Override public void collapse() { apply(TOGGLE.collapse()); }

        @Override public void sheetOk() { switchPopup(); }

        @Override public boolean hasKeys() { return sWindow != null && sWindow.hasKeys(); }

        @Override public void dismiss() {
            if (sWindow == null) apply(TOGGLE.dismiss());
            else sWindow.takeKeys(() -> apply(TOGGLE.dismiss()));
        }

        @Override public void close() { apply(TOGGLE.dismiss()); }
    };

    /** A card shown by a signal change goes after POPUP_MS (again after the full panel folded back into it). */
    private static final Runnable POPUP_OVER = () -> { if (TOGGLE.mode() == PanelMode.POPUP) show(TOGGLE.popupOver()); };

    private SignalPanel() {}

    private static volatile java.util.function.Supplier<String> sAutoSpace = () -> null;

    /**
     * Lumen Core hands over what Auto colour space stands for now (a menu token of the colour space row, null = nothing):
     * the panel names it "BT.2020 (Auto)" in its Color space row, like Auto range. Read on the main thread at every draw.
     */
    public static void setAutoSpace(java.util.function.Supplier<String> s) { sAutoSpace = s == null ? () -> null : s; }

    /**
     * App start, once: the model's reader (null = no panel on this model) and the menu's words for the rows the panel
     * shares with the menu (lumen-menu MenuSignalText).
     */
    public static void install(Context c, SignalReader reader, MenuWords menu) {
        sApp = c.getApplicationContext();
        sMenu = menu;
        CardHold.start(sApp);
        if (reader != null) {
            SignalHost host = new SignalHost(sApp);
            sState = new SignalState(reader, SignalItems.rows(asset(sApp, SignalItems.ASSET), asset(sApp, SignalItems.MODEL_ASSET)), new HdmiRxBridge(host.main()), host);
            sState.watch(() -> { if (TOGGLE.mode().visible() && sWindow != null) draw(false); });
        }
        SignalState.run(sState);
        Log.i(TAG, reader == null ? "no reader" : "items " + sState.items());
        try {
            sApp.registerReceiver(new BroadcastReceiver() {
                @Override public void onReceive(Context ctx, Intent i) {
                    hide();
                    if (sState != null) sState.screenOff();
                }
            }, new IntentFilter(Intent.ACTION_SCREEN_OFF), Context.RECEIVER_NOT_EXPORTED);
        } catch (Throwable t) {
            Log.w(TAG, "screen off: " + t);
        }
        if (available(sApp) && pinned(sApp)) pinChanged(true);
    }

    /** Registers the overlay that closes when this panel opens (one, the sensor card). */
    public static void onOpen(Runnable r) { sOnOpen = r; }

    /** True where the model reads the HDMI receiver itself (colour format, depth, colorimetry): the refresh choice. */
    public static boolean receiverInfo(Context c) {
        return available(c) && sState.hasReceiver();
    }

    /** The option "keep the signal card on screen" over HDMI (All settings, For developers), off by default. */
    public static boolean pinned(Context c) { return prefs(c).getBoolean(PIN, false); }

    public static void setPinned(Context c, boolean on) {
        prefs(c).edit().putBoolean(PIN, on).apply();
        Log.i(TAG, "keep the card on screen: " + on);
        MAIN.post(() -> pinChanged(on));
    }

    /** The refresh choice of the receiver report (SignalRefresh token), Normal by default. */
    public static String refresh(Context c) { return SignalRefresh.of(prefs(c).getString(REFRESH, null)).token; }

    public static void setRefresh(Context c, String token) {
        SignalRefresh r = SignalRefresh.of(token);
        prefs(c).edit().putString(REFRESH, r.token).apply();
        Log.i(TAG, "receiver refresh: " + r.token);
        MAIN.post(() -> { if (TOGGLE.mode().visible()) want(TOGGLE.mode()); });
    }

    private static void pinChanged(boolean on) {
        if (sApp == null || sState == null) return;
        MAIN.removeCallbacks(PIN_WATCH);
        PanelMode before = TOGGLE.mode();
        PanelMode now = TOGGLE.pin(on, sState.port() > 0);
        if (now != before) show(now);
        else if (now.visible() && sWindow != null) draw(true);       // the pin mark on the card follows the option
        if (on) MAIN.postDelayed(PIN_WATCH, PIN_MS);
    }

    /** About once a second while the pin option is on: a field read, no vendor call. */
    private static final Runnable PIN_WATCH = new Runnable() {
        @Override public void run() {
            if (sState == null || !TOGGLE.pinned()) return;
            PanelMode before = TOGGLE.mode();
            PanelMode now = TOGGLE.pinTick(sState.port() > 0, SystemClock.uptimeMillis());
            if (now != before) show(now);
            MAIN.postDelayed(this, PIN_MS);
        }
    };

    /** True where the model reads at least the input timing (the menu shows its round button). */
    public static boolean available(Context c) {
        return sState != null && sState.items().contains(SignalItem.HDMI_INFO);
    }

    /** The one button: card, full panel, hidden. False when this model has no panel. */
    public static boolean press(Context c) {
        if (!available(c)) return false;
        show(TOGGLE.press());
        return true;
    }

    /** Closes the panel (standby, light off, the screen goes off). */
    public static void hide() {
        TOGGLE.hide();
        show(PanelMode.HIDDEN);
    }

    /** Hears every GmTvManager event of type 0 or 13 on the vendor's thread (Lumen Core's EV_SIGNAL); must only post. */
    public interface EventListener { void onEvent(int type, String msg); }

    private static final java.util.concurrent.CopyOnWriteArrayList<EventListener> LISTENERS =
            new java.util.concurrent.CopyOnWriteArrayList<>();

    public static void addEventListener(EventListener l) { LISTENERS.addIfAbsent(l); }

    /**
     * A GmTvManager event (any thread): the state hears of the new signal before anybody who will ask for it, then Core's
     * listeners, and a stable new signal shows the card for 5 s when the user wants it.
     */
    public static void onTvEvent(int type, String msg) {
        if (msg == null || (type != SignalState.EVENT_SIGNAL && type != SignalState.EVENT_HDR)) return;
        MAIN.post(() -> { if (sState != null) sState.event(type, msg); });
        for (EventListener l : LISTENERS) l.onEvent(type, msg);
        if (type != SignalState.EVENT_SIGNAL || !msg.trim().startsWith(STABLE)) return;
        MAIN.post(() -> {
            Context c = sApp;
            if (c == null || !available(c) || TOGGLE.mode() != PanelMode.HIDDEN) return;
            if (TOGGLE.signalChanged(popupOn(c), sState.port() > 0) != PanelMode.POPUP) return;
            apply(PanelMode.POPUP);
        });
    }

    /** Shows {@code mode}; a popup card gets its time again. */
    private static void apply(PanelMode mode) {
        show(mode);
        MAIN.removeCallbacks(POPUP_OVER);
        if (mode == PanelMode.POPUP) MAIN.postDelayed(POPUP_OVER, PanelToggle.POPUP_MS);
    }

    private static void switchPopup() {
        boolean on = !popupOn(sApp);
        prefs(sApp).edit().putBoolean(POPUP, on).apply();
        Log.i(TAG, "show on signal change: " + on);
        draw(true);
    }

    /** A text of the panel's language (lumen-sensors shows the same hold hint). */
    public static String text(Context c, String key) { return words(c).get(key); }

    static boolean popupOn(Context c) {
        return prefs(c).getBoolean(POPUP, false);
    }

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE); }

    private static void show(PanelMode mode) {
        if (sApp != null) CardHold.shown(sApp, CARD, mode);
        if (!mode.visible()) {
            if (sWindow != null) sWindow.hide();
            sDrawn = null;
            if (sState != null) sState.leave(CLIENT);
            return;
        }
        if (sWindow == null) sWindow = new SignalWindow(sApp, new OverlayWindow.Keys() {
            @Override public void back() { apply(TOGGLE.back()); }

            @Override public void ok() { switchPopup(); }

            @Override public void collapse() { CARD.collapse(); }
        });
        if (!sWindow.shown() && sOnOpen != null) sOnOpen.run();
        want(mode);
        draw(false);                 // when the state had nothing new to publish
    }

    /** The panel is a client of the state now, with the rows of {@code mode} and the user's pace for the receiver. */
    private static void want(PanelMode mode) {
        if (sState != null) sState.want(CLIENT, Need.panel(sState.items(), mode, SignalRefresh.of(refresh(sApp))));
    }

    private static void draw(boolean force) {
        PanelMode mode = TOGGLE.mode();
        String auto = null;
        try {
            auto = sAutoSpace.get();
        } catch (RuntimeException e) {
            Log.d(TAG, "auto colour space: " + e);              // Core's mark is never worth a failed draw
        }
        SignalSheet s = SignalSheet.build(sState.now(), auto, sState.items(), words(sApp));
        boolean pinned = TOGGLE.pinned(), held = TOGGLE.held();
        String key = mode + "|" + popupOn(sApp) + "|" + pinned + held + "|" + s.port + s.big + s.chips + s.verdict + s.sound
                + s.cardRows + s.rows;
        if (!force && key.equals(sDrawn)) return;
        sDrawn = key;
        sWindow.show(mode, s, popupOn(sApp), pinned, held);
    }

    /**
     * The texts of the current language (string resources lumen_signal_*). The menu's words come in the panel's own
     * language: the system one when the panel is translated into it, else English (one language on the panel).
     */
    static SignalText.Words words(Context c) {
        return new SignalText.Words() {
            private Context menuCtx;

            @Override public String get(String key, Object... args) {
                int id = c.getResources().getIdentifier("lumen_signal_" + key, "string", c.getPackageName());
                if (id == 0) return key;
                return args.length == 0 ? c.getString(id) : c.getString(id, args);
            }

            @Override public String menuTitle(String feature) {
                return sMenu == null ? null : sMenu.title(menuContext(), feature);
            }

            @Override public String menuOption(String feature, String token) {
                return sMenu == null ? null : sMenu.option(menuContext(), feature, token);
            }

            private Context menuContext() {
                if (menuCtx == null) menuCtx = panelLanguage(c);
                return menuCtx;
            }

            @Override public char decimal() {
                Locale l = c.getResources().getConfiguration().getLocales().get(0);
                return new java.text.DecimalFormatSymbols(l).getDecimalSeparator();
            }
        };
    }

    /** {@code c} when the panel's own texts are in its language, else {@code c} in English (the panel's fallback). */
    private static Context panelLanguage(Context c) {
        Locale l = c.getResources().getConfiguration().getLocales().get(0);
        if (l == null || "en".equals(l.getLanguage())) return c;
        android.content.res.Configuration en = new android.content.res.Configuration(c.getResources().getConfiguration());
        en.setLocale(Locale.ENGLISH);
        Context english = c.createConfigurationContext(en);
        int id = c.getResources().getIdentifier("lumen_signal_" + SignalText.TITLE, "string", c.getPackageName());
        if (id == 0) return english;
        return c.getString(id).equals(english.getString(id)) ? english : c;
    }

    private static String asset(Context c, String name) {
        try (InputStream in = c.getAssets().open(name)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
            return out.toString("UTF-8");
        } catch (Throwable t) {
            Log.i(TAG, "no " + name + ": " + t);
            return null;
        }
    }
}
