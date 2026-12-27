// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.data;

import static com.google.common.truth.Truth.assertThat;

import android.provider.Settings;

import java.util.List;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.home.App;
import org.lumen.home.Prefs;
import org.lumen.home.model.HomeLayout;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/** The layout of the user: the settings of the Home before it count until a new one has outlived the start in which it was stored. */
@RunWith(RobolectricTestRunner.class)
@Config(application = App.class)
public final class LayoutStoreTest {
    private final App app = (App) RuntimeEnvironment.getApplication();
    private LayoutStore store;

    @Before public void theOldOrder() {
        app.prefs().putList(Prefs.K_FAVORITES, List.of("org.b", "org.a"));
        app.prefs().putBool(Prefs.K_FAVORITES_SET, true);
        start();
    }

    /** Home starts anew. */
    private void start() { store = new LayoutStore(app, app::prefs); }

    private String stored() { return Settings.Secure.getString(app.getContentResolver(), HomeLayout.KEY); }

    private void android(String value) { Settings.Secure.putString(app.getContentResolver(), HomeLayout.KEY, value); }

    private void change() {
        HomeLayout l = store.get();
        l.weather = !l.weather;
        assertThat(store.put(l)).isTrue();
    }

    /** Android had the new layout in its memory and not on its disk. */
    @Test public void aPowerCutRightAfterTheFirstChangeLeavesTheOldOrder() {
        assertThat(store.current().order).containsExactly("org.b", "org.a").inOrder();
        change();
        assertThat(stored()).isNotNull();
        android(null);
        start();
        assertThat(store.current().order).containsExactly("org.b", "org.a").inOrder();
    }

    @Test public void aResetGivesTheDefault() {
        change();
        android(null);                                          // in the same start
        assertThat(store.current().order).isEmpty();
        start();
        assertThat(store.current().order).isEmpty();
    }

    @Test public void aResetInALaterStartGivesTheDefaultToo() {
        change();
        start();
        assertThat(store.current().order).containsExactly("org.b", "org.a").inOrder();
        android(null);
        assertThat(store.current().order).isEmpty();
        start();
        assertThat(store.current().order).isEmpty();
    }
}
