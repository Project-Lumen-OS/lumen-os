// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.moduleapi;

import static com.google.common.truth.Truth.assertThat;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import android.os.Looper;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.testkit.AppProcess;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ServiceController;

/**
 * The service that every module has from the SDK, from Core's bind to its unbind: the work goes on until then, a step that fails ends
 * nothing, and after the end no thread is left that could still ask something of Core.
 */
@RunWith(RobolectricTestRunner.class)
public final class ModuleServiceTest {
    /** A module that counts its steps. The second one fails, the fourth waits for a very long time. */
    public static final class Counting extends ModuleService {
        final AtomicInteger steps = new AtomicInteger();
        final CountDownLatch waits = new CountDownLatch(1);
        volatile Thread worker;
        volatile boolean ended;
        volatile Thread began;

        @Override protected void begin() {
            began = Thread.currentThread();
            onEnd(() -> ended = true);
            work(() -> {
                worker = Thread.currentThread();
                int n = steps.incrementAndGet();
                if (n == 2) throw new IllegalStateException("a step that fails");
                if (n == 4) waits.countDown();
                return n == 4 ? TimeUnit.HOURS.toMillis(1) : 0;
            });
        }
    }

    /** One that finds nothing to do on this projector. */
    public static final class Idle extends ModuleService {
        final AtomicInteger steps = new AtomicInteger();
        final CountDownLatch works = new CountDownLatch(1);
        volatile Thread worker;

        @Override protected void begin() {
            work(() -> {
                worker = Thread.currentThread();
                works.countDown();
                steps.incrementAndGet();
                return DONE;
            });
        }
    }

    @Test public void theWorkGoesOnOverAFaultAndEndsWithTheService() throws Exception {
        ServiceController<Counting> c = Robolectric.buildService(Counting.class).create();
        Counting s = c.get();
        assertThat(s.waits.await(1, TimeUnit.MINUTES)).isTrue();
        assertThat(s.worker.isAlive()).isTrue();
        c.destroy();
        s.worker.join(TimeUnit.MINUTES.toMillis(1));
        assertThat(s.worker.isAlive()).isFalse();
        assertThat(s.steps.get()).isEqualTo(4);
        AppProcess.settle();                                                    // the end runs on the thread of the services
        assertThat(s.ended).isTrue();
        assertThat(s.began).isNotEqualTo(Looper.getMainLooper().getThread());          // it asks Core, which waits
        assertThat(s.link.call(CoreProtocol.OP_INFO).get(CoreProtocol.KEY_ERROR)).isEqualTo(CoreProtocol.ERR_FAILED);   // not even asked
    }

    @Test public void aModuleWithNothingToDoStops() throws Exception {
        ServiceController<Idle> c = Robolectric.buildService(Idle.class).create();
        Idle s = c.get();
        assertThat(s.works.await(1, TimeUnit.MINUTES)).isTrue();              // its thread is nobody's to hold: it comes when it comes
        s.worker.join(TimeUnit.MINUTES.toMillis(1));
        assertThat(s.worker.isAlive()).isFalse();
        assertThat(s.steps.get()).isEqualTo(1);
        c.destroy();
    }

    /** A name without a text is said as it is, and a table that is not there leaves the rule its defaults. */
    @Test public void whatThePackageLacks() {
        ServiceController<Idle> c = Robolectric.buildService(Idle.class).create();
        assertThat(c.get().text("no_such_text", 7)).isEqualTo("no_such_text");
        assertThat(c.get().table("no/such.tsv")).isEmpty();
        c.destroy();
    }
}
