// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.setup;

import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.Looper;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

/** The projector app does not answer, as when the vendor's service hangs, and Setup asks for its state twice a second all the while. */
@RunWith(RobolectricTestRunner.class)
public final class BridgeTest {
    private final Application app = RuntimeEnvironment.getApplication();
    private final List<String> heard = new ArrayList<>();

    private void ask() { Bridge.halState(app, r -> heard.add(Bridge.ok(r) ? "ok" : Bridge.err(r))); }

    private static void pass(long ms) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms)); }

    @Test public void oneQuestionWaitsAndNoMore() throws Exception {
        Robolectric.setupContentProvider(Silent.class, Bridge.AUTHORITY);
        ask();
        Silent.ASKED.await();
        for (int i = 0; i < 6; i++) {
            ask();
            pass(500);
        }
        assertThat(Silent.QUESTIONS.get()).isEqualTo(1);
        assertThat(heard).containsExactly("waits", "waits", "waits", "timeout", "waits", "waits", "waits");
        heard.clear();
        Silent.SPEAKS.countDown();
        for (long end = System.nanoTime() + 60_000_000_000L; !heard.contains("ok") && System.nanoTime() < end; Thread.sleep(1)) {
            ask();
            pass(0);
        }
        assertThat(heard).contains("ok");
    }

    public static final class Silent extends ContentProvider {
        static final CountDownLatch ASKED = new CountDownLatch(1), SPEAKS = new CountDownLatch(1);
        static final AtomicInteger QUESTIONS = new AtomicInteger();

        @Override public boolean onCreate() { return true; }

        @Override public Bundle call(String method, String arg, Bundle extras) {
            QUESTIONS.incrementAndGet();
            ASKED.countDown();
            try {
                SPEAKS.await();
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
            Bundle b = new Bundle();
            b.putBoolean("ok", true);
            return b;
        }

        @Override public Cursor query(Uri u, String[] p, String s, String[] a, String o) { return null; }

        @Override public String getType(Uri u) { return null; }

        @Override public Uri insert(Uri u, ContentValues v) { return null; }

        @Override public int delete(Uri u, String s, String[] a) { return 0; }

        @Override public int update(Uri u, ContentValues v, String s, String[] a) { return 0; }
    }
}
