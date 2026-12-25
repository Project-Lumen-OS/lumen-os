// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.model;

import static com.google.common.truth.Truth.assertWithMessage;

import org.lumen.home.data.Card;
import org.lumen.home.data.HomeData;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.lumen.ui.FocusRing;
import org.lumen.ui.Grid;

/**
 * Host tests of Home's pure rules: rows (Витрина: 1, 2, 3 and many Continue items), Continue texts, one item per
 * series, app order, the D-pad map, which element shows the focus and the accent ring (exactly one, through leaving
 * and returning),
 * greeting, the Витрина's layout, the art rule, the hero binding.
 */
public final class HomeModelTest {
    static final ContinueText.Words RU = new ContinueText.Words() {
        public String seasonEpisode(String s, String e) { return "Сезон " + s + ", серия " + e; }
        public String episode(String e) { return "Серия " + e; }
        public String leftMin(int m) { return "Осталось " + m + " мин"; }
        public String leftHour(int h) { return "Осталось " + h + " ч"; }
        public String leftHourMin(int h, int m) { return "Осталось " + h + " ч " + m + " мин"; }
        public String nextEpisode() { return "Следующая серия"; }
        public String newEpisode() { return "Новая серия"; }
    };

    @Test
    void continueText() {
        assertWithMessage("full line").that(ContinueText.seasonLine("1", "3", "Ламиго", "Каминандес", RU)).isEqualTo("Сезон 1, серия 3 · Ламиго");
        assertWithMessage("no episode title").that(ContinueText.seasonLine("1", "3", "", "Каминандес", RU)).isEqualTo("Сезон 1, серия 3");
        assertWithMessage("title not repeated").that(ContinueText.seasonLine("1", "3", "Каминандес", "Каминандес", RU)).isEqualTo("Сезон 1, серия 3");
        assertWithMessage("episode only").that(ContinueText.seasonLine(null, "7", "Пилот", "X", RU)).isEqualTo("Серия 7 · Пилот");
        assertWithMessage("no numbers: no line").that(ContinueText.seasonLine(null, null, "Пилот", "X", RU)).isEqualTo("");
        assertWithMessage("season without episode: no line").that(ContinueText.seasonLine("2", "", "", "X", RU)).isEqualTo("");
        long min = 60_000L;
        assertWithMessage("14 min left").that(ContinueText.leftLine(0, 100 * min, 86 * min, RU)).isEqualTo("Осталось 14 мин");
        assertWithMessage("rounded up").that(ContinueText.leftLine(0, 100 * min, 86 * min + 1, RU)).isEqualTo("Осталось 14 мин");
        assertWithMessage("half a minute more rounds up")
                .that(ContinueText.leftLine(0, 100 * min, 86 * min - 30_000, RU)).isEqualTo("Осталось 15 мин");
        assertWithMessage("over an hour").that(ContinueText.leftLine(0, 120 * min, 48 * min, RU)).isEqualTo("Осталось 1 ч 12 мин");
        assertWithMessage("whole hour").that(ContinueText.leftLine(0, 120 * min, 60 * min, RU)).isEqualTo("Осталось 1 ч");
        assertWithMessage("seconds left show 1 min").that(ContinueText.leftLine(0, 100 * min, 100 * min - 1000, RU)).isEqualTo("Осталось 1 мин");
        assertWithMessage("next").that(ContinueText.leftLine(ContinueText.WN_NEXT, 100 * min, 10 * min, RU)).isEqualTo("Следующая серия");
        assertWithMessage("new").that(ContinueText.leftLine(ContinueText.WN_NEW, 0, 0, RU)).isEqualTo("Новая серия");
        assertWithMessage("not started").that(ContinueText.leftLine(0, 0, 0, RU)).isEqualTo("");
        assertWithMessage("position 0").that(ContinueText.leftLine(0, 100 * min, 0, RU)).isEqualTo("");
        assertWithMessage("next has no bar").that(ContinueText.showsProgress(ContinueText.WN_NEXT, 100, 50)).isFalse();
        assertWithMessage("started has a bar").that(ContinueText.showsProgress(0, 100, 50)).isTrue();
        assertWithMessage("finished has no bar").that(ContinueText.showsProgress(0, 100, 100)).isFalse();
        assertWithMessage("permille").that(ContinueText.permille(1000, 250)).isEqualTo(250);
        assertWithMessage("permille none").that(ContinueText.permille(1000, 0)).isEqualTo(-1);
        assertWithMessage("tag new").that(ContinueText.tag(ContinueText.WN_NEW, RU)).isEqualTo("Новая серия");
        assertWithMessage("no tag").that(ContinueText.tag(0, RU)).isEqualTo("");
        assertWithMessage("episode text kept")
                .that(ContinueText.description("Эпизод о ламах.", true, "Ламиго", "Сериал о ламах.")).isEqualTo("Эпизод о ламах.");
        assertWithMessage("series synopsis on an episode hidden")
                .that(ContinueText.description("Сериал о ламах.", true, "Ламиго", "сериал  о ламах.")).isEqualTo("");
        assertWithMessage("film keeps its text").that(ContinueText.description("Фильм.", false, "", "Фильм.")).isEqualTo("Фильм.");
        assertWithMessage("blank").that(ContinueText.description("  ", true, "Ламиго", "")).isEqualTo("");
        // Lumen Play, a test unit: S2E22 with no episode title and the show's overview as its text
        assertWithMessage("episode without its own title: the show's synopsis is not shown")
                .that(ContinueText.description("Сюжет сериала сосредоточен вокруг четырех молодых американок", true, "", "")).isEqualTo("");
        assertWithMessage("a film without episode title keeps its text")
                .that(ContinueText.description("Сюжет фильма.", false, "", "")).isEqualTo("Сюжет фильма.");
        assertWithMessage("cut at word").that(ContinueText.cutAtWord("Голодный лама Коро и пингвин", 16)).isEqualTo("Голодный лама…");
        assertWithMessage("fits").that(ContinueText.cutAtWord("short", 50)).isEqualTo("short");
        assertWithMessage("trailing comma dropped").that(ContinueText.cutAtWord("one, two three", 5)).isEqualTo("one…");
        assertWithMessage("cut before the word in the way").that(ContinueText.cutAtWord("one, two three", 9)).isEqualTo("one, two…");
    }

    static Card wn(String id, String pkg, String title, boolean episodic, long engaged) {
        Card k = new Card(Card.PROGRAM, id, title);
        k.pkg = pkg;
        k.episodic = episodic;
        k.engaged = engaged;
        return k;
    }

    @Test
    void continueRules() {
        List<Card> in = Arrays.asList(
                wn("wn:1", "kp", "Сериал", true, 10), wn("wn:2", "kp", "Сериал", true, 30), wn("wn:3", "kp", "СЕРИАЛ!", true, 20),
                wn("wn:4", "kp", "Фильм", false, 25), wn("wn:5", "kp", "Фильм", false, 5), wn("wn:6", "yt", "Сериал", true, 1));
        List<Card> out = ContinueRules.pick(in, 12);
        ArrayList<String> ids = new ArrayList<>();
        for (Card k : out) ids.add(k.id);
        assertWithMessage("one per series, newest first, films apart").that(ids).isEqualTo(Arrays.asList("wn:2", "wn:4", "wn:5", "wn:6"));
        ArrayList<Card> many = new ArrayList<>();
        for (int i = 0; i < 30; i++) many.add(wn("wn:m" + i, "p", "Film " + i, false, i));
        assertWithMessage("at most 12").that(ContinueRules.pick(many, ContinueRules.MAX).size()).isEqualTo(12);
        assertWithMessage("empty").that(ContinueRules.pick(Collections.emptyList(), 12).size()).isEqualTo(0);
        assertWithMessage("norm").that(ContinueRules.norm("Ёлки, 2!")).isEqualTo("елки2");
    }

    @Test
    void rowPlan() {
        // a test unit: one Lumen Play item, no TMDB, six apps, HDMI 1 and 2
        RowPlan p = RowPlan.of(0, 1, 6);
        assertWithMessage("owner: not calm").that(p.calm).isFalse();
        assertWithMessage("owner: the item is the hero").that(p.heroContinue).isEqualTo(1);
        assertWithMessage("owner: dock, then the bottom line").that(p.rows).isEqualTo(Arrays.asList(RowKind.APPS, RowKind.INPUTS));
        assertWithMessage("owner: Продолжить / Подробнее on the shelf").that(p.heroButtons() && !p.continueRow()).isTrue();
        p = RowPlan.of(0, 2, 6);
        assertWithMessage("two items: two hero pages").that(p.heroContinue).isEqualTo(2);
        assertWithMessage("two items: no lone card row").that(p.rows).isEqualTo(Arrays.asList(RowKind.APPS, RowKind.INPUTS));
        p = RowPlan.of(5, 3, 8);
        assertWithMessage("3 items: the Continue row first").that(p.rows).isEqualTo(Arrays.asList(RowKind.CONTINUE, RowKind.APPS, RowKind.INPUTS));
        assertWithMessage("3 items: none in the hero").that(p.heroContinue).isEqualTo(0);
        assertWithMessage("3 items: a row, no hero buttons").that(p.continueRow() && !p.heroButtons()).isTrue();
        p = RowPlan.of(0, 12, 40);
        assertWithMessage("many items, many apps: still 3 rows").that(p.rows).isEqualTo(Arrays.asList(RowKind.CONTINUE, RowKind.APPS, RowKind.INPUTS));
        p = RowPlan.of(5, 0, 8);
        assertWithMessage("TMDB showcase alone is not calm").that(p.calm).isFalse();
        assertWithMessage("no continue row without items").that(p.rows).isEqualTo(Arrays.asList(RowKind.APPS, RowKind.INPUTS));
        p = RowPlan.of(0, 0, 8);
        assertWithMessage("nothing to watch, no showcase: calm").that(p.calm).isTrue();
        assertWithMessage("calm: no hero buttons").that(p.heroButtons()).isFalse();
        assertWithMessage("calm rows").that(p.rows).isEqualTo(Arrays.asList(RowKind.APPS, RowKind.INPUTS));
        assertWithMessage("no empty dock, the bottom line stays").that(RowPlan.of(3, 0, 0).rows).isEqualTo(Arrays.asList(RowKind.INPUTS));
    }

