// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.store;

import static com.google.common.truth.Truth.assertThat;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

import org.junit.jupiter.api.Test;

/**
 * Access: which build a unit sees (model, Lumen version code, Core API, named units), what the Store offers for each
 * module, and the check of a downloaded APK against its catalog row.
 */
public final class AccessTest {
    static final String KEY = CatalogTest.KEY, OTHER = CatalogTest.OTHER;
    static final Access.Unit X50 = new Access.Unit("g0111", 150, 1);
    static final Access.Unit Z9X = new Access.Unit("g0082", 150, 1);

    static Set<String> set(String... s) { return new HashSet<>(Arrays.asList(s)); }

    static Catalog.Module module(String level, String... builds) throws Exception {
        String json = CatalogTest.catalog(CatalogTest.module("", String.join(", ", builds)).replace("\"optional\"", "\"" + level + "\""));
        return Catalog.parse(json, KEY).modules.get(0);
    }

    static String b(int vc, String extra) {
        return CatalogTest.build(extra).replace("\"version_code\": 3", "\"version_code\": " + vc);
    }

    @Test
    public void visibleByModelVersionAndCore() throws Exception {
        Catalog.Build b = module("optional", b(3, "")).builds.get(0);
        assertThat(Access.visible(b, X50)).isTrue();
        assertThat(Access.visible(b, Z9X)).isFalse();
        Catalog.Build all = module("optional", b(3, "").replace("\"g0111\", \"h0062\"", "\"*\"")).builds.get(0);
        assertThat(Access.visible(all, Z9X)).isTrue();
        Catalog.Build range = module("optional", b(3, ", \"max_lumen_code\": 150").replace("\"min_os_code\": 100", "\"min_os_code\": 150")).builds.get(0);
        assertThat(Access.visible(range, X50)).isTrue();
        assertThat(Access.visible(range, new Access.Unit("g0111", 149, 1))).isFalse();
        assertThat(Access.visible(range, new Access.Unit("g0111", 151, 1))).isFalse();
        Catalog.Build core2 = module("optional", b(3, ", \"min_core\": 2")).builds.get(0);
        assertThat(Access.visible(core2, X50)).isFalse();
        assertThat(Access.visible(core2, new Access.Unit("g0111", 150, 2))).isTrue();
    }

    /** A unit by its UnitId (lumen-privacy UnitId), never by its serial. */
    static Access.Unit unit(String model, String unitId) {
        return new Access.Unit(model, 150, 1, null, false, null, unitId, null);
    }

    @Test
    public void visibleByUnitId() throws Exception {
        Catalog.Build named = module("tester", b(3, ", \"units\": [\"7175\", \"74d7\"]")).builds.get(0);
        assertThat(named.units).containsExactly("7175", "74d7").inOrder();
        assertThat(Access.visible(named, unit("g0111", "7175"))).isTrue();
        assertThat(Access.visible(named, unit("g0111", "74d7"))).isTrue();
        assertThat(Access.visible(named, unit("g0111", "3751"))).isFalse();                 // another unit
        assertThat(Access.visible(named, unit("g0111", ""))).isFalse();                     // Core named none
        assertThat(Access.visible(named, unit("g0114", "7175"))).isFalse();                 // still the build's models
        // a build that names nobody shows to every unit of its models
        Catalog.Build all = module("optional", b(3, "")).builds.get(0);
        assertThat(Access.visible(all, unit("g0111", ""))).isTrue();
        Catalog.Module later = module("tester", b(3, ", \"units\": [\"7175\"], \"min_core\": 5"));
        assertThat(Access.needsCore(later, unit("g0111", "7175"))).isNotNull();
        assertThat(Access.needsCore(later, unit("g0111", "3751"))).isNull();
    }

    @Test
    public void picksTheNewestVisible() throws Exception {
        Catalog.Module m = module("optional", b(3, ""), b(5, ", \"min_core\": 2"), b(4, ""), b(9, "").replace("\"g0111\"", "\"g0114\""));
        assertThat(Access.pick(m, X50).versionCode).isEqualTo(4);
        assertThat(Access.pick(m, Z9X)).isNull();
        // two builds of one version differ by their ABI: a unit whose ABIs are not known gets the first of them
        Catalog.Module tie = module("optional", b(4, ", \"abis\": [\"x86\"]").replace("1.0.2", "a"), b(4, ", \"abis\": [\"x86_64\"]").replace("1.0.2", "b"));
        assertThat(Access.pick(tie, X50).versionName).isEqualTo("a");
    }

