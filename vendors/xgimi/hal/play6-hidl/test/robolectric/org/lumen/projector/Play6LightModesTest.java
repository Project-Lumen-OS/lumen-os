// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.robolectric.Shadows.shadowOf;

import android.content.Intent;
import android.content.SharedPreferences;
import android.os.PowerManager;
import android.provider.Settings;

import java.util.ArrayList;
import java.util.List;

import org.junit.After;
import org.junit.Test;
import org.lumen.projector.ambient.AmbientChoice;
import org.lumen.projector.ambient.AmbientLight;
import org.lumen.projector.dream.LoanedLight;
import org.lumen.projector.dream.Screensaver;
import org.lumen.projector.power.Lamp;
import org.lumen.projector.power.LampLoan;
import org.lumen.projector.speaker.Lid;
import org.lumen.projector.speaker.SpeakerMode;
import org.lumen.projector.ui.OverlayHost;
import org.lumen.testkit.AppProcess;
import org.lumen.testkit.Disk;
import org.robolectric.shadows.ShadowPowerManager;
import org.robolectric.util.ReflectionHelpers;

/** The ambient light and the closed projector: the lamp and the brightness come back, also after the end of the app, and a lid that is open again starts nothing. */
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

    /** Android went to sleep, which ends the page: a lamp that comes on now would shine beside a sleeping projector. The wake lights it. */
    @Test public void aSleepEndsThePageInTheDark() {
        withoutAColour();
        ShadowPowerManager power = shadowOf(app.getSystemService(PowerManager.class));
        power.turnScreenOn(false);
        AmbientLight.close();
        run(5_000);
        assertThat(lamp()).isEmpty();
        power.turnScreenOn(true);
        Lamp.on("screen on", null);
        run(1_000);
        assertThat(lamp()).containsExactly("195(1)");
        startApp();
        run(20_000);
        assertWithMessage("nothing is owed").that(lamp()).isEmpty();
    }

    /** The app died in that sleep, so nobody hears of the wake: the lamp is owed until it is lit. */
    @Test public void aLampOfASleepThatTheAppDidNotOutliveIsLitToo() {
        withoutAColour();
        ShadowPowerManager power = shadowOf(app.getSystemService(PowerManager.class));
        power.turnScreenOn(false);
        AmbientLight.close();
        run(1_000);
        PROCESS.end();
        power.turnScreenOn(true);
        startApp();
        run(10_000);
        assertThat(lamp()).containsExactly("195(1)");
    }

    /** A black page over a lit lamp is better than a projector that stays dark after a crash. */
    @Test public void withoutItsMarkTheLampStaysOn() {
        Disk disk = new Disk(app);
        AmbientChoice.setColor(app, AmbientChoice.NONE);
        disk.full(true);
        AmbientLight.open(disk);
        run(1_000);
        assertThat(lamp()).isEmpty();
        AmbientLight.close();
        run(1_000);
        startApp();
        run(20_000);
        assertThat(lamp()).isEmpty();
    }

    /** Asked back before the disk has answered: the lamp never went out, and nothing is owed. */
    @Test public void aLampThatIsAskedBackAtOnceNeverGoesOut() {
        SharedPreferences page = LampLoan.file(app, "a_page");
        LampLoan loan = new LampLoan("LumenLamp", "a page");
        loan.putOut(page);
        assertThat(loan.out()).isTrue();
        loan.giveBack(page, "at once");
        run(2_000);
        assertThat(lamp()).containsExactly("195(1)");
        assertThat(page.getBoolean("lamp_off", false)).isFalse();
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

    /** The vendor's process ends while the projector wakes: it stayed awake and dark. */
    @Test public void aLampThatTheVendorDidNotLightIsLitWhenItIsBack() {
        Vendor.ANSWERS.put("196", 0);
        Vendor.lose("195(1)", 9);
        Lamp.on("standby exit", null);
        run(5_000);
        lamp();
        Vendor.lose("195(1)", 0);
        Vendor.die(false);
        run(3_000);
        assertThat(lamp()).contains("195(1)");
        Vendor.die(false);
        run(3_000);
        assertWithMessage("it is lit").that(lamp()).isEmpty();
    }

    @Test public void aLampThatTheUserPutOutStaysDarkThen() {
        Vendor.ANSWERS.put("196", 0);
        Vendor.lose("195(1)", 9);
        Lamp.on("standby exit", null);
        run(5_000);
        Vendor.lose("195(1)", 0);
        Lamp.off("screen off", null);
        run(1_000);
        lamp();
        Vendor.die(false);
        run(5_000);
        assertThat(lamp()).isEmpty();
    }

    /** The key of the remote, not only UP and DOWN: with the lamp out nobody would see the colour. */
    @Test public void theNextColourLightsTheLamp() {
        withoutAColour();
        SpeakerMode.shortcutKey(app);
        run(1_000);
        assertThat(lamp()).containsExactly("195(1)");
    }

    /** Closed during a screensaver, whose lower light is nobody's choice: it would be the brightness of the user from then on. */
    @Test public void theBrightnessOfTheUserOutlivesALidThatIsClosedInAScreensaver() {
        theSetupIsOver();
        Vendor.keeps(176, 177);
        Vendor.ANSWERS.put("177", 8);
        ReflectionHelpers.setStaticField(Screensaver.class, "sApp", null);                // the process is new
        Screensaver.install(app, new LoanedLight(app));
        AmbientChoice.setLevel(app, 5);
        app.sendBroadcast(new Intent(Intent.ACTION_DREAMING_STARTED));
        run(1_000);
        assertThat(Vendor.answer("177")).isEqualTo(2);
        lid(1);
        run(1_000);
        assertThat(Vendor.answer("177")).isEqualTo(5);
        lid(0);
        run(5_000);
        assertThat(Vendor.answer("177")).isEqualTo(8);
    }

    /** Opened and closed again before the vendor had it back: the level that it had lowered was that of the user from then on. */
    @Test public void aLidThatIsClosedAgainKeepsTheBrightnessForTheNextTime() {
        theSetupIsOver();
        Vendor.keeps(176, 177);
        Vendor.ANSWERS.put("177", 8);
        Vendor.ANSWERS.put("238", 1);                                                     // on the adapter
        Vendor.ANSWERS.put("327", 0);                                                     // without power saving
        lid(1);
        run(1_000);
        Vendor.ANSWERS.put("177", 3);
        lid(0);
        run(1_000);
        lid(1);
        run(5_000);
        lid(0);
        run(5_000);
        assertThat(Vendor.answer("177")).isEqualTo(8);
    }

    private void theSetupIsOver() {
        for (String flag : new String[] {"user_setup_complete", "tv_user_setup_complete"}) Settings.Secure.putInt(app.getContentResolver(), flag, 1);
    }

    private static void lid(int status) {
        List<Hal.MusicPlayerEventListener> all = ReflectionHelpers.getStaticField(Hal.class, "MUSIC_LISTENERS");
        for (Hal.MusicPlayerEventListener l : all) l.onMusicPlayerEvent(4, 0, status);
    }

    @Test public void aClosedProjectorShowsItsLightUntilItIsOpened() {
        theSetupIsOver();
        lid(1);
        run(1_000);
        assertThat(AmbientLight.isOpen()).isTrue();
        lid(0);
        run(1_000);
        assertThat(AmbientLight.isOpen()).isFalse();
    }

    /** closed and opened again before the vendor has said whether a lens is in: its answer comes too late to light anything */
    @Test public void aLidThatIsOpenAgainStartsNothing() {
        theSetupIsOver();
        lid(1);
        lid(0);
        run(5_000);
        assertThat(AmbientLight.isOpen()).isFalse();
    }
}
