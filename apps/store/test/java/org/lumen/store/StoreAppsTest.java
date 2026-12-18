// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.store;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

/**
 * Catalog format 4 (2026-12-16: Lumen Store distributes apps, the image is bare like stock): an app the Store
 * installs, updates and removes like a module (not preinstalled), its builds per ABI, the Apps tab; and the offers for
 * it on a unit whose image does not carry it (install), on one whose image still carries it (only updates), and on one
 * where a package of that name is signed by someone else (refused). Every install still waits for the page's button.
 */
public final class StoreAppsTest {
    static final String KEY = CatalogTest.KEY, OTHER = CatalogTest.OTHER, SHA = CatalogTest.SHA;
    /** Lumen Play's own signing key (devices/_image/prebuilt.tsv signer). */
    static final String PLAY_KEY = "39ab3b9e6436929ef3663681a8e10e78b429cbac53e93bd9e904cb74be4772a0";
    static final List<String> ARM64 = Arrays.asList("arm64-v8a", "armeabi-v7a", "armeabi");
    static final List<String> ARM32 = Arrays.asList("armeabi-v7a", "armeabi");
    static final Access.Unit U64 = new Access.Unit("m64", 150, 7, "", null, true, ARM64);
    static final Access.Unit U32 = new Access.Unit("m32", 150, 7, "", null, true, ARM32);

    static String build(int vc, String abis, String extra) {
        return "{\"version_code\": " + vc + ", \"version_name\": \"2.0." + vc + "\", \"url\":"
                + " \"https://github.com/example/player/releases/download/v2.0.3/lumen-play-" + vc + ".apk\","
                + " \"sha256\": \"" + SHA + "\", \"size\": 40073224, \"signer\": \"" + PLAY_KEY + "\", \"models\": [\"*\"],"
                + " \"min_os\": \"1.0.10-beta40\", \"min_os_code\": 140" + (abis.isEmpty() ? "" : ", \"abis\": [" + abis + "]")
                + extra + "}";
    }

    static String app(String extra, String builds) {
        return "{\"id\": \"lumen-play\", \"package\": \"org.example.player\", \"kind\": \"app\", \"level\": \"optional\","
                + " \"name\": {\"en\": \"Lumen Play\"}, \"summary\": {\"en\": \"Films from USB and network folders\"}" + extra
                + ", \"builds\": [" + builds + "]}";
    }

    static String catalog(int format, String modules) {
        return "{\"format\": " + format + ", \"serial\": 9, \"modules\": [" + modules + "]}";
    }

    static Catalog.Module ok(String module) throws Catalog.Bad {
        return Catalog.parse(catalog(4, module), KEY).modules.get(0);
    }

    static void bad(int format, String module) {
        assertThrows(Catalog.Bad.class, () -> Catalog.parse(catalog(format, module), KEY));
    }

    static Set<String> set(String... s) { return new HashSet<>(Arrays.asList(s)); }

    static final String ARM64_ABI = "\"arm64-v8a\"", ARM32_ABI = "\"armeabi-v7a\"";

    @Test
    public void formatFourReadsAnAppTheStoreInstalls() throws Exception {
        Catalog.Module m = ok(app("", build(21, ARM64_ABI, "")));
        assertThat(m.kind).isEqualTo(Catalog.Kind.APP);
        assertThat(m.preinstalled).isFalse();
        assertThat(m.installable()).isTrue();
        assertThat(m.category).isEqualTo(Catalog.Category.APPS);          // the Apps tab without naming it
        assertThat(m.builds.get(0).abis).containsExactly("arm64-v8a");
        assertThat(m.builds.get(0).signer).isEqualTo(PLAY_KEY);
        assertThat(Catalog.FORMAT).isEqualTo(Catalog.FORMAT_APPS);
        assertThat(Catalog.Category.APPS.token()).isEqualTo("apps");
        // a preinstalled app stays what it was: updated only, under System
        Catalog.Module pre = ok(app(", \"preinstalled\": true", build(21, "", "")));
        assertThat(pre.installable()).isFalse();
        assertThat(pre.category).isEqualTo(Catalog.Category.SYSTEM);
        assertThat(ok(app(", \"category\": \"apps\"", build(21, "", ""))).category).isEqualTo(Catalog.Category.APPS);
        // modules and Core keep their rule
        assertThat(Catalog.parse(catalog(4, ShelfCatalogTest.module("", ShelfCatalogTest.build(""))), KEY).modules.get(0)
                .installable()).isTrue();
    }

