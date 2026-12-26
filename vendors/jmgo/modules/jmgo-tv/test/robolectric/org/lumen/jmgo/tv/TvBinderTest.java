// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.jmgo.tv;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.Assert.assertThrows;

import android.os.Binder;
import android.os.DeadObjectException;
import android.os.IBinder;
import android.os.Parcel;
import android.os.RemoteException;
import android.os.ServiceManager;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowServiceManager;

/** The calls as the service of the stock reads them (vendors/jmgo/hal-tables/tvapi/transactions.tsv), and every way in which one can fail. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = TvBinderTest.Services.class)
public final class TvBinderTest {
    private static final String ROOT = "vendor.mediatek.api.mtktvapi.IMtkTvApi", CONFIG = ROOT + "Config";
    private static final int CONTRAST_NOW = 55, REFUSAL = -5, GONE_VERSION = 2;

    /** What reached the vendor. */
    private static final List<String> CALLS = Collections.synchronizedList(new ArrayList<>());
    private static boolean running, part, present, dies;
    /** The process of the service: a binder of an earlier one is dead. */
    private static int process;
    private static int version, result;

    private final TvBinder tv = new TvBinder();

    /** The service manager of the projector. */
    @Implements(value = ServiceManager.class, isInAndroidSdk = false)
    public static class Services extends ShadowServiceManager {
        @Implementation protected static IBinder checkService(String name) {
            if (!name.startsWith(ROOT)) return ShadowServiceManager.checkService(name);
            CALLS.add("look " + name);
            return running ? new Door() : null;
        }
    }

    private static final class Door extends Binder {
        @Override protected boolean onTransact(int code, Parcel q, Parcel r, int flags) {
            q.enforceInterface(ROOT);
            CALLS.add("root " + code + " " + q.readString());
            r.writeNoException();
            r.writeStrongBinder(part ? new Settings() : null);
            return true;
        }
    }

    private static final class Settings extends Binder {
        private final int of = process;

        @Override protected boolean onTransact(int code, Parcel q, Parcel r, int flags) throws RemoteException {
            if (of != process) throw new DeadObjectException();
            q.enforceInterface(CONFIG);
            if (code == 0x00FFFFFF) {
                r.writeNoException();
                r.writeInt(version);
                return true;
            }
            String said = "config " + code + " " + q.readInt() + " " + q.readString();
            if (code == 4) said += " " + q.readInt() + " " + q.readInt();
            CALLS.add(said);
            if (dies) return false;
            r.writeNoException();
            r.writeInt(result);
            if (code == 3) {
                r.writeInt(present ? 1 : 0);
                r.writeInt(8);
                r.writeInt(CONTRAST_NOW);
            }
            return true;
        }
    }

    @Before public void aProjector() {
        CALLS.clear();
        running = part = present = true;
        dies = false;
        version = 1;
        result = 0;
    }

    /** Off the main thread, as the app calls. */
    private static <T> T worker(Callable<T> call) throws Exception {
        FutureTask<T> task = new FutureTask<>(call);
        new Thread(task).start();
        try {
            return task.get();
        } catch (ExecutionException e) {
            throw e.getCause() instanceof Exception ? (Exception) e.getCause() : e;
        }
    }

    private Object set(TvKey key, int value) throws Exception {
        return worker(() -> {
            tv.set(key, value);
            return null;
        });
    }

    @Test public void aValueIsReadAndWrittenForTheInputOnScreen() throws Exception {
        assertThat(worker(() -> tv.get(TvKey.CONTRAST))).isEqualTo(CONTRAST_NOW);
        set(TvKey.CONTRAST, 61);
        assertThat(CALLS).containsExactly("look " + ROOT + "/default", "root 1 " + CONFIG + "/default", "config 3 -1 g_video__contrast",
                "config 4 -1 g_video__contrast 61 3").inOrder();
    }

    @Test public void aRefusalIsNoSuccessAndNoValueIsNoNumber() throws Exception {
        result = REFUSAL;
        assertThat(assertThrows(TvException.class, () -> set(TvKey.CONTRAST, 61))).hasMessageThat().contains("refused: -5");
        assertThrows(TvException.class, () -> worker(() -> tv.get(TvKey.CONTRAST)));
        result = 0;
        present = false;
        assertThrows(TvException.class, () -> worker(() -> tv.get(TvKey.CONTRAST)));
    }

    @Test public void aServiceThatIsNotThereOrAnotherOneGetsNothing() throws Exception {
        running = false;
        assertThrows(TvException.class, () -> set(TvKey.CONTRAST, 61));
        running = true;
        part = false;
        assertThrows(TvException.class, () -> set(TvKey.CONTRAST, 61));
        part = true;
        version = GONE_VERSION;
        assertThat(assertThrows(TvException.class, () -> set(TvKey.CONTRAST, 61))).hasMessageThat().contains("version 2");
        for (String call : CALLS) assertThat(call).doesNotContain("config");
    }

    @Test public void aServiceThatStartsAgainIsFoundAgain() throws Exception {
        dies = true;
        assertThrows(TvException.class, () -> set(TvKey.CONTRAST, 61));
        dies = false;
        set(TvKey.CONTRAST, 62);
        assertThat(Collections.frequency(CALLS, "look " + ROOT + "/default")).isEqualTo(2);
    }

    /** The first call after its restart goes to the new service: a row was empty, and a press was lost, until the next one. */
    @Test public void theFirstCallAfterARestartArrives() throws Exception {
        assertThat(worker(() -> tv.get(TvKey.CONTRAST))).isEqualTo(CONTRAST_NOW);
        process++;
        assertThat(worker(() -> tv.get(TvKey.CONTRAST))).isEqualTo(CONTRAST_NOW);
        process++;
        set(TvKey.CONTRAST, 61);
        assertThat(CALLS).contains("config 4 -1 g_video__contrast 61 3");
        process++;
        running = false;
        assertThrows(TvException.class, () -> set(TvKey.CONTRAST, 62));
    }

    @Test public void nothingIsSentFromTheMainThreadOrOutsideOfTheList() {
        assertThrows(TvException.class, () -> tv.get(TvKey.CONTRAST));
        assertThrows(IllegalArgumentException.class, () -> set(TvKey.PICTURE_MODE, 4));
        assertThat(CALLS).isEmpty();
    }
}