    @Test
    public void offers() throws Exception {
        Catalog.Module m = module("optional", b(4, ""));
        Access.Offer none = Access.decide(m, Z9X, Access.ABSENT, KEY);
        assertThat(none.state).isEqualTo(Access.State.HIDDEN);
        Access.Offer install = Access.decide(m, X50, Access.ABSENT, KEY);
        assertThat(install.state).isEqualTo(Access.State.INSTALL);
        assertThat(install.build.versionCode).isEqualTo(4);
        Access.Offer update = Access.decide(m, X50, new Access.Installed(true, 3, set(KEY), false), KEY);
        assertThat(update.state).isEqualTo(Access.State.UPDATE);
        assertThat(update.removable).isTrue();
        Access.Offer same = Access.decide(m, X50, new Access.Installed(true, 4, set(KEY.toUpperCase()), false), KEY);
        assertThat(same.state).isEqualTo(Access.State.INSTALLED);
        assertThat(same.build).isNull();
        Access.Offer newer = Access.decide(m, X50, new Access.Installed(true, 7, set(KEY), false), KEY);
        assertThat(newer.state).isEqualTo(Access.State.INSTALLED);                // never a lower version
        Access.Offer foreign = Access.decide(m, X50, new Access.Installed(true, 1, set(OTHER), false), KEY);
        assertThat(foreign.state).isEqualTo(Access.State.REFUSED);
        assertThat(foreign.removable).isFalse();
        Access.Offer gone = Access.decide(m, Z9X, new Access.Installed(true, 1, set(KEY), false), KEY);
        assertThat(gone.state).isEqualTo(Access.State.INSTALLED);                 // no build for it now: kept, removable
        assertThat(gone.removable).isTrue();
        // the version whose day is shown: the newest one for this unit, also when it is there already
        for (Access.Offer o : Arrays.asList(install, update, same, newer, foreign)) assertThat(Access.newest(o, X50).versionCode).isEqualTo(4);
        assertThat(Access.newest(none, Z9X)).isNull();
        assertThat(Access.newest(gone, Z9X)).isNull();
        Access.Offer absent = Access.decide(Catalog.parse(CatalogTest.catalog(CARRIED.replace("[]", "[" + b(4, "").replace(KEY, OTHER) + "]")), KEY).modules.get(0), X50,
                Access.ABSENT, KEY);
        assertThat(absent.state).isEqualTo(Access.State.HIDDEN);
        assertThat(Access.newest(absent, X50)).isNull();
    }

    /** Nothing installs without the user; the daily job only counts what waits for a confirmation. */
    @Test
    public void updatesWaitForTheUsersConfirmation() throws Exception {
        Catalog.Module m = module("optional", b(4, ""));
        Catalog.Module req = module("required", b(4, ""));
        Access.Offer install = Access.decide(m, X50, Access.ABSENT, KEY);
        Access.Offer update = Access.decide(m, X50, new Access.Installed(true, 3, set(KEY), false), KEY);
        Access.Offer missing = Access.decide(req, X50, Access.ABSENT, KEY);
        Access.Offer same = Access.decide(m, X50, new Access.Installed(true, 4, set(KEY), false), KEY);
        Access.Offer hidden = Access.decide(m, Z9X, Access.ABSENT, KEY);
        Access.Offer foreign = Access.decide(m, X50, new Access.Installed(true, 1, set(OTHER), false), KEY);
        assertThat(Access.waiting(Arrays.asList(install, update, missing, same, hidden, foreign))).isEqualTo(3);
        assertThat(Access.waiting(Arrays.asList(same, hidden, foreign))).isEqualTo(0);
        assertThat(Access.waiting(Collections.emptyList())).isEqualTo(0);
        assertThat(Access.waiting(Collections.singletonList(update))).isEqualTo(1);
        // a module's own page confirms its own build
        assertThat(Access.confirmPage(update, Collections.singletonList(update))).isSameInstanceAs(update);
        assertThat(Access.confirmPage(null, Collections.singletonList(update))).isNull();
    }

