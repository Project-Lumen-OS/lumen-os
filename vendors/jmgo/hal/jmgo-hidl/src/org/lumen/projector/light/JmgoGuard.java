// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.light;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import org.lumen.jmgo.heat.DlpHeat;
import org.lumen.jmgo.heat.DmdHeat;
import org.lumen.jmgo.heat.GuardTable;
import org.lumen.jmgo.heat.HeatGuard;
import org.lumen.jmgo.heat.HeatGuard.Fault;
import org.lumen.jmgo.heat.HeatGuard.Limit;
import org.lumen.jmgo.light.DlpBrightness;
import org.lumen.jmgo.power.DlpLight;
import org.lumen.jmgo.shark.Shark;
import org.lumen.jmgo.shark.SharkHidl;
import org.lumen.projector.R;
import org.lumen.projector.SafeHandler;
import org.lumen.projector.Ui;
import org.lumen.projector.dream.Screensaver;
import org.lumen.projector.panel.BootMark;
import org.lumen.projector.panel.ProjectorMenu;
import org.lumen.projector.power.PowerActions;
import org.lumen.projector.power.ScreenState;
import org.lumen.projector.ui.DialogPanel;
import org.lumen.projector.ui.OverlayPanelHost;
import org.lumen.projector.ui.PanelHost;
import org.lumen.projector.ui.Stay;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * The guard over the heat ({@link HeatGuard}) in the app: it looks from the start of the process on, as long as the display is on, one look behind the
 * other, and says to the user what it did. Its clock is that of the thread of the light engine, so an app whose main thread hangs still has its fans and
 * its light under guard, and the light goes off at the end; only what the user sees and Android's power off need the main thread, as in the stock. The
 * kernel is awake while the display is on. Behind its first good look comes what had to wait for it: a level that a screensaver has borrowed, and the one
 * that the user chose before the projector started again.
 */
public final class JmgoGuard implements HeatGuard.Host {
    private static final String TAG = "LumenJmgoGuard";
    /** A look that broke off comes again after this. */
    private static final long AGAIN_MS = 5_000;
    private static final String PREFS = "jmgo_heat", TURNED_OFF = "turned_off", WHY = "why";

    private static boolean sAsked;
    private static JmgoGuard sGuard;

    private final Context app;
    private final DlpBrightness light;
    private final LightWish wish;
    private final HeatGuard guard;
    private final Executor thread;
    /** The light off, then the work that it gets. */
    private final Consumer<Runnable> dark;
    private final List<Runnable> waiting = new CopyOnWriteArrayList<>();
    /** Main thread writes: which looks count, 0 for none. */
    private volatile int run;
    private int runs;
    /** On {@link #thread}, as the two after it. */
    private Handler clock;
    /** What the last look said, and whether it has opened the levels. */
    private Limit last = Limit.UNREAD;
    private boolean open;
    /** Main thread. */
    private HeatNotice notice;

    /** Null for a model without the tables of a guard: then its light never goes above the one of the start. */
    public static synchronized JmgoGuard get(Context c) {
        if (sAsked) return sGuard;
        sAsked = true;
        Context app = c.getApplicationContext();
        DlpBrightness light = JmgoLight.get(app);
        Shark shark = SharkHidl.quiet();
        DlpHeat heat = JmgoHeat.of(app, shark);
        if (light == null || heat == null) return null;
        try {
            GuardTable table = GuardTable.parse(JmgoTables.text(app, "heat_guard.tsv"));
            DmdHeat dmd = new DmdHeat(shark, heat, JmgoTables.text(app, "dmd.tsv"));
            DlpLight engine = DlpLight.get(app);
            sGuard = new JmgoGuard(app, light, new LightWish(app), engine.thread(), engine::end,
                    host -> new HeatGuard(shark, heat, dmd, table, light, host, m -> Log.i(TAG, m)));
        } catch (Exception e) {
            Log.e(TAG, "no guard over the heat: " + e);
        }
        return sGuard;
    }

    JmgoGuard(Context app, DlpBrightness light, LightWish wish, Executor thread, Consumer<Runnable> dark, Function<HeatGuard.Host, HeatGuard> guard) {
        this.app = app;
        this.light = light;
        this.wish = wish;
        this.thread = thread;
        this.dark = dark;
        this.guard = guard.apply(this);
    }

    /** Process start: at once, for the light may still be as bright as the user had it before the app died. */
    public static void install(Context c) {
        JmgoGuard g = get(c);
        if (g != null && !ScreenState.now(c).isOff()) g.start();
    }

