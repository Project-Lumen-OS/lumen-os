// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.ComponentName;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.projector.geometry.GeometryOwner;
import org.lumen.projector.geometry.GeometryOwner.Tool;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

/** A page that moves a motor has the motors from its first moment in front until its closing calls went out. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = {NamedResources.class, NoVirtualDevices.class})
public final class GeometryActivityTest {
    public static final class Lens extends GeometryActivity {
        public Lens() { super(Tool.ZOOM); }

        @Override public void onMenuKey(boolean held) { }
    }

    public static final class Focus extends GeometryActivity {
        public Focus() { super(Tool.FOCUS); }

        @Override public void onMenuKey(boolean held) { }
    }

    private final Application app = RuntimeEnvironment.getApplication();

    @Before public void aProjector() {
        NamedResources.use(R.class);
        for (Class<?> c : new Class<?>[] {Lens.class, Focus.class}) shadowOf(app.getPackageManager()).addActivityIfNotPresent(new ComponentName(app, c));
    }

    @After public void free() {
        GeometryOwner.keystone(() -> false);
        GeometryOwner.closed(this);
    }

    @Test public void thePageHasTheMotorsUntilItsLastCallWentOut() {
        ActivityController<Lens> page = Robolectric.buildActivity(Lens.class).create().start().resume();
        assertThat(GeometryOwner.isOpen(Tool.ZOOM)).isTrue();
        assertThat(GeometryOwner.taken()).isTrue();
        page.pause();
        assertThat(GeometryOwner.busy()).isTrue();                      // the closing calls are still on their way
        page.get().released();
        assertThat(GeometryOwner.taken()).isFalse();
    }

    @Test public void aPageThatClosesLateDoesNotTakeTheMotorsFromTheNextOne() {
        ActivityController<Lens> lens = Robolectric.buildActivity(Lens.class).create().start().resume();
        lens.pause();
        ActivityController<Focus> focus = Robolectric.buildActivity(Focus.class).create().start().resume();
        lens.get().released();
        assertThat(GeometryOwner.isOpen(Tool.FOCUS)).isTrue();
        focus.pause();
        focus.get().released();
        assertThat(GeometryOwner.busy()).isFalse();
    }

    @Test public void noPageOpensUnderAnAutoKeystoneOrAMovingLens() {
        assertThat(GeometryActivity.refused(app)).isFalse();
        GeometryOwner.keystone(() -> true);
        assertThat(GeometryActivity.refused(app)).isTrue();
        GeometryOwner.keystone(() -> false);
        GeometryOwner.take(Tool.MEMORY, this);
        assertThat(GeometryActivity.refused(app)).isTrue();
        GeometryOwner.closed(this);
        assertThat(GeometryActivity.refused(app)).isFalse();
    }
}