    /** The sha256 on a page: eight groups of eight, the whole hash, lower case. */
    @Test
    public void theConfirmLineShowsTheWholeHash() throws Exception {
        Catalog.Build b = module("optional", b(3, "")).builds.get(0);
        String line = Access.confirmLine(b);
        assertThat(line.replace("\u2009", "")).isEqualTo(b.sha256);
        assertThat(line.split("\u2009")).hasLength(8);
        assertThat(line).hasLength(64 + 7);                                        // no separator at either end
        for (String g : line.split("\u2009")) assertThat(g).hasLength(8);
        assertThat(line).isEqualTo(line.toLowerCase(java.util.Locale.ROOT));
        assertThat(Access.confirmLine(null)).isEmpty();
    }

    @Test
    public void requiredAndPreinstalledAreNeverRemovable() throws Exception {
        Catalog.Module req = module("required", b(4, ""));
        assertThat(Access.decide(req, X50, Access.ABSENT, KEY).state).isEqualTo(Access.State.INSTALL);  // offered, never by itself
        assertThat(Access.decide(req, X50, new Access.Installed(true, 4, set(KEY), false), KEY).removable).isFalse();
        Catalog.Module opt = module("optional", b(4, ""));
        assertThat(Access.decide(opt, X50, new Access.Installed(true, 4, set(KEY), true), KEY).removable).isFalse();
    }

    @Test
    public void appsAreUpdatedNeverInstalled() throws Exception {
        String app = CatalogTest.AIRPLAY.replace("\"builds\": []", "\"builds\": [" + b(20, "").replace(KEY, OTHER) + "]");
        Catalog.Module a = Catalog.parse(CatalogTest.catalog(app), KEY).modules.get(0);
        assertThat(Access.decide(a, X50, Access.ABSENT, KEY).state).isEqualTo(Access.State.HIDDEN);
        Access.Offer up = Access.decide(a, X50, new Access.Installed(true, 19, set(OTHER), true), KEY);
        assertThat(up.state).isEqualTo(Access.State.UPDATE);
        assertThat(up.removable).isFalse();
        Access.Offer key = Access.decide(a, X50, new Access.Installed(true, 19, set(KEY), true), KEY);
        assertThat(key.state).isEqualTo(Access.State.REFUSED);                    // another model's key: never
        Access.Offer noBuild = Access.decide(a, Z9X, new Access.Installed(true, 19, set(KEY), true), KEY);
        assertThat(noBuild.state).isEqualTo(Access.State.INSTALLED);
    }

    @Test
    public void downloadedApkMustBeTheRow() throws Exception {
        Catalog.Module m = module("optional", b(4, ""));
        Catalog.Build b = m.builds.get(0);
        String pkg = m.pkg, sha = CatalogTest.SHA;
        assertThat(Access.check(m, b, sha, 4096, pkg, 4, set(KEY))).isNull();
        assertThat(Access.check(m, b, sha.toUpperCase(), 4096, pkg, 4, set(KEY))).isNull();
        assertThat(Access.check(m, b, KEY, 4096, pkg, 4, set(KEY))).isEqualTo("file");
        assertThat(Access.check(m, b, sha, 4095, pkg, 4, set(KEY))).isEqualTo("file");
        assertThat(Access.check(m, b, sha, 4096, "org.evil", 4, set(KEY))).isEqualTo("package");
        assertThat(Access.check(m, b, sha, 4096, pkg, 3, set(KEY))).isEqualTo("version");
        assertThat(Access.check(m, b, sha, 4096, pkg, 4, set(OTHER))).isEqualTo("signer");
        assertThat(Access.check(m, b, sha, 4096, pkg, 4, null)).isEqualTo("signer");
        assertThat(Access.check(m, b, sha, 4096, pkg, 4, Collections.emptySet())).isEqualTo("signer");
    }

    @Test
    public void modelCodeMatchesInAnyCase() throws Exception {
        // Lumen 1.0.10-beta32 Core answered the firmware model code (G0111): every catalog build was hidden on the X50
        Catalog.Build b = module("optional", b(3, "")).builds.get(0);
        assertThat(Access.visible(b, new Access.Unit("G0111", 150, 1))).isTrue();
        assertThat(Access.visible(b, new Access.Unit(" g0111 ", 150, 1))).isTrue();
        assertThat(new Access.Unit("KD11CN", 0, 1).model).isEqualTo("kd11cn");
        assertThat(Access.decide(module("optional", b(4, "")), new Access.Unit("G0111", 150, 1), Access.ABSENT, KEY).state)
                .isEqualTo(Access.State.INSTALL);
    }