    static AppOrder.App app(String pkg, String label) {
        return new AppOrder.App(pkg, label);
    }

    @Test
    void appOrder() {
        List<AppOrder.App> apps = Arrays.asList(app("b", "Бета"), app("a", "Альфа"), app("yt", "YouTube"), app("kp", "Кинопоиск"),
                app("sys", "Служебное"), app("h", "Скрытое"));
        Set<String> hidden = new HashSet<>(Arrays.asList("h"));
        Set<String> defHidden = new HashSet<>(Arrays.asList("sys"));
        List<AppOrder.App> o = AppOrder.order(apps, Arrays.asList("b/.Main", "gone/.Main"), hidden, new HashSet<>(), defHidden,
                Arrays.asList("yt", "kp"), new Locale("ru"));
        ArrayList<String> pk = new ArrayList<>();
        for (AppOrder.App x : o) pk.add(x.pkg);
        assertWithMessage("user order, then first apps, then by label, hidden out").that(pk).isEqualTo(Arrays.asList("b", "yt", "kp", "a"));
        Set<String> unhidden = new HashSet<>(Arrays.asList("sys"));
        o = AppOrder.order(apps, Collections.emptyList(), hidden, unhidden, defHidden, Collections.emptyList(), new Locale("ru"));
        assertWithMessage("shown again by the user").that(o.size()).isEqualTo(5);
        assertWithMessage("hidden list").that(AppOrder.hiddenOnes(apps, hidden, new HashSet<>(), defHidden, new Locale("ru")).size()).isEqualTo(2);
        assertWithMessage("move right").that(AppOrder.move(Arrays.asList("a", "b", "c", "d"), 0, 2)).isEqualTo(Arrays.asList("b", "c", "a", "d"));
        assertWithMessage("move to front").that(AppOrder.move(Arrays.asList("a", "b", "c", "d"), 3, 0)).isEqualTo(Arrays.asList("d", "a", "b", "c"));
        assertWithMessage("clamped").that(AppOrder.move(Arrays.asList("a", "b"), 1, 9)).isEqualTo(Arrays.asList("a", "b"));
        defaultHidden();
    }

    static final String INCY = "llc.itdev.incy", MAIN = INCY + "/llc.itdev.incy.MainActivity",
            ALIAS = INCY + "/llc.itdev.incy.MainActivityDefault";

    static AppPick.Activity act(String component, boolean leanback) {
        return new AppPick.Activity(AppPick.pkgOf(component), component, leanback);
    }

    /** PackageManager's launch intents as a map: package -> leanback component, main component. */
    static AppPick.Launch sys(String... pkgLeanbackMain) {
        java.util.Map<String, String[]> m = new java.util.HashMap<>();
        for (int i = 0; i < pkgLeanbackMain.length; i += 3) {
            m.put(pkgLeanbackMain[i], new String[] {pkgLeanbackMain[i + 1], pkgLeanbackMain[i + 2]});
        }
        return new AppPick.Launch() {
            public String leanback(String pkg) { return m.containsKey(pkg) ? m.get(pkg)[0] : null; }
            public String main(String pkg) { return m.containsKey(pkg) ? m.get(pkg)[1] : null; }
        };
    }

    static List<String> comps(List<AppPick.Activity> l) {
        ArrayList<String> out = new ArrayList<>();
        for (AppPick.Activity a : l) out.add(a.component + (a.leanback ? "" : " phone"));
        return out;
    }

    /** One entry per package (INCY VPN: two MAIN + LEANBACK_LAUNCHER activities showed two tiles on a test Z9X). */
    @Test
    void appPick() {
        List<AppPick.Activity> both = Arrays.asList(act("yt/yt.Main", true), act(MAIN, true), act(ALIAS, true),
                act("phone/phone.Main", false));
        List<AppPick.Activity> o = AppPick.onePerPackage(both, sys(INCY, ALIAS, ALIAS, "yt", "yt/yt.Main", null));
        assertWithMessage("two leanback activities in one package: one entry, on the system's leanback launch activity")
                .that(comps(o)).isEqualTo(Arrays.asList("yt/yt.Main", ALIAS, "phone/phone.Main phone"));
        o = AppPick.onePerPackage(both, sys());
        assertWithMessage("no launch intent: the first resolved")
                .that(comps(o)).isEqualTo(Arrays.asList("yt/yt.Main", MAIN, "phone/phone.Main phone"));
        o = AppPick.onePerPackage(Arrays.asList(act(MAIN, true), act(ALIAS, true)), sys(INCY, null, ALIAS));
        assertWithMessage("no leanback launch intent: the main launch intent").that(comps(o)).isEqualTo(Arrays.asList(ALIAS));
        o = AppPick.onePerPackage(Arrays.asList(act("p/p.A", false)), sys("p", null, "p/p.Info"));
        assertWithMessage("the system's choice wins even when it is not in the list").that(comps(o)).isEqualTo(Arrays.asList("p/p.Info phone"));
        // the app switches its icon: the alias is disabled, the other activity enabled (and back)
        List<String> keep = Arrays.asList("yt", INCY);
        for (String on : new String[] {MAIN, ALIAS, MAIN}) {
            o = AppPick.onePerPackage(Arrays.asList(act("yt/yt.Main", true), act(on, true)), sys(INCY, on, on));
            assertWithMessage("icon switch to " + on + ": still one entry, the enabled one").that(comps(o)).isEqualTo(Arrays.asList("yt/yt.Main", on));
            ArrayList<AppOrder.App> apps = new ArrayList<>();
            for (AppPick.Activity a : o) apps.add(new AppOrder.App(a.pkg, a.pkg));
            ArrayList<String> pk = new ArrayList<>();
            for (AppOrder.App a : AppOrder.order(apps, Arrays.asList(INCY, "yt"), new HashSet<>(), new HashSet<>(),
                    new HashSet<>(), Collections.emptyList(), Locale.ROOT)) pk.add(a.pkg);
            assertWithMessage("icon switch to " + on + ": the user's order holds").that(pk).isEqualTo(Arrays.asList(INCY, "yt"));
            assertWithMessage("icon switch: hidden stays hidden").that(AppOrder.order(apps, Collections.emptyList(), new HashSet<>(Arrays.asList(INCY)), new HashSet<>(),
                    new HashSet<>(), Collections.emptyList(), Locale.ROOT).size() == 1).isTrue();
        }
        // stored keys of Home before this change: flattened components
        List<String> old = Arrays.asList("a/a.X", MAIN, "b/b.Y", ALIAS, "c");
        assertWithMessage("component keys are found").that(AppPick.oldKeys(old) && !AppPick.oldKeys(Arrays.asList("a", INCY))).isTrue();
        assertWithMessage("migrated order: every app keeps its first place").that(AppPick.order(old)).isEqualTo(Arrays.asList("a", INCY, "b", "c"));
        assertWithMessage("migration runs once, a second pass changes nothing").that(AppPick.order(AppPick.order(old))).isEqualTo(AppPick.order(old));
        List<AppPick.Activity> now = Arrays.asList(act(MAIN, true), act(ALIAS, true), act("v/v.Main", true));
        assertWithMessage("one of two duplicate tiles hidden: the app stays, once")
                .that(AppPick.hidden(new HashSet<>(Arrays.asList(MAIN)), now)).isEqualTo(new HashSet<String>());
        assertWithMessage("every tile of the app hidden: the app is hidden")
                .that(AppPick.hidden(new HashSet<>(Arrays.asList(MAIN, ALIAS)), now)).isEqualTo(new HashSet<>(Arrays.asList(INCY)));
        assertWithMessage("single tile, uninstalled app and package keys")
                .that(AppPick.hidden(new HashSet<>(Arrays.asList("v/v.Main", "gone/gone.Main", "pkg")), now)).isEqualTo(new HashSet<>(Arrays.asList("v", "gone", "pkg")));
        assertWithMessage("shown again: by package")
                .that(AppPick.shown(new HashSet<>(Arrays.asList("s/s.A", "t")))).isEqualTo(new HashSet<>(Arrays.asList("s", "t")));
        ArrayList<String> pk = new ArrayList<>();
        for (AppOrder.App a : AppOrder.order(Arrays.asList(app("b", "B"), app(INCY, "INCY")), Arrays.asList(ALIAS, "b/b.Y"),
                new HashSet<>(), new HashSet<>(), new HashSet<>(), Collections.emptyList(), Locale.ROOT)) pk.add(a.pkg);
        assertWithMessage("an order not yet migrated still places each app").that(pk).isEqualTo(Arrays.asList(INCY, "b"));
    }

