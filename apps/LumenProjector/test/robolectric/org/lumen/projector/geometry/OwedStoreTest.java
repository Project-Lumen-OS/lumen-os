// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.geometry;

import static com.google.common.truth.Truth.assertThat;

import android.content.Context;
import android.content.SharedPreferences;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.util.ReflectionHelpers;

/**
 * An update of the projector app from the Store replaces it without a reboot, so the vendor may still be as a screen of
 * the older version left it: what that version wrote down is owed here too, once.
 */
@RunWith(RobolectricTestRunner.class)
public final class OwedStoreTest {
    private final Context app = RuntimeEnvironment.getApplication();

    @Before
    public void aNewProcess() { ReflectionHelpers.setStaticField(OwedStore.class, "sCalls", null); }

    private SharedPreferences old() {
        return app.createDeviceProtectedStorageContext().getSharedPreferences("lumen_rotate", Context.MODE_PRIVATE);
    }

    @Test
    public void anOpenSessionOfAnOlderVersionIsTakenOverOnce() {
        old().edit().putBoolean("session_open", true).commit();
        OwedStore.takeOver(app, "lumen_rotate", "session_open", "screen", "keystone");
        OwedCalls calls = OwedStore.calls(app);
        assertThat(calls.owed("screen")).isTrue();
        assertThat(calls.owed("keystone")).isTrue();
        assertThat(old().contains("session_open")).isFalse();
        calls.paid("screen");
        calls.paid("keystone");
        OwedStore.takeOver(app, "lumen_rotate", "session_open", "screen", "keystone");
        assertThat(calls.owed("screen")).isFalse();
    }

    @Test
    public void aClosedSessionOwesNothing() {
        old().edit().putBoolean("session_open", false).commit();
        OwedStore.takeOver(app, "lumen_rotate", "session_open", "zoom");
        assertThat(OwedStore.calls(app).owed("zoom")).isFalse();
        assertThat(old().contains("session_open")).isFalse();
    }
}
