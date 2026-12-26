// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.keyboard;

import static com.google.common.truth.Truth.assertWithMessage;
import static org.lumen.keyboard.KeyboardLanguage.ARABIC;
import static org.lumen.keyboard.KeyboardLanguage.BELARUSIAN;
import static org.lumen.keyboard.KeyboardLanguage.KAZAKH;
import static org.lumen.keyboard.KeyboardLanguage.LATIN;
import static org.lumen.keyboard.KeyboardLanguage.RUSSIAN;
import static org.lumen.keyboard.KeyboardLanguage.UKRAINIAN;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/** The languages of the keyboard, the way of the D-pad over every page, and every letter of every language. */
public final class KeyboardTest {
    private static final File APP = new File(System.getProperty("lumen.root"), "apps/keyboard"), XML = new File(APP, "res/xml");
    /** The letters of each language, small and large. The apostrophe is a letter of the Ukrainian and Belarusian spelling. */
    private static final Map<KeyboardLanguage, String[]> ALPHABETS = Map.of(
            LATIN, new String[] {"abcdefghijklmnopqrstuvwxyz", "ABCDEFGHIJKLMNOPQRSTUVWXYZ"},
            RUSSIAN, new String[] {"абвгдеёжзийклмнопрстуфхцчшщъыьэюя", "АБВГДЕЁЖЗИЙКЛМНОПРСТУФХЦЧШЩЪЫЬЭЮЯ"},
            UKRAINIAN, new String[] {"абвгґдеєжзиіїйклмнопрстуфхцчшщьюя'", "АБВГҐДЕЄЖЗИІЇЙКЛМНОПРСТУФХЦЧШЩЬЮЯ'"},
            BELARUSIAN, new String[] {"абвгдеёжзійклмнопрстуўфхцчшыьэюя'", "АБВГДЕЁЖЗІЙКЛМНОПРСТУЎФХЦЧШЫЬЭЮЯ'"},
            KAZAKH, new String[] {"аәбвгғдеёжзийкқлмнңоөпрстуұүфхһцчшщъыіьэюя", "АӘБВГҒДЕЁЖЗИЙКҚЛМНҢОӨПРСТУҰҮФХҺЦЧШЩЪЫІЬЭЮЯ"},
            ARABIC, new String[] {"ءآأؤإئابةتثجحخدذرزسشصضطظعغفقكلمنهوىي", "ءآأؤإئابةتثجحخدذرزسشصضطظعغفقكلمنهوىي"});
    /** The keys of the last row, the same on every page: letters or symbols, shift, language, space, left, right. */
    private static final List<Integer> LAST_ROW = List.of(-2, -1, -9, 32, -3, -4);

    @Test
    void table() {
        assertWithMessage("of ru").that(KeyboardLanguage.of("ru")).isEqualTo(RUSSIAN);
        assertWithMessage("of ru-RU").that(KeyboardLanguage.of("ru-RU")).isEqualTo(RUSSIAN);
        assertWithMessage("of uk_UA").that(KeyboardLanguage.of("uk_UA")).isEqualTo(UKRAINIAN);
        assertWithMessage("of EN").that(KeyboardLanguage.of("EN")).isEqualTo(LATIN);
        assertWithMessage("of kk").that(KeyboardLanguage.of("kk")).isEqualTo(KAZAKH);
        assertWithMessage("of be").that(KeyboardLanguage.of("be")).isEqualTo(BELARUSIAN);
        assertWithMessage("of ar").that(KeyboardLanguage.of("ar")).isEqualTo(ARABIC);
        assertWithMessage("of de (no own page)").that(KeyboardLanguage.of("de")).isNull();
        assertWithMessage("of zh (no page)").that(KeyboardLanguage.of("zh")).isNull();
        assertWithMessage("of null").that(KeyboardLanguage.of(null)).isNull();
        assertWithMessage("id ru").that(KeyboardLanguage.ofSubtypeId(0x4c4b0002)).isEqualTo(RUSSIAN);
        assertWithMessage("id unknown").that(KeyboardLanguage.ofSubtypeId(1802354156)).isNull();
        Set<Integer> ids = new java.util.HashSet<>();
        for (KeyboardLanguage l : KeyboardLanguage.values()) ids.add(l.subtypeId);
        assertWithMessage("ids unique").that(ids.size()).isEqualTo(KeyboardLanguage.values().length);
        assertWithMessage("only Latin is ascii").that(latinOnes()).isEqualTo(Collections.singletonList(LATIN));
        assertWithMessage("table order")
                .that(Arrays.asList(KeyboardLanguage.values())).isEqualTo(Arrays.asList(LATIN, RUSSIAN, UKRAINIAN, BELARUSIAN, KAZAKH, ARABIC));
    }

