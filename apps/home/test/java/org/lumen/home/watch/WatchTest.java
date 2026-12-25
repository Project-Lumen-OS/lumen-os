// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.watch;

import static com.google.common.truth.Truth.assertWithMessage;

import org.lumen.home.data.Card;
import org.lumen.home.model.HeroBind;
import org.lumen.home.search.Relevance;

import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

/**
 * The hero recommends only titles a user can watch now and opens them in the right app: the shipped "where to watch"
 * table, the release filter and order, the app choice (provider with the title, then Lampa, then other catalogue apps,
 * else Lumen search), the "Искать в" order, the region, the search results' relevance, the hero rebinding on a new
 * button text.
 */
public final class WatchTest {
    static final String TODAY = "2026-11-19";

    private static WatchApps shipped() throws java.io.IOException {
        return WatchApps.parse(Files.readString(Paths.get(System.getProperty("lumen.gsi"), "apps/home/assets", WatchApps.ASSET)));
    }

    // ------------------------------------------------------------------ the table

    @Test
    void table() throws java.io.IOException {
        WatchApps t = shipped();
        assertWithMessage("table: every app the owner named").that(t.rows().size() >= 21).isTrue();
        Set<String> seen = new HashSet<>();
        boolean unique = true;
        for (WatchApps.Row r : t.rows()) for (String p : r.pkgs) unique &= seen.add(p);
        assertWithMessage("table: a package belongs to one row").that(unique).isTrue();
        String[] named = { "top.rootu.lampa", "mobi.zona", "com.seena.app", "dkc.video.hdbox", "net.filmix.filmix",
                "com.falcofemoralis.hdrezkaapp", "com.yoku.marumovie", "com.vk.tv", "org.smarttube.stable",
                "com.google.android.youtube.tv", "ru.kinopoisk.tv", "ru.more.play", "ru.ivi.client", "ru.rt.video.app.tv",
                "ru.start.androidmobile", "gpm.tnt_premier", "ru.mts.mtstv", "com.megogo.application", "com.amdteka",
                "com.ctcmediagroup.videomore", "com.netflix.ninja" };
        for (String p : named) assertWithMessage("table has " + p).that(t.of(p)).isNotNull();
        WatchApps.Row lampa = t.of("top.rootu.lampa");
        if (lampa == null) return;
        assertWithMessage("Lampa: catalogue, opens by TMDB id")
                .that(lampa.kind == WatchApps.Kind.CATALOG && lampa.open == WatchApps.Open.TMDB).isTrue();
        WatchApps.Row firstCatalog = null;
        for (WatchApps.Row r : t.rows()) if (firstCatalog == null && r.kind == WatchApps.Kind.CATALOG) firstCatalog = r;
        assertWithMessage("Lampa leads the catalogue apps").that(firstCatalog == lampa).isTrue();
        assertWithMessage("Kinopoisk TMDB id").that(t.of("ru.kinopoisk.tv").tmdb).isEqualTo(Collections.singletonList(117));
        assertWithMessage("Okko TMDB id").that(t.of("ru.more.play").tmdb).isEqualTo(Collections.singletonList(115));
        assertWithMessage("ivi TMDB id").that(t.of("ru.ivi.client").tmdb).isEqualTo(Collections.singletonList(113));
        assertWithMessage("Netflix TMDB id").that(t.of("com.netflix.ninja").offers(8)).isTrue();
        assertWithMessage("Russian phrase").that(t.of("ru.kinopoisk.tv").inRu).isEqualTo("в Кинопоиске");
        for (WatchApps.Row r : t.rows()) {
            if (r.kind == WatchApps.Kind.PLATFORM) assertWithMessage("platform without provider ids: " + r).that(r.tmdb.isEmpty()).isTrue();
            if (r.open == WatchApps.Open.URL) assertWithMessage("url row: " + r).that(r.url.contains("{q}") && r.url.startsWith("https://")).isTrue();
        }
        assertWithMessage("SmartTube forks in one row").that(t.of("org.smarttube.beta") == t.of("com.liskovsoft.smarttubetv.beta")).isTrue();
        boolean threw = false;
        try {
            WatchApps.parse("x.y\tX\tв X\tcatalog\t-\n");
        } catch (RuntimeException e) {
            threw = true;
        }
        assertWithMessage("a short line is refused").that(threw).isTrue();
        threw = false;
        try {
            WatchApps.parse("x.y\tX\tв X\tcatalog\t-\turl:https://x/\n");
        } catch (RuntimeException e) {
            threw = true;
        }
        assertWithMessage("a url without {q} is refused").that(threw).isTrue();
    }

