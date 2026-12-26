// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.moduleapi;

import android.app.Service;
import android.content.Intent;
import android.os.Binder;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * The service of a Store module that runs while the row it serves is on ("Modules
 * that run"): Lumen Core binds it (action CoreProtocol.ACTION_RUN, guarded by CoreProtocol.HOST_PERMISSION, so only
 * this image's platform-signed apps can) while the row is on and Android is awake, and unbinds it otherwise. On create
 * the module opens its session with a Binder of this process (Core's kill switch watches it) and starts its algorithm
 * ({@link #begin}), most often a loop on a thread of its own ({@link #work}); Core's events reach {@link #onEvent} from one
 * watcher thread; on destroy the threads stop, {@link #end} cleans up and the session closes: Core gives back anything still
 * held, and nothing goes to Core after that. The module's algorithm talks to Core only through
 * {@link #link}. A module with a state worth a glance gives the picture HUD its fields ({@link #hudFields}, Core API
 * level 9): looked at on the watcher thread only while the user's HUD is on (HudFields).
 */
public abstract class ModuleService extends Service {
    private static final long WATCH_MS = 200L;
    /** The answer of a {@link Work} that has nothing to do on this projector: its thread ends. */
    protected static final long DONE = -1L;
    /** A step that threw is done again after this long. */
    private static final long RETRY_MS = 1000L;
    private final Binder token = new Binder();
    private final Binder bound = new Binder();
    private final List<Thread> threads = new ArrayList<>();
    private volatile boolean stopped;
    /** The module's line to Core (session, events, every capability). */
    protected ModuleLink link;
    private HudFields hud;
    private long hudAt;

    /** The algorithm starts (the session is open), on the main thread: what waits for Core belongs into {@link #work}. */
    protected abstract void begin() throws Exception;

    /** The algorithm stops, on the main thread: its threads have been told to. What the module holds in Core comes back by itself. */
    protected void end() {}

    /** A Core event (CoreProtocol.EV_*), on the watcher thread. */
    protected void onEvent(String name, String value) {}

    /**
     * The module's fields on the picture HUD now ("KEY=TEXT", at most CoreProtocol.HUD_FIELDS, TEXT at most
     * CoreProtocol.HUD_FIELD_CHARS), null: none. Asked on the watcher thread only while the user's HUD is on.
     */
    protected String[] hudFields() { return null; }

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
        List<String> rows = new ArrayList<>();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(getAssets().open(asset), StandardCharsets.UTF_8))) {
            for (String l; (l = r.readLine()) != null; ) rows.add(l);
        } catch (IOException e) {
            Log.w(tag(), asset + ": " + e + ", the defaults");
        }
        return rows;
    }

    @Override public void onCreate() {
        super.onCreate();
        link = new ModuleLink(CoreClient.port(this));
        if (!link.open(token)) Log.w(tag(), "no Core session: Core takes back what the module holds when it falls silent");
        try {
            begin();
        } catch (Exception e) {
            Log.w(tag(), "begin: " + e);
        }
        hud = new HudFields(link, this::hudFields, SystemClock::uptimeMillis);
        try {
            hud.begin();
        } catch (RuntimeException e) {
            Log.w(tag(), "hud: " + e);
        }
        start(tag() + "-events", this::watch);
    }

    private void watch() throws InterruptedException {
        while (!stopped) {
            for (String[] e : link.events()) {
                try {
                    hud.event(e[0], e[1]);
                    onEvent(e[0], e[1]);
                } catch (RuntimeException x) {
                    Log.w(tag(), "event " + e[0] + ": " + x);
                }
            }
            long now = SystemClock.uptimeMillis();
            if (hud.on() && now - hudAt >= HudFields.PACE_MS) {      // the module's HUD fields, only while it shows
                hudAt = now;
                try {
                    hud.step();
                } catch (RuntimeException x) {
                    Log.w(tag(), "hud fields: " + x);
                }
            }
            Thread.sleep(WATCH_MS);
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
        try {
            end();
        } finally {
            link.close();
        }
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return bound; }
}
