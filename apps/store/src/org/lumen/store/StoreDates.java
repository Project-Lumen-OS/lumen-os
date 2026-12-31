// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.store;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import java.io.IOException;
import java.time.ZoneId;
import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.LongSupplier;

/**
 * When the packages of the Store came out, by address. The list does not say it, and the Stores that are out refuse a list with a new key, but the server knows it of each file.
 * The file at an address never changes, so an answer is kept and never asked for again. The questions have threads of their own: neither the list nor a download waits for them.
 */
final class StoreDates {
    private static final int AT_ONCE = 3;
    /** What the clock says. A test has a day of its own. */
    static volatile LongSupplier now = System::currentTimeMillis;
    private final SharedPreferences kept;
    private final Runnable arrived;
    private final ExecutorService work = Executors.newFixedThreadPool(AT_ONCE, r -> new Thread(r, "store-dates"));
    /** The addresses that are being asked for. */
    private final Set<String> asked = ConcurrentHashMap.newKeySet();
    private final AtomicInteger left = new AtomicInteger();

    /** {@code arrived}: on a thread of this class, the last answer of those that were asked for is there. The screens change once, and not with every answer. */
    StoreDates(Context app, Runnable arrived) {
        kept = app.getSharedPreferences("dates", Context.MODE_PRIVATE);
        this.arrived = arrived;
    }

    /** When the package at {@code url} came out, null while nobody knows. */
    Released of(String url) { return shown(kept.getLong(url, 0)); }

    private static Released shown(long at) { return Released.of(at, now.getAsLong(), ZoneId.systemDefault()); }

    /** The server has this list: asks for the packages {@code newest} that are not known yet, and forgets those that the list does not name any more. */
    void read(Catalog list, Collection<String> newest) {
        Set<String> named = new HashSet<>();
        for (Catalog.Module m : list.modules) for (Catalog.Build b : m.builds) named.add(b.url);
        SharedPreferences.Editor gone = kept.edit();
        for (String url : kept.getAll().keySet()) if (!named.contains(url)) gone.remove(url);
        gone.apply();
        for (String url : newest) {
            if (kept.contains(url) || !asked.add(url)) continue;
            left.incrementAndGet();
            work.execute(() -> ask(url));
        }
    }

    private void ask(String url) {
        try {
            long at = StoreNet.date(url);
            if (shown(at) != null) kept.edit().putLong(url, at).apply();
            else Log.w(Engine.TAG, "date of " + url + ": none that can be true, " + at);
        } catch (IOException | RuntimeException e) {               // the next list asks again
            Log.w(Engine.TAG, "date of " + url + ": " + e);
        } finally {
            asked.remove(url);
            if (left.decrementAndGet() == 0) arrived.run();
        }
    }
}
