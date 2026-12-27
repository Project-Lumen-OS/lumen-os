// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core.android;

import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.os.Looper;

import java.lang.reflect.Proxy;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.core.CoreCalls;
import org.lumen.moduleapi.CoreProtocol;
import org.lumen.control.Projector;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/**
 * The door gets the menu engine on Android's main thread (CoreHolder.engine, MenuThread; a user report: a module's call
 * built the menu on its binder thread): a call on a thread of its own waits while the main looper runs the engine's
 * getter, for the Core operations and the control capability alike; a call on the main thread gets it in place.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public final class MenuThreadDoorTest {
    private static final CoreCalls.Caller MODULE = new CoreCalls.Caller(true, false, "uid:10077");
    private static final CoreCalls.Caller PLATFORM = new CoreCalls.Caller(false, true, "uid:10047");
    private final AtomicReference<Thread> askedOn = new AtomicReference<>();

    /** The menu engine (the projector app's MenuRemote): only its info and its awake state are asked here. */
    private static Projector engine() {
        return (Projector) Proxy.newProxyInstance(Projector.class.getClassLoader(), new Class<?>[] {Projector.class},
                (proxy, m, args) -> "info".equals(m.getName()) ? Collections.singletonMap("model", "test-model")
                        : "awake".equals(m.getName()) ? Boolean.TRUE : null);
    }

    private void handOver() {
        Projector p = engine();
        CoreHolder.projector = () -> {
            askedOn.set(Thread.currentThread());
            return p;
        };
    }

    @After
    public void takeBack() {
        CoreHolder.projector = null;
    }

    /** {@code op} asked by {@code who} on a thread of its own while the main looper runs what it posts. */
    private static Map<String, Object> fromBinderThread(CoreCalls.Caller who, String op) throws InterruptedException {
        AtomicReference<Map<String, Object>> answer = new AtomicReference<>();
        Thread binder = new Thread(() -> answer.set(CoreHolder.calls().call(who, op, new HashMap<>())), "binder");
        binder.start();
        while (binder.isAlive()) {
            shadowOf(Looper.getMainLooper()).idle();
            binder.join(5);
        }
        return answer.get();
    }

    @Test
    public void aBinderThreadGetsTheEngineOnTheMainThread() throws Exception {
        handOver();
        Map<String, Object> r = fromBinderThread(MODULE, CoreProtocol.OP_INFO);
        assertThat(askedOn.get()).isSameInstanceAs(Looper.getMainLooper().getThread());
        assertThat(r.get(CoreProtocol.KEY_MODEL)).isEqualTo("test-model");
    }

    @Test
    public void theControlCapabilityGetsItOnTheMainThreadToo() throws Exception {
        handOver();
        Map<String, Object> r = fromBinderThread(PLATFORM, CoreProtocol.CAP_CONTROL + "." + CoreProtocol.CONTROL_AWAKE);
        assertThat(askedOn.get()).isSameInstanceAs(Looper.getMainLooper().getThread());
        assertThat(r.get(CoreProtocol.KEY_OK)).isEqualTo(true);
    }

    @Test
    public void theMainThreadGetsItInPlace() {
        handOver();
        Map<String, Object> r = CoreHolder.calls().call(MODULE, CoreProtocol.OP_INFO, new HashMap<>());
        assertThat(askedOn.get()).isSameInstanceAs(Thread.currentThread());
        assertThat(r.get(CoreProtocol.KEY_MODEL)).isEqualTo("test-model");
    }
}
