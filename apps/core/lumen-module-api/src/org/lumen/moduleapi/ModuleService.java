// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.moduleapi;

import android.app.Service;
import android.content.Intent;
import android.os.Binder;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.widget.Toast;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Supplier;

/**
 * The service of a Store module that runs while the row it serves is on ("Modules
 * that run"): Lumen Core binds it (action CoreProtocol.ACTION_RUN, guarded by CoreProtocol.HOST_PERMISSION, so only
 * this image's platform-signed apps can) while the row is on and Android is awake, and unbinds it otherwise. Every
 * question to Core waits for its answer, so none is asked on the main thread: after create, on one thread that all module services of the process
 * share, the session opens with a Binder of this process (Core's kill switch watches it), and the module makes its rule in
 * {@link #begin} and says what is to become of it: {@link #work}, a loop on a thread of its own; {@link #onEvent}, what
 * hears Core's events; {@link #hud}, its fields on the picture HUD; {@link #onEnd}, what cleans up. On destroy the threads
 * stop, and on that same thread the module cleans up and the session closes: Core gives back anything still held, and nothing goes to Core after
 * that. The module's rule talks to Core only through {@link #link}.
 */
public abstract class ModuleService extends Service {
    private static final long WATCH_MS = 200L;
    /** The answer of a {@link Work} that has nothing to do on this projector: its thread ends. */
    protected static final long DONE = -1L;
    /** A step that threw is done again after this long. */
    private static final long RETRY_MS = 1000L;
    /** One thread for the beginning and the end of every module service of this process, so that an end and the next beginning keep their order. */
    private static Handler sLife;
    private final Binder token = new Binder();
    private final Binder bound = new Binder();
    private final List<Thread> threads = new ArrayList<>();
    private volatile boolean stopped;
    /** The module's line to Core (session, events, every capability). */
    protected ModuleLink link;
    private final List<BiConsumer<String, String>> listeners = new ArrayList<>();
    private final List<Runnable> ends = new ArrayList<>();
    private Supplier<String[]> fields = () -> null;
    private HudFields hud;

    /** The module starts (the session is open), on a thread beside the main one, so it may ask Core; what goes on belongs into {@link #work}. */
    protected abstract void begin() throws Exception;

    /** In {@link #begin}: {@code rule} hears every Core event, its name (CoreProtocol.EV_*) and its value, on one watcher thread. */
    protected final void onEvent(BiConsumer<String, String> rule) { listeners.add(rule); }

    /**
     * In {@link #begin}: the module's fields on the picture HUD now ("KEY=TEXT", at most CoreProtocol.HUD_FIELDS, TEXT at
     * most CoreProtocol.HUD_FIELD_CHARS), null: none. Asked on the watcher thread, and only while the user's HUD is on.
     */
    protected final void hud(Supplier<String[]> fields) { this.fields = fields; }

    /**
     * In {@link #begin}: {@code cleanUp} runs when the service ends, on the thread of {@link #begin}; the threads have been told to stop. What the module
     * holds in Core comes back by itself.
     */
    protected final void onEnd(Runnable cleanUp) { ends.add(cleanUp); }

    protected String tag() { return "LumenModule"; }

    /** One step of the module's work, on a thread of its own. */
    protected interface Work {
        /** Does the step and answers how many ms to wait before the next one, {@link #DONE} for no more. */
        long step() throws InterruptedException;
    }

    /** Does {@code w} again and again until the service stops. A step that throws is said in the log and done again a second later. */
    protected final void work(Work w) {
        start(tag() + "-work", () -> {
            while (!stopped) {
                long wait;
                try {
                    wait = w.step();
                } catch (RuntimeException e) {
                    Log.w(tag(), "step: " + e);
                    wait = RETRY_MS;
                }
                if (wait == DONE) return;
                if (wait > 0) Thread.sleep(wait);
            }
        });
    }

    /** The module's own text {@code name} (a string resource, with its arguments), {@code name} itself when it has none. */
    protected final String text(String name, Object... args) {
        int id = getResources().getIdentifier(name, "string", getPackageName());
        if (id == 0) return name;
        return args.length == 0 ? getString(id) : getString(id, args);
    }

    /** A notice on the screen for a few seconds, a text of the module as {@link #text} finds it. Any thread. */
    protected final void notice(String name) { toast(name, Toast.LENGTH_LONG); }

    /** The same for a word that needs no reading, such as "3D on". */
    protected final void briefNotice(String name) { toast(name, Toast.LENGTH_SHORT); }

    private void toast(String name, int length) {
        new Handler(Looper.getMainLooper()).post(() -> Toast.makeText(this, text(name), length).show());
    }

    /** The lines of a table in the module's assets, none when it cannot be read: the rule then has its defaults. */
    protected final List<String> table(String asset) {
        try (InputStream in = getAssets().open(asset)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8).lines().toList();
        } catch (IOException e) {
            Log.w(tag(), asset + ": " + e + ", the defaults");
            return List.of();
        }
    }

    private static synchronized Handler life() {
        if (sLife == null) {
            HandlerThread t = new HandlerThread("lumen-module-life");
            t.start();
            sLife = new Handler(t.getLooper());
        }
        return sLife;
    }

    @Override public void onCreate() {
        super.onCreate();
        link = new ModuleLink(CoreClient.port(this));
        life().post(this::startModule);
    }

    private void startModule() {
        if (stopped) return;                                           // ended before it began: nothing is open
        if (!link.open(token)) Log.w(tag(), "no Core session: Core takes back what the module holds when it falls silent");
        try {
            begin();
        } catch (Exception e) {
            Log.w(tag(), "begin: " + e);
        }
        hud = new HudFields(link, fields, SystemClock::uptimeMillis);
        start(tag() + "-events", this::watch);
    }

    private void watch() throws InterruptedException {
        guarded("hud", hud::begin);
        long hudAt = 0;
        while (!stopped) {
            for (String[] e : link.events()) {
                guarded("event " + e[0], () -> {
                    hud.event(e[0], e[1]);
                    for (BiConsumer<String, String> l : listeners) l.accept(e[0], e[1]);
                });
            }
            long now = SystemClock.uptimeMillis();
            if (hud.on() && now - hudAt >= HudFields.PACE_MS) {      // the module's HUD fields, only while it shows
                hudAt = now;
                guarded("hud fields", hud::step);
            }
            Thread.sleep(WATCH_MS);
        }
    }

    /** A fault of the module in one of these is said in the log, and the watch goes on. */
    private void guarded(String what, Runnable job) {
        try {
            job.run();
        } catch (RuntimeException e) {
            Log.w(tag(), what + ": " + e);
        }
    }

    /** What a thread of the service does until it is told to stop. */
    private interface Loop {
        void run() throws InterruptedException;
    }

    private void start(String name, Loop loop) {
        Thread t = new Thread(() -> {
            try {
                loop.run();
            } catch (InterruptedException e) {
                // stopped
            }
        }, name);
        t.setDaemon(true);
        synchronized (threads) {
            threads.add(t);
        }
        t.start();
    }

    @Override public void onDestroy() {
        stopped = true;
        synchronized (threads) {
            for (Thread t : threads) t.interrupt();
        }
        life().post(() -> {
            try {
                ends.forEach(Runnable::run);
            } finally {
                link.close();
            }
        });
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return bound; }
}
