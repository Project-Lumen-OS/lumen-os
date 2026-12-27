// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.store;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.Collections;

import org.junit.jupiter.api.Test;

/**
 * The oldest Lumen OS a build needs (every module and app names its min_os; the
 * Store greys what the unit's Lumen OS is too old for and says "Needs Lumen OS x or newer").
 */
public final class MinOsTest {
    static final String KEY = CatalogTest.KEY;

    static String build(int vc, String minOs, long code) {
        return "{\"version_code\": " + vc + ", \"version_name\": \"1." + vc + "\", \"url\": \"https://api.lumen-os.net/store/v4/apk/x-"
                + vc + ".apk\", \"sha256\": \"" + CatalogTest.SHA + "\", \"size\": 4096, \"signer\": \"" + KEY
                + "\", \"models\": [\"g0111\"], \"min_os\": \"" + minOs + "\", \"min_os_code\": " + code + ", \"min_core\": 4}";
    }

    static String catalog(String builds) {
        return "{\"format\": 4, \"serial\": 7, \"modules\": [" + CatalogTest.module("", builds) + "]}";
    }

    static final Access.Unit BETA39 = new Access.Unit("g0111", 1001039, 4);
    static final Access.Unit BETA40 = new Access.Unit("g0111", 1001040, 4);

    @Test
    public void aBuildNamesTheOldestLumenOs() throws Exception {
        Catalog c = Catalog.parse(catalog(build(5, "1.0.10-beta40", 1001040)), KEY);
        Catalog.Build b = c.module("dynamic-light").builds.get(0);
        assertThat(b.minOs).isEqualTo("1.0.10-beta40");
        assertThat(b.minLumen).isEqualTo(1001040L);
        assertThat(b.minCore).isEqualTo(4);
        assertThat(Catalog.parse(catalog(build(5, "1.0", 1)), KEY).module("dynamic-light").builds.get(0).minLumen).isEqualTo(1L);
    }

    @Test
    public void refusesABuildWithoutItsLumenOs() {
        String noOs = catalog(build(5, "1.0.10-beta40", 1001040).replace(", \"min_os\": \"1.0.10-beta40\"", ""));
        assertThrows(Catalog.Bad.class, () -> Catalog.parse(noOs, KEY));
        String oldKey = catalog(build(5, "1.0.10-beta40", 1001040).replace("\"min_os_code\"", "\"min_lumen_code\""));
        assertThrows(Catalog.Bad.class, () -> Catalog.parse(oldKey, KEY));
        assertThrows(Catalog.Bad.class, () -> Catalog.parse(catalog(build(5, "beta", 1001040)), KEY));
        assertThrows(Catalog.Bad.class, () -> Catalog.parse(catalog(build(5, "1.0", 0)), KEY));
    }

    @Test
    public void tooOldGreysTheModuleAndNamesTheVersion() throws Exception {
        Catalog.Module m = Catalog.parse(catalog(build(5, "1.0.10-beta40", 1001040) + ", " + build(6, "1.0.10-beta41", 1001041)), KEY)
                .module("dynamic-light");
        Access.Offer o = Access.decide(m, BETA39, Access.ABSENT, KEY);
        assertThat(o.state).isEqualTo(Access.State.NEEDS_OS);
        assertThat(o.build.minOs).isEqualTo("1.0.10-beta40");            // the oldest version that has a build
        StoreView v = StoreView.of(Collections.singletonList(o), Collections.emptyMap(), Collections.emptyMap());
        assertThat(v.available).hasSize(1);
        assertThat(v.available.get(0).line).isEqualTo(StoreView.Line.NEEDS_OS);
        assertThat(v.available.get(0).version).isEqualTo("1.0.10-beta40");
        assertThat(StoreView.actions(v.available.get(0))).containsExactly(StoreView.Action.BACK);   // no Install
        Access.Offer now = Access.decide(m, BETA40, Access.ABSENT, KEY);
        assertThat(now.state).isEqualTo(Access.State.INSTALL);
        assertThat(now.build.versionCode).isEqualTo(5L);                   // the newest build this Lumen OS may take
        // a build of just this Lumen OS waits for nothing, and of two that wait for the same one the first of the catalog is named
        assertThat(Access.needsOs(m, BETA40).versionCode).isEqualTo(6L);
        assertThat(Access.needsOs(m, new Access.Unit("g0111", 1001041, 4))).isNull();
        Catalog.Module same = Catalog.parse(catalog(build(8, "1.0.10-beta40", 1001040) + ", " + build(9, "1.0.10-beta40", 1001040)), KEY)
                .module("dynamic-light");
        assertThat(Access.needsOs(same, BETA39).versionCode).isEqualTo(8L);
    }

    @Test
    public void anotherModelOrCoreStaysHiddenNotGreyed() throws Exception {
        Catalog.Module m = Catalog.parse(catalog(build(5, "1.0.10-beta40", 1001040)), KEY).module("dynamic-light");
        assertThat(Access.decide(m, new Access.Unit("g0082", 1001039, 4), Access.ABSENT, KEY).state).isEqualTo(Access.State.HIDDEN);
        assertThat(Access.decide(m, new Access.Unit("g0111", 1001039, 3), Access.ABSENT, KEY).state).isEqualTo(Access.State.HIDDEN);
    }
}