    /** The real default list (2026-11-19): Google's Android TV Remote Service tile is off Home, the user decides. */
    static void defaultHidden() {
        Set<String> d = AppOrder.DEFAULT_HIDDEN, none = new HashSet<>();
        String remote = "com.google.android.tv.remote.service";
        for (String p : new String[] {remote, "org.lumen.home", "org.lumen.setup", "org.lumen.updater",
                "org.lumen.projector", "org.lumen.x50.projector",
                "com.google.android.tungsten.setupwraith", "com.google.android.katniss", "com.google.android.gms",
                "com.google.android.gsf", "com.google.android.backdrop"}) {
            assertWithMessage("hidden by default: " + p).that(d.contains(p)).isTrue();
        }
        for (String p : new String[] {"com.android.vending", "com.google.android.youtube.tv", "ru.kinopoisk.tv",
                "com.xgimiru.player", "top.rootu.lampa"}) {
            assertWithMessage("a user app stays on Home: " + p).that(d.contains(p)).isFalse();
        }
        List<AppOrder.App> apps = Arrays.asList(app(remote, "Android TV Remote Service"), app("com.android.vending", "Google Play"),
                app("com.google.android.youtube.tv", "YouTube"));
        List<AppOrder.App> o = AppOrder.order(apps, Collections.emptyList(), none, none, d, Collections.emptyList(), new Locale("ru"));
        assertWithMessage("no remote service tile by default")
                .that(o.size() == 2 && !o.get(0).pkg.equals(remote) && !o.get(1).pkg.equals(remote)).isTrue();
        assertWithMessage("the remote service is in Hidden apps to show again")
                .that(AppOrder.hiddenOnes(apps, none, none, d, new Locale("ru")).size()).isEqualTo(1);
        o = AppOrder.order(apps, Collections.emptyList(), none, new HashSet<>(Arrays.asList(remote)), d,
                Collections.emptyList(), new Locale("ru"));
        assertWithMessage("shown again by the user: the tile comes back and stays").that(o.size()).isEqualTo(3);
        o = AppOrder.order(apps, Collections.emptyList(), new HashSet<>(Arrays.asList("com.android.vending")), none, d,
                Collections.emptyList(), new Locale("ru"));
        assertWithMessage("the user's own hidden apps stay hidden").that(o.size()).isEqualTo(1);
        boolean ro;
        try {
            d.add("x");
            ro = false;
        } catch (UnsupportedOperationException e) {
            ro = true;
        }
        assertWithMessage("the default list cannot be changed at run time").that(ro).isTrue();
    }

    static FocusMap.Row cards(int n) { return new FocusMap.Row(n, 248, 40); }

    static FocusMap.Row dock(int n) { return new FocusMap.Row(n, 248, 40); }

    static FocusMap.Row bottom(int inputs) { return new FocusMap.Row(Vitrina.bottomCenters(inputs, Math.min(inputs, 2))); }

    /**
     * The update chip in the corner (2026-11-30): what it says for each updater state, once per version, and the
     * header of the D-pad map (UP from the hero reaches it only while it shows, DOWN and BACK leave it).
     */
    @Test
    void updateChip() {
        assertWithMessage("an offer").that(UpdateOffer.of("available", "1.2", "").toString()).isEqualTo("offer:1.2");
        assertWithMessage("downloaded: still an offer to install").that(UpdateOffer.of("downloaded", "1.2", "").toString()).isEqualTo("offer:1.2");
        assertWithMessage("paused download: an offer").that(UpdateOffer.of("paused", "1.2", "").toString()).isEqualTo("offer:1.2");
        assertWithMessage("downloading").that(UpdateOffer.of("downloading", "1.2", "").toString()).isEqualTo("busy:1.2");
        assertWithMessage("installing").that(UpdateOffer.of("installing", "1.2", "").toString()).isEqualTo("busy:1.2");
        assertWithMessage("installed, waits for the restart").that(UpdateOffer.of("ready", "1.2", "").toString()).isEqualTo("restart:1.2");
        for (String st : new String[] { "idle", "checking", "error", "", "reboot_required" }) {
            assertWithMessage("no chip while " + st).that(UpdateOffer.of(st, "1.2", "").shown()).isFalse();
        }
        assertWithMessage("no chip without the updater (null state)").that(UpdateOffer.of(null, "1.2", "").shown()).isFalse();
        assertWithMessage("no chip without a version").that(UpdateOffer.of("available", "", "").shown()).isFalse();
        assertWithMessage("no chip with a null version").that(UpdateOffer.of("available", null, "").shown()).isFalse();
        assertWithMessage("no chip without a version, also with a hidden one").that(UpdateOffer.of("available", "", "1.1").shown()).isFalse();
        assertWithMessage("the hidden version stays hidden").that(UpdateOffer.of("available", "1.2", "1.2").shown()).isFalse();
        assertWithMessage("hidden: also its restart").that(UpdateOffer.of("ready", "1.2", "1.2").shown()).isFalse();
        assertWithMessage("the next version shows again").that(UpdateOffer.of("available", "1.3", "1.2").shown()).isTrue();
        assertWithMessage("trimmed version").that(UpdateOffer.of("available", " 1.2 ", "").same(UpdateOffer.of("available", "1.2", ""))).isTrue();
        assertWithMessage("a new kind repaints").that(!UpdateOffer.of("available", "1.2", "").same(UpdateOffer.of("ready", "1.2", ""))).isTrue();
        assertWithMessage("a new version repaints")
                .that(!UpdateOffer.of("available", "1.2", "").same(UpdateOffer.of("available", "1.3", ""))).isTrue();

        FocusMap f = new FocusMap();
        f.setLayout(2, new FocusMap.Row[] { dock(6), bottom(2) });
        f.home();
        assertWithMessage("no chip: UP from the hero does nothing").that(f.move(FocusMap.UP)).isEqualTo(FocusMap.NONE);
        f.setHeader(true);
        assertWithMessage("the chip never takes the focus by itself").that(f.headerFocused()).isFalse();
        assertWithMessage("chip shown: UP from the hero reaches it").that(f.move(FocusMap.UP)).isEqualTo(FocusMap.MOVED);
        assertWithMessage("only the chip shows the focus").that(f.headerFocused() && f.heroFocus() == -1).isTrue();
        for (int r = 0; r < f.rows(); r++) for (int i = 0; i < 6; i++) assertWithMessage("no row item focused").that(f.itemFocused(r, i)).isFalse();
        assertWithMessage("nothing above the chip").that(f.move(FocusMap.UP)).isEqualTo(FocusMap.NONE);
        assertWithMessage("LEFT on the chip does nothing").that(f.move(FocusMap.LEFT)).isEqualTo(FocusMap.NONE);
        assertWithMessage("RIGHT on the chip does nothing").that(f.move(FocusMap.RIGHT)).isEqualTo(FocusMap.NONE);
        assertWithMessage("DOWN leaves the chip").that(f.move(FocusMap.DOWN)).isEqualTo(FocusMap.MOVED);
        assertWithMessage("DOWN lands on the first hero button").that(f.zone == FocusMap.HERO && f.heroBtn == 0).isTrue();
        f.move(FocusMap.RIGHT);
        f.move(FocusMap.UP);
        assertWithMessage("BACK leaves the chip").that(f.move(FocusMap.BACK)).isEqualTo(FocusMap.MOVED);
        assertWithMessage("BACK lands on the first hero button").that(f.zone == FocusMap.HERO && f.heroBtn == 0).isTrue();
        f.move(FocusMap.UP);
        f.setHeader(false);
        assertWithMessage("the chip goes (installed, hidden): the focus goes to the hero")
                .that(!f.headerFocused() && f.zone == FocusMap.HERO).isTrue();
        f.page = FocusMap.H_APPS;
        f.setHeader(true);
        f.zone = FocusMap.HEADER;
        assertWithMessage("the Apps page never shows the chip's focus").that(f.headerFocused()).isFalse();
        f.page = FocusMap.H_HOME;
        // 3+ Continue items or Minimal: no hero buttons, UP from the first row reaches the chip
        f = new FocusMap();
        f.setLayout(0, new FocusMap.Row[] { cards(5), dock(6), bottom(2) });
        f.home();
        assertWithMessage("no hero buttons, no chip: UP from the first row does nothing").that(f.move(FocusMap.UP)).isEqualTo(FocusMap.NONE);
        f.setHeader(true);
        f.move(FocusMap.RIGHT);
        assertWithMessage("no hero buttons: UP from the first row reaches the chip").that(f.move(FocusMap.UP)).isEqualTo(FocusMap.MOVED);
        assertWithMessage("on the chip").that(f.headerFocused()).isTrue();
        f.move(FocusMap.DOWN);
        assertWithMessage("DOWN goes back to the item it came from").that(f.zone == FocusMap.ROWS && f.row == 0 && f.item(0) == 1).isTrue();
        f.focusItem(1, 3);
        assertWithMessage("UP from the second row goes to the first row, not the chip").that(f.move(FocusMap.UP)).isEqualTo(FocusMap.MOVED);
        assertWithMessage("still in the rows").that(f.zone == FocusMap.ROWS && f.row == 0).isTrue();
        f.move(FocusMap.UP);
        f.setLayout(0, new FocusMap.Row[] { dock(6) });
        assertWithMessage("a new layout keeps the focus on the shown chip").that(f.headerFocused()).isTrue();
        f.setHeader(false);
        f.setLayout(0, new FocusMap.Row[] { dock(6) });
        assertWithMessage("chip gone: the first row").that(f.zone == FocusMap.ROWS && f.row == 0).isTrue();
        f.zone = FocusMap.HEADER;   // a focus put back from before (the chip gone meanwhile)
        f.setLayout(0, new FocusMap.Row[] { dock(6) });
        assertWithMessage("a new layout never keeps the focus on a chip that is gone").that(!f.headerFocused() && f.zone == FocusMap.ROWS).isTrue();
    }