    @Test
    public void earlierFormatsRefuseWhatFormatFourAdds() {
        bad(3, app("", build(21, "", "")));                                // an app the Store installs
        bad(3, app(", \"preinstalled\": true", build(21, ARM64_ABI, "")));  // abis
        bad(3, app(", \"preinstalled\": true, \"category\": \"apps\"", build(21, "", "")));
        bad(2, app(", \"preinstalled\": true", build(21, ARM64_ABI, "")));
    }

    @Test
    public void refusesWhatAnAppEntryMayNotBe() {
        bad(4, app("", build(21, "", "").replace(PLAY_KEY, KEY)));            // the module key signs no app (Core trusts it)
        bad(4, app(", \"preinstalled\": true", build(21, "", "").replace(PLAY_KEY, KEY)));
        bad(4, app("", ""));                                                  // no build
        bad(4, app(", \"preinstalled\": true, \"category\": \"apps\"", build(21, "", "")));   // Apps: only what installs
        bad(4, ShelfCatalogTest.module(", \"category\": \"apps\"", ShelfCatalogTest.build("")));   // a module never sits there
        bad(4, app("", build(21, "\"mips\"", "")));                           // not an ABI
        bad(4, app("", build(21, "\"arm64-v8a\", \"arm64-v8a\"", "")));      // twice
        bad(4, app("", build(21, "", ", \"abis\": []")));                     // empty list
        bad(4, app("", build(21, "", ", \"abis\": \"arm64-v8a\"")));          // not a list
        // one version twice for one model: refused unless the two builds are for different ABIs
        bad(4, app("", build(21, "", "") + ", " + build(21, "", "")));
        bad(4, app("", build(21, ARM64_ABI, "") + ", " + build(21, ARM64_ABI + ", " + ARM32_ABI, "")));
        bad(4, app("", build(21, ARM64_ABI, "") + ", " + build(21, "", "")));
    }

    @Test
    public void oneVersionPerAbiPicksTheUnitsBestAbi() throws Exception {
        Catalog.Module m = ok(app("", build(21, ARM32_ABI, "") + ", " + build(21, ARM64_ABI, "")));
        assertThat(Access.pick(m, U64).abis).containsExactly("arm64-v8a");    // the 64-bit build on a 64-bit unit
        assertThat(Access.pick(m, U32).abis).containsExactly("armeabi-v7a");   // the only one a 32-bit unit runs
        Catalog.Module only64 = ok(app("", build(21, ARM64_ABI, "")));
        assertThat(Access.pick(only64, U32)).isNull();
        assertThat(Access.decide(only64, U32, Access.ABSENT, KEY).state).isEqualTo(Access.State.HIDDEN);
        assertThat(Access.runs(only64.builds.get(0), U32)).isFalse();
        assertThat(Access.runs(only64.builds.get(0), new Access.Unit("m32", 150, 7, ""))).isTrue();   // ABIs unknown
        Catalog.Module any = ok(app("", build(21, "", "")));
        assertThat(Access.runs(any.builds.get(0), U32)).isTrue();             // no native code: every unit
        assertThat(Access.abiRank(any.builds.get(0), U32)).isEqualTo(2);       // ranks after every ABI build
        assertThat(Access.abiRank(m.builds.get(0), U64)).isEqualTo(1);
        // a newer version wins over a better ABI
        Catalog.Module newer = ok(app("", build(21, ARM64_ABI, "") + ", " + build(22, ARM32_ABI, "")));
        assertThat(Access.pick(newer, U64).versionCode).isEqualTo(22);
    }

