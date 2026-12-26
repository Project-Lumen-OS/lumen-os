// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.power;

import static com.google.common.truth.Truth.assertThat;

import android.app.Application;
import android.content.Intent;
import android.provider.Settings;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowSystemProperties;

/** Which sleep of a boot is a power off, as the stock framework of every XGIMI projector decides it. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public final class SleepRuleTest {
    private static final String LIMIT = "persist.xgimi.max_str_cnt", LIVE = "ro.gsid.image_running";

    private final Application app = RuntimeEnvironment.getApplication();
    private final SleepRule.Boot boot = new SleepRule.Boot();

    @Before public void projector() {
        ShadowSystemProperties.override(LIVE, "");
        ShadowSystemProperties.override(UpdateBusy.PROP, "");
        setup(1);
    }

    private void setup(int complete) { for (String flag : new String[] {"user_setup_complete", "tv_user_setup_complete"}) Settings.Secure.putInt(app.getContentResolver(), flag, complete); }

    private String asked() { return boot.decide(SleepRule.inputs(app)); }

    /** One sleep and its wake, null = it was a sleep. */
    private String sleep() {
        String off = asked();
        boot.woke();
        return off;
    }

    @Test public void theFifteenthSleepOfABootIsAPowerOff() {
        for (int n = 1; n < 15; n++) assertThat(sleep()).isNull();
        assertThat(sleep()).contains("STR count 15");
        assertThat(sleep()).isNotNull();
        assertThat(boot.strCount()).isEqualTo(15);
    }

    /** The request, the vendor's prepare and the gate of one sleep each ask. */
    @Test public void oneSleepCountsOnceHoweverOftenItIsAsked() {
        assertThat(asked()).isNull();
        assertThat(asked()).isNull();
        assertThat(asked()).isNull();
        assertThat(boot.strCount()).isEqualTo(2);
        boot.woke();
        asked();
        assertThat(boot.strCount()).isEqualTo(3);
    }

    @Test public void theLimitIsTheOneThatTheBootBeganWith() {
        ShadowSystemProperties.override(LIMIT, "3");
        assertThat(sleep()).isNull();
        ShadowSystemProperties.override(LIMIT, "1");
        assertThat(sleep()).isNull();
        assertThat(sleep()).isNotNull();
    }

    @Test public void aLimitOfNothingNeverSleeps() {
        ShadowSystemProperties.override(LIMIT, "0");
        assertThat(sleep()).isNotNull();
    }

    @Test public void aProjectorThatIsNotSetUpPowersOffAndDoesNotCount() {
        setup(0);
        assertThat(sleep()).isNotNull();
        assertThat(boot.strCount()).isEqualTo(1);
        setup(1);
        assertThat(sleep()).isNull();
    }

    /** A power off would leave Lumen OS Live for the system of the vendor. */
    @Test public void lumenOsLiveAlwaysSleeps() {
        ShadowSystemProperties.override(LIVE, "1");
        ShadowSystemProperties.override(LIMIT, "1");
        setup(0);
        for (int n = 0; n < 20; n++) assertThat(sleep()).isNull();
    }

    /** A power off would cut the update off in the middle of its write. The sleep still counts, so the next one powers off. */
    @Test public void whileAnUpdateIsAtWorkItSleeps() {
        ShadowSystemProperties.override(LIMIT, "1");
        ShadowSystemProperties.override(UpdateBusy.PROP, "1");
        assertThat(sleep()).isNull();
        ShadowSystemProperties.override(UpdateBusy.PROP, "0");
        assertThat(sleep()).isNotNull();
    }

    /** The updater of some images may not set the property and only tells the projector app. */
    @Test public void theUpdaterAlsoTellsTheAppItself() {
        ShadowSystemProperties.override(LIMIT, "1");
        update(true);
        assertThat(sleep()).isNull();
        update(false);
        assertThat(sleep()).isNotNull();
    }

    private void update(boolean busy) {
        new OtaStateReceiver().onReceive(app, new Intent(OtaStateReceiver.ACTION).putExtra(OtaStateReceiver.EXTRA_BUSY, busy));
    }

    /** A read that is not possible is no reason to power off. */
    @Test public void withoutAContextTheSetupCountsAsDone() {
        assertThat(SleepRule.inputs(null).setupComplete()).isTrue();
    }
}
