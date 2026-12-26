// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core.android;

import android.os.IBinder;
import android.os.RemoteException;

import java.util.HashMap;
import java.util.Map;

import org.lumen.core.CoreSessions;

/**
 * The kill switch's eyes on Android (CoreSessions.Deaths): a module's session token is a Binder of its process;
 * linkToDeath tells Core the moment that process dies (crash, force stop, low memory kill, uninstall), on a binder
 * thread, and Core undoes what the module held right there.
 */
final class CoreDeaths implements CoreSessions.Deaths {
    private final Map<Object, IBinder.DeathRecipient> watched = new HashMap<>();

    @Override public synchronized boolean watch(Object token, Runnable died) {
        if (!(token instanceof IBinder)) return false;
        IBinder b = (IBinder) token;
        unwatch(token);                                       // the same process opens its session again: one watch is enough
        IBinder.DeathRecipient r = () -> {
            synchronized (this) {
                watched.remove(token);                        // or every process of every module would stay here
            }
            died.run();
        };
        try {
            b.linkToDeath(r, 0);
        } catch (RemoteException e) {
            return false;                                     // dead already
        }
        watched.put(token, r);
        return true;
    }

    @Override public synchronized void unwatch(Object token) {
        IBinder.DeathRecipient r = watched.remove(token);
        if (r != null && token instanceof IBinder) {
            try {
                ((IBinder) token).unlinkToDeath(r, 0);
            } catch (RuntimeException ignored) {
                // gone already
            }
        }
    }
}