    static List<KeyboardLanguage> latinOnes() {
        List<KeyboardLanguage> l = new ArrayList<>();
        for (KeyboardLanguage k : KeyboardLanguage.values()) if (k.latin) l.add(k);
        return l;
    }

    @Test
    void firstStart() {
        assertWithMessage("first start, English UI").that(LanguagePolicy.firstStart(list("en"), set())).isEqualTo(set(LATIN, RUSSIAN));
        assertWithMessage("first start, Russian UI").that(LanguagePolicy.firstStart(list("ru"), set())).isEqualTo(set(LATIN, RUSSIAN));
        assertWithMessage("first start, Ukrainian UI").that(LanguagePolicy.firstStart(list("uk"), set())).isEqualTo(set(LATIN, RUSSIAN, UKRAINIAN));
        assertWithMessage("first start, German UI").that(LanguagePolicy.firstStart(list("de"), set())).isEqualTo(set(LATIN, RUSSIAN));
        assertWithMessage("first start, two system languages")
                .that(LanguagePolicy.firstStart(list("kk", "ar"), set())).isEqualTo(set(LATIN, RUSSIAN, KAZAKH, ARABIC));
        assertWithMessage("first start keeps what is on")
                .that(LanguagePolicy.firstStart(list("en"), set(BELARUSIAN))).isEqualTo(set(LATIN, RUSSIAN, BELARUSIAN));
        assertWithMessage("first start, no system list").that(LanguagePolicy.firstStart(null, null)).isEqualTo(set(LATIN, RUSSIAN));
    }

    @Test
    void systemChanged() {
        assertWithMessage("en to uk adds uk")
                .that(LanguagePolicy.systemChanged(list("en"), list("uk"), set(LATIN, RUSSIAN))).isEqualTo(set(LATIN, RUSSIAN, UKRAINIAN));
        assertWithMessage("change keeps a user removal of Russian")
                .that(LanguagePolicy.systemChanged(list("en"), list("uk"), set(LATIN))).isEqualTo(set(LATIN, UKRAINIAN));
        assertWithMessage("change to a language without page adds nothing")
                .that(LanguagePolicy.systemChanged(list("en"), list("zh"), set(LATIN))).isEqualTo(set(LATIN));
        assertWithMessage("language already in the old list is not added again")
                .that(LanguagePolicy.systemChanged(list("ru", "en"), list("en", "ru"), set(LATIN))).isEqualTo(set(LATIN));
        assertWithMessage("empty list starts from Latin")
                .that(LanguagePolicy.systemChanged(list("en"), list("kk"), set())).isEqualTo(set(LATIN, KAZAKH));
        assertWithMessage("nothing removed when the old language goes")
                .that(LanguagePolicy.systemChanged(list("ru"), list("ar"), set(LATIN, RUSSIAN))).isEqualTo(set(LATIN, RUSSIAN, ARABIC));
    }

    @Test
    void next() {
        assertWithMessage("next en -> ru").that(LanguagePolicy.next(set(LATIN, RUSSIAN), LATIN)).isEqualTo(RUSSIAN);
        assertWithMessage("next ru -> en (round)").that(LanguagePolicy.next(set(LATIN, RUSSIAN), RUSSIAN)).isEqualTo(LATIN);
        assertWithMessage("next walks the table order").that(LanguagePolicy.next(set(ARABIC, UKRAINIAN, RUSSIAN), RUSSIAN)).isEqualTo(UKRAINIAN);
        assertWithMessage("next from the last goes to the first")
                .that(LanguagePolicy.next(set(ARABIC, UKRAINIAN, RUSSIAN), ARABIC)).isEqualTo(RUSSIAN);
        assertWithMessage("next from a language that is off").that(LanguagePolicy.next(set(LATIN, RUSSIAN), KAZAKH)).isEqualTo(LATIN);
        assertWithMessage("next with one").that(LanguagePolicy.next(set(LATIN), LATIN)).isEqualTo(LATIN);
        assertWithMessage("next with none").that(LanguagePolicy.next(set(), KAZAKH)).isEqualTo(KAZAKH);
        assertWithMessage("ordered").that(LanguagePolicy.ordered(set(ARABIC, LATIN, RUSSIAN))).isEqualTo(Arrays.asList(LATIN, RUSSIAN, ARABIC));
    }

