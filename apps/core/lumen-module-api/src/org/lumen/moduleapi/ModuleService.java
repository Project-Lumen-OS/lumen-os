// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.moduleapi;

import android.app.Service;
import android.content.Intent;
import android.os.Binder;
import android.os.IBinder;
import android.util.Log;

/**
 * The service of a Store module that runs while the row it serves is on ("Modules
 * that run"): Lumen Core binds it (action CoreProtocol.ACTION_RUN, guarded by CoreProtocol.HOST_PERMISSION, so only
 * this image's platform-signed apps can) while the row is on and Android is awake, and unbinds it otherwise. On create
 * the module opens its session with a Binder of this process (Core's kill switch watches it) and starts its algorithm
 * ({@link #begin}); Core's events reach {@link #onEvent} from one watcher thread; on destroy {@link #end} stops it and
 * the session closes (Core gives back anything still held). The module's algorithm talks to Core only through
 * {@link #link}. A module with a state worth a glance gives the picture HUD its fields ({@link #hudFields}, Core API
 * level 9): looked at on the watcher thread only while the user's HUD is on (HudFields).
 */
public abstract class ModuleService extends Service {
    private static final long WATCH_MS = 200L;
    private final Binder token = new Binder();
    private final Binder bound = new Binder();
    private volatile Thread watcher;
    /** The module's line to Core (session, events, every capability). */
    protected ModuleLink link;
    private HudFields hud;
    private long hudAt;

    /** The algorithm starts (the session is open). */
    protected abstract void begin() throws Exception;

    /** The algorithm stops (Core already took back what it held when the row went off). */
    protected abstract void end();

    /** A Core event (CoreProtocol.EV_*), on the watcher thread. */
    protected void onEvent(String name, String value) {}

    /**
     * The module's fields on the picture HUD now ("KEY=TEXT", at most CoreProtocol.HUD_FIELDS, TEXT at most
     * CoreProtocol.HUD_FIELD_CHARS), null: none. Asked on the watcher thread only while the user's HUD is on.
     */
    protected String[] hudFields() { return null; }

    protected String tag() { return "LumenModule"; }

    @Override public void onCreate() {
        super.onCreate();
        link = new ModuleLink(CoreClient.port(this));
        if (!link.open(token)) Log.w(tag(), "no Core session: Core gives the light back by its lease only");
        try {
            begin();
        } catch (Exception e) {
            Log.w(tag(), "begin: " + e);
        }
        hud = new HudFields(link, this::hudFields, android.os.SystemClock::uptimeMillis);
        try {
            hud.begin();
        } catch (RuntimeException e) {
            Log.w(tag(), "hud: " + e);
        }
        Thread w = new Thread(this::watch, tag() + "-events");
        w.setDaemon(true);
        watcher = w;
        w.start();
    }

    private void watch() {
        try {
            while (watcher == Thread.currentThread()) {
                for (String[] e : link.events()) {
                    try {
                        hud.event(e[0], e[1]);
                        onEvent(e[0], e[1]);
                    } catch (RuntimeException x) {
                        Log.w(tag(), "event " + e[0] + ": " + x);
                    }
                }
                long now = android.os.SystemClock.uptimeMillis();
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
        } catch (InterruptedException e) {
            // destroyed
        }
    }

    @Override public void onDestroy() {
        Thread w = watcher;
        watcher = null;
        if (w != null) w.interrupt();
        try {
            end();
        } finally {
            link.close();
        }
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return bound; }
}