    // ------------------------------------------------------------------ release filter and order

    static Showcase.Item film(String date, String home, Integer... prov) {
        return new Showcase.Item(false, date, home, new ArrayList<>(Arrays.asList(prov)), prov.length > 0);
    }

    static Showcase.Item series(String date) {
        return new Showcase.Item(true, date, null, null, false);
    }

    static int tier(Showcase.Item it) {
        return Showcase.tier(it, TODAY, p -> p.contains(117));
    }

    @Test
    void release() {
        assertWithMessage("Мстители: Доктор Дум (Dec 16) is not released").that(Showcase.released("2026-12-16", TODAY)).isFalse();
        assertWithMessage("today and before are released").that(Showcase.released(TODAY, TODAY) && Showcase.released("2022-09-01", TODAY)).isTrue();
        assertWithMessage("no date: never")
                .that(!Showcase.released("", TODAY) && !Showcase.released(null, TODAY) && !Showcase.released("2026", TODAY)).isTrue();
        assertWithMessage("announced film dropped").that(tier(film("2026-12-16", null))).isEqualTo(Showcase.DROP);
        assertWithMessage("announced film dropped even with a provider").that(tier(film("2026-12-16", "", 117))).isEqualTo(Showcase.DROP);
        assertWithMessage("only in cinemas since yesterday: dropped").that(tier(film("2026-11-18", ""))).isEqualTo(Showcase.DROP);
        assertWithMessage("only in cinemas: dropped").that(tier(film("2026-11-03", ""))).isEqualTo(Showcase.DROP);
        assertWithMessage("digital release out: watchable").that(tier(film("2026-07-15", "2026-11-17"))).isEqualTo(Showcase.WATCHABLE);
        assertWithMessage("digital release next week: dropped").that(tier(film("2026-09-16", "2026-11-26"))).isEqualTo(Showcase.DROP);
        assertWithMessage("details failed: last").that(tier(film("2026-09-16", null))).isEqualTo(Showcase.UNKNOWN);
        assertWithMessage("a provider somewhere: watchable").that(tier(film("2026-01-10", "", 115))).isEqualTo(Showcase.WATCHABLE);
        assertWithMessage("in an installed app: first").that(tier(film("2026-01-10", "", 117))).isEqualTo(Showcase.IN_APP);
        assertWithMessage("aired series: watchable").that(tier(series("2022-09-01"))).isEqualTo(Showcase.WATCHABLE);
        assertWithMessage("announced series: dropped").that(tier(series("2027-01-01"))).isEqualTo(Showcase.DROP);
    }

    @Test
    void order() {
        List<String> names = Arrays.asList("doom", "rings", "kp", "unknown", "odyssey", "cinema");
        List<Showcase.Item> items = Arrays.asList(film("2026-12-16", null), series("2022-09-01"),
                film("2025-03-01", "", 117), film("2026-09-16", null), film("2026-07-15", "2026-11-17"),
                film("2026-11-18", ""));
        List<String> got = Showcase.order(names, n -> items.get(names.indexOf(n)), TODAY, p -> p.contains(117));
        assertWithMessage("order: installed app, watchable by popularity, unknown; never announced or cinema only")
                .that(got).isEqualTo(Arrays.asList("kp", "rings", "odyssey", "unknown"));
    }

    // ------------------------------------------------------------------ which app

    static final class Dev implements WatchPick.Device {
        final Set<String> installed = new HashSet<>(), broken = new HashSet<>();

        Dev(String... pkgs) {
            installed.addAll(Arrays.asList(pkgs));
        }

        @Override
        public String installed(WatchApps.Row r) {
            for (String p : r.pkgs) if (installed.contains(p)) return p;
            return null;
        }

        @Override
        public boolean opens(WatchApps.Row r, String pkg) {
            return !broken.contains(pkg);
        }
    }

    static String pick(WatchApps t, Dev d, Integer... prov) {
        WatchPick.Pick p = WatchPick.forTitle(t, Arrays.asList(prov), d);
        return p == null ? "search" : p.pkg;
    }