    @Test
    void turnOff() {
        assertWithMessage("turn off one of two").that(LanguagePolicy.canTurnOff(set(LATIN, RUSSIAN), RUSSIAN)).isTrue();
        assertWithMessage("last stays on").that(LanguagePolicy.canTurnOff(set(RUSSIAN), RUSSIAN)).isFalse();
        assertWithMessage("off one is not turned off").that(LanguagePolicy.canTurnOff(set(LATIN, RUSSIAN), ARABIC)).isFalse();
    }

    @Test
    void names() {
        Locale ru = new Locale("ru"), de = Locale.GERMAN, en = Locale.US, zh = Locale.SIMPLIFIED_CHINESE;
        assertWithMessage("latin page for ru UI").that(LanguagePolicy.latinLocale(ru)).isEqualTo(Locale.US);
        assertWithMessage("latin page for de UI").that(LanguagePolicy.latinLocale(de)).isEqualTo(de);
        assertWithMessage("latin page for zh UI").that(LanguagePolicy.latinLocale(zh)).isEqualTo(Locale.US);
        assertWithMessage("latin page for none").that(LanguagePolicy.latinLocale(null)).isEqualTo(Locale.US);
        assertWithMessage("written in latin de").that(LanguagePolicy.writtenInLatin(de)).isTrue();
        assertWithMessage("written in latin ru").that(LanguagePolicy.writtenInLatin(ru)).isFalse();
        assertWithMessage("key EN on ru UI").that(LanguagePolicy.keyLabel(LATIN, ru)).isEqualTo("EN");
        assertWithMessage("key DE on de UI").that(LanguagePolicy.keyLabel(LATIN, de)).isEqualTo("DE");
        assertWithMessage("key RU").that(LanguagePolicy.keyLabel(RUSSIAN, en)).isEqualTo("RU");
        assertWithMessage("key KK").that(LanguagePolicy.keyLabel(KAZAKH, en)).isEqualTo("KK");
        assertWithMessage("name ru").that(LanguagePolicy.ownName(RUSSIAN, en)).isEqualTo("Русский");
        assertWithMessage("name uk").that(LanguagePolicy.ownName(UKRAINIAN, en)).isEqualTo("Українська");
        assertWithMessage("name be").that(LanguagePolicy.ownName(BELARUSIAN, en)).isEqualTo("Беларуская");
        assertWithMessage("name en on ru UI").that(LanguagePolicy.ownName(LATIN, ru)).isEqualTo("English");
        assertWithMessage("name latin on de UI").that(LanguagePolicy.ownName(LATIN, de)).isEqualTo("Deutsch");
        assertWithMessage("name kk starts with Қ").that(LanguagePolicy.ownName(KAZAKH, en).startsWith("Қ")).isTrue();
        assertWithMessage("name ar").that(LanguagePolicy.ownName(ARABIC, en)).isEqualTo("العربية");
    }

    @Test
    void grid() {
        // two rows: 3 keys of 28 wide with 12 gap, then a 68 wide key and a 108 wide key (the bottom row shape)
        int[] l = {0, 40, 80, 0, 80}, t = {0, 0, 0, 36, 36}, w = {28, 28, 28, 68, 28}, h = {28, 28, 28, 28, 28};
        assertWithMessage("inside the first key").that(KeyGrid.nearest(l, t, w, h, 10, 10)).isEqualTo(0);
        assertWithMessage("inside the third key").that(KeyGrid.nearest(l, t, w, h, 90, 5)).isEqualTo(2);
        assertWithMessage("in the gap, nearer the second").that(KeyGrid.nearest(l, t, w, h, 70, 10)).isEqualTo(1);
        assertWithMessage("wide key, right half").that(KeyGrid.nearest(l, t, w, h, 60, 50)).isEqualTo(3);
        assertWithMessage("below the row, nearest").that(KeyGrid.nearest(l, t, w, h, 20, 200)).isEqualTo(3);
        assertWithMessage("right of everything").that(KeyGrid.nearest(l, t, w, h, 500, 50)).isEqualTo(4);
        assertWithMessage("equal distance takes the first").that(KeyGrid.nearest(l, t, w, h, 34, 10)).isEqualTo(0);
        assertWithMessage("no keys").that(KeyGrid.nearest(new int[0], new int[0], new int[0], new int[0], 1, 1)).isEqualTo(-1);
    }

