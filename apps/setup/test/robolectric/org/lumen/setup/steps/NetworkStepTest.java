// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.setup.steps;

import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.content.res.Configuration;
import android.os.Looper;
import android.os.SystemClock;
import android.view.ViewGroup;

import java.io.File;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.setup.R;
import org.lumen.setup.SetupActivity;
import org.lumen.setup.net.WifiAttempt;
import org.lumen.setup.net.WifiUtil;
import org.lumen.testkit.AppTexts;
import org.lumen.testkit.Legible;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

/** Joining a network: what a late answer and a page that is built again may not change. */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 34, qualifiers = "en-w1920dp-h1080dp-mdpi", shadows = {NamedResources.class, NoVirtualDevices.class})
public final class NetworkStepTest {
    private Map<String, String> texts;
    private SetupActivity a;
    private NetworkStep step;

    @Before
    public void theNetworkStep() throws Exception {
        NamedResources.use(R.class);
        texts = AppTexts.shown("", new File(System.getProperty("shared.res")), new File(System.getProperty("setup.res")));
        NamedResources.texts(texts);
        a = Robolectric.buildActivity(SetupActivity.class).setup().get();
        idle(500);
        a.goTo(NetworkStep.ID);
        idle(600);
        step = (NetworkStep) a.current();
        step.join("Home", WifiUtil.SEC_PSK, "lumen-1234", false, -1);
    }

    private static void idle(long ms) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms)); }

    private List<String> shown() {
        return Legible.texts((ViewGroup) a.findViewById(android.R.id.content)).stream().map(v -> v.getText().toString()).collect(Collectors.toList());
    }

    /** the same network is tried again: the end of the first try is not the end of the second */
    @Test
    public void aLateAnswerEndsOnlyItsOwnTry() {
        WifiAttempt first = step.mJoin.now();
        step.mJoin.cancel("back");
        step.join("Home", WifiUtil.SEC_PSK, "lumen-1235", false, -1);
        step.mJoin.fail(first, "error:0", false);
        assertThat(step.mJoin.now()).isNotNull();
        step.mJoin.fail(step.mJoin.now(), "error:0", false);
        assertThat(step.mJoin.now()).isNull();
        assertThat(shown()).contains(texts.get("net_cant_connect"));
    }

    /** a network with a login: a new language builds the page anew, and the way to the login is still on it */
    @Test
    public void aNewLanguageKeepsTheWayToTheLogin() {
        step.mJoin.now().look(SystemClock.elapsedRealtime() + 1, true, false, true);
        Configuration c = new Configuration(a.getResources().getConfiguration());
        c.setLocale(Locale.FRENCH);
        RuntimeEnvironment.setQualifiers("fr-w1920dp-h1080dp-mdpi");
        a.onConfigurationChanged(c);
        idle(400);
        assertThat(shown()).containsAtLeast(texts.get("net_captive"), texts.get("net_captive_open"));
    }
}
