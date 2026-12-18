// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.scopes;

import android.content.Context;
import android.os.SystemClock;
import android.util.Log;

import org.lumen.moduleapi.ModuleService;

/**
 * The run service of a scope module (Waveform, Vectorscope, Brightness meter): Lumen Core binds it while the module's
 * row is on and Android is awake (ModuleService: the session with its death token, the events), and it runs
 * {@link ScopeLoop} on its own thread until Core unbinds it. The card's texts are the module's string resources
 * ({@link ResWords}); the subclass names its scope.
 */
public abstract class ScopeService extends ModuleService {
    private volatile Thread thread;
    private volatile ScopeLoop loop;

    /** The scope of this module, its card titled with {@code title}. */
    protected abstract Scopes.Scope scope(String title);

    /** The string resource of the module's title (its row's title). */
    protected abstract String titleKey();

    @Override protected void begin() {
        Words w = new ResWords(this);
        ScopeLoop l = new ScopeLoop(link, scope(w.text(titleKey())), w, SystemClock::uptimeMillis, getPackageName());
        loop = l;
        Thread t = new Thread(() -> run(l), tag() + "-loop");
        t.setDaemon(true);
        thread = t;
        t.start();
    }

    private void run(ScopeLoop l) {
        try {
            while (thread == Thread.currentThread()) {
                long wait;
                try {
                    wait = l.step();
                } catch (RuntimeException e) {
                    Log.w(tag(), "step: " + e);
                    wait = ScopeLoop.RETRY_MS;
                }
                if (wait == ScopeLoop.STOP) {
                    Log.i(tag(), "no analysis feed or overlay host from Lumen Core here: nothing to show");
                    return;
                }
                if (wait > 0) Thread.sleep(wait);
            }
        } catch (InterruptedException e) {
            // stopped
        }
    }

    @Override protected void onEvent(String name, String value) {
        ScopeLoop l = loop;
        if (l != null) l.event(name, value);
    }

    /** Core unbinds the service: the loop stops; the session's close (ModuleService) takes the card and the feed away. */
    @Override protected void end() {
        Thread t = thread;
        thread = null;
        loop = null;
        if (t != null) t.interrupt();
    }

    /** The module's own texts by resource name (format arguments as in the resource). */
    static final class ResWords implements Words {
        private final Context c;

        ResWords(Context c) { this.c = c; }

        @Override public String text(String key, Object... args) {
            int id = c.getResources().getIdentifier(key, "string", c.getPackageName());
            if (id == 0) return key;
            return args.length == 0 ? c.getString(id) : c.getString(id, args);
        }
    }
}