    @Test
    void aim() {
        float[] p = KeyGrid.aim(40, 68, 14, 28, 54, -1, 0);
        assertWithMessage("aim left: half a key height past its left side").that(p[0]).isEqualTo(26f);
        assertWithMessage("aim left stays in the row").that(p[1]).isEqualTo(14f);
        assertWithMessage("aim right").that(KeyGrid.aim(40, 68, 14, 28, 54, 1, 0)[0]).isEqualTo(82f);
        p = KeyGrid.aim(40, 68, 14, 28, 54, 0, -1);
        assertWithMessage("aim up keeps x").that(p[0]).isEqualTo(54f);
        assertWithMessage("aim up: 1.25 key heights").that(p[1]).isEqualTo(-21f);
        assertWithMessage("aim down").that(KeyGrid.aim(40, 68, 14, 28, 54, 0, 1)[1]).isEqualTo(49f);
        p = KeyGrid.aim(40, 68, 14, 28, 54, 1, 1);
        assertWithMessage("aim down right").that(p[0] + " " + p[1]).isEqualTo("82.0 49.0");
    }

    @Test
    void popups() {
        int[] t = {0, 0, 0, 0, 36, 36, 36};
        assertWithMessage("popup from the key").that(KeyGrid.popupStart(t, 1, 2)).isEqualTo(1);
        assertWithMessage("popup up to the row's end").that(KeyGrid.popupStart(t, 2, 2)).isEqualTo(2);
        assertWithMessage("popup at the row's end moves left").that(KeyGrid.popupStart(t, 3, 2)).isEqualTo(2);
        assertWithMessage("popup of 3 at the row's end").that(KeyGrid.popupStart(t, 3, 3)).isEqualTo(1);
        assertWithMessage("popup in the next row starts at its key").that(KeyGrid.popupStart(t, 4, 3)).isEqualTo(4);
        assertWithMessage("popup at the last key stays in its row").that(KeyGrid.popupStart(t, 6, 3)).isEqualTo(4);
        assertWithMessage("popup longer than the row starts at the row").that(KeyGrid.popupStart(t, 1, 5)).isEqualTo(0);
    }

    /** Every shipped page: rows end together, D-pad steps to the neighbours, every key reachable, popups in row. */
    @Test
    void pages() throws Exception {
        Map<String, Float> dimens = PageModel.dimens(new File(APP, "res/values/dimens.xml"));
        String[] names = XML.list((d, n) -> n.matches("(lumen_[a-z]{2}|qwerty[a-z_]*|qwertz[a-z_]*|azerty|sym[a-z_]*)\\.xml"));
        Arrays.sort(names);
        assertWithMessage("pages: 5 own, 16 Latin, 5 symbols").that(names.length).isEqualTo(26);
        int wide = 0;
        String bottom = new PageModel(XML, "qwerty_us.xml", dimens).bottom();
        for (String n : names) {
            PageModel p = new PageModel(XML, n, dimens);
            page(p);
            assertWithMessage(n + ": bottom row at the same place as on every page (a page change keeps the focus)")
                    .that(p.bottom()).isEqualTo(bottom);
            assertWithMessage(n + ": the keys of the last row").that(p.codes.subList(p.rows.get(4)[0], p.rows.get(4)[1])).isEqualTo(LAST_ROW);
            for (int[] r : p.rows) if (r[1] - r[0] == 12) wide++;
        }
        assertWithMessage("rows of 12 keys (ru, uk, be, kk)").that(wide).isEqualTo(4);
        PageModel ru = new PageModel(XML, "lumen_ru.xml", dimens);
        int x = ru.indexOf("х"), hard = ru.indexOf("ъ"), e = ru.indexOf("э");
        assertWithMessage("ru: ъ after х").that(hard).isEqualTo(x + 1);
        assertWithMessage("ru: right from х").that(ru.step(x, 1, 0)).isEqualTo(hard);
        assertWithMessage("ru: right from ъ is the action button").that(ru.step(hard, 1, 0)).isEqualTo(PageModel.ACTION);
        assertWithMessage("ru: down from ъ").that(ru.step(hard, 0, 1)).isEqualTo(e);
        assertWithMessage("ru: up from э").that(ru.step(e, 0, -1)).isEqualTo(hard);
    }