    @Test
    void pick() throws java.io.IOException {
        WatchApps t = shipped();
        Dev d = new Dev("top.rootu.lampa", "ru.kinopoisk.tv", "mobi.zona", "com.google.android.youtube.tv");
        assertWithMessage("the provider that has the title wins").that(pick(t, d, 117)).isEqualTo("ru.kinopoisk.tv");
        assertWithMessage("provider without the title: Lampa").that(pick(t, d, 115)).isEqualTo("top.rootu.lampa");
        assertWithMessage("no provider data (RU today): Lampa for every released title").that(pick(t, d)).isEqualTo("top.rootu.lampa");
        d.broken.add("ru.kinopoisk.tv");
        assertWithMessage("provider without a working intent: Lampa, never a dead end").that(pick(t, d, 117)).isEqualTo("top.rootu.lampa");
        Dev z = new Dev("mobi.zona", "com.google.android.youtube.tv");
        assertWithMessage("no Lampa: the next catalogue app").that(pick(t, z)).isEqualTo("mobi.zona");
        z.broken.add("mobi.zona");
        assertWithMessage("catalogue app without an intent: Найти (YouTube is never the hero's app)").that(pick(t, z)).isEqualTo("search");
        assertWithMessage("nothing installed: Найти").that(pick(t, new Dev())).isEqualTo("search");
        Dev beta = new Dev("dkc.video.beta_vbox");
        assertWithMessage("a second package of a row counts").that(pick(t, beta)).isEqualTo("dkc.video.beta_vbox");
        WatchApps l = WatchApps.parse("a.b\tA\tв A\tcatalog\t-\tlaunch\n");
        assertWithMessage("an app marked launch is never the hero's app").that(pick(l, new Dev("a.b"))).isEqualTo("search");
        assertWithMessage("Kinopoisk installed carries 117").that(WatchPick.inInstalledProvider(t, Arrays.asList(117), d)).isTrue();
        assertWithMessage("Okko is not installed").that(!WatchPick.inInstalledProvider(t, Arrays.asList(115), d)).isTrue();
        assertWithMessage("discover by the installed official apps")
                .that(WatchPick.installedProviderIds(t, d)).isEqualTo(Collections.singletonList(117));
        assertWithMessage("no official app: no discover").that(WatchPick.installedProviderIds(t, z)).isEqualTo(Collections.emptyList());
        canPlay(t);
    }

    /** The showcase shows TMDB titles only while an installed official or catalogue app can open one. */
    static void canPlay(WatchApps t) {
        assertWithMessage("no app at all: no films").that(!WatchPick.canPlay(t, new Dev())).isTrue();
        assertWithMessage("YouTube, SmartTube and VK only: no films (platforms never count)")
                .that(!WatchPick.canPlay(t, new Dev("com.google.android.youtube.tv", "org.smarttube.stable", "com.vk.tv"))).isTrue();
        assertWithMessage("apps outside the table: no films")
                .that(!WatchPick.canPlay(t, new Dev("com.android.vending", "com.spotify.tv.android"))).isTrue();
        assertWithMessage("Lampa installed: films").that(WatchPick.canPlay(t, new Dev("top.rootu.lampa"))).isTrue();
        assertWithMessage("Kinopoisk installed: films").that(WatchPick.canPlay(t, new Dev("ru.kinopoisk.tv"))).isTrue();
        assertWithMessage("a second package of a catalogue row: films")
                .that(WatchPick.canPlay(t, new Dev("dkc.video.beta_vbox", "com.vk.tv"))).isTrue();
        Dev broken = new Dev("top.rootu.lampa", "ru.kinopoisk.tv", "com.google.android.youtube.tv");
        broken.broken.add("top.rootu.lampa");
        broken.broken.add("ru.kinopoisk.tv");
        assertWithMessage("players whose intents do not resolve: no films").that(WatchPick.canPlay(t, broken)).isFalse();
        broken.broken.remove("ru.kinopoisk.tv");
        assertWithMessage("one working player is enough").that(WatchPick.canPlay(t, broken)).isTrue();
        WatchApps l = WatchApps.parse("a.b\tA\tв A\tcatalog\t-\tlaunch\nc.d\tC\tв C\tprovider\t9\tlaunch\n");
        assertWithMessage("apps that only launch: no films").that(!WatchPick.canPlay(l, new Dev("a.b", "c.d"))).isTrue();
        for (WatchApps.Row r : t.rows()) {
            Dev only = new Dev(r.pkgs.get(0));
            boolean plays = WatchPick.canPlay(t, only);
            if (r.kind == WatchApps.Kind.PLATFORM) assertWithMessage("platform alone shows no films: " + r).that(plays).isFalse();
            else assertWithMessage("a player alone shows films: " + r).that(plays).isTrue();
        }
    }

