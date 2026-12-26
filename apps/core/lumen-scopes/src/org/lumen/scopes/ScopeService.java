// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.scopes;

import android.os.SystemClock;
import android.util.Log;

import org.lumen.moduleapi.ModuleService;

/**
 * The run service of a scope module (Waveform, Vectorscope, Brightness meter): Lumen Core binds it while the module's
 * row is on and Android is awake (ModuleService: the session with its death token, the events), and it runs
 * {@link ScopeLoop} on its own thread until Core unbinds it; the end of the session takes the card and the feed away. The
 * card's texts are the module's string resources; the subclass names its scope.
 */
public abstract class ScopeService extends ModuleService {
    private volatile ScopeLoop loop;

    /** The scope of this module, its card titled with {@code title}. */
    protected abstract Scopes.Scope scope(String title);

    /** The string resource of the module's title (its row's title). */
    protected abstract String titleKey();

    @Override protected void begin() {
        ScopeLoop l = new ScopeLoop(link, scope(text(titleKey())), this::text, SystemClock::uptimeMillis, getPackageName());
        loop = l;
        work(() -> {
            long wait = l.step();
            if (wait == ScopeLoop.STOP) Log.i(tag(), "no analysis feed or overlay host from Lumen Core here: nothing to show");
            return wait == ScopeLoop.STOP ? DONE : wait;
        });
    }

    @Override protected void onEvent(String name, String value) {
        ScopeLoop l = loop;
        if (l != null) l.event(name, value);
    }
}