    /** Android keeps the chosen language by the id of its subtype, so the list of the system and ours are one list. */
    @Test
    void subtypes() throws Exception {
        NodeList all = PageModel.parse(new File(XML, "method.xml")).getElementsByTagName("subtype");
        List<String> system = new ArrayList<>(), own = new ArrayList<>();
        for (int i = 0; i < all.getLength(); i++) {
            Element e = (Element) all.item(i);
            system.add(e.getAttribute("android:imeSubtypeLocale") + " " + Long.decode(e.getAttribute("android:subtypeId")) + " "
                    + e.getAttribute("android:isAsciiCapable"));
        }
        for (KeyboardLanguage l : KeyboardLanguage.values()) own.add(l.subtypeLocale + " " + l.subtypeId + " " + l.latin);
        assertWithMessage("the languages that Android knows").that(system).isEqualTo(own);
    }

    /** Every letter has a key, or a long press on a key that shows it small in its corner. */
    @Test
    void letters() throws Exception {
        Map<String, Float> dimens = PageModel.dimens(new File(APP, "res/values/dimens.xml"));
        for (KeyboardLanguage l : KeyboardLanguage.values()) {
            String[] pages = l == LATIN ? XML.list((d, n) -> n.matches("(qwerty|qwertz|azerty)[a-z_]*\\.xml")) : new String[] {"lumen_" + l.tag + ".xml"};
            String small = ALPHABETS.get(l)[0], large = ALPHABETS.get(l)[1];
            for (String page : pages) {
                PageModel p = new PageModel(XML, page, dimens);
                List<String> missing = new ArrayList<>();
                for (int i = 0; i < small.length(); i++) {
                    String c = small.substring(i, i + 1);
                    if (!p.types(c)) missing.add(c);
                    assertWithMessage(page + ": " + c + " with shift").that(c.toUpperCase(Locale.ROOT)).isEqualTo(large.substring(i, i + 1));
                }
                assertWithMessage(page + ": letters without a key").that(missing.toString()).isEqualTo("[]");
            }
        }
    }

    /** The D-pad rules on one page, every broken one listed. */
    static void page(PageModel p) {
        List<String> bad = new ArrayList<>();
        for (int r = 0; r < p.rows.size(); r++) {
            int first = p.rows.get(r)[0], last = p.rows.get(r)[1] - 1;
            if (!p.leftEdge[first] || !p.rightEdge[last]) bad.add("row " + r + " edges");
            int end = p.left[last] + p.width[last];
            if (Math.abs(end - p.totalWidth) > 4) bad.add("row " + r + " ends at " + end + " of " + p.totalWidth);
            for (int i = first; i <= last; i++) {
                if (p.step(i, 1, 0) != (i == last ? PageModel.ACTION : i + 1)) bad.add("right from " + p.label[i]);
                if (p.step(i, -1, 0) != (i == first ? i : i - 1)) bad.add("left from " + p.label[i]);
                int up = p.step(i, 0, -1), down = p.step(i, 0, 1);
                if (r == 0 ? up != PageModel.NORTH : p.rowOf(up) != r - 1) bad.add("up from " + p.label[i]);
                if (r < p.rows.size() - 1 && p.rowOf(down) != r + 1) bad.add("down from " + p.label[i]);
                int n = p.popupCount[i];
                if (n > 0) {
                    int s = KeyGrid.popupStart(p.top, i, n);
                    if (p.rowOf(s) != r || p.rowOf(s + n - 1) != r || s > i || s + n <= i) bad.add("popup of " + p.label[i]);
                }
            }
        }
        boolean[] seen = p.reachable();
        for (int i = 0; i < seen.length; i++) if (!seen[i]) bad.add(p.label[i] + " unreachable");
        assertWithMessage("D-pad on " + p.name).that(bad.toString()).isEqualTo("[]");
    }

    static Set<KeyboardLanguage> set(KeyboardLanguage... ls) {
        Set<KeyboardLanguage> s = EnumSet.noneOf(KeyboardLanguage.class);
        s.addAll(Arrays.asList(ls));
        return s;
    }

    static List<String> list(String... s) {
        return Arrays.asList(s);
    }
}