    /** An add-on the image still carries, as the live catalog lists it (kind app, required, preinstalled). */
    static final String CARRIED = "{\"id\": \"black-frame\", \"package\": \"org.lumen.module.blackframe\", \"kind\": \"app\","
            + " \"level\": \"required\", \"preinstalled\": true, \"name\": {\"en\": \"Turn off light on black frames\"},"
            + " \"builds\": []}";

    @Test
    public void keptSaysWhyThereIsNoRemove() throws Exception {
        Catalog.Module opt = module("optional", b(4, ""));
        assertThat(Access.decide(opt, X50, new Access.Installed(true, 4, set(KEY), false), KEY).kept).isEqualTo(Access.Kept.NONE);
        // an add-on an image still carries is neither built in nor required (add-ons are optional, from the Store)
        assertThat(Access.decide(opt, X50, new Access.Installed(true, 4, set(KEY), true), KEY).kept).isEqualTo(Access.Kept.NONE);
        assertThat(Access.decide(module("required", b(4, "")), X50, new Access.Installed(true, 4, set(KEY), true), KEY).kept)
                .isEqualTo(Access.Kept.NONE);
        Catalog.Module carried = Catalog.parse(CatalogTest.catalog(CARRIED), KEY).modules.get(0);
        Access.Offer fftb = Access.decide(carried, X50, new Access.Installed(true, 1, set(KEY), true), KEY);
        assertThat(fftb.state).isEqualTo(Access.State.INSTALLED);
        assertThat(fftb.removable).isFalse();
        assertThat(fftb.kept).isEqualTo(Access.Kept.NONE);
        Catalog.Module req = module("required", b(4, ""));
        assertThat(Access.decide(req, X50, new Access.Installed(true, 4, set(KEY), false), KEY).kept).isEqualTo(Access.Kept.REQUIRED);
        assertThat(Access.decide(req, X50, new Access.Installed(true, 3, set(KEY), false), KEY).kept).isEqualTo(Access.Kept.REQUIRED);
        Catalog.Module app = Catalog.parse(CatalogTest.catalog(CatalogTest.AIRPLAY), KEY).modules.get(0);
        Access.Offer airplay = Access.decide(app, X50, new Access.Installed(true, 19, set(KEY), true), KEY);
        assertThat(airplay.state).isEqualTo(Access.State.INSTALLED);
        assertThat(airplay.removable).isFalse();
        assertThat(airplay.kept).isEqualTo(Access.Kept.BUILT_IN);
        assertThat(Access.decide(opt, X50, new Access.Installed(true, 1, set(OTHER), false), KEY).kept).isEqualTo(Access.Kept.NONE);
    }

    /**
     * The network API app: kind app in the add-on namespace, in every image, signed with the model's
     * platform key. The Store updates it only with a build of that same key and a higher code, never installs it new,
     * never offers a module-key build for it, and never shows Remove.
     */
    @Test
    public void theNetworkApiAppUpdatesOnlyWithItsImagesKey() throws Exception {
        String platformBuild = b(3, "").replace("\"signer\": \"" + KEY + "\"", "\"signer\": \"" + OTHER + "\"");
        String netapi = "{\"id\": \"netapi\", \"package\": \"org.lumen.module.netapi\", \"kind\": \"app\", \"level\": \"required\","
                + " \"preinstalled\": true, \"name\": {\"en\": \"Network control (beta)\"}, \"builds\": [" + platformBuild + "]}";
        Catalog.Module m = Catalog.parse(CatalogTest.catalog(netapi), KEY).modules.get(0);
        assertThat(m.kind).isEqualTo(Catalog.Kind.APP);
        Access.Offer image = Access.decide(m, X50, new Access.Installed(true, 1, set(OTHER), true), KEY);
        assertThat(image.state).isEqualTo(Access.State.UPDATE);
        assertThat(image.build.signer).isEqualTo(OTHER);
        assertThat(image.removable).isFalse();
        assertThat(Access.decide(m, X50, new Access.Installed(true, 3, set(OTHER), false), KEY).state)
                .isEqualTo(Access.State.INSTALLED);
        // another signer on the unit (a module-key copy, a foreign package): refused, nothing offered
        assertThat(Access.decide(m, X50, new Access.Installed(true, 1, set(KEY), true), KEY).state).isEqualTo(Access.State.REFUSED);
        // not on the unit: the Store installs no new app
        assertThat(Access.decide(m, X50, new Access.Installed(false, 0, set(), false), KEY).state).isEqualTo(Access.State.HIDDEN);
    }

