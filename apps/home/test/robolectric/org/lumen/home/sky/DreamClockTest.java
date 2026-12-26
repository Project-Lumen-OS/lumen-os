// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.sky;

import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.app.Application;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Handler;
import android.os.Looper;
import android.os.UserHandle;
import android.widget.FrameLayout;

import java.util.ArrayList;
import java.util.List;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.home.R;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/** The clock of the screensavers in a window that is there a little longer than the service of the screensaver. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "w960dp-h540dp-xhdpi", shadows = {NamedResources.class, NoVirtualDevices.class})
public final class DreamClockTest {
    /** The service of a screensaver. When it ends, Android takes back what was registered with it. */
    private static final class Dream extends ContextWrapper {
        final List<BroadcastReceiver> mine = new ArrayList<>();

        Dream(Context app) { super(app); }

        @Override public Intent registerReceiverAsUser(BroadcastReceiver r, UserHandle user, IntentFilter f, String permission, Handler h) {
            mine.add(r);
            return super.registerReceiverAsUser(r, user, f, permission, h);
        }

        void end() { for (BroadcastReceiver r : mine) super.unregisterReceiver(r); }
    }

    /** Home crashed at the end of a screensaver: "Receiver not registered", as the window took the clock away. */
    @Test public void theWindowMayEndAfterTheScreensaver() {
        NamedResources.use(R.class);
        Application app = RuntimeEnvironment.getApplication();
        Dream dream = new Dream(app);
        Activity window = Robolectric.buildActivity(Activity.class).setup().get();
        FrameLayout root = new FrameLayout(window);
        int before = shadowOf(app).getRegisteredReceivers().size();
        new DreamClock(dream, 1f).addTo(root);
        window.setContentView(root);
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(shadowOf(app).getRegisteredReceivers().size()).isGreaterThan(before);      // the clock hears of the time
        dream.end();
        window.setContentView(new FrameLayout(window));
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(shadowOf(app).getRegisteredReceivers()).hasSize(before);
    }
}