    @Test
    void searchOrder() throws java.io.IOException {
        WatchApps t = shipped();
        Dev d = new Dev("ru.kinopoisk.tv", "top.rootu.lampa", "com.google.android.youtube.tv", "org.smarttube.beta", "mobi.zona");
        List<String> got = WatchPick.searchOrder(t, d, Arrays.asList("com.android.vending", "ru.kinopoisk.tv", "com.spotify.tv.android"));
        assertWithMessage("Искать в: catalogue, services, platforms, others").that(got).isEqualTo(Arrays.asList("top.rootu.lampa", "mobi.zona", "ru.kinopoisk.tv", "com.google.android.youtube.tv",
                "org.smarttube.beta", "com.android.vending", "com.spotify.tv.android"));
    }

    @Test
    void region() {
        assertWithMessage("Moscow time on an English UI: RU").that(Region.of("Europe/Moscow", "US")).isEqualTo("RU");
        assertWithMessage("Vladivostok: RU").that(Region.of("Asia/Vladivostok", "")).isEqualTo("RU");
        assertWithMessage("Almaty: KZ").that(Region.of("Asia/Almaty", "RU")).isEqualTo("KZ");
        assertWithMessage("other zones: the locale's country").that(Region.of("Europe/Berlin", "de")).isEqualTo("DE");
        assertWithMessage("nothing known: RU").that(Region.of("UTC", "")).isEqualTo("RU");
        assertWithMessage("null: RU").that(Region.of(null, null)).isEqualTo("RU");
    }

    // ------------------------------------------------------------------ search results

    @Test
    void relevance() {
        String q = "Мстители: Доктор Дум";
        assertWithMessage("exact title").that(Relevance.score(q, "Мстители: Доктор Дум")).isEqualTo(Relevance.EXACT);
        assertWithMessage("title with year").that(Relevance.score(q, "Мстители: Доктор Дум (2026)")).isEqualTo(Relevance.PREFIX);
        assertWithMessage("one word of three: dropped").that(Relevance.score(q, "Доктор Хаус")).isEqualTo(0);
        assertWithMessage("the medical series: dropped").that(Relevance.score(q, "Доктор")).isEqualTo(0);
        assertWithMessage("Доктор Рихтер: dropped").that(Relevance.score(q, "Доктор Рихтер")).isEqualTo(0);
        assertWithMessage("another Avengers: dropped").that(Relevance.score(q, "Мстители: Финал")).isEqualTo(0);
        assertWithMessage("two of three words as a phrase: kept").that(Relevance.score(q, "Доктор Дум") > 0).isTrue();
        assertWithMessage("single word exact").that(Relevance.score("Кухня", "Кухня")).isEqualTo(Relevance.EXACT);
        assertWithMessage("single word prefix").that(Relevance.score("Кухня", "Кухня в Париже")).isEqualTo(Relevance.PREFIX);
        assertWithMessage("single word inside").that(Relevance.score("Кухня", "Шеф. Кухня")).isEqualTo(Relevance.PHRASE);
        assertWithMessage("ё = е").that(Relevance.score("Ёлки", "Елки")).isEqualTo(Relevance.EXACT);
        assertWithMessage("all words, other order: kept").that(Relevance.score("Хаус доктор", "Доктор Хаус") > 0).isTrue();
        assertWithMessage("half the words: dropped").that(Relevance.score("Доктор Хаус", "Доктор Живаго")).isEqualTo(0);
        List<String> r = Relevance.rank(Arrays.asList("Доктор Хаус", "Мстители: Доктор Дум (2026)", "Доктор",
                "Мстители: Доктор Дум", "Доктор Рихтер"), s -> s, q);
        assertWithMessage("rank: exact first, weak matches gone")
                .that(r).isEqualTo(Arrays.asList("Мстители: Доктор Дум", "Мстители: Доктор Дум (2026)"));
    }

    // ------------------------------------------------------------------ hero rebinding

    @Test
    void heroBind() {
        int[] binds = { 0 };
        HeroBind<String> h = new HeroBind<>(new HeroBind.Target<String>() {
            @Override
            public void item(Card k, boolean buttons, int page, int pages) {
            }

            @Override
            public void feature(Card k, int page, int pages) {
                binds[0]++;
            }

            @Override
            public void badge(String b, boolean slot) {
            }

            @Override
            public void loadBadge(String pkg) {
            }
        });
        Card k = new Card(Card.FEATURE, "tmdb:tv:84773", "Властелин колец: Кольца Власти");
        k.watchLabel = "Найти";
        assertWithMessage("same showcase card: bound once").that(h.feature(k, 0, 3) && !h.feature(k, 0, 3)).isTrue();
        k.watchLabel = "Смотреть в Lampa";
        assertWithMessage("a new watch button (Lampa installed) rebinds the hero").that(h.feature(k, 0, 3) && binds[0] == 2).isTrue();
    }
}
