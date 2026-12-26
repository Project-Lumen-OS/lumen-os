// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.setup;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

import org.junit.Test;
import org.lumen.qr.QrCode;
import org.lumen.qr.QrView;
import org.lumen.setup.net.ListState;
import org.lumen.setup.steps.DoneStep;
import org.lumen.ui.ThemeMode;

/**
 * The rules behind the steps of Lumen Setup: the step counter, the remote step's
 * search and its 60 s "not found", the Wi-Fi list states and where each one puts the focus, the language order, the
 * QR code's whole-pixel grid and the install offer's gate.
 */
public final class FlowTest {
    @Test
    public void theThemeStep() {
        // ---- the theme step: Светлая first and the default, the preview follows the focus, OK writes lumen_ui_theme
        assertWithMessage("theme rows: Светлая, Тёмная, Авто").that(Arrays.asList(ThemeChoice.ORDER).equals(Arrays.asList(ThemeMode.LIGHT,
                ThemeMode.DARK, ThemeMode.AUTO))).isTrue();
        assertWithMessage("nothing stored yet: Светлая focused").that(ThemeChoice.initialRow(ThemeMode.parse(null))).isEqualTo(0);
        assertWithMessage("a stored choice is focused when the step comes back")
                .that(ThemeChoice.initialRow(ThemeMode.DARK) == 1 && ThemeChoice.initialRow(ThemeMode.AUTO) == 2).isTrue();
        assertWithMessage("preview: all light, all dark, half for Авто").that(ThemeChoice.lightShare(ThemeMode.LIGHT) == 1f && ThemeChoice.lightShare(ThemeMode.DARK) == 0f
                && ThemeChoice.lightShare(ThemeMode.AUTO) == 0.5f).isTrue();
        assertWithMessage("the wizard redraws only when the chosen colours differ from the screen's").that(ThemeChoice.needsRetheme(false, true) && ThemeChoice.needsRetheme(true, false)
                && !ThemeChoice.needsRetheme(false, false) && !ThemeChoice.needsRetheme(true, true)).isTrue();
    }

    /** The step Done once offered every projector the name of one model. */
    @Test
    public void theProjectorHasItsOwnNames() {
        assertThat(DoneStep.ownNames("XGIMI X50 Ultra")).containsExactly("XGIMI X50 Ultra", "X50 Ultra").inOrder();
        assertThat(DoneStep.ownNames("JMGO  N5S Ultra Max")).containsExactly("JMGO N5S Ultra Max", "N5S Ultra Max").inOrder();
        assertThat(DoneStep.ownNames("Projector")).containsExactly("Projector");
        assertThat(DoneStep.ownNames(" ")).isEmpty();
    }

    @Test
    public void theCounter() {
        // ---- the counter
        boolean[] all = {true, true, true, true, true, true, true, true};
        Progress p = Progress.of(all, 2);
        assertWithMessage("all steps: Шаг 3 из 8").that(p.count() == 8 && p.number() == 3).isTrue();
        boolean[] noGoogleNoAlice = {true, true, true, false, true, true, false, true};
        p = Progress.of(noGoogleNoAlice, 4);
        assertWithMessage("a step the unit lacks is not counted: picture = 4 of 6, got "
                + p.number() + " of " + p.count()).that(p.count() == 6 && p.number() == 4).isTrue();
        p = Progress.of(noGoogleNoAlice, 7);
        assertWithMessage("Done is the last of 6").that(p.number() == 6 && p.count() == 6).isTrue();
        p = Progress.of(all, 1);
        assertWithMessage("segments: passed 0.75 (a remote that skipped itself counts as passed), current 1, coming 0.22")
                .that(p.opacity(0) == 0.75f && p.opacity(1) == 1f && p.opacity(2) == 0.22f).isTrue();
        assertWithMessage("segment row width 36 x 7 + 64 + 8 gaps").that(p.width(36, 64, 8) == 7 * 44 + 64).isTrue();
        p = new Progress(0, 5);
        assertWithMessage("counter never below 1 of 1").that(p.count() == 1 && p.current() == 0).isTrue();
    }

    @Test
    public void theSearchForTheRemote() {
        // ---- remote search
        RemoteSearch r = new RemoteSearch(1000);
        assertWithMessage("starts searching").that(r.state()).isEqualTo(RemoteSearch.State.SEARCHING);
        assertWithMessage("nothing changes before 60 s").that(r.report(1000 + 59_999, false, false, "", 0)).isFalse();
        assertWithMessage("60 s without a remote: not found")
                .that(r.report(1000 + 60_000, false, false, "", 0) && r.state() == RemoteSearch.State.NOT_FOUND).isTrue();
        assertWithMessage("not found stays until something is found or Search again")
                .that(!r.report(1000 + 61_000, false, false, "", 0) && r.state() == RemoteSearch.State.NOT_FOUND).isTrue();
        r.retry(100_000);
        assertWithMessage("Search again: searching").that(r.state()).isEqualTo(RemoteSearch.State.SEARCHING);
        assertWithMessage("a new 60 s after Search again").that(r.report(159_999, false, false, null, 0)).isFalse();
        assertWithMessage("not found again").that(r.report(160_000, false, false, null, 0) && r.state() == RemoteSearch.State.NOT_FOUND).isTrue();
        assertWithMessage("a remote found while not found: found, with its name").that(r.report(161_000, false, true, "XGIMI RC", 0) && r.state() == RemoteSearch.State.FOUND
                && r.name().equals("XGIMI RC")).isTrue();
        r = new RemoteSearch(0);
        assertWithMessage("a paired remote asleep: press a key")
                .that(r.report(10, false, false, "", 1) && r.state() == RemoteSearch.State.WAKE).isTrue();
        assertWithMessage("a paired remote never times out")
                .that(!r.report(70_000, false, false, "", 1) && r.state() == RemoteSearch.State.WAKE).isTrue();
        r.connected();
        assertWithMessage("connected stays").that(!r.report(200_000, false, false, "", 0) && r.state() == RemoteSearch.State.CONNECTED).isTrue();
        r.retry(300_000);
        assertWithMessage("Search again cannot undo connected").that(r.state()).isEqualTo(RemoteSearch.State.CONNECTED);
        r = new RemoteSearch(0);
        assertWithMessage("pairing without a name: searching")
                .that(!r.report(5, false, true, "", 0) && r.state() == RemoteSearch.State.SEARCHING).isTrue();
        assertWithMessage("bridge connected").that(r.report(6, true, false, "", 0) && r.state() == RemoteSearch.State.CONNECTED).isTrue();
    }

