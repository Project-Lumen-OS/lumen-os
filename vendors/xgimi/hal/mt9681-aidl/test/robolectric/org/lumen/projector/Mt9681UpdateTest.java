// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import android.app.Application;
import android.content.Context;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.aipq.PictureHold;
import org.lumen.projector.geometry.GeometryOwed;
import org.lumen.projector.geometry.OwedStore;
import org.lumen.projector.picture.PictureHoldStore;
import org.lumen.system.OldImage;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

/** What the app of an older image left on an MT9681 projector, in the app that an update brings. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = OldImage.class)
public final class Mt9681UpdateTest {
    private final Application app = RuntimeEnvironment.getApplication();

    /** The update from the Store replaces the app without a restart of the projector, so a motor may still run. */
    @Test public void aMotorThatTheOlderAppLeftRunningIsStillOwedItsStop() {
        app.createDeviceProtectedStorageContext().getSharedPreferences("x50_geometry", Context.MODE_PRIVATE).edit()
                .putBoolean(GeometryOwed.FOCUS, true).putBoolean(GeometryOwed.SCREEN, true).commit();
        OldImage.replaced();
        ReflectionHelpers.setStaticField(OwedStore.class, "sCalls", null);
        Family.modules().oldPreferences(app);
        assertThat(OwedStore.calls(app).owed(GeometryOwed.FOCUS)).isTrue();
        assertThat(OwedStore.calls(app).owed(GeometryOwed.SCREEN)).isTrue();
        assertThat(OwedStore.calls(app).owed(GeometryOwed.HEAD)).isFalse();
    }

    /** Two options of the older app are one of today. Whoever switches it off afterwards does not find it on again. */
    @Test public void theOptionForTheSamePictureEverywhereIsTakenOverOnce() {
        app.getSharedPreferences("lumen_picture_keeps", Context.MODE_PRIVATE).edit().putBoolean("hdr_keep_ai", true).commit();
        assertThat(new PictureHoldStore(app).get(PictureHold.OPTION, 0)).isEqualTo(1);
        assertThat(new PictureHoldStore(app).put(PictureHold.OPTION, 0)).isTrue();
        assertWithMessage("at the next start").that(new PictureHoldStore(app).get(PictureHold.OPTION, 0)).isEqualTo(0);
    }

    @Test public void withoutTheOlderOptionsNothingIsOn() {
        app.getSharedPreferences("lumen_picture_keeps", Context.MODE_PRIVATE).edit().putBoolean("hdr_keep_ai", false).commit();
        assertThat(new PictureHoldStore(app).get(PictureHold.OPTION, 0)).isEqualTo(0);
    }
}