    /** The network control as the catalog has it, with builds for {@code model}, signed with that model's key. */
    private static Catalog.Module networkControl(String level, String model) throws Exception {
        String build = b(3, "").replace("\"signer\": \"" + KEY + "\"", "\"signer\": \"" + OTHER + "\"").replace("\"g0111\", \"h0062\"", "\"" + model + "\"");
        return Catalog.parse(CatalogTest.catalog("{\"id\": \"netapi\", \"package\": \"org.lumen.module.netapi\", \"kind\": \"app\", \"level\": \"" + level
                + "\", \"name\": {\"en\": \"Network control (beta)\"}, \"builds\": [" + build + "]}"), KEY).modules.get(0);
    }

    /** The X50 with an image of the key {@code image}. */
    private static Access.Unit x50(String image) { return new Access.Unit("g0111", 150, 1, null, false, null, null, set(image)); }

    /** Signed with the key of the model, it is an app for the catalog. It is a module all the same, and the user switches it off and on like any other. */
    @Test
    public void aModuleWithTheKeyOfItsModelIsSwitchedLikeAnyOther() throws Exception {
        assertThat(Access.pick(networkControl("optional", "g0111"), x50(OTHER))).isNotNull();
        assertThat(Access.pick(networkControl("optional", "g0082"), x50(OTHER))).isNull();
        for (String builds : new String[] {"g0111", "g0082"}) {                 // the catalog has one for this model, or none
            for (boolean enabled : new boolean[] {true, false}) {
                Access.Offer o = Access.decide(networkControl("optional", builds), x50(OTHER), new Access.Installed(true, 3, set(OTHER), false, enabled), KEY);
                assertThat(o.state).isEqualTo(Access.State.INSTALLED);
                assertThat(o.switchable).isTrue();
                assertThat(o.off).isEqualTo(!enabled);
            }
        }
        assertThat(Access.decide(networkControl("required", "g0111"), x50(OTHER), new Access.Installed(true, 3, set(OTHER), false), KEY).switchable).isFalse();
        Catalog.Module app = Catalog.parse(CatalogTest.catalog(CatalogTest.AIRPLAY.replace("required", "optional")), KEY).modules.get(0);
        assertThat(Access.decide(app, x50(OTHER), new Access.Installed(true, 19, set(OTHER), false), KEY).switchable).isFalse();      // Android has a switch for it
    }

    /** The name alone makes no module: Core takes none of a foreign signer, and without a build to compare with the Store took its signature on trust. */
    @Test
    public void aForeignPackageWithTheNameOfAModuleIsNone() throws Exception {
        String foreign = "cd".repeat(32);
        for (String builds : new String[] {"g0111", "g0082"}) {
            for (String image : new String[] {OTHER, ""}) {                     // the Store knows its own key, or it does not
                Access.Offer o = Access.decide(networkControl("optional", builds), x50(image), new Access.Installed(true, 3, set(foreign), false), KEY);
                assertThat(o.state).isEqualTo(Access.State.REFUSED);
                assertThat(o.switchable).isFalse();
                assertThat(o.removable).isFalse();
            }
        }
        // the build of the catalog for this model, on an image of another key: Core does not take it, so there is nothing to switch
        Access.Offer other = Access.decide(networkControl("optional", "g0111"), x50(foreign), new Access.Installed(true, 3, set(OTHER), false), KEY);
        assertThat(other.state).isEqualTo(Access.State.INSTALLED);
        assertThat(other.switchable).isFalse();
    }

    @Test
    public void unitNormalizes() {
        assertThat(new Access.Unit(null, 0, 1).model).isEmpty();
        assertThat(new Access.Unit("g0111", -5, 1).lumenCode).isEqualTo(0);
        assertThat(new Access.Unit("g0111", 0, 1).unitId).isEmpty();
        assertThat(unit("g0111", "0a1f").unitId).isEqualTo("0a1f");
        for (String junk : new String[] {null, "", "0A1F", "0a1", "0a1f0", "XG0111ABCDEF", CatalogTest.SHA}) {
            assertThat(unit("g0111", junk).unitId).isEmpty();                              // never anything but a UnitId
        }
    }
}
