// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.tvinput;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;
import android.media.tv.TvInputInfo;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;

/**
 * Which HDMI port opens when the projector starts (BootSource). The choice once stood in the projector app: it is taken
 * over once, and never against a choice that was made here.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = BootSourceTest.ProjectorAppBefore.class)
public final class BootSourceTest {
    /**
     * What is asked outside of the app: what the projector app still answers about the old row (null = it does not answer), and
     * which port of Android an input belongs to.
     */
    @Implements(value = HdmiInputs.class, isInAndroidSdk = false)
    public static final class ProjectorAppBefore {
        static Integer port;
        static int asked;
        private static String known;
        static Runnable meanwhile = () -> { };

        @Implementation
        protected static Integer projectorLegacyBootSource(Context c) {
            asked++;
            meanwhile.run();
            return port;
        }

        @Implementation
        protected static TvInputInfo info(Context c, String input) {
            known = input;
            return null;
        }

        @Implementation
        protected static int portOf(TvInputInfo info) { return Integer.parseInt(known.substring(known.length() - 1)); }
    }

    private final Application app = RuntimeEnvironment.getApplication();
    private final SharedPreferences store = app.getSharedPreferences("lumen_hdmi", Context.MODE_PRIVATE);

    @Before
    public void before() {
        ProjectorAppBefore.port = null;
        ProjectorAppBefore.asked = 0;
        ProjectorAppBefore.meanwhile = () -> { };
    }

    @Test
    public void theOldChoiceIsTakenOverOnce() {
        store.edit().putInt("boot_source", 0).apply();          // an earlier version stored its default without a choice
        ProjectorAppBefore.port = 1;
        assertThat(BootSource.get(app)).isEqualTo(1);
        ProjectorAppBefore.port = 2;
        assertThat(BootSource.get(app)).isEqualTo(1);
        assertThat(ProjectorAppBefore.asked).isEqualTo(1);
        BootSource.set(app, 0);
        assertWithMessage("Home, chosen later").that(BootSource.get(app)).isEqualTo(0);
    }

    @Test
    public void anEmptyStoreTakesItOver() {
        ProjectorAppBefore.port = 2;
        assertThat(BootSource.get(app)).isEqualTo(2);
        assertThat(store.getInt("boot_source", -1)).isEqualTo(2);
    }

    @Test
    public void aPortThatWasChosenHereWins() {
        ProjectorAppBefore.port = 2;
        store.edit().putInt("boot_source", 1).apply();
        assertThat(BootSource.get(app)).isEqualTo(1);
    }

    @Test
    public void homeThatWasChosenHereWins() {
        ProjectorAppBefore.port = 2;
        BootSource.set(app, 0);
        assertThat(BootSource.get(app)).isEqualTo(0);
    }

    @Test
    public void aChoiceWhileTheOldOneIsAskedForWins() {
        ProjectorAppBefore.port = 2;
        ProjectorAppBefore.meanwhile = () -> BootSource.set(app, 0);
        assertThat(BootSource.get(app)).isEqualTo(0);
    }

    @Test
    public void withoutAnAnswerItIsAskedForAgain() {
        assertThat(BootSource.get(app)).isEqualTo(0);
        ProjectorAppBefore.port = 2;
        assertThat(BootSource.get(app)).isEqualTo(2);
    }

    @Test
    public void aPortThatDoesNotExistIsHome() {
        ProjectorAppBefore.port = 8;
        assertThat(BootSource.get(app)).isEqualTo(0);
    }

    /** Before the row there was a box "open the last input". */
    @Test
    public void theOldBoxStillCounts() {
        ProjectorAppBefore.port = 0;
        store.edit().putBoolean("open_on_boot", true).putString("last_input_id", "org.lumen.tvinput/.HdmiInputService/HW2").apply();
        assertThat(BootSource.get(app)).isEqualTo(2);
    }
}
