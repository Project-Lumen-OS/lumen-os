// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.store;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.os.Looper;
import android.view.View;
import android.widget.TextView;

import java.io.File;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.testkit.AppTexts;
import org.lumen.testkit.Legible;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.lumen.ui.LumenTheme;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

/** The day of the newest version as it is drawn, on the cards and on the page of a module: whole in every language and every month, also beside a name of two lines. */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 34, application = Application.class, qualifiers = "w1920dp-h1080dp-mdpi", shadows = {NamedResources.class, NoVirtualDevices.class})
public final class VersionDayTest {
    private static final String KEY = "a".repeat(64);
    private static final File TREE = new File(System.getProperty("lumen.root")), RES = new File(TREE, "apps/store/res");
    private static final File[] ALL = {new File(TREE, "apps/core/lumen-common-strings/res"), RES};

    private Released day;
    private final PassportView.Extras extras = new PassportView.Extras() {
        @Override public Bitmap art(Catalog.Art a) { return null; }

        @Override public boolean coreRows() { return false; }

        @Override public Released released(Access.Offer o) { return day; }
    };
    private Activity window;

    @Before public void open() throws Exception {
        NamedResources.use(R.class);
        Legible.inter(new File(TREE, "apps/core/lumen-ui/assets/fonts/InterVariable.ttf"));
        window = Robolectric.buildActivity(Activity.class).setup().get();
    }

    // ------------------------------------------------------------------ what is shown
    private static Released on(int year, int month, int day, boolean recent, boolean withYear) {
        return new Released(LocalDate.of(year, month, day).atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(), recent, withYear);
    }

    private static Locale locale(String language) { return language.isEmpty() ? Locale.US : Locale.forLanguageTag(language.replace("-r", "-")); }

    /** The Store in {@code language}. */
    private Context in(String language) throws Exception {
        NamedResources.texts(AppTexts.shown(language, ALL));
        Configuration c = new Configuration(window.getResources().getConfiguration());
        c.setLocale(locale(language));
        return window.createConfigurationContext(c);
    }

    /** Installed in its newest version, with an update, and not installed. The names take two lines. */
    private static List<Access.Offer> offers() throws Exception {
        List<String> modules = new ArrayList<>();
        for (String name : List.of("Multichannel audio from HDMI (beta)", "黒い画面で光をオフにする (beta)", "Turn off light on black frames")) {
            String id = "m" + modules.size();
            modules.add("{\"id\": \"" + id + "\", \"package\": \"org.lumen.module." + id + "\", \"kind\": \"module\", \"level\": \"optional\", \"name\": {\"en\": \"" + name
                    + "\"}, \"builds\": [{\"version_code\": 2, \"version_name\": \"2.0\", \"url\": \"https://store.invalid/" + id + ".apk\", \"sha256\": \"" + KEY
                    + "\", \"size\": 9, \"signer\": \"" + KEY + "\", \"models\": [\"*\"], \"min_os\": \"1.0.10\", \"min_os_code\": 1}]}");
        }
        List<Access.Offer> out = new ArrayList<>();
        for (Catalog.Module m : Catalog.parse("{\"format\": 4, \"serial\": 1, \"modules\": [" + String.join(", ", modules) + "]}", KEY).modules) {
            Access.Installed in = m.id.equals("m2") ? Access.ABSENT : new Access.Installed(true, m.id.equals("m0") ? 2 : 1, Set.of(KEY), false);
            out.add(Access.decide(m, new Access.Unit("g0111", 1, 1), in, KEY));
        }
        return out;
    }