    @Test
    void focusMap() {
        // the maintainer's page: hero buttons, dock of 6, the bottom line (2 chips, All apps, Settings)
        FocusMap f = new FocusMap();
        f.setLayout(2, new FocusMap.Row[] { dock(6), bottom(2) });
        f.home();
        assertWithMessage("home lands on the hero").that(f.zone).isEqualTo(FocusMap.HERO);
        assertWithMessage("on Продолжить").that(f.heroBtn).isEqualTo(0);
        assertWithMessage("no header: UP from the hero does nothing").that(f.move(FocusMap.UP)).isEqualTo(FocusMap.NONE);
        assertWithMessage("LEFT on the first button pages the hero").that(f.move(FocusMap.LEFT)).isEqualTo(FocusMap.HERO_PREV);
        assertWithMessage("to Подробнее").that(f.move(FocusMap.RIGHT)).isEqualTo(FocusMap.MOVED);
        assertWithMessage("RIGHT on the last button pages the hero").that(f.move(FocusMap.RIGHT)).isEqualTo(FocusMap.HERO_NEXT);
        assertWithMessage("BACK on the hero does nothing").that(f.move(FocusMap.BACK)).isEqualTo(FocusMap.NONE);
        f.move(FocusMap.DOWN);
        assertWithMessage("DOWN into the dock, first app").that(f.zone == FocusMap.ROWS && f.row == 0 && f.item(0) == 0).isTrue();
        assertWithMessage("LEFT on the first app does nothing").that(f.move(FocusMap.LEFT)).isEqualTo(FocusMap.NONE);
        for (int i = 0; i < 5; i++) f.move(FocusMap.RIGHT);
        assertWithMessage("last app").that(f.item(0)).isEqualTo(5);
        assertWithMessage("6 apps never slide").that(f.first(0)).isEqualTo(0);
        assertWithMessage("RIGHT on the last app does nothing, no jump").that(f.move(FocusMap.RIGHT)).isEqualTo(FocusMap.NONE);
        f.move(FocusMap.DOWN);
        // app 5 centre 116 + 5 * 288 + 124 = 1680: the nearest of the bottom line is Customize Home (1636 + 36 = 1672)
        assertWithMessage("bottom line").that(f.row).isEqualTo(1);
        assertWithMessage("app 5 lands on Customize Home").that(f.item(1)).isEqualTo(2 + Vitrina.ROUND_LAYOUT);
        f.move(FocusMap.RIGHT);
        assertWithMessage("then Settings").that(f.item(1)).isEqualTo(2 + Vitrina.ROUND_SETTINGS);
        f.move(FocusMap.LEFT);
        f.move(FocusMap.LEFT);
        assertWithMessage("All apps left of it").that(f.item(1)).isEqualTo(2 + Vitrina.ROUND_APPS);
        assertWithMessage("nothing under the bottom line").that(f.move(FocusMap.DOWN)).isEqualTo(FocusMap.NONE);
        f.focusItem(1, 0);
        f.move(FocusMap.UP);
        assertWithMessage("HDMI 1 (centre 312) goes up to the first app (240)").that(f.item(0)).isEqualTo(0);
        f.focusItem(1, 1);
        f.move(FocusMap.UP);
        assertWithMessage("HDMI 2 (centre 744) goes up to the third app (816)").that(f.item(0)).isEqualTo(2);
        assertWithMessage("BACK from a row").that(f.move(FocusMap.BACK)).isEqualTo(FocusMap.MOVED);
        assertWithMessage("BACK goes to the hero in one press").that(f.zone == FocusMap.HERO && f.heroBtn == 0).isTrue();
        // many apps: the dock slides with one app of look ahead
        f.setLayout(2, new FocusMap.Row[] { dock(14), bottom(2) });
        f.focusItem(0, 0);
        for (int i = 0; i < 4; i++) f.move(FocusMap.RIGHT);
        assertWithMessage("app 4 of 14: no slide yet").that(f.first(0)).isEqualTo(0);
        f.move(FocusMap.RIGHT);
        assertWithMessage("app 5: the dock slides one, app 6 peeks").that(f.first(0)).isEqualTo(1);
        for (int i = 0; i < 20; i++) f.move(FocusMap.RIGHT);
        assertWithMessage("last of 14").that(f.item(0)).isEqualTo(13);
        assertWithMessage("the end stays filled").that(f.first(0)).isEqualTo(8);
        f.move(FocusMap.LEFT);
        assertWithMessage("LEFT inside the view does not slide").that(f.first(0)).isEqualTo(8);
        // 3+ Continue items: no hero buttons, a Continue row first
        FocusMap c = new FocusMap();
        c.setLayout(0, new FocusMap.Row[] { cards(4), dock(6), bottom(2) });
        c.home();
        assertWithMessage("Continue row: home on the first card").that(c.zone == FocusMap.ROWS && c.row == 0 && c.item(0) == 0).isTrue();
        assertWithMessage("Continue row: UP does nothing").that(c.move(FocusMap.UP)).isEqualTo(FocusMap.NONE);
        c.move(FocusMap.RIGHT);
        c.move(FocusMap.RIGHT);
        c.move(FocusMap.DOWN);
        assertWithMessage("to the dock").that(c.row).isEqualTo(1);
        assertWithMessage("card 2 over app 2").that(c.item(1)).isEqualTo(2);
        assertWithMessage("the row keeps its card (the shelf keeps showing it)").that(c.item(0)).isEqualTo(2);
        assertWithMessage("BACK without hero buttons").that(c.move(FocusMap.BACK)).isEqualTo(FocusMap.MOVED);
        assertWithMessage("BACK to the first card").that(c.row == 0 && c.item(0) == 0).isTrue();
        assertWithMessage("BACK at the start does nothing").that(c.move(FocusMap.BACK)).isEqualTo(FocusMap.NONE);
        // calm screen: no hero
        FocusMap q = new FocusMap();
        q.setLayout(0, new FocusMap.Row[] { dock(8), bottom(3) });
        q.home();
        assertWithMessage("calm: home on the first app").that(q.zone == FocusMap.ROWS && q.row == 0 && q.item(0) == 0).isTrue();
        // content changes under the focus
        f.focusItem(1, 3);
        f.setLayout(2, new FocusMap.Row[] { dock(3) });
        assertWithMessage("focus clamped when rows go away").that(f.row == 0 && f.item(0) <= 2).isTrue();
        f.setLayout(0, new FocusMap.Row[0]);
        assertWithMessage("nothing left: the zone falls back").that(f.zone).isEqualTo(FocusMap.HERO);
        assertWithMessage("and keys do nothing").that(f.move(FocusMap.DOWN)).isEqualTo(FocusMap.NONE);
        entryAndDelete();
    }

    /**
     * Owner, Z9X 1.1.0-beta2: every way into Home put the focus on the hero (Watch on ...), RIGHT paged the hero; it
     * starts on the first app of the apps row. Delete of a Continue card hands the focus to its neighbour in the row.
     */
    static void entryAndDelete() {
        FocusMap h = new FocusMap();
        h.setLayout(2, new FocusMap.Row[] { dock(6), bottom(2) });
        h.focusItem(0, 4);
        h.home(0);
        assertWithMessage("entry with hero buttons: on the first app")
                .that(h.zone == FocusMap.ROWS && h.row == 0 && h.item(0) == 0 && h.first(0) == 0).isTrue();
        FocusMap c = new FocusMap();
        c.setLayout(0, new FocusMap.Row[] { cards(4), dock(6), bottom(2) });
        c.home(1);
        assertWithMessage("entry with a Continue row: on the first app, not the first card")
                .that(c.zone == FocusMap.ROWS && c.row == 1 && c.item(1) == 0).isTrue();
        c.home(-1);
        assertWithMessage("entry without an apps row: as before").that(c.zone == FocusMap.ROWS && c.row == 0 && c.item(0) == 0).isTrue();
        FocusMap e = new FocusMap();
        e.setLayout(2, new FocusMap.Row[] { dock(0), bottom(2) });
        e.home(0);
        assertWithMessage("an empty apps row: the old landing").that(e.zone).isEqualTo(FocusMap.HERO);
        // Delete in the Continue row: the next card takes the place, after the last one the previous card
        c.focusItem(0, 1);
        c.removeItem(0, 1, cards(3));
        assertWithMessage("delete card 2 of 4: the focus on the next card (now card 2)").that(c.row == 0 && c.item(0) == 1).isTrue();
        c.focusItem(0, 2);
        c.removeItem(0, 2, cards(2));
        assertWithMessage("delete the last card: the focus on the previous card").that(c.row == 0 && c.item(0) == 1).isTrue();
        c.focusItem(0, 1);
        c.removeItem(0, 0, cards(1));
        assertWithMessage("a card left of the focus goes: the focus stays on its card").that(c.item(0)).isEqualTo(0);
        // the data of a delete in place
        HomeData d = new HomeData();
        for (int i = 0; i < 3; i++) {
            Card k = new Card();
            k.id = "wn:" + i;
            k.title = "t" + i;
            d.cont.add(k);
        }
        d.dock.add(new Card());
        d.plan = RowPlan.of(0, 3, 1);
        assertWithMessage("three cards: planned, card 2 there").that(d.planned() && d.hasContinue("wn:1")).isTrue();
        HomeData g = d.withoutContinue("wn:1");
        assertWithMessage("without card 2: a copy, the others keep their order")
                .that(d.cont.size() == 3 && g.cont.size() == 2 && !g.hasContinue("wn:1") && g.cont.get(1).id.equals("wn:2")).isTrue();
        assertWithMessage("the row stays as shown until Home is entered again")
                .that(g.plan == d.plan && g.plan.continueRow() && !g.planned()).isTrue();
        HomeData p = g.replanned();
        assertWithMessage("entered again: two cards go to the hero").that(p.planned() && !p.plan.continueRow() && p.cont.size() == 2).isTrue();
    }