    @Test
    public void theListOfNetworks() {
        // ---- Wi-Fi list
        assertWithMessage("Wi-Fi switching on").that(ListState.of(false, 0, false)).isEqualTo(ListState.WIFI_OFF);
        assertWithMessage("first scan").that(ListState.of(true, 0, false)).isEqualTo(ListState.SCANNING);
        assertWithMessage("scan came back empty: No networks found").that(ListState.of(true, 0, true)).isEqualTo(ListState.NONE);
        assertWithMessage("networks: the list")
                .that(ListState.of(true, 3, true) == ListState.LIST && ListState.of(false, 3, false) == ListState.LIST).isTrue();
    }

    @Test
    public void theOfferToInstall() {
        // ---- install offer gate (every model, only during a try, kill switch)
        assertWithMessage("offer during a try").that(InstallOffer.gate("1", "")).isTrue();
        assertWithMessage("offer with the switch on").that(InstallOffer.gate("1", "1")).isTrue();
        assertWithMessage("kill switch ro.lumen.dsu_install=0").that(InstallOffer.gate("1", "0")).isFalse();
        assertWithMessage("no offer on a normal boot").that(!InstallOffer.gate("0", "") && !InstallOffer.gate("", "")).isTrue();
    }

    @Test
    public void theFirstFocusOfTheNetworks() {
        // ---- focus on entry: a real row, never the scrolling container
        assertWithMessage("networks: the first network is focused").that(ListState.focus(ListState.LIST)).isEqualTo(ListState.FOCUS_FIRST_NETWORK);
        assertWithMessage("no networks: Search again is focused").that(ListState.focus(ListState.NONE)).isEqualTo(ListState.FOCUS_SEARCH_AGAIN);
        assertWithMessage("first scan: Add network manually").that(ListState.focus(ListState.SCANNING) == ListState.FOCUS_ADD_MANUALLY
                && ListState.focus(ListState.WIFI_OFF) == ListState.FOCUS_ADD_MANUALLY).isTrue();
    }

    @Test
    public void theOrderOfTheLanguages() {
        // ---- language order: the current one first, then the rest
        int ru = Langs.indexOf(Locale.forLanguageTag("ru-RU"));
        int[] ord = Langs.order(ru);
        StringBuilder names = new StringBuilder();
        for (int i = 0; i < 6; i++) names.append(Langs.NAMES[ord[i]]).append(i < 5 ? ", " : "");
        assertWithMessage("Russian first, then the spec order: " + names)
                .that(names.toString().equals("Русский, English, Українська, Қазақша, Беларуская, Deutsch")).isTrue();
        assertWithMessage("every language once").that(ord.length == Langs.TAGS.length && Langs.NAMES.length == Langs.TAGS.length).isTrue();
        Set<Integer> seen = new HashSet<>();
        for (int i : ord) seen.add(i);
        assertWithMessage("the order is a permutation of the languages").that(seen.size() == Langs.TAGS.length).isTrue();
        assertWithMessage("German current: Deutsch first, unknown: English").that(Langs.NAMES[Langs.order(Langs.indexOf(Locale.forLanguageTag("de-DE")))[0]].equals("Deutsch")
                && Langs.NAMES[Langs.order(-1)[0]].equals("English")).isTrue();
        assertWithMessage("Kazakh: Қазақша").that(Langs.NAMES[Langs.indexOf(Locale.forLanguageTag("kk-KZ"))].equals("Қазақша")).isTrue();
        assertWithMessage("Chinese by script").that(Langs.TAGS[Langs.indexOf(Locale.forLanguageTag("zh-Hant-HK"))].equals("zh-TW")
                && Langs.TAGS[Langs.indexOf(Locale.forLanguageTag("zh-CN"))].equals("zh-CN")).isTrue();
    }

    @Test
    public void aCodeThatAPhoneCanRead() {
        // ---- QR geometry: whole-pixel modules in one path, the code fills the 400 card
        QrCode q = QrCode.encode("https://yandex.ru/quasar/lumen?code=482913");
        int qm = QrView.module(352, q.size, 0);
        assertWithMessage("the demo code: 29 modules of 12 px, " + qm * q.size + " px of the 400 card")
                .that(q.size == 29 && qm == 12 && qm * q.size <= 352 && qm * q.size >= 0.84 * 400).isTrue();
        boolean fits = true;
        for (int v = 1; v <= 10; v++) {
            int size = v * 4 + 17, mm = QrView.module(352, size, 0), off = QrView.offset(352, size, mm);
            fits &= mm * size <= 352 && mm * size >= 0.78 * 400 && off >= 0 && off + mm * size <= 352;
        }
        assertWithMessage("versions 1 to 10: whole modules inside 352 px, at least 78 % of the card").that(fits).isTrue();
        assertWithMessage("with a 4 module quiet zone: 260 px / 33 = 7").that(QrView.module(260, 25, 4)).isEqualTo(7);
    }
}
