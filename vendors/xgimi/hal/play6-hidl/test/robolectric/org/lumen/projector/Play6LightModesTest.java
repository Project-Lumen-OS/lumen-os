// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import android.provider.Settings;

import java.util.ArrayList;
import java.util.List;

import org.junit.After;
import org.junit.Test;
import org.lumen.projector.ambient.AmbientChoice;
import org.lumen.projector.ambient.AmbientLight;
import org.lumen.projector.speaker.Lid;
import org.lumen.projector.speaker.SpeakerMode;
import org.lumen.projector.ui.OverlayHost;
import org.lumen.testkit.AppProcess;
import org.robolectric.util.ReflectionHelpers;

/** The ambient light and the closed projector: the lamp comes back also after the end of the app, and a lid that is open again starts nothing. */
public final class Play6LightModesTest extends Play6Session {
    private static final AppProcess PROCESS = new AppProcess(AmbientLight.class, SpeakerMode.class, Lid.class, OverlayHost.class);

    @Override protected void vendor() {
        Vendor.ANSWERS.put("196", 1);
        Vendor.keeps(195, 196);
    }

    @Override protected void install() {
        AmbientLight.install(app);
        Lid.install(app);
    }

    @After public void theProcessEnds() {
        AmbientLight.close();
        run(1_000);
        ReflectionHelpers.<List<?>>getStaticField(Hal.class, "MUSIC_LISTENERS").clear();
        PROCESS.end();
    }

    private static List<String> lamp() {
        List<String> out = new ArrayList<>();
        for (String c : order()) if (c.startsWith("195(")) out.add(c);
        return out;
    }

    private void withoutAColour() {
        AmbientChoice.setColor(app, AmbientChoice.NONE);
        AmbientLight.open(app);
        run(1_000);
        assertThat(lamp()).containsExactly("195(0)");
    }

    @Test public void theLampComesBackAtTheEnd() {
        withoutAColour();
        AmbientLight.close();
        run(1_000);
        assertThat(lamp()).containsExactly("195(1)");
        startApp();
        run(20_000);
        assertWithMessage("nothing is owed any more").that(lamp()).isEmpty();
    }

    /** the app died while the lamp was out for it: the next one lights it, or the projector would stay dark */
    @Test public void aLampThatADeadAppLeftOutIsLit() {
        withoutAColour();
        PROCESS.end();
        startApp();
        run(10_000);
        assertThat(lamp()).containsExactly("195(1)");
        startApp();
        run(20_000);
        assertThat(lamp()).isEmpty();
    }

    private static void lid(int status) {
        List<Hal.MusicPlayerEventListener> all = ReflectionHelpers.getStaticField(Hal.class, "MUSIC_LISTENERS");
        for (Hal.MusicPlayerEventListener l : all) l.onMusicPlayerEvent(4, 0, status);
    }

    @Test public void aClosedProjectorShowsItsLightUntilItIsOpened() {
        Settings.Secure.putInt(app.getContentResolver(), "user_setup_complete", 1);
        Settings.Global.putInt(app.getContentResolver(), Settings.Global.DEVICE_PROVISIONED, 1);
        lid(1);
        run(1_000);
        assertThat(AmbientLight.isOpen()).isTrue();
        lid(0);
        run(1_000);
        assertThat(AmbientLight.isOpen()).isFalse();
    }

    /** closed and opened again before the vendor has said whether a lens is in: its answer comes too late to light anything */
    @Test public void aLidThatIsOpenAgainStartsNothing() {
        Settings.Secure.putInt(app.getContentResolver(), "user_setup_complete", 1);
        Settings.Global.putInt(app.getContentResolver(), Settings.Global.DEVICE_PROVISIONED, 1);
        lid(1);
        lid(0);
        run(5_000);
        assertThat(AmbientLight.isOpen()).isFalse();
    }
}