    /** The maintainer's screen: hero buttons, a dock of 6, the bottom line (2 chips, All apps, Settings), 6 tiles on Apps. */
    static final int[] SIZES = { 6, 2 + Vitrina.ROUNDS };
    static final int GRID = 6;

    /** How many elements show the focus when the activity paints them all from the map (HomeActivity.applyFocus). */
    static int lit(FocusMap f, int gridIndex) {
        int n = 0;
        for (int b = 0; b < 2; b++) if (f.heroFocus() == b) n++;
        for (int r = 0; r < SIZES.length; r++) for (int i = 0; i < SIZES[r]; i++) if (f.itemFocused(r, i)) n++;
        for (int i = 0; i < GRID; i++) if (f.gridFocused(i, gridIndex)) n++;
        return n;
    }

    /**
     * Elements wearing the focus ring at rest (FocusRing.alpha with the full focus value, as TileView and ShelfView call
     * it); -1 when any ring sits on an element that is not the focused one, or the focused one lacks it.
     */
    static int rings(FocusMap f, int gridIndex) {
        ArrayList<Boolean> focused = new ArrayList<>();
        for (int b = 0; b < 2; b++) focused.add(f.heroFocus() == b);
        for (int r = 0; r < SIZES.length; r++) for (int i = 0; i < SIZES[r]; i++) focused.add(f.itemFocused(r, i));
        for (int i = 0; i < GRID; i++) focused.add(f.gridFocused(i, gridIndex));
        int n = 0;
        for (boolean on : focused) {
            boolean ring = FocusRing.alpha(on, 1f) > 0f;
            if (ring != on) return -1;
            if (ring) n++;
        }
        return n;
    }

    static final int ALL_APPS = 2 + Vitrina.ROUND_APPS, LAYOUT = 2 + Vitrina.ROUND_LAYOUT, GEAR = 2 + Vitrina.ROUND_SETTINGS;

    @Test
    void focusPaint() {
        FocusMap f = new FocusMap();
        f.setLayout(2, new FocusMap.Row[] { dock(6), bottom(2) });
        f.home();
        assertWithMessage("paint: Продолжить alone").that(lit(f, 0) == 1 && f.heroFocus() == 0).isTrue();
        f.move(FocusMap.RIGHT);
        assertWithMessage("paint: Подробнее alone").that(lit(f, 0) == 1 && f.heroFocus() == 1).isTrue();
        f.move(FocusMap.DOWN);
        assertWithMessage("paint: the dock, no hero button").that(lit(f, 0) == 1 && f.heroFocus() == -1 && f.itemFocused(0, 0)).isTrue();
        f.move(FocusMap.DOWN);
        assertWithMessage("paint: HDMI 1 chip alone").that(lit(f, 0) == 1 && f.itemFocused(1, 0)).isTrue();
        assertWithMessage("ring: on the HDMI 1 chip only").that(rings(f, 0)).isEqualTo(1);
        f.move(FocusMap.RIGHT);
        assertWithMessage("paint: HDMI 2 chip, HDMI 1 off").that(lit(f, 0) == 1 && f.itemFocused(1, 1) && !f.itemFocused(1, 0)).isTrue();
        f.move(FocusMap.RIGHT);
        assertWithMessage("paint: All apps alone").that(lit(f, 0) == 1 && f.itemFocused(1, ALL_APPS)).isTrue();
        assertWithMessage("ring: on All apps only").that(rings(f, 0)).isEqualTo(1);
        // OK on All apps: the Apps page (HomeActivity.setPage), only its first tile
        f.page = FocusMap.H_APPS;
        assertWithMessage("paint: Apps page, All apps off").that(lit(f, 0) == 1 && f.gridFocused(0, 0) && !f.itemFocused(1, ALL_APPS)).isTrue();
        assertWithMessage("paint: Apps page tile 3").that(lit(f, 3) == 1 && f.gridFocused(3, 3)).isTrue();
        assertWithMessage("ring: Apps page tile 3 only, not All apps").that(rings(f, 3)).isEqualTo(1);
        // BACK (HomeActivity.backFromApps): Home, the focus on All apps
        f.page = FocusMap.H_HOME;
        f.focusItem(1, ALL_APPS);
        assertWithMessage("paint: back on All apps alone").that(lit(f, 3) == 1 && f.itemFocused(1, ALL_APPS) && !f.gridFocused(3, 3)).isTrue();
        f.move(FocusMap.RIGHT);
        assertWithMessage("paint: Customize Home, All apps off")
                .that(lit(f, 3) == 1 && f.itemFocused(1, LAYOUT) && !f.itemFocused(1, ALL_APPS)).isTrue();
        f.move(FocusMap.RIGHT);
        assertWithMessage("paint: the gear, Customize Home off").that(lit(f, 3) == 1 && f.itemFocused(1, GEAR) && !f.itemFocused(1, LAYOUT)).isTrue();
        assertWithMessage("ring: on the gear only").that(rings(f, 3)).isEqualTo(1);
        // leaving and returning (onPause / onResume repaint) and a theme change change nothing in the map
        FocusMap before = f;
        assertWithMessage("paint: after onResume the gear alone").that(lit(before, 3) == 1 && before.itemFocused(1, GEAR)).isTrue();
        // a data reload with the same rows keeps the gear
        f.setLayout(2, new FocusMap.Row[] { dock(6), bottom(2) });
        assertWithMessage("paint: after a reload the gear alone").that(lit(f, 3) == 1 && f.itemFocused(1, GEAR)).isTrue();
        // HOME from the Apps page (HomeActivity.handleIntent): the first hero button alone
        f.page = FocusMap.H_APPS;
        f.home();
        assertWithMessage("paint: HOME from Apps, Продолжить alone").that(lit(f, 3) == 1 && f.heroFocus() == 0).isTrue();
        assertWithMessage("ring: on Продолжить only").that(rings(f, 3)).isEqualTo(1);
        // a reload that takes the hero buttons away (3 Continue items) moves the focus into the rows, still one
        f.setLayout(0, new FocusMap.Row[] { dock(6), bottom(2) });
        assertWithMessage("paint: hero buttons gone, one row item").that(lit(f, 3) == 1 && f.heroFocus() == -1).isTrue();
        // every key in every zone keeps exactly one lit
        FocusMap w = new FocusMap();
        w.setLayout(2, new FocusMap.Row[] { dock(6), bottom(2) });
        w.home();
        int[] keys = { FocusMap.DOWN, FocusMap.RIGHT, FocusMap.RIGHT, FocusMap.DOWN, FocusMap.RIGHT, FocusMap.RIGHT,
                FocusMap.RIGHT, FocusMap.UP, FocusMap.LEFT, FocusMap.BACK, FocusMap.RIGHT, FocusMap.LEFT, FocusMap.DOWN,
                FocusMap.DOWN, FocusMap.LEFT, FocusMap.UP, FocusMap.UP, FocusMap.UP };
        boolean one = true;
        for (int k : keys) {
            w.move(k);
            one &= lit(w, 0) == 1 && rings(w, 0) == 1;
        }
        assertWithMessage("paint: exactly one lit and one ring after every key of a walk over all zones").that(one).isTrue();
        // mid move: the element that lost the focus drops its ring at once, the new one fades in, never two rings
        assertWithMessage("ring: one ring during a focus move").that(FocusRing.alpha(false, 0.6f) == 0f && FocusRing.alpha(true, 0.4f) == 0.4f
                && FocusRing.alpha(true, 0f) == 0f && FocusRing.alpha(true, 1.2f) == 1f).isTrue();
        // the ring keeps 3 px on screen over the 1.06 focus scale, the 3 px gap stays clear
        float px = 1f, s = 1.06f, rw = FocusRing.width(3, px, s), out = FocusRing.outset(3, 3, px, s);
        assertWithMessage("ring: 3 px wide, 3 px gap on screen")
                .that(Math.abs(rw * s - 3f) < 1e-4 && Math.abs((out - rw / 2f) * s - 3f) < 1e-4).isTrue();
    }

    // ------------------------------------------------------------------ startup (home-startup)

