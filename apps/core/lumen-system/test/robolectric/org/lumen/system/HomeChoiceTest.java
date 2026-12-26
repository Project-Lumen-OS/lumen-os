// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.system;

import static com.google.common.truth.Truth.assertThat;

import android.app.Application;
import android.provider.Settings;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.testkit.SettingsAnswers;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

/** No choice, a choice, a word of another version, and no answer are four things. */
@RunWith(RobolectricTestRunner.class)
public final class HomeChoiceTest {
    private final Application app = RuntimeEnvironment.getApplication();
    private final SettingsAnswers android = SettingsAnswers.install();

    private String word() { return Settings.Secure.getString(app.getContentResolver(), HomeApp.SETTING); }

    @Test public void nobodyHasChosen() {
        HomeChoice none = HomeChoice.read(app);
        assertThat(none.read).isTrue();
        assertThat(none.nobody()).isTrue();
        assertThat(none.app()).isNull();
        HomeApp.choose(app, HomeApp.LUMEN);
        none.putBack(app);
        assertThat(word()).isNull();
    }

    @Test public void theChoiceOfTheUser() {
        HomeApp.choose(app, HomeApp.CLASSIC);
        HomeChoice classic = HomeChoice.read(app);
        assertThat(classic.app()).isEqualTo(HomeApp.CLASSIC);
        assertThat(classic.nobody()).isFalse();
        HomeApp.choose(app, HomeApp.LUMEN);
        classic.putBack(app);
        assertThat(word()).isEqualTo(HomeApp.CLASSIC.id);
    }

    @Test public void aWordOfAnotherVersionComesBackAsItWas() {
        Settings.Secure.putString(app.getContentResolver(), HomeApp.SETTING, "later");
        HomeChoice later = HomeChoice.read(app);
        assertThat(later.app()).isNull();
        assertThat(later.nobody()).isTrue();
        HomeApp.choose(app, HomeApp.LUMEN);
        later.putBack(app);
        assertThat(word()).isEqualTo("later");
    }

    /** Settings gives null for it as for a missing one, or throws. */
    @Test public void noAnswerIsNoMissingChoice() {
        android.dead = true;
        HomeChoice silent = HomeChoice.read(app), refused = HomeChoice.read(new Refusing(app));
        HomeApp.choose(app, HomeApp.CLASSIC);
        for (HomeChoice c : new HomeChoice[] {silent, refused}) {
            assertThat(c.read).isFalse();
            assertThat(c.nobody()).isFalse();
            assertThat(c.app()).isNull();
            c.putBack(app);
            assertThat(word()).isEqualTo(HomeApp.CLASSIC.id);
        }
    }
}