    @Test
    public void offersOnABareImageAnImageThatCarriesItAndANameTaken() throws Exception {
        Catalog.Module m = ok(app("", build(21, "", "")));
        Access.Offer install = Access.decide(m, U64, Access.ABSENT, KEY);       // the bare image: the user may install it
        assertThat(install.state).isEqualTo(Access.State.INSTALL);
        assertThat(install.build.versionCode).isEqualTo(21);
        assertThat(install.removable).isFalse();
        Access.Offer data = Access.decide(m, U64, new Access.Installed(true, 21, set(PLAY_KEY), false), KEY);
        assertThat(data.state).isEqualTo(Access.State.INSTALLED);              // installed by the Store: removable
        assertThat(data.removable).isTrue();
        assertThat(data.kept).isEqualTo(Access.Kept.NONE);
        Access.Offer old = Access.decide(m, U64, new Access.Installed(true, 20, set(PLAY_KEY), true), KEY);
        assertThat(old.state).isEqualTo(Access.State.UPDATE);                 // an older image's copy: its update
        assertThat(old.removable).isFalse();                                   // the image's copy is never removed
        assertThat(old.kept).isEqualTo(Access.Kept.BUILT_IN);
        Access.Offer taken = Access.decide(m, U64, new Access.Installed(true, 20, set(OTHER), false), KEY);
        assertThat(taken.state).isEqualTo(Access.State.REFUSED);              // a package of that name by someone else
        Access.Offer required = Access.decide(ok(app("", build(21, "", "")).replace("\"optional\"", "\"required\"")), U64,
                new Access.Installed(true, 21, set(PLAY_KEY), false), KEY);
        assertThat(required.removable).isFalse();
        assertThat(required.kept).isEqualTo(Access.Kept.REQUIRED);
        // the preinstalled app of formats 1 to 3: never installed where the image lacks it
        Catalog.Module pre = ok(app(", \"preinstalled\": true", build(21, "", "")));
        assertThat(Access.decide(pre, U64, Access.ABSENT, KEY).state).isEqualTo(Access.State.HIDDEN);
        assertThat(Access.decide(pre, U64, new Access.Installed(true, 20, set(PLAY_KEY), false), KEY).removable).isFalse();
        // what waits for the user: the install and the update, both only on the page's button
        assertThat(Access.waiting(Arrays.asList(install, data, old, taken))).isEqualTo(2);
        assertThat(Access.confirmPage(install, Collections.singletonList(install))).isSameInstanceAs(install);
        assertThat(Access.confirmLine(install.build)).hasLength(64 + 7);
    }

    @Test
    public void anAppTooNewForTheUnitWaitsForLumenOsOrCore() throws Exception {
        Catalog.Module m = ok(app("", build(21, "", "").replace("\"min_os_code\": 140", "\"min_os_code\": 200")));
        Access.Offer o = Access.decide(m, U64, Access.ABSENT, KEY);
        assertThat(o.state).isEqualTo(Access.State.NEEDS_OS);
        Catalog.Module core = ok(app("", build(21, "", ", \"min_core\": 9")));
        Access.Offer hidden = Access.decide(core, U64, Access.ABSENT, KEY);
        assertThat(hidden.state).isEqualTo(Access.State.HIDDEN);
        Catalog c = Catalog.parse(catalog(4, CoreUpdateTest.coreModule("", CoreUpdateTest.coreBuild(301, "\"m64\"", 9,
                CoreUpdateTest.DUMP))), KEY);
        Access.Offer coreUpdate = Access.decide(c.modules.get(0), U64,
                new Access.Installed(true, 200, set(OTHER), true), KEY);
        assertThat(coreUpdate.state).isEqualTo(Access.State.UPDATE);
        List<Access.Offer> first = Access.coreFirst(Arrays.asList(coreUpdate, hidden), U64, null);
        assertThat(first.get(1).state).isEqualTo(Access.State.NEEDS_CORE);   // the app's page offers Core first
        assertThat(Access.coreFor(first.get(1), first)).isSameInstanceAs(coreUpdate);
    }

