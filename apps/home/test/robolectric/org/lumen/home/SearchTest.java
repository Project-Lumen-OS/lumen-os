// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.robolectric.Shadows.shadowOf;

import android.app.SearchManager;
import android.content.Intent;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.home.data.Card;
import org.lumen.home.search.SearchActivity;
import org.lumen.home.ui.RowView;
import org.lumen.home.watch.WatchLaunch;
import org.lumen.parental.Parental;
import org.lumen.parental.PinActivity;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.util.ReflectionHelpers;

/** The search stays behind the other apps when it is left, and comes back with the next press of the mic: by then an app may be new, or child mode has begun. */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = App.class, qualifiers = "w1920dp-h1080dp-mdpi", shadows = {NamedResources.class, NoVirtualDevices.class, HomeOnScreen.Clicks.class})
public final class SearchTest {
    private static final Intent APPS = new Intent().putExtra(SearchManager.QUERY, "App");
    private HomeOnScreen home;
    private ActivityController<SearchActivity> search;

    @Before public void aProjector() throws Exception {
        home = new HomeOnScreen();
        home.apps(2);
        search = Robolectric.buildActivity(SearchActivity.class, APPS);
        search.get().setTheme(android.R.style.Theme_Material_NoActionBar_Fullscreen);
        search.setup();
        home.pass(1_000);
    }

    @After public void close() {
        search.pause().stop().destroy();
        home.close();
    }

    /** The titles of the first row of results, which has the apps. */
    private List<String> apps() {
        List<RowView> rows = ReflectionHelpers.getField(ReflectionHelpers.getField(search.get(), "mResults"), "rows");
        List<String> out = new ArrayList<>();
        if (!rows.isEmpty()) rows.get(0).tiles().forEach(t -> out.add(String.valueOf(t.getContentDescription())));
        return out;
    }

    private void leaveAndSearchAgain(Runnable meanwhile) {
        search.pause().stop();
        meanwhile.run();
        search.restart().newIntent(APPS).resume();
        home.pass(1_000);
    }

    private void childMode(String... allowed) {
        Parental.change(home.app, s -> {
            s.setPin("UDLR");
            s.lockOn = s.childMode = true;
            s.allowed.clear();
            return s.allowed.addAll(List.of(allowed)) || allowed.length == 0;
        });
    }

    @Test public void itFindsWhatIsInstalledNow() {
        assertThat(apps()).containsExactly("App 01", "App 02");
        leaveAndSearchAgain(() -> home.install(HomeOnScreen.APP + "03", "App 03", false));
        assertThat(apps()).containsExactly("App 01", "App 02", "App 03");
        leaveAndSearchAgain(() -> childMode(HomeOnScreen.APP + "02"));
        assertThat(apps()).containsExactly("App 02");
    }

    /** Lumen Speech hears Russian and English: nobody else is sent to the Store for it. */
    @Test public void theMicWithoutARecogniserNamesOnlyWhatHelps() {
        Locale system = Locale.getDefault();
        Intent mic = new Intent().setClassName(home.app, "org.lumen.home.search.VoiceSearchAlias");
        try {
            for (String language : new String[] {"ru", "en", "de", "nl"}) {
                Locale.setDefault(Locale.forLanguageTag(language));
                search.newIntent(mic);
                TextView status = ReflectionHelpers.getField(search.get(), "mStatus");
                assertWithMessage(language).that(status.getText().toString()).isEqualTo(language.equals("ru") || language.equals("en") ? "voice_get" : "voice_none");
            }
        } finally {
            Locale.setDefault(system);
        }
    }

    /** "Watch" on a film is a start of an app like any other. */
    @Test public void aFilmAsksForThePasswordToo() throws Exception {
        home.films(1);
        Card film = new Card(Card.FEATURE, "tmdb:movie:1", "Film 1");
        film.watchPkg = HomeOnScreen.KINO;
        while (shadowOf(home.app).getNextStartedActivity() != null) { }
        WatchLaunch.open(search.get(), film);
        assertThat(shadowOf(home.app).getNextStartedActivity().getComponent().getPackageName()).isEqualTo(HomeOnScreen.KINO);
        childMode();
        WatchLaunch.open(search.get(), film);
        assertThat(shadowOf(home.app).getNextStartedActivity().getComponent().getClassName()).isEqualTo(PinActivity.class.getName());
        assertThat(shadowOf(home.app).getNextStartedActivity()).isNull();
    }
}