    /** Main thread, from here on too: the display is on. */
    public void start() {
        if (run != 0) return;
        int mine = run = ++runs;
        thread.execute(() -> look(mine));
    }

    /** The display went off. */
    public void stop() {
        run = 0;
        thread.execute(() -> {
            guard.stop();
            last = Limit.UNREAD;
            open = false;
        });
    }

    private void look(int mine) {
        if (mine != run) return;
        long next = AGAIN_MS;
        try {
            next = guard.look(SystemClock.elapsedRealtime());
            seen();
        } catch (RuntimeException e) {
            Log.e(TAG, "a look at the heat broke off", e);
        }
        if (clock == null) clock = new SafeHandler(Looper.myLooper(), "heat guard");
        clock.postDelayed(() -> look(mine), next);
    }

    private void seen() {
        boolean opened = !open && guard.open();
        open = guard.open();
        if (opened) waiting.forEach(Runnable::run);
        Limit before = last;
        last = guard.limit();
        if (wished() | last != before) ProjectorMenu.moved();
    }

    /**
     * The level that the user chose before this boot, once the light may have it. One that is no brighter than the start needs no good look. A brighter one waits
     * for it, and for a hot projector to cool down. Where the iris is closed the highest level that it leaves is all that will come. A level that the vendor
     * did not take is tried again with the next look.
     */
    private boolean wished() {
        int level = Screensaver.running() ? 0 : wish.due();
        DlpBrightness.Level now = level == 0 ? null : light.read();
        if (now == null || level > now.top && !(last == Limit.IRIS && guard.irisClosed()) || !light.set(Math.min(level, now.top))) return false;
        Log.i(TAG, "the level of the user is " + level);
        wish.done();
        return true;
    }

    /** {@code then} on the thread of the light engine, each time that the guard has begun to look and opened the levels. */
    public void whenOpen(Runnable then) { waiting.add(then); }

    /** Why the light goes no further than to {@code top} now; null while nothing holds it. On the thread of the light engine. */
    public String why(int top) {
        switch (guard.limit()) {
            case HOT: return app.getString(R.string.heat_limit_hot, top);
            case UNREAD: return app.getString(R.string.heat_limit_unread, top);
            case FANS: return app.getString(R.string.heat_limit_fans, top);
            case IRIS: return app.getString(R.string.heat_limit_iris, top);
            default: return null;
        }
    }

    // ================================================================== what the user hears

    private PanelHost windows() { return OverlayPanelHost.get(app); }

    @Override public void lowered(Limit why) {
        ProjectorMenu.moved();
        int text = why == Limit.HOT ? R.string.heat_lowered_hot : why == Limit.FANS ? R.string.heat_lowered_fans : R.string.heat_lowered_unread;
        windows().note(app.getString(R.string.heat_lowered), app.getString(text));
    }

    @Override public void warn(Fault why, int seconds) {
        int title = why == Fault.HOT ? R.string.heat_off : why == Fault.FAN ? R.string.heat_fan : R.string.heat_unread;
        int text = why == Fault.HOT ? R.string.heat_off_text : R.string.heat_fan_text;
        Ui.main().post(() -> {
            notice = new HeatNotice(app, app.getString(title), left -> app.getString(text, left), seconds, () -> turnOff(why));
            windows().show(notice);
        });
    }

    @Override public void calm() {
        Ui.main().post(() -> {
            if (notice != null) windows().dismiss(notice);
            notice = null;
        });
    }

    @Override public void turnOff(Fault why) {
        Log.w(TAG, "turning off: " + why);
        dark.accept(() -> {
            // as the stock (SHUTDOWN_DUE_TO_TEMP_ERROR): the next start says it, for a temperature but not for a fan
            if (why != Fault.FAN) prefs().edit().putString(TURNED_OFF, BootMark.bootId()).putString(WHY, why.name()).commit();
            Ui.main().post(() -> PowerActions.powerOff("heat guard: " + why));
        });
    }

    /** Main thread, the start is complete: the projector turned itself off before it. */
    public void bootCompleted() {
        String before = prefs().getString(TURNED_OFF, null);
        if (before == null || before.equals(BootMark.bootId())) return;
        String text = app.getString(Fault.UNREAD.name().equals(prefs().getString(WHY, null)) ? R.string.heat_was_off_unread : R.string.heat_was_off_text);
        prefs().edit().remove(TURNED_OFF).remove(WHY).apply();
        windows().show(new DialogPanel(app.getString(R.string.heat_was_off), text, app.getString(R.string.ok), null, null).stays(Stay.OPEN));
    }

    private SharedPreferences prefs() { return app.createDeviceProtectedStorageContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE); }
}
