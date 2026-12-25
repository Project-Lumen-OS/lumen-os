// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.setup;

import org.lumen.setup.net.ListState;

/**
 * Lumen Setup 2.0 host tests (plain JDK, android.jar only to link): the step counter, the remote step's
 * search and its 60 s "not found", the Wi-Fi list states and where each one puts the focus, the language order, the
 * QR code's whole-pixel grid and the install offer's gate.
 *   sh apps/setup/test/run.sh
 */
public final class FlowTest {
    private static int n, bad;

    private static void ok(boolean c, String what) {
        n++;
        if (!c) {
            bad++;
            System.out.println("FAIL " + what);
        }
    }

    public static void main(String[] a) {
        // ---- the theme step: Светлая first and the default, the preview follows the focus, OK writes lumen_ui_theme
        ok(java.util.Arrays.asList(ThemeChoice.ORDER).equals(java.util.Arrays.asList(org.lumen.ui.ThemeMode.LIGHT,
                org.lumen.ui.ThemeMode.DARK, org.lumen.ui.ThemeMode.AUTO)), "theme rows: Светлая, Тёмная, Авто");
        ok(ThemeChoice.initialRow(org.lumen.ui.ThemeMode.parse(null)) == 0, "nothing stored yet: Светлая focused");
        ok(ThemeChoice.initialRow(org.lumen.ui.ThemeMode.DARK) == 1 && ThemeChoice.initialRow(org.lumen.ui.ThemeMode.AUTO) == 2,
                "a stored choice is focused when the step comes back");
        ok(ThemeChoice.lightShare(org.lumen.ui.ThemeMode.LIGHT) == 1f && ThemeChoice.lightShare(org.lumen.ui.ThemeMode.DARK) == 0f
                && ThemeChoice.lightShare(org.lumen.ui.ThemeMode.AUTO) == 0.5f, "preview: all light, all dark, half for Авто");
        ok(ThemeChoice.needsRetheme(false, true) && ThemeChoice.needsRetheme(true, false)
                && !ThemeChoice.needsRetheme(false, false) && !ThemeChoice.needsRetheme(true, true),
                "the wizard redraws only when the chosen colours differ from the screen's");

        // ---- the counter
        boolean[] all = {true, true, true, true, true, true, true, true};
        Progress p = Progress.of(all, 2);
        ok(p.count() == 8 && p.number() == 3, "all steps: Шаг 3 из 8");
        boolean[] noGoogleNoAlice = {true, true, true, false, true, true, false, true};
        p = Progress.of(noGoogleNoAlice, 4);
        ok(p.count() == 6 && p.number() == 4, "a step the unit lacks is not counted: picture = 4 of 6, got "
                + p.number() + " of " + p.count());
        p = Progress.of(noGoogleNoAlice, 7);
        ok(p.number() == 6 && p.count() == 6, "Done is the last of 6");
        p = Progress.of(all, 1);
        ok(p.opacity(0) == 0.75f && p.opacity(1) == 1f && p.opacity(2) == 0.22f,
                "segments: passed 0.75 (a remote that skipped itself counts as passed), current 1, coming 0.22");
        ok(p.width(36, 64, 8) == 7 * 44 + 64, "segment row width 36 x 7 + 64 + 8 gaps");
        p = new Progress(0, 5);
        ok(p.count() == 1 && p.current() == 0, "counter never below 1 of 1");

        // ---- remote search
        RemoteSearch r = new RemoteSearch(1000);
        ok(r.state() == RemoteSearch.State.SEARCHING, "starts searching");
        ok(!r.report(1000 + 59_999, false, false, "", 0), "nothing changes before 60 s");
        ok(r.report(1000 + 60_000, false, false, "", 0) && r.state() == RemoteSearch.State.NOT_FOUND,
                "60 s without a remote: not found");
        ok(!r.report(1000 + 61_000, false, false, "", 0) && r.state() == RemoteSearch.State.NOT_FOUND,
                "not found stays until something is found or Search again");
        r.retry(100_000);
        ok(r.state() == RemoteSearch.State.SEARCHING, "Search again: searching");
        ok(!r.report(159_999, false, false, null, 0), "a new 60 s after Search again");
        ok(r.report(160_000, false, false, null, 0) && r.state() == RemoteSearch.State.NOT_FOUND, "not found again");
        ok(r.report(161_000, false, true, "XGIMI RC", 0) && r.state() == RemoteSearch.State.FOUND
                && r.name().equals("XGIMI RC"), "a remote found while not found: found, with its name");
        r = new RemoteSearch(0);
        ok(r.report(10, false, false, "", 1) && r.state() == RemoteSearch.State.WAKE, "a paired remote asleep: press a key");
        ok(!r.report(70_000, false, false, "", 1) && r.state() == RemoteSearch.State.WAKE, "a paired remote never times out");
        r.connected();
        ok(!r.report(200_000, false, false, "", 0) && r.state() == RemoteSearch.State.CONNECTED, "connected stays");
        r.retry(300_000);
        ok(r.state() == RemoteSearch.State.CONNECTED, "Search again cannot undo connected");
        r = new RemoteSearch(0);
        ok(!r.report(5, false, true, "", 0) && r.state() == RemoteSearch.State.SEARCHING, "pairing without a name: searching");
        ok(r.report(6, true, false, "", 0) && r.state() == RemoteSearch.State.CONNECTED, "bridge connected");
        ok(RemoteSearch.TIMEOUT_MS == 60_000, "the not found time is 60 s");

        // ---- Wi-Fi list
        ok(ListState.of(false, 0, false) == ListState.WIFI_OFF, "Wi-Fi switching on");
        ok(ListState.of(true, 0, false) == ListState.SCANNING, "first scan");
        ok(ListState.of(true, 0, true) == ListState.NONE, "scan came back empty: No networks found");
        ok(ListState.of(true, 3, true) == ListState.LIST && ListState.of(false, 3, false) == ListState.LIST,
                "networks: the list");

        // ---- install offer gate (every model, only during a try, kill switch)
        ok(InstallOffer.gate("1", ""), "offer during a try");
        ok(InstallOffer.gate("1", "1"), "offer with the switch on");
        ok(!InstallOffer.gate("1", "0"), "kill switch ro.lumen.dsu_install=0");
        ok(!InstallOffer.gate("0", "") && !InstallOffer.gate("", ""), "no offer on a normal boot");

        // ---- focus on entry: a real row, never the scrolling container
        ok(ListState.focus(ListState.LIST) == ListState.FOCUS_FIRST_NETWORK, "networks: the first network is focused");
        ok(ListState.focus(ListState.NONE) == ListState.FOCUS_SEARCH_AGAIN, "no networks: Search again is focused");
        ok(ListState.focus(ListState.SCANNING) == ListState.FOCUS_ADD_MANUALLY
                && ListState.focus(ListState.WIFI_OFF) == ListState.FOCUS_ADD_MANUALLY, "first scan: Add network manually");

        // ---- language order: the current one first, then the rest
        int ru = Langs.indexOf(java.util.Locale.forLanguageTag("ru-RU"));
        int[] ord = Langs.order(ru);
        StringBuilder names = new StringBuilder();
        for (int i = 0; i < 6; i++) names.append(Langs.NAMES[ord[i]]).append(i < 5 ? ", " : "");
        ok(names.toString().equals("Русский, English, Українська, Қазақша, Беларуская, Deutsch"),
                "Russian first, then the spec order: " + names);
        ok(ord.length == Langs.TAGS.length && Langs.NAMES.length == Langs.TAGS.length, "every language once");
        java.util.Set<Integer> seen = new java.util.HashSet<>();
        for (int i : ord) seen.add(i);
        ok(seen.size() == Langs.TAGS.length, "the order is a permutation of the languages");
        ok(Langs.NAMES[Langs.order(Langs.indexOf(java.util.Locale.forLanguageTag("de-DE")))[0]].equals("Deutsch")
                && Langs.NAMES[Langs.order(-1)[0]].equals("English"), "German current: Deutsch first, unknown: English");
        ok(Langs.NAMES[Langs.indexOf(java.util.Locale.forLanguageTag("kk-KZ"))].equals("Қазақша"), "Kazakh: Қазақша");
        ok(Langs.TAGS[Langs.indexOf(java.util.Locale.forLanguageTag("zh-Hant-HK"))].equals("zh-TW")
                && Langs.TAGS[Langs.indexOf(java.util.Locale.forLanguageTag("zh-CN"))].equals("zh-CN"), "Chinese by script");

        // ---- QR geometry: whole-pixel modules in one path, the code fills the 400 card
        org.lumen.qr.QrCode q = org.lumen.qr.QrCode.encode("https://yandex.ru/quasar/lumen?code=482913");
        int qm = org.lumen.qr.QrView.module(352, q.size, 0);
        ok(q.size == 29 && qm == 12 && qm * q.size <= 352 && qm * q.size >= 0.84 * 400,
                "the demo code: 29 modules of 12 px, " + qm * q.size + " px of the 400 card");
        boolean fits = true;
        for (int v = 1; v <= 10; v++) {
            int size = v * 4 + 17, mm = org.lumen.qr.QrView.module(352, size, 0), off = org.lumen.qr.QrView.offset(352, size, mm);
            fits &= mm * size <= 352 && mm * size >= 0.78 * 400 && off >= 0 && off + mm * size <= 352;
        }
        ok(fits, "versions 1 to 10: whole modules inside 352 px, at least 78 % of the card");
        ok(org.lumen.qr.QrView.module(260, 25, 4) == 7, "with a 4 module quiet zone: 260 px / 33 = 7");

        System.out.println("setup flow: " + n + " checks, " + bad + " failed");
        System.exit(bad == 0 ? 0 : 1);
    }
}
