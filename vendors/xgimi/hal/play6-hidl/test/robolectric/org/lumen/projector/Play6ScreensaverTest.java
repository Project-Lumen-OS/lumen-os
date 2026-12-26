// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import android.content.Context;
import android.content.Intent;

import java.util.ArrayList;
import java.util.List;

import org.junit.Before;
import org.junit.Test;
import org.lumen.projector.dream.LoanedLight;
import org.lumen.projector.dream.Screensaver;
import org.lumen.testkit.AppProcess;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

/** The light of the Play 6 during a screensaver: a level of its own, and the one of the user back whatever happens. */
@Config(instrumentedPackages = AppProcess.OWN_CLASSES)
public final class Play6ScreensaverTest extends Play6Session {
    private static final int USER = 8;
    private static final String SET = "176", LEVEL = "177", LAMP_ON = "196";

    @Override protected void vendor() {
        Vendor.keeps(SET, LEVEL);
        Vendor.ANSWERS.put(LEVEL, USER);
        Vendor.ANSWERS.put(LAMP_ON, 1);
    }

    @Override protected void install() {
        ReflectionHelpers.setStaticField(Screensaver.class, "sApp", null);            // the process is new
        ReflectionHelpers.setStaticField(Screensaver.class, "sRunning", false);
        Screensaver.install(app, new LoanedLight(app));
    }

    @Before public void connected() {
        run(1_000);
        order();
    }

    private void screensaver(boolean on) {
        app.sendBroadcast(new Intent(on ? Intent.ACTION_DREAMING_STARTED : Intent.ACTION_DREAMING_STOPPED));
        run(1_000);
    }

    private static int level() { return Vendor.answer(LEVEL); }

    /** The levels that went out since the last look. */
    private static List<String> sent() {
        List<String> out = new ArrayList<>();
        for (String c : order()) if (c.startsWith(SET + "(")) out.add(c.replaceAll(".*\\((\\d+)\\).*", "$1"));
        return out;
    }

    @Test public void downAndBack() {
        screensaver(true);
        assertThat(level()).isEqualTo(2);
        screensaver(false);
        assertThat(level()).isEqualTo(USER);
        assertThat(sent()).containsExactly("2", "8").inOrder();
        screensaver(false);
        assertThat(sent()).isEmpty();
    }

    @Test public void aUserWhoHasItDarkerKeepsIt() {
        Vendor.ANSWERS.put(LEVEL, 1);
        screensaver(true);
        screensaver(false);
        assertThat(sent()).isEmpty();
    }

    /** Nobody knows what a level does while the lamp is off. */
    @Test public void noLevelWhileTheLampIsOff() {
        screensaver(true);
        Vendor.ANSWERS.put(LAMP_ON, 0);
        sent();
        screensaver(false);
        assertThat(sent()).isEmpty();
        Vendor.ANSWERS.put(LAMP_ON, 1);
        Screensaver.end("lamp on");
        run(200);
        assertThat(level()).isEqualTo(USER);
    }

    @Test public void theProcessThatStartsAgainGivesBackWhatTheLastOneTook() {
        screensaver(true);
        startApp();
        run(2_000);
        assertThat(level()).isEqualTo(USER);
        assertWithMessage("nothing is owed any more").that(app.createDeviceProtectedStorageContext().getSharedPreferences("p6_screensaver", Context.MODE_PRIVATE)
                .getInt("restore", 0)).isEqualTo(0);
    }
}
