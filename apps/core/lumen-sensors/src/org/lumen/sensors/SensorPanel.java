// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.sensors;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import org.lumen.signal.CardHold;
import org.lumen.signal.PanelMode;
import org.lumen.signal.PanelToggle;
import org.lumen.signal.SignalPanel;
import org.lumen.signal.SignalText;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * The sensor card of every Lumen projector (README.md), a developer overlay like the signal panel: first press the
 * small card top left, second press the full sheet on the right side, third press hides it. The projector app installs
 * its {@link SensorReader} at start; the menu row and the remote action call {@link #press}. Vendor reads run only while
 * it is on screen, at most SensorBudget.MAX_PER_SECOND a second; the signal panel and this card never show together.
 * Holding OK on the card opens the full sheet, holding it again or BACK folds it back; a held BACK hides the card, over
 * the home screen any BACK does (lumen-signal CardHold).
 */
public final class SensorPanel {
    static final String TAG = "LumenSensors";
    /** The intent of the remote action (lumen-remote key_actions.tsv "sensors"). */
    public static final String ACTION = "org.lumen.projector.action.SENSORS_PANEL";
    private static final long TICK_MS = 500L;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final PanelToggle TOGGLE = new PanelToggle();
    private static final SystemStats STATS = new SystemStats();
    private static Handler sWorker;
    private static Context sApp;
    private static SensorReader sReader;
    private static Set<SensorItem> sRead = EnumSet.noneOf(SensorItem.class);
    private static Set<SensorItem> sItems = EnumSet.noneOf(SensorItem.class);
    private static SensorBudget sBudget;
    private static SensorWindow sWindow;
    private static SensorValues sValues = new SensorValues();
    private static String sDrawn;
    private static long sSystemAt;
    /** An answer that takes longer is lost: the vendor's service has gone with the question. */
    static final long LOST_MS = 5_000L;
    /** The question to the reader that is open, and since when; 0 = none. */
    private static int sQuestion;
    private static long sAskedAt;

    private static final CardHold.Card CARD = new CardHold.Card() {
        @Override public PanelMode mode() { return TOGGLE.mode(); }

        @Override public void expand() { show(TOGGLE.expand()); }

        @Override public void collapse() { show(TOGGLE.collapse()); }

        @Override public void sheetOk() {}

        @Override public boolean hasKeys() { return sWindow != null && sWindow.hasKeys(); }

        @Override public void dismiss() {
            if (sWindow == null) show(TOGGLE.dismiss());
            else sWindow.takeKeys(() -> show(TOGGLE.dismiss()));
        }

        @Override public void close() { show(TOGGLE.dismiss()); }
    };

    private SensorPanel() {}

    /** The family's reader this panel shows (Lumen Core's capability of the same values), null before install or none. */
    public static SensorReader reader() { return sReader; }

    /** What this model has for its reader. Nobody asks the reader for anything else: another model's call is no read here. */
    public static Set<SensorItem> items() { return Collections.unmodifiableSet(sRead); }

    /** App start, once: the model's reader (null = only the system values). */
    public static void install(Context c, SensorReader reader) {
        sApp = c.getApplicationContext();
        sReader = reader;
        Set<SensorItem> model = SensorItems.parse(asset(sApp, SensorItems.ASSET));
        sRead = SensorItems.read(model, reader == null ? EnumSet.noneOf(SensorItem.class) : reader.items());
        sItems = SensorItems.shown(sRead);
        sBudget = new SensorBudget(sRead);
        Log.i(TAG, "items " + sItems);
        SignalPanel.onOpen(SensorPanel::hide);
        try {
            sApp.registerReceiver(new BroadcastReceiver() {
                @Override public void onReceive(Context ctx, Intent i) { hide(); }
            }, new IntentFilter(Intent.ACTION_SCREEN_OFF), Context.RECEIVER_NOT_EXPORTED);
        } catch (Throwable t) {
            Log.w(TAG, "screen off: " + t);
        }
    }

    /** True once the app installed the card (the menu shows its row). */
    public static boolean available(Context c) { return sApp != null; }

    /** The one button: card, full sheet, hidden. False when the app has not installed the card. */
    public static boolean press(Context c) {
        if (!available(c)) return false;
        PanelMode m = TOGGLE.press();
        if (m.visible()) SignalPanel.hide();
        show(m);
        return true;
    }

    /** Closes the card (standby, light off, the screen goes off, the signal panel opens). */
    public static void hide() {
        if (TOGGLE.mode() == PanelMode.HIDDEN && (sWindow == null || !sWindow.shown())) return;
        TOGGLE.hide();
        show(PanelMode.HIDDEN);
    }

    private static void show(PanelMode mode) {
        MAIN.removeCallbacks(TICK);
        if (sApp != null) CardHold.shown(sApp, CARD, mode);
        if (!mode.visible()) {
            if (sWindow != null) sWindow.hide();
            sDrawn = null;
            return;
        }
        if (sWindow == null) {
            sWindow = new SensorWindow(sApp, () -> show(TOGGLE.back()), CARD::collapse);
        }
        if (!sWindow.shown()) {
            sValues = new SensorValues();
            sBudget.reset();
            sSystemAt = 0;
            sAskedAt = 0;
        }
        draw(true);
        TICK.run();
    }

    private static final Runnable TICK = new Runnable() {
        @Override public void run() {
            PanelMode mode = TOGGLE.mode();
            if (!mode.visible()) return;
            long now = SystemClock.uptimeMillis();
            if (now - sSystemAt >= SensorItem.CPU.periodMs) {
                sSystemAt = now;
                worker().post(() -> {
                    SensorValues v = new SensorValues();
                    STATS.read(v);
                    MAIN.post(() -> {
                        if (!TOGGLE.mode().visible()) return;
                        sValues.merge(v, EnumSet.of(SensorItem.TEMP_SOC, SensorItem.CPU, SensorItem.RAM));
                        draw(false);
                    });
                });
            }
            boolean waits = sAskedAt != 0 && now - sAskedAt < LOST_MS;
            List<SensorItem> due = waits || sReader == null ? null : sBudget.due(now, true, mode == PanelMode.DETAIL);
            if (due != null && !due.isEmpty()) {
                sAskedAt = now;
                final int mine = ++sQuestion;
                final List<SensorItem> asked = due;
                sReader.read(asked, fresh -> {
                    if (mine != sQuestion) return;
                    sAskedAt = 0;
                    if (fresh != null && TOGGLE.mode().visible()) {
                        sValues.merge(fresh, asked);
                        draw(false);
                    }
                });
            }
            MAIN.postDelayed(this, TICK_MS);
        }
    };

    private static Handler worker() {
        if (sWorker == null) {
            HandlerThread t = new HandlerThread("lumen-sensors");
            t.start();
            sWorker = new Handler(t.getLooper());
        }
        return sWorker;
    }

    private static void draw(boolean force) {
        PanelMode mode = TOGGLE.mode();
        SensorSheet s = SensorSheet.build(sValues, sItems, words(sApp));
        boolean held = TOGGLE.held();
        String key = mode + "|" + held + "|" + s.rows;
        if (!force && key.equals(sDrawn)) return;
        sDrawn = key;
        sWindow.show(mode, s, held);
    }

    /** The texts of the current language (string resources lumen_sensors_*). */
    static SensorSheet.Words words(Context c) {
        return new SensorSheet.Words() {
            @Override public String get(String key, Object... args) {
                int id = c.getResources().getIdentifier("lumen_sensors_" + key, "string", c.getPackageName());
                if (id == 0) return key;
                return args.length == 0 ? c.getString(id) : c.getString(id, args);
            }

            @Override public char decimal() { return SignalText.decimal(c.getResources().getConfiguration().getLocales().get(0)); }
        };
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