    /**
     * A weather (or TMDB) server that never answers must not delay the screen's data: the network lane hangs, the data
     * lane publishes at once, a second fetch of the same kind is not stacked behind the hanging one.
     */
    @Test
    void lanes() {
        Lanes l = Lanes.plain();
        java.util.concurrent.CountDownLatch never = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch weatherIn = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.atomic.AtomicInteger weatherRuns = new java.util.concurrent.atomic.AtomicInteger();
        Runnable hangingWeather = () -> {
            weatherRuns.incrementAndGet();
            weatherIn.countDown();
            try {
                never.await();
            } catch (InterruptedException ignored) {
            }
        };
        assertWithMessage("lanes: the weather fetch is queued").that(l.once(Lanes.NET, "weather", hangingWeather)).isTrue();
        try {
            assertWithMessage("lanes: the weather fetch runs (and hangs)").that(weatherIn.await(2, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
        } catch (InterruptedException e) {
            throw new AssertionError("lanes: interrupted");
        }
        assertWithMessage("lanes: a second weather fetch is not stacked behind the hanging one")
                .that(l.once(Lanes.NET, "weather", hangingWeather)).isFalse();
        assertWithMessage("lanes: the hanging fetch counts as busy").that(l.busy(Lanes.NET, "weather")).isTrue();
        l.once(Lanes.NET, "trending", () -> { });
        java.util.concurrent.atomic.AtomicReference<HomeData> published = new java.util.concurrent.atomic.AtomicReference<>();
        java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
        long t0 = System.nanoTime();
        l.post(Lanes.LOAD, () -> {
            HomeData d = new HomeData();
            d.apps.add(new Card(Card.APP, "a/b", "App"));
            d.plan = RowPlan.of(0, 0, 1);
            published.set(d);
            done.countDown();
        });
        boolean in = false;
        try {
            in = done.await(1, java.util.concurrent.TimeUnit.SECONDS);
        } catch (InterruptedException ignored) {
        }
        long ms = (System.nanoTime() - t0) / 1_000_000;
        assertWithMessage("lanes: the screen's data is published while the weather server hangs (" + ms + " ms)")
                .that(in && published.get() != null && published.get().apps.size() == 1).isTrue();
        assertWithMessage("lanes: published within 500 ms while the weather hangs, took " + ms).that(ms < 500).isTrue();
        assertWithMessage("lanes: the weather fetch ran once, got " + weatherRuns.get()).that(weatherRuns.get()).isEqualTo(1);
        never.countDown();
        for (int i = 0; i < 100 && l.busy(Lanes.NET, "weather"); i++) {
            try {
                Thread.sleep(10);
            } catch (InterruptedException ignored) {
            }
        }
        assertWithMessage("lanes: the key is free again once the fetch ended").that(l.busy(Lanes.NET, "weather")).isFalse();
        assertWithMessage("lanes: a new weather fetch is queued after the old one ended").that(l.once(Lanes.NET, "weather", () -> { })).isTrue();
    }

    /** Every Card field set to something not default, so a field the codec forgets fails here. */
    static Card fullCard(int salt) {
        Card k = new Card();
        int i = 0;
        for (java.lang.reflect.Field f : Card.class.getDeclaredFields()) {
            int m = f.getModifiers();
            if (java.lang.reflect.Modifier.isStatic(m) || java.lang.reflect.Modifier.isFinal(m)) continue;
            i++;
            try {
                Class<?> t = f.getType();
                if (t == int.class) f.setInt(k, 1000 * salt + i);
                else if (t == long.class) f.setLong(k, 1_000_000L * salt + i);
                else if (t == boolean.class) f.setBoolean(k, ((salt + i) & 1) == 0);
                else if (t == String.class) f.set(k, "v" + salt + "_" + i + "_\u0451");
                else throw new AssertionError("snapshot: Card field of an unknown type " + f.getName());
            } catch (IllegalAccessException e) {
                throw new AssertionError("snapshot: " + e);
            }
        }
        return k;
    }

    static String dump(Card k) {
        StringBuilder sb = new StringBuilder();
        for (java.lang.reflect.Field f : Card.class.getDeclaredFields()) {
            int m = f.getModifiers();
            if (java.lang.reflect.Modifier.isStatic(m) || java.lang.reflect.Modifier.isFinal(m)) continue;
            try {
                sb.append(f.getName()).append('=').append(f.get(k)).append(';');
            } catch (IllegalAccessException e) {
                sb.append("?");
            }
        }
        return sb.toString();
    }

    static HomeData fullData() {
        HomeData d = new HomeData();
        int s = 1;
        for (int i = 0; i < 6; i++) d.apps.add(fullCard(s++));
        d.hidden.add(fullCard(s++));
        d.cont.add(fullCard(s++));
        for (int i = 0; i < 3; i++) d.hero.add(fullCard(s++));
        d.inputs.add(fullCard(s++));
        d.inputs.add(fullCard(s++));
        Card nulls = new Card(Card.TILE, "miracast", "Mirror");
        nulls.image = null;
        nulls.intent = null;
        d.inputs.add(nulls);
        d.online = true;
        d.dock.addAll(d.apps);                               // no folders: the top level is the apps (HomeLoader.dock)
        d.plan = RowPlan.of(d.hero.size(), d.cont.size(), d.dock.size());
        return d;
    }

    @Test
    void snapshot() {
        HomeData d = fullData();
        byte[] b = HomeSnapshot.encode(d, 42L, "ru-RU");
        HomeData r = HomeSnapshot.decode(b, 42L, "ru-RU");
        assertWithMessage("snapshot: reads back").that(r).isNotNull();
        if (r == null) return;
        List<List<Card>> a = Arrays.asList(d.apps, d.dock, d.hidden, d.cont, d.hero, d.inputs);
        List<List<Card>> z = Arrays.asList(r.apps, r.dock, r.hidden, r.cont, r.hero, r.inputs);
        for (int i = 0; i < a.size(); i++) {
            assertWithMessage("snapshot: list " + i + " size").that(z.get(i).size()).isEqualTo(a.get(i).size());
            for (int j = 0; j < Math.min(a.get(i).size(), z.get(i).size()); j++) {
                assertWithMessage("snapshot: list " + i + " card " + j + " every field").that(dump(z.get(i).get(j))).isEqualTo(dump(a.get(i).get(j)));
            }
        }
        assertWithMessage("snapshot: online").that(r.online).isTrue();
        assertWithMessage("snapshot: the plan is the loader's plan").that(r.plan != null && r.plan.rows.equals(d.plan.rows) && r.plan.calm == d.plan.calm
                && r.plan.heroContinue == d.plan.heroContinue).isTrue();
        assertWithMessage("snapshot: the data read back is the same as shown").that(HomeSnapshot.same(d, r)).isTrue();
        assertWithMessage("snapshot: another APK build is not used (resource ids)").that(HomeSnapshot.decode(b, 43L, "ru-RU")).isNull();
        assertWithMessage("snapshot: another locale is not used").that(HomeSnapshot.decode(b, 42L, "en-US")).isNull();
        assertWithMessage("snapshot: a cut file is not used").that(HomeSnapshot.decode(Arrays.copyOf(b, b.length - 3), 42L, "ru-RU")).isNull();
        byte[] more = Arrays.copyOf(b, b.length + 1);
        assertWithMessage("snapshot: trailing bytes are not used").that(HomeSnapshot.decode(more, 42L, "ru-RU")).isNull();
        byte[] junk = b.clone();
        junk[0] ^= 0x55;
        assertWithMessage("snapshot: a foreign file is not used").that(HomeSnapshot.decode(junk, 42L, "ru-RU")).isNull();
        assertWithMessage("snapshot: empty or none")
                .that(HomeSnapshot.decode(new byte[0], 42L, "ru-RU") == null && HomeSnapshot.decode(null, 42L, "ru-RU") == null).isTrue();
        // same(): any one field of any one card changes it
        int changed = 0, fields = 0;
        for (java.lang.reflect.Field f : Card.class.getDeclaredFields()) {
            int m = f.getModifiers();
            if (java.lang.reflect.Modifier.isStatic(m) || java.lang.reflect.Modifier.isFinal(m)) continue;
            fields++;
            HomeData e = HomeSnapshot.decode(b, 42L, "ru-RU");
            Card k = e.cont.get(0);
            try {
                Class<?> t = f.getType();
                if (t == int.class) f.setInt(k, f.getInt(k) + 1);
                else if (t == long.class) f.setLong(k, f.getLong(k) + 1);
                else if (t == boolean.class) f.setBoolean(k, !f.getBoolean(k));
                else f.set(k, f.get(k) + "x");
            } catch (IllegalAccessException ex) {
                throw new AssertionError("snapshot: " + ex);
            }
            if (!HomeSnapshot.same(d, e)) changed++;
            else throw new AssertionError("snapshot: same() misses a change of Card." + f.getName());
        }
        assertWithMessage("snapshot: same() sees every card field (" + changed + "/" + fields + ")").that(fields > 30 && changed == fields).isTrue();
        HomeData o = HomeSnapshot.decode(b, 42L, "ru-RU");
        o.online = false;
        assertWithMessage("snapshot: same() sees online").that(HomeSnapshot.same(d, o)).isFalse();
        HomeData moved = HomeSnapshot.decode(b, 42L, "ru-RU");
        Collections.swap(moved.apps, 0, 1);
        assertWithMessage("snapshot: same() sees a new app order").that(HomeSnapshot.same(d, moved)).isFalse();
        assertWithMessage("snapshot: same() with nothing shown").that(!HomeSnapshot.same(null, d) && HomeSnapshot.same(null, null)).isTrue();
        Card big = new Card(Card.PROGRAM, "p", "T");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 30000; i++) sb.append('\u0416');
        big.desc = sb.toString();
        HomeData bd = new HomeData();
        bd.cont.add(big);
        HomeData br = HomeSnapshot.decode(HomeSnapshot.encode(bd, 1L, "ru"), 1L, "ru");
        assertWithMessage("snapshot: a huge text is cut, the save never fails").that(br != null && br.cont.get(0).desc.length() == 8000).isTrue();
    }

    @Test
    void grid() {
        assertWithMessage("grid first line UP leaves").that(FocusMap.grid(2, 14, 6, FocusMap.UP)).isEqualTo(-1);
        assertWithMessage("grid UP").that(FocusMap.grid(8, 14, 6, FocusMap.UP)).isEqualTo(2);
        assertWithMessage("grid DOWN").that(FocusMap.grid(2, 14, 6, FocusMap.DOWN)).isEqualTo(8);
        assertWithMessage("grid DOWN into a short last line").that(FocusMap.grid(10, 14, 6, FocusMap.DOWN)).isEqualTo(13);
        assertWithMessage("grid last line stays").that(FocusMap.grid(13, 14, 6, FocusMap.DOWN)).isEqualTo(13);
        assertWithMessage("grid LEFT at a line start stays").that(FocusMap.grid(6, 14, 6, FocusMap.LEFT)).isEqualTo(6);
        assertWithMessage("grid RIGHT at a line end stays").that(FocusMap.grid(5, 14, 6, FocusMap.RIGHT)).isEqualTo(5);
        assertWithMessage("grid RIGHT on the last item stays").that(FocusMap.grid(13, 14, 6, FocusMap.RIGHT)).isEqualTo(13);
    }

    @Test
    void vitrina() {
        int g = Grid.GUTTER;
        assertWithMessage("column 1 on the margin").that(Grid.x(1)).isEqualTo(116);
        assertWithMessage("column 12 ends on the right margin").that(Grid.x(12) + Grid.COL).isEqualTo(1804);
        assertWithMessage("6 dock tiles fill the grid").that(6 * Grid.DOCK_W + 5 * g).isEqualTo(Grid.span(12));
        assertWithMessage("a dock tile is 2 columns").that(Grid.DOCK_W).isEqualTo(Grid.span(2));
        assertWithMessage("a chip is 3 columns").that(Grid.CHIP_W).isEqualTo(Grid.span(3));
        assertWithMessage("a Continue card is 16:9").that(Math.abs(Grid.UPNEXT_W / (double) Grid.UPNEXT_H - 16 / 9.0) < 0.02).isTrue();
        assertWithMessage("Settings on the right margin").that(Vitrina.roundX(Vitrina.ROUND_SETTINGS) + Grid.ROUND).isEqualTo(Grid.W - Grid.MARGIN);
        assertWithMessage("Customize Home 24 left of Settings (where All apps stood in the mock)")
                .that(Vitrina.roundX(Vitrina.ROUND_LAYOUT)).isEqualTo(1636);
        assertWithMessage("All apps 24 left of Customize Home").that(Vitrina.roundX(Vitrina.ROUND_APPS)).isEqualTo(1540);
        assertWithMessage("HDMI 2 on column 4").that(Vitrina.chipX(1, 3)).isEqualTo(548);
        assertWithMessage("3 chips never touch the round buttons")
                .that(Vitrina.chipX(Grid.MAX_CHIPS - 1, 3) + Grid.CHIP_W < Vitrina.roundX(0)).isTrue();
        assertWithMessage("the bottom line ends on the bottom margin").that(Grid.CHIPS_Y + Grid.CHIP_H).isEqualTo(Grid.BOTTOM);
        assertWithMessage("2 inputs: 2 chips").that(Vitrina.chips(2, 2)).isEqualTo(2);
        assertWithMessage("5 inputs, 2 ports: 3 chips").that(Vitrina.chips(5, 2)).isEqualTo(3);
        assertWithMessage("two ports: the last chip lists them all from 4 inputs").that(!Vitrina.moreChip(3, 2) && Vitrina.moreChip(4, 2)).isTrue();
        assertWithMessage("2 chips and 3 round buttons (All apps, Customize Home, Settings)").that(Vitrina.bottomCenters(2, 2).length).isEqualTo(5);
        // X50 family: three HDMI ports keep a chip each (a tester 2026-11-19: HDMI 3 missing from Home)
        assertWithMessage("three ports only: three chips of three columns").that(Vitrina.chips(3, 3)).isEqualTo(3);
        assertWithMessage("three chips keep the grid width").that(Vitrina.chipW(3)).isEqualTo(Grid.CHIP_W);
        assertWithMessage("three ports and a USB drive: four chips, nothing hidden").that(Vitrina.chips(4, 3)).isEqualTo(4);
        assertWithMessage("three ports and one more input: no list chip").that(Vitrina.moreChip(4, 3)).isFalse();
        assertWithMessage("three ports, mirroring and USB: four chips").that(Vitrina.chips(5, 3)).isEqualTo(4);
        assertWithMessage("... the fourth lists the rest, HDMI 3 keeps its own chip").that(Vitrina.moreChip(5, 3)).isTrue();
        assertWithMessage("four chips start on the margin").that(Vitrina.chipX(0, 4)).isEqualTo(Grid.MARGIN);
        assertWithMessage("four chips end a gutter before the round buttons")
                .that(Vitrina.chipX(3, 4) + Vitrina.chipW(4) + Grid.GUTTER <= Vitrina.roundX(0)).isTrue();
        // 316 with three round buttons: an icon and "PlayStation 5" at 22 px still fit (the X50 family only)
        assertWithMessage("four chips are narrower, still wide enough for a name")
                .that(Vitrina.chipW(4) >= 300 && Vitrina.chipW(4) < Grid.CHIP_W).isTrue();
        assertWithMessage("four chips one gutter apart").that(Vitrina.chipX(1, 4) - Vitrina.chipX(0, 4)).isEqualTo(Vitrina.chipW(4) + Grid.GUTTER);
        assertWithMessage("4 chips and 3 round buttons").that(Vitrina.bottomCenters(5, 3).length).isEqualTo(7);
        assertWithMessage("four chips fill the line up to a gutter before the round buttons (rounding only)")
                .that(Vitrina.roundX(0) - Grid.GUTTER - (Vitrina.chipX(3, 4) + Vitrina.chipW(4)) < 4).isTrue();
        assertWithMessage("focus goes to the middle of the fourth chip")
                .that(Vitrina.bottomCenters(5, 3)[3]).isEqualTo(Vitrina.chipX(3, 4) + Vitrina.chipW(4) / 2);
        assertWithMessage("... and of the first narrow chip")
                .that(Vitrina.bottomCenters(5, 3)[0]).isEqualTo(Vitrina.chipX(0, 4) + Vitrina.chipW(4) / 2);
        // one screen: shelf, (Continue row), dock, bottom line never overlap
        assertWithMessage("the full shelf starts at 312 (the mock)").that(Vitrina.shelfBottom(false) - ShelfH.WITH_BUTTONS).isEqualTo(312);
        assertWithMessage("hero buttons above the dock").that(Vitrina.shelfBottom(false) < Grid.DOCK_Y).isTrue();
        assertWithMessage("with a Continue row the shelf ends 40 above the cards").that(Vitrina.shelfBottom(true) + 40).isEqualTo(Grid.UPNEXT_Y);
        assertWithMessage("and starts under the clock").that(Vitrina.shelfBottom(true) - ShelfH.NO_BUTTONS > Grid.STATUS_Y + Grid.STATUS_H).isTrue();
        assertWithMessage("Continue cards above the dock, focus lift included").that(Grid.UPNEXT_Y + Grid.UPNEXT_H + 40 <= Grid.DOCK_Y).isTrue();
        assertWithMessage("the dock name above the chips").that(Grid.DOCK_Y + Grid.DOCK_H + Grid.DOCK_LABEL_GAP + 32 <= Grid.CHIPS_Y).isTrue();
        assertWithMessage("the frame beside the hero buttons (the mock)").that(Vitrina.stillY(false)).isEqualTo(320);
        assertWithMessage("the frame ends 40 above a Continue row").that(Vitrina.stillY(true) + 302 + 40 <= Grid.UPNEXT_Y).isTrue();
        assertWithMessage("and stays under the clock").that(Vitrina.stillY(true) > Grid.STATUS_Y + Grid.STATUS_H).isTrue();
        assertWithMessage("6 dock tiles on screen").that(Vitrina.visible(Grid.DOCK_W, g)).isEqualTo(6);
        assertWithMessage("a short row never slides").that(Vitrina.scroll(0, 3, 4, 6)).isEqualTo(0);
        assertWithMessage("LEFT onto the first shown keeps one of look ahead").that(Vitrina.scroll(3, 3, 14, 6)).isEqualTo(2);
        assertWithMessage("apps page: second line").that(Vitrina.gridY(6, 6)).isEqualTo(Grid.APPS_GRID_Y + Grid.APPS_PITCH);
        // the focused first-line tile: 152 high grown 1.12 (9.12 up), lifted 6, ring 3 + 3 outside: 21.12 -> 22
        assertWithMessage("apps page: the focused first line reaches 22 above it").that(Vitrina.liftRoom(152, 1.12f, 6, 3, 3)).isEqualTo(22);
        assertWithMessage("apps page: no lift, no room").that(Vitrina.liftRoom(152, 1f, 0, 0, 0)).isEqualTo(0);
        assertWithMessage("apps page: a whole number stays whole").that(Vitrina.liftRoom(100, 1.1f, 0, 0, 0)).isEqualTo(5);
        assertWithMessage("apps page: first line, no scroll").that(Vitrina.gridOffset(0, 40, 6)).isEqualTo(0);
        assertWithMessage("apps page: the last line comes up")
                .that(Vitrina.gridY(36, 6) - Vitrina.gridOffset(36, 40, 6) + Grid.DOCK_H < Grid.BOTTOM).isTrue();
        assertWithMessage("consoles").that(Vitrina.console("PlayStation 5") && Vitrina.console("Xbox Series X") && Vitrina.console("PS5")).isTrue();
        assertWithMessage("not consoles").that(!Vitrina.console("Apple TV") && !Vitrina.console(null) && !Vitrina.console("Upstairs")).isTrue();
    }

    /** Shelf heights (ShelfView.designHeight): eyebrow, title, season line, progress line, buttons. */
    static final class ShelfH {
        static final int NO_BUTTONS = 32 + 16 + 88 + 16 + 36 + 8 + 32, WITH_BUTTONS = NO_BUTTONS + 28 + 64;
    }

    @Test
    void artRule() {
        int bw = 536, bh = 302;
        // the mock: TMDB backdrop 1920x1080 first, the episode still second
        ArtRule.Pick p = ArtRule.pick(new int[] { 1920, 1080, 1920, 1080 }, bw, bh);
        assertWithMessage("the show's backdrop fills the screen: " + p).that(p.mode == ArtRule.FULL && p.index == 0).isTrue();
        p = ArtRule.pick(new int[] { 0, 0, 1280, 720 }, bw, bh);
        assertWithMessage("no backdrop: a 1280 still fills: " + p).that(p.mode == ArtRule.FULL && p.index == 1).isTrue();
        p = ArtRule.pick(new int[] { 1000, 562, 1280, 720 }, bw, bh);
        assertWithMessage("a backdrop under 1280 gives way to a 1280 still: " + p).that(p.mode == ArtRule.FULL && p.index == 1).isTrue();
        p = ArtRule.pick(new int[] { 1279, 720 }, bw, bh);
        assertWithMessage("1279 wide is not enough: " + p).that(p.mode).isEqualTo(ArtRule.FRAME);
        // a test unit today: only Lumen Play's 640x360 frame grab
        p = ArtRule.pick(new int[] { 640, 360, 0, 0 }, bw, bh);
        assertWithMessage("frame grab: the frame, " + p).that(p.mode == ArtRule.FRAME && p.index == 0).isTrue();
        assertWithMessage("never enlarged").that(p.w <= 640 && p.h <= 360).isTrue();
        assertWithMessage("shown at the box (smaller than its pixels)").that(p.w + "x" + p.h).isEqualTo("536x301");
        p = ArtRule.pick(new int[] { 640, 360 }, 1072, 603);
        assertWithMessage("4K box: at its own size, not stretched").that(p.w + "x" + p.h).isEqualTo("640x360");
        p = ArtRule.pick(new int[] { 320, 180, 640, 360 }, bw, bh);
        assertWithMessage("the larger small art wins the frame").that(p.index).isEqualTo(1);
        p = ArtRule.pick(new int[] { 460, 690 }, bw, bh);
        assertWithMessage("a poster keeps the box height: " + p).that(p.mode == ArtRule.FRAME && p.h == 302 && p.w == 201).isTrue();
        p = ArtRule.pick(new int[] { 2000, 3000 }, bw, bh);
        assertWithMessage("a big portrait never fills: " + p).that(p.mode).isEqualTo(ArtRule.FRAME);
        assertWithMessage("nothing: the bare field").that(ArtRule.pick(new int[] { 0, 0, 0, 0 }, bw, bh).mode).isEqualTo(ArtRule.NONE);
        assertWithMessage("no candidates").that(ArtRule.pick(new int[0], bw, bh).mode).isEqualTo(ArtRule.NONE);
        assertWithMessage("null").that(ArtRule.pick(null, bw, bh).mode).isEqualTo(ArtRule.NONE);
    }

    @Test
    void greeting() {
        assertWithMessage("05 morning").that(Greeting.of(5)).isEqualTo(Greeting.MORNING);
        assertWithMessage("13 day").that(Greeting.of(13)).isEqualTo(Greeting.DAY);
        assertWithMessage("21 evening").that(Greeting.of(21)).isEqualTo(Greeting.EVENING);
        assertWithMessage("23 night").that(Greeting.of(23)).isEqualTo(Greeting.NIGHT);
        assertWithMessage("02 night").that(Greeting.of(2)).isEqualTo(Greeting.NIGHT);
    }

    /** A fake hero: counts binds and every badge visibility change (0 none, 1 empty slot, 2 icon). */
    static final class FakeHero implements HeroBind.Target<String> {
        int items, features, loads, toggles, vis = -1;
        String badge;

        public void item(Card k, boolean buttons, int page, int pages) { items++; }
        public void feature(Card k, int page, int pages) { features++; }
        public void loadBadge(String pkg) { loads++; }

        public void badge(String b, boolean slot) {
            int v = b != null ? 2 : slot ? 1 : 0;
            if (vis >= 0 && v != vis) toggles++;
            vis = v;
            badge = b;
        }
    }

    static Card heroCard(String pkg, String title, String season) {
        Card k = new Card();
        k.pkg = pkg;
        k.appLabel = "Lumen Play";
        k.title = title;
        k.meta = season;
        return k;
    }

    @Test
    void heroBind() {
        FakeHero f = new FakeHero();
        HeroBind<String> h = new HeroBind<>(f);
        Card a = heroCard("org.lumen.play", "Ламиго", "Сезон 1, серия 3");
        assertWithMessage("first show binds the hero").that(h.item(a, true, 0, 2)).isTrue();
        assertWithMessage("icon not loaded yet: the badge slot is kept, empty").that(f.vis).isEqualTo(1);
        h.badgeLoaded("org.lumen.play", "icon");
        assertWithMessage("icon arrived: shown in the kept slot").that(f.vis).isEqualTo(2);
        int toggles = f.toggles;
        for (int i = 0; i < 20; i++) assertWithMessage("focus move over the same card: no re-bind " + i).that(h.item(a, true, 0, 2)).isFalse();
        for (int i = 0; i < 5; i++) h.item(heroCard("org.lumen.play", "Ламиго", "Сезон 1, серия 3"), true, 0, 2);
        assertWithMessage("same card 25 times (also a fresh copy after a reload): showItem once").that(f.items).isEqualTo(1);
        assertWithMessage("the icon is asked for once").that(f.loads).isEqualTo(1);
        assertWithMessage("the badge never toggles on focus moves").that(f.toggles).isEqualTo(toggles);
        assertWithMessage("another card of the same app binds").that(h.item(heroCard("org.lumen.play", "Другой фильм", ""), false, 0, 1)).isTrue();
        assertWithMessage("same app: its kept icon shows at once, no empty slot").that(f.vis).isEqualTo(2);
        assertWithMessage("a kept icon is not loaded again").that(f.loads).isEqualTo(1);
        assertWithMessage("the same item in the Continue row (no buttons) is a change").that(h.item(a, false, 0, 1)).isTrue();
        assertWithMessage("and then stays put").that(h.item(a, false, 0, 1)).isFalse();
        Card longer = heroCard("org.lumen.play", "Ламиго", "Сезон 1, серия 3");
        longer.left = "Осталось 5 мин";
        assertWithMessage("new time left after a reload re-binds").that(h.item(longer, false, 0, 1)).isTrue();
        Card ep4 = heroCard("org.lumen.play", "Ламиго", "Сезон 1, серия 4");
        ep4.left = longer.left;
        assertWithMessage("next episode (season line) re-binds").that(h.item(ep4, false, 0, 1)).isTrue();
        Card moved = heroCard("org.lumen.play", "Ламиго", "Сезон 1, серия 4");
        moved.left = longer.left;
        moved.progress = 400;
        assertWithMessage("new progress re-binds").that(h.item(moved, false, 0, 1)).isTrue();
        Card renamed = heroCard("org.lumen.play", "Ламиго", "Сезон 1, серия 4");
        renamed.left = longer.left;
        renamed.progress = 400;
        renamed.appLabel = "Lumen Play 2";
        assertWithMessage("new app name re-binds").that(h.item(renamed, false, 0, 1)).isTrue();
        assertWithMessage("no badge toggles across cards of one app").that(f.toggles).isEqualTo(toggles);
        Card feat = heroCard("", "Дюна", "2024");
        feat.kind = Card.FEATURE;
        assertWithMessage("showcase page binds").that(h.feature(feat, 1, 2)).isTrue();
        assertWithMessage("showcase page: no badge slot").that(f.vis).isEqualTo(0);
        assertWithMessage("showcase page: focus moves do not re-bind").that(h.feature(feat, 1, 2)).isFalse();
        assertWithMessage("showFeature once").that(f.features).isEqualTo(1);
        h.badgeLoaded("org.lumen.play", "late icon");
        assertWithMessage("a late icon of another app does not appear on the showcase page").that(f.vis).isEqualTo(0);
        assertWithMessage("unknown app binds").that(h.item(heroCard("com.other", "Фильм", ""), true, 0, 2)).isTrue();
        assertWithMessage("unknown app: empty slot while loading").that(f.vis).isEqualTo(1);
        h.badgeLoaded("com.other", null);
        assertWithMessage("no icon: the slot stays, the name does not shift").that(f.vis).isEqualTo(1);
        assertWithMessage("another title of the same app on the same page binds")
                .that(h.item(heroCard("com.other", "Фильм 2", ""), true, 0, 2)).isTrue();
        h.badgeLoaded("com.other", "icon 2");
        h.badgeLoaded("com.other", null);
        assertWithMessage("a second load that failed does not drop the icon the first one gave").that(f.vis).isEqualTo(2);
    }
}
