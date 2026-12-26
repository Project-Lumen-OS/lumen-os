// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.files.ui;

import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.os.Handler;
import android.os.Looper;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.files.R;
import org.lumen.files.model.Clip;
import org.lumen.files.model.Entry;
import org.lumen.files.model.Fs;
import org.lumen.files.model.Kind;
import org.lumen.files.model.LocKind;
import org.lumen.files.model.Nav;
import org.lumen.files.model.TransferOp;
import org.lumen.testkit.NamedResources;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BooleanSupplier;

/** A server that says nothing, and what the user does meanwhile: he goes somewhere else, and that place is read at once. */
@RunWith(RobolectricTestRunner.class)
@Config(shadows = NamedResources.class)
public final class BrowserTest {
    private final Application app = RuntimeEnvironment.getApplication();
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final CountDownLatch speaks = new CountDownLatch(1);
    private Browser browser;

    @Before public void files() {
        NamedResources.use(R.class);
        browser = new Browser(app, new Handler(Looper.getMainLooper()), io, new Words(app), focus -> { });
    }

    @After public void close() {
        speaks.countDown();
        browser.close();
        io.shutdownNow();
    }

    /** A store with one file, {@code name}. It answers when {@code when} is over, and counts how often it is closed. */
    private final class Store {
        final List<String> closed = java.util.Collections.synchronizedList(new ArrayList<>());
        final CountDownLatch asked = new CountDownLatch(1);
        final Fs fs;

        Store(String name, CountDownLatch when) {
            fs = (Fs) Proxy.newProxyInstance(Fs.class.getClassLoader(), new Class<?>[] {Fs.class}, (p, m, a) -> {
                switch (m.getName()) {
                    case "list":
                        asked.countDown();
                        if (when != null) awaits(when);
                        return new ArrayList<>(List.of(new Entry(name, "/" + name, Kind.OTHER, 1, 0)));
                    case "close": closed.add(name); return null;
                    case "equals": return p == a[0];
                    case "hashCode": return System.identityHashCode(p);
                    default: throw new AssertionError(m.getName());
                }
            });
        }
    }

    private static void awaits(CountDownLatch l) {
        while (true) {
            try {
                l.await();
                return;
            } catch (InterruptedException e) {
                // a server does not hear that Files lets go of its thread
            }
        }
    }

    private static Nav.Loc place(Store s) { return new Nav.Loc(LocKind.FOLDER, s.fs, "/", "place"); }

    private void until(BooleanSupplier there) {
        for (long end = System.nanoTime() + 60_000_000_000L; !there.getAsBoolean(); Thread.yield()) {
            assertThat(System.nanoTime()).isLessThan(end);
            shadowOf(Looper.getMainLooper()).idle();
        }
    }

    private List<String> rows() {
        List<String> out = new ArrayList<>();
        for (Entry e : browser.rows) out.add(e.name);
        return out;
    }

    @Test public void aServerThatSaysNothingHoldsNothingUp() throws Exception {
        Store silent = new Store("silent", speaks), stick = new Store("stick", null);
        browser.nav.root(place(silent));
        browser.load(null);
        silent.asked.await();
        browser.nav.root(place(stick));
        browser.load(null);
        until(() -> !browser.loading);
        assertThat(rows()).containsExactly("stick");
        until(() -> !silent.closed.isEmpty());
        speaks.countDown();                                      // its answer comes after all, and changes nothing
        browser.load(null);
        until(() -> !browser.loading);
        assertThat(rows()).containsExactly("stick");
        assertThat(stick.closed).isEmpty();
    }

    /** The connection to a server lives as long as somebody needs it: a step back, rows that wait to be pasted, a copy that runs. */
    @Test public void aServerIsClosedWhenNobodyNeedsIt() {
        Store server = new Store("server", null), stick = new Store("stick", null);
        browser.nav.root(place(server));
        browser.load(null);
        until(() -> !browser.loading);
        browser.clip = new Clip(TransferOp.COPY, server.fs, browser.rows);
        browser.nav.root(place(stick));
        browser.load(null);
        until(() -> !browser.loading);
        assertThat(server.closed).isEmpty();
        browser.source = server.fs;                              // pasted: the copy runs, and somebody plugs in another drive
        browser.clip = null;
        browser.load(null);
        until(() -> !browser.loading);
        assertThat(server.closed).isEmpty();
        browser.source = null;
        browser.load(null);
        until(() -> !server.closed.isEmpty());
        browser.close();
        until(() -> !stick.closed.isEmpty());
        assertThat(server.closed).hasSize(1);
    }
}