    private void draw(View v) {
        window.setContentView(v);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1));
    }

    private static TextView with(View in, String text) {
        for (TextView t : FrontPageTest.all(in, TextView.class, new ArrayList<>())) if (t.getText().toString().equals(text)) return t;
        return null;
    }

    // ------------------------------------------------------------------ the tests
    @Test public void aCardHasRoomForItInEveryLanguage() throws Exception {
        List<Released> days = new ArrayList<>(List.of(on(2026, 12, 28, false, true)));
        for (int month = 1; month <= 12; month++) for (boolean recent : new boolean[] {true, false}) days.add(on(2026, month, 28, recent, false));
        Shelf shelf = Shelf.of(offers(), Map.of(), Map.of());
        for (String language : AppTexts.languages(RES, "strings.xml")) {
            Context c = in(language);
            ShowcaseView page = new ShowcaseView(c, LumenTheme.DARK, "en", extras, x -> { });
            for (Released d : days) {
                day = d;
                page.show(shelf, "");
                draw(page);
                List<CardView> cards = FrontPageTest.all(page, CardView.class, new ArrayList<>());
                assertThat(cards).hasSize(3);
                for (CardView v : cards) {
                    String says = Looks.dayShort(c, d), at = language + " \"" + says + "\"";
                    TextView t = with(v, says), name = (TextView) v.getChildAt(1);
                    assertWithMessage(at).that(t).isNotNull();
                    assertWithMessage(at).that(t.getLineCount()).isEqualTo(1);
                    assertWithMessage(at + " is cut: " + t.getLayout().getLineMax(0) + " of " + t.getWidth()).that(t.getLayout().getEllipsisCount(0)).isEqualTo(0);
                    assertWithMessage(at + ": lines of the name").that(name.getLineCount()).isEqualTo(2);
                    assertWithMessage(at + ": under the name").that(t.getTop()).isAtLeast(name.getBottom());
                    assertWithMessage(at + ": the state under it").that(v.getChildAt(v.getChildCount() - 1).getBottom()).isAtMost(v.getHeight() - v.getPaddingBottom());
                    assertWithMessage(at).that(v.getContentDescription().toString()).contains(", " + says + ", ");
                }
            }
        }
    }

    @Test public void aNewVersionIsMarked() throws Exception {
        Context c = in("");
        ShowcaseView page = new ShowcaseView(c, LumenTheme.DARK, "en", extras, x -> { });
        Shelf shelf = Shelf.of(offers(), Map.of(), Map.of());
        page.show(shelf, "");
        draw(page);
        CardView card = FrontPageTest.all(page, CardView.class, new ArrayList<>()).get(0);
        List<TextView> before = FrontPageTest.all(card, TextView.class, new ArrayList<>());
        assertThat(before).hasSize(3);                                                 // the tag, the name and the state: no place is held for a day that nobody knows
        int name = card.getChildAt(1).getTop();
        day = on(2026, 12, 28, true, false);
        page.show(shelf, "");
        draw(page);
        assertThat(FrontPageTest.all(page, CardView.class, new ArrayList<>()).get(0)).isSameInstanceAs(card);
        assertThat(card.getChildAt(1).getTop()).isEqualTo(name);                       // nothing moves when it comes
        assertThat(with(card, "New version · Dec 28").getCurrentTextColor()).isEqualTo(LumenTheme.DARK.accentOnBg);
        day = on(2026, 12, 1, false, false);
        page.show(shelf, "");
        assertThat(with(card, "Updated Dec 1").getCurrentTextColor()).isEqualTo(LumenTheme.DARK.text3);
        day = on(2026, 12, 1, false, true);
        page.show(shelf, "");
        assertThat(with(card, "Updated 12/1/2026")).isNotNull();
    }

    @Test public void thePageHasTheWholeDay() throws Exception {
        List<Access.Offer> offers = offers();
        for (String language : AppTexts.languages(RES, "strings.xml")) {
            Context c = in(language);
            for (Released d : List.of(on(2026, 9, 28, true, false), on(2026, 9, 28, false, true))) {
                day = d;
                for (Access.Offer o : offers) {
                    DetailView page = new DetailView(c, LumenTheme.DARK, "en", new Card(o, "1.0", null), extras, (a, now) -> { });
                    draw(page);
                    TextView t = with(page, Looks.day(c, d));
                    String at = language + " \"" + Looks.day(c, d) + "\"";
                    assertWithMessage(at).that(t).isNotNull();
                    assertWithMessage(at + " is cut").that(t.getLayout().getEllipsisCount(0)).isEqualTo(0);
                    assertWithMessage(at).that(t.getRight()).isAtMost(StoreStyle.CONTENT_W);
                }
            }
        }
        assertThat(Looks.day(in("ru"), on(2026, 12, 31, true, false))).isEqualTo("Обновлено 31 декабря");
        assertThat(Looks.day(in(""), on(2026, 12, 31, false, true))).isEqualTo("Updated December 31, 2026");
        assertThat(Looks.dayShort(in("ru"), on(2026, 12, 31, true, false))).startsWith("Новая версия · 31 дек");
        assertThat(Looks.dayShort(in("de"), on(2026, 12, 31, false, true))).isEqualTo("Aktualisiert am 31.12.2026");
    }
}
