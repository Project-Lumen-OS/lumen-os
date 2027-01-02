// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import android.app.Application;
import android.content.ContextWrapper;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.menu.FeatureId;
import org.lumen.menu.FeatureKind;
import org.lumen.menu.MenuState;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.menu.ResultKind;
import org.lumen.menu.Trait;
import org.lumen.projector.R;
import org.lumen.testkit.NamedResources;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/** The settings that the app keeps itself: each has a rule for its row and keeps what it is given. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = NamedResources.class)
public final class ModuleRowsTest {
    /** Rows that need something this test's Android does not have: a hotspot, a screensaver, the image's service of the port,
     *  the voice assistant (MenuReadsTest), the home screen of the projector app (HomeRowsTest). */
    private static final Set<FeatureId> ELSEWHERE = EnumSet.of(FeatureId.NETWORK_HOTSPOT, FeatureId.SETTINGS_SCREENSAVER_SHOW, FeatureId.SIGNAL_REFRESH,
            FeatureId.SIGNAL_PIN, FeatureId.VOICE_LANGUAGE, FeatureId.VOICE_SPEAK, FeatureId.SETTINGS_LAUNCHER);

    private Application app;
    private ModuleScreens rows;

    @Before
    public void setUp() throws Exception {
        NamedResources.use(R.class);
        app = RuntimeEnvironment.getApplication();
        org.robolectric.shadows.ShadowSystemProperties.override(org.lumen.privacy.StatisticsConsent.APPS_PROP, app.getPackageName());
        TestProjector.profile(app, "\"picture.mode\": {\"options\": [\"standard\"]}");
        rows = new ModuleScreens(app, MenuController.profile(app));
    }

    private MenuState read() {
        MenuState.Builder b = MenuState.builder();
        rows.read(MenuState.builder().build(), b);
        return b.build();
    }

    /** What no adapter keeps and no other source of the app has its line here, else its row would be on no projector. */
    @Test
    public void everyRowWithoutAnOwnerElsewhereIsHere() {
        Set<FeatureId> own = EnumSet.noneOf(FeatureId.class);
        for (FeatureId f : FeatureId.values()) if (f.own() && !f.is(Trait.MODULE) && !InputPictures.ROWS.contains(f) && !HomeRows.ROWS.contains(f)) own.add(f);
        assertThat(rows.features()).isEqualTo(own);
    }

    /** The card of the wall colour stands over nothing once the menu is closed: it has to know the row that it came from. */
    @Test
    public void theCardOfTheWallColourGetsTheWayBackToItsRow() {
        Runnable row = () -> { };
        List<Runnable> given = new ArrayList<>();
        WallColorEntry.enter((c, back) -> given.add(back));
        try {
            assertThat(rows.open(FeatureId.KEYSTONE_WALL_COLOR, row)).isTrue();
            assertThat(given).containsExactly(row);
        } finally {
            WallColorEntry.enter(null);
        }
    }

    /** The row of the power-on sound had no rule once and was hidden on every model for a week. */
    @Test
    public void everySettingOfTheAppHasARowAndAValue() {
        MenuState now = read();
        int asked = 0;
        for (FeatureId f : FeatureId.with(Trait.OWN)) {
            boolean setting = f.kind == FeatureKind.TOGGLE || f.kind == FeatureKind.CHOICE || f.kind == FeatureKind.SLIDER;
            if (!setting || ELSEWHERE.contains(f) || InputPictures.ROWS.contains(f)) continue;
            assertWithMessage(f.id).that(rows.features()).contains(f);
            assertWithMessage(f.id).that(rows.available(f)).isTrue();
            assertWithMessage(f.id).that(now.get(f)).isNotNull();
            asked++;
        }
        assertThat(asked).isAtLeast(12);
    }

    /** A projector without a hotspot has the network page too, and it says which network that is, or that there is none. */
    @Test
    public void theConnectionIsReadWithoutAHotspot() {
        assertThat(rows.available(FeatureId.NETWORK_WIFI)).isTrue();
        assertThat(rows.available(FeatureId.NETWORK_HOTSPOT)).isFalse();
        assertThat(read().get(FeatureId.NETWORK_WIFI)).isNotEmpty();
    }

    /** The switch of the screensaver is a module's; without it, or with it on, the shared rows are open. */
    @Test
    public void aScreensaverThatIsOffCannotBeShownOrStarted() {
        for (String on : new String[] {null, "on", "off"}) {
            MenuState.Builder b = MenuState.builder();
            rows.read(MenuState.builder().put(FeatureId.SETTINGS_SCREENSAVER, on).build(), b);
            MenuState now = b.build();
            assertWithMessage("" + on).that(now.disabled(FeatureId.SETTINGS_SCREENSAVER_SHOW)).isEqualTo("off".equals(on));
            assertWithMessage("" + on).that(now.disabled(FeatureId.SETTINGS_SCREENSAVER_NOW)).isEqualTo("off".equals(on));
            assertWithMessage("" + on).that(now.disabled(FeatureId.SETTINGS_SCREENSAVER_DELAY)).isFalse();
        }
    }

    /** A model lists the times of its stock; one that was stored elsewhere is listed too, at its place. */
    @Test
    public void theTimesAreThoseOfTheModel() throws Exception {
        TestProjector.profile(app, "\"settings.screensaver_delay\": {\"options\": [\"m5\", \"m15\", \"m120\"], \"ordered\": true}");
        rows = new ModuleScreens(app, MenuController.profile(app));
        assertThat(set(FeatureId.SETTINGS_SCREENSAVER_DELAY, "m15")).isEqualTo(ResultKind.DONE);
        assertThat(read().options(FeatureId.SETTINGS_SCREENSAVER_DELAY)).containsExactly("m5", "m15", "m120").inOrder();
        assertThat(set(FeatureId.SETTINGS_SCREENSAVER_DELAY, "m20")).isEqualTo(ResultKind.DONE);
        assertThat(read().options(FeatureId.SETTINGS_SCREENSAVER_DELAY)).containsExactly("m5", "m15", "m20", "m120").inOrder();
        ValueText words = new ValueText(app, MenuController.profile(app));
        String[][] all = {{"never", app.getString(R.string.lumen_m_dream_never)}, {"m20", app.getString(R.string.lumen_m_dream_minutes, 20)},
                {"m120", app.getString(R.string.lumen_m_dream_hours, 2)}};
        for (String[] w : all) assertThat(words.option(FeatureId.SETTINGS_SCREENSAVER_DELAY, w[0], null).toString()).isEqualTo(w[1]);
    }

    private ResultKind set(FeatureId f, String value) {
        List<Result> got = new ArrayList<>();
        rows.set(f, value, got::add);
        return got.get(0).kind;
    }

    /** A choice of a released build: true already meant that the window may come, and without a choice it does not. */
    @Test
    public void theReminderOfTheRemoteIsOffUntilTheUserAsksForIt() {
        assertThat(read().get(FeatureId.SETTINGS_REMOTE_REMINDER)).isEqualTo("off");
        app.getSharedPreferences("lumen_remote", 0).edit().putBoolean("ask_reconnect", true).commit();
        assertThat(read().get(FeatureId.SETTINGS_REMOTE_REMINDER)).isEqualTo("on");
        assertThat(set(FeatureId.SETTINGS_REMOTE_REMINDER, "off")).isEqualTo(ResultKind.DONE);
        assertThat(app.getSharedPreferences("lumen_remote", 0).getBoolean("ask_reconnect", true)).isFalse();
    }

    /** One part of Android throws: the row that asks it has no value, and every other one has its own. */
    @Test
    public void aPartOfAndroidThatFailsCostsOnlyItsOwnRow() {
        MenuState all = read();
        rows = new ModuleScreens(new ContextWrapper(app) {
            @Override public Object getSystemService(String name) {
                if (AUDIO_SERVICE.equals(name)) throw new IllegalStateException("no sound now");
                return super.getSystemService(name);
            }
        }, MenuController.profile(app));
        MenuState now = read();
        assertThat(now.get(FeatureId.SOUND_VOLUME)).isNull();
        for (FeatureId f : rows.features()) if (f != FeatureId.SOUND_VOLUME) assertWithMessage(f.id).that(now.get(f)).isEqualTo(all.get(f));
        assertThat(set(FeatureId.SETTINGS_MENU_SIDE, "right")).isEqualTo(ResultKind.DONE);
    }

    @Test
    public void aSettingIsReadBackAfterTheWrite() {
        String[][] all = {{"theme", "dark"}, {"settings.menu_side", "right"}, {"settings.menu_density", "compact"}, {"settings.menu_arrows", "after_ok"}, {"settings.power_key", "sleep"},
                {"settings.gear_key", "picture"}, {"settings.anim_speed", "fast"}, {"settings.remote_reminder", "on"}, {"settings.no_contact", "on"},
                {"sound.key_tone", "off"}, {"settings.screensaver_delay", "m10"}, {"settings.colour_vision", "red_green"}, {"settings.stats", "on"},
                {"power.on_music", "off"}, {"sound.volume", "3"}};
        for (String[] c : all) {
            FeatureId f = FeatureId.of(c[0]);
            List<Result> got = new ArrayList<>();
            rows.set(f, c[1], got::add);
            assertWithMessage(c[0]).that(got.get(0).kind).isEqualTo(ResultKind.DONE);
            assertWithMessage(c[0]).that(got.get(0).now).isEqualTo(c[1]);
            assertWithMessage(c[0]).that(read().get(f)).isEqualTo(c[1]);
        }
        assertThat(set(FeatureId.SETTINGS_REMOTE_REMINDER, "perhaps")).isEqualTo(ResultKind.FAILED);
        assertThat(set(FeatureId.SETTINGS_MENU_SIDE, "above")).isEqualTo(ResultKind.FAILED);
        assertThat(set(FeatureId.THEME, "pink")).isEqualTo(ResultKind.FAILED);
        assertThat(set(FeatureId.SETTINGS_COLOUR_VISION, "sepia")).isEqualTo(ResultKind.FAILED);
        assertThat(set(FeatureId.PICTURE_MODE, "standard")).isEqualTo(ResultKind.FAILED);      // not one of its rows
        MenuState now = read();                                                                // and each still shows what holds
        for (String[] c : all) assertWithMessage(c[0]).that(now.get(FeatureId.of(c[0]))).isEqualTo(c[1]);
    }
}