    @Test
    public void theShowcaseHasAnAppsTabAndAnAppsInstallHasThreeSteps() throws Exception {
        Catalog.Module app = ok(app("", build(21, "", "")));
        Catalog.Module mod = Catalog.parse(catalog(4, ShelfCatalogTest.module(", \"category\": \"picture\"",
                ShelfCatalogTest.build(""))), KEY).modules.get(0);
        List<Access.Offer> offers = Arrays.asList(Access.decide(mod, U64, Access.ABSENT, KEY),
                Access.decide(app, U64, Access.ABSENT, KEY));
        Shelf s = Shelf.of(offers, StoreView.of(offers, Collections.emptyMap(), Collections.emptyMap()));
        assertThat(s.tabs.get(1).kind).isEqualTo(Shelf.Tab.Kind.CATEGORY);
        assertThat(s.tabs.get(1).category).isEqualTo(Catalog.Category.APPS);  // Apps first after All
        assertThat(s.cards(s.tabs.get(1))).hasSize(1);
        assertThat(s.cards(s.tabs.get(1)).get(0).pkg()).isEqualTo("org.example.player");
        assertThat(s.cards.get(0).pkg()).isEqualTo("org.example.player");     // apps lead the All tab
        assertThat(s.cards.get(0).state).isEqualTo(Shelf.State.AVAILABLE);
        assertThat(Steps.of(false)).containsExactly(Steps.Step.DOWNLOAD, Steps.Step.CHECK, Steps.Step.INSTALL).inOrder();
        assertThat(Steps.count(false)).isEqualTo(3);
        assertThat(Steps.of(true)).hasSize(Steps.COUNT);
        assertThat(Steps.count(true)).isEqualTo(4);
        // Install on the page of an app the Store installed and may remove: install first, remove last
        StoreView.Item it = StoreView.of(Collections.singletonList(Access.decide(app, U64,
                new Access.Installed(true, 20, set(PLAY_KEY), false), KEY)), Collections.emptyMap(), Collections.emptyMap()).installed.get(0);
        assertThat(StoreView.actions(it)).containsExactly(StoreView.Action.UPDATE, StoreView.Action.REMOVE,
                StoreView.Action.BACK).inOrder();
    }

    /** Format 4 is one schema: an app the Store installs may be entitled too (Catalog access), with its ABIs kept. */
    @Test
    public void formatFourCarriesAppsAndAccessInOneSchema() throws Exception {
        assertThat(Catalog.FORMAT_ACCESS).isEqualTo(Catalog.FORMAT_APPS);
        assertThat(Catalog.FORMAT).isEqualTo(Catalog.FORMAT_APPS);
        String entitled = build(21, ARM64_ABI, "").replace("https://github.com/example/player/releases/download/v2.0.3/",
                "https://api.lumen-os.net/store/v4" + Catalog.ENTITLED_PATH + "lumen-play/");
        Catalog.Module m = ok(app(", \"access\": \"entitled\"", entitled));
        assertThat(m.installable()).isTrue();
        assertThat(m.access).isEqualTo(Catalog.Terms.ENTITLED);
        assertThat(m.category).isEqualTo(Catalog.Category.APPS);
        assertThat(m.builds.get(0).abis).containsExactly("arm64-v8a");
        assertThat(m.withoutBuilds().installable()).isTrue();             // a unit without the token: no build, same entry
        assertThat(m.withoutBuilds().builds).isEmpty();
        // a free app keeps its developer's URL; an app the image carries is never entitled; format 3 knows neither key
        assertThat(ok(app(", \"access\": \"free\"", build(21, ARM64_ABI, ""))).access).isEqualTo(Catalog.Terms.FREE);
        bad(4, app(", \"preinstalled\": true, \"access\": \"entitled\"", entitled));
        bad(4, app(", \"access\": \"entitled\"", build(21, ARM64_ABI, "")));
        bad(3, app(", \"preinstalled\": true, \"access\": \"free\"", build(21, "", "")));
    }
}
