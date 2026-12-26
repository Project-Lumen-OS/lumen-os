// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.data;

import static com.google.common.truth.Truth.assertThat;

import android.content.ContentResolver;
import android.content.Context;
import android.content.ContextWrapper;
import android.media.tv.TvInputInfo.TvInputSettings;
import android.net.Uri;
import android.provider.Settings;

import java.util.Map;
import java.util.stream.Collectors;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.home.App;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/** Names of inputs from the Lumen Home of before 18 November: into the list of Android, once, and never over a name that is there. */
@RunWith(RobolectricTestRunner.class)
@Config(application = App.class)
public final class InputNamesTest {
    private static final String ONE = "org.lumen.tvinput/.HdmiInputService/HW1", TWO = "org.lumen.tvinput/.HdmiInputService/HW2";

    private final App app = (App) RuntimeEnvironment.getApplication();

    private void ofHome(Map<String, String> names) { app.prefs().putMap(InputNames.OLD, names); }

    /** As the TV settings store them. */
    private void ofAndroid(Map<String, String> names) {
        Settings.Secure.putString(app.getContentResolver(), "tv_input_custom_labels",
                names.entrySet().stream().map(e -> Uri.encode(e.getKey()) + "," + Uri.encode(e.getValue())).collect(Collectors.joining(":")));
    }

    private Map<String, String> android() { return TvInputSettings.getCustomLabels(app, 0); }

    private boolean left() { return app.prefs().raw().contains(InputNames.OLD); }

    private void start() { InputNames.moveOnce(app, app.prefs()); }

    @Test public void theNamesMoveAndHomeForgetsThem() {
        ofHome(Map.of(ONE, "Саундбар: зал, слева", TWO, "Living room"));
        start();
        assertThat(android()).containsExactly(ONE, "Саундбар: зал, слева", TWO, "Living room");
        assertThat(left()).isFalse();
    }

    @Test public void aNewerNameStays() {
        ofAndroid(Map.of(TWO, "Console"));
        ofHome(Map.of(ONE, "Soundbar", TWO, "Living room"));
        start();
        assertThat(android()).containsExactly(ONE, "Soundbar", TWO, "Console");
        assertThat(left()).isFalse();
    }

    @Test public void aSecondStartTakesBackNothing() {
        ofHome(Map.of(ONE, "Soundbar", TWO, "Living room"));
        start();
        ofAndroid(Map.of(TWO, "Console"));                          // renamed one and took the name off the other
        start();
        assertThat(android()).containsExactly(TWO, "Console");
    }

    @Test public void aStartThatEndedBeforeHomeForgotIsMadeGood() {
        ofHome(Map.of(ONE, "Soundbar", TWO, "Living room"));
        ofAndroid(Map.of(ONE, "Soundbar", TWO, "Living room"));     // the end came right after this
        start();
        assertThat(android()).containsExactly(ONE, "Soundbar", TWO, "Living room");
        assertThat(left()).isFalse();
    }

    @Test public void whatAndroidDoesNotTakeWaitsForTheNextStart() {
        ofHome(Map.of(TWO, "Living room"));
        InputNames.moveOnce(new ContextWrapper(app) {
            @Override public ContentResolver getContentResolver() { throw new SecurityException("no settings now"); }

            @Override public Context getApplicationContext() { return this; }
        }, app.prefs());
        assertThat(left()).isTrue();
        start();
        assertThat(android()).containsExactly(TWO, "Living room");
        assertThat(left()).isFalse();
    }

    @Test public void anEmptyListAndAnEmptyNameLeaveNothingBehind() {
        ofHome(Map.of(ONE, " "));
        start();
        assertThat(android()).isEmpty();
        assertThat(left()).isFalse();
    }
}
