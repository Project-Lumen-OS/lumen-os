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
    static final String KEY = CatalogTest.KEY, OTHER = CatalogTest.OTHER, SERIAL = CatalogTest.SERIAL;
    static final Access.Unit X50 = new Access.Unit("g0111", 150, 1, SERIAL);
    static final Access.Unit Z9X = new Access.Unit("g0082", 150, 1, "");

    static Set<String> set(String... s) { return new HashSet<>(Arrays.asList(s)); }

    static Catalog.Module module(String level, String... builds) throws Exception {
        String json = CatalogTest.catalog(CatalogTest.module("", String.join(", ", builds)).replace("\"optional\"", "\"" + level + "\""));
        return Catalog.parse(json, KEY).modules.get(0);
    }

    static String b(int vc, String extra) {
        return CatalogTest.build(extra).replace("\"version_code\": 3", "\"version_code\": " + vc);
    }

    @Test
    public void visibleByModelVersionCoreAndSerial() throws Exception {
        Catalog.Build b = module("optional", b(3, "")).builds.get(0);
        assertThat(Access.visible(b, X50)).isTrue();
        assertThat(Access.visible(b, Z9X)).isFalse();
        Catalog.Build all = module("optional", b(3, "").replace("\"g0111\", \"h0062\"", "\"*\"")).builds.get(0);
        assertThat(Access.visible(all, Z9X)).isTrue();
        Catalog.Build range = module("optional", b(3, ", \"min_lumen_code\": 150, \"max_lumen_code\": 150")).builds.get(0);
        assertThat(Access.visible(range, X50)).isTrue();
        assertThat(Access.visible(range, new Access.Unit("g0111", 149, 1, ""))).isFalse();
        assertThat(Access.visible(range, new Access.Unit("g0111", 151, 1, ""))).isFalse();
        Catalog.Build core2 = module("optional", b(3, ", \"min_core\": 2")).builds.get(0);
        assertThat(Access.visible(core2, X50)).isFalse();
        assertThat(Access.visible(core2, new Access.Unit("g0111", 150, 2, ""))).isTrue();
        Catalog.Build named = module("tester", b(3, ", \"serials\": [\"" + SERIAL + "\"]")).builds.get(0);
        assertThat(Access.visible(named, X50)).isTrue();
        assertThat(Access.visible(named, new Access.Unit("g0111", 150, 1, ""))).isFalse();      // unknown serial
        assertThat(Access.visible(named, new Access.Unit("g0111", 150, 1, KEY))).isFalse();     // another unit
    }

    @Test
    public void picksTheNewestVisible() throws Exception {
        Catalog.Module m = module("optional", b(3, ""), b(5, ", \"min_core\": 2"), b(4, ""), b(9, "").replace("\"g0111\"", "\"g0114\""));
        assertThat(Access.pick(m, X50).versionCode).isEqualTo(4);
        assertThat(Access.pick(m, Z9X)).isNull();
        // the catalog refuses one code twice for a model; should two equal ones meet anyway, the first listed stays
        Catalog.Build a = m.builds.get(0), twin = m.builds.get(0);
        Catalog.Build first = new Catalog.Build(4, "a", a.url, a.sha256, a.size, a.signer, set("g0111"), 0, 0, 1, set(), "");
        Catalog.Build second = new Catalog.Build(4, "b", twin.url, twin.sha256, twin.size, twin.signer, set("g0111"), 0, 0, 1, set(), "");
        Catalog.Module tie = new Catalog.Module(m.id, m.pkg, m.kind, m.level, false, "Lumen", m.name, m.summary,
                Arrays.asList(first, second));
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
        assertThat(install.automatic).isFalse();
        Access.Offer update = Access.decide(m, X50, new Access.Installed(true, 3, set(KEY), false), KEY);
        assertThat(update.state).isEqualTo(Access.State.UPDATE);
        assertThat(update.automatic).isTrue();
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
    }

    @Test
    public void requiredAndPreinstalledAreNeverRemovable() throws Exception {
        Catalog.Module req = module("required", b(4, ""));
        assertThat(Access.decide(req, X50, Access.ABSENT, KEY).automatic).isTrue();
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
        assertThat(Access.visible(b, new Access.Unit("G0111", 150, 1, ""))).isTrue();
        assertThat(Access.visible(b, new Access.Unit(" g0111 ", 150, 1, ""))).isTrue();
        assertThat(new Access.Unit("KD11CN", 0, 1, "").model).isEqualTo("kd11cn");
        assertThat(Access.decide(module("optional", b(4, "")), new Access.Unit("G0111", 150, 1, ""), Access.ABSENT, KEY).state)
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
     * The network API app (2026-12-12): kind app in the add-on namespace, in every image, signed with the model's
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

    @Test
    public void unitNormalizes() {
        assertThat(new Access.Unit(null, 0, 1, "junk").serialSha256).isEmpty();
        assertThat(new Access.Unit(null, 0, 1, null).model).isEmpty();
        assertThat(new Access.Unit("g0111", 0, 1, SERIAL.toUpperCase()).serialSha256).isEqualTo(SERIAL);
        assertThat(new Access.Unit("g0111", -5, 1, "").lumenCode).isEqualTo(0);
    }
}
