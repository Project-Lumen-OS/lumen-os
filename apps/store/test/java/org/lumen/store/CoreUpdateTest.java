// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.store;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.lumen.core.CoreHealth;

/**
 * Lumen Core through the Store (2026-12-13): catalog format 3 and its kind core, what the Store offers for Core
 * (only an update of the image's own Core, by its signer, never without the image's watchdog, never a version the
 * watchdog rolled back here), Core first for a module whose min_core the unit lacks, the permission rule (the catalog
 * check against the image table, the Store's check against the unit's own image Core), the image table against the
 * manifests of the tree, and the watchdog of the image over a made-up projector: what it writes is what Core and the
 * Store read.
 */
public final class CoreUpdateTest {
    static final String KEY = CatalogTest.KEY, OTHER = CatalogTest.OTHER, SHA = CatalogTest.SHA;
    static final Set<Long> NONE = Collections.emptySet();
    static final Access.Unit Z9X = new Access.Unit("g0082", 150, 6, "", NONE, true);
    static final Access.Unit X50 = new Access.Unit("g0111", 150, 6, "", NONE, true);

    static Set<String> set(String... s) { return new TreeSet<>(Arrays.asList(s)); }

    static Set<Long> longs(Long... v) { return new TreeSet<>(Arrays.asList(v)); }

    /** A core build of version VC for MODELS, signed by OTHER (a platform key), answering API, requesting PERMS. */
    static String coreBuild(int vc, String models, int api, String perms) {
        return "{\"version_code\": " + vc + ", \"version_name\": \"1." + vc + "\", \"url\": \"https://api.lumen-os.net/store/v3/apk/core-"
                + vc + ".apk\", \"sha256\": \"" + SHA + "\", \"size\": 4096, \"signer\": \"" + OTHER + "\", \"models\": [" + models
                + "], \"min_os\": \"1.0.10-beta50\", \"min_os_code\": 140, \"core_api\": " + api + ", \"permissions\": [" + perms + "]}";
    }

    static final String DUMP = "\"android.permission.DUMP\"", CEC = "\"android.permission.HDMI_CEC\"";

    static String coreModule(String extra, String builds) {
        return "{\"id\": \"core\", \"package\": \"org.lumen.projector\", \"kind\": \"core\", \"level\": \"required\", \"preinstalled\": true,"
                + " \"name\": {\"en\": \"Lumen Core\"}" + extra + ", \"builds\": [" + builds + "]}";
    }

    /** A module needing Core API MIN for g0082 and g0111, signed by the module key. */
    static String moduleNeeding(int min) {
        return "{\"id\": \"modes3d\", \"package\": \"org.lumen.module.modes3d\", \"kind\": \"module\", \"level\": \"optional\","
                + " \"name\": {\"en\": \"3D\"}, \"builds\": [{\"version_code\": 2, \"version_name\": \"1.2\", \"url\": \"https://api.lumen-os.net/store/v3/apk/m.apk\","
                + " \"sha256\": \"" + SHA + "\", \"size\": 10, \"signer\": \"" + KEY + "\", \"models\": [\"g0082\", \"g0111\"],"
                + " \"min_os\": \"1.0.10-beta50\", \"min_os_code\": 140, \"min_core\": " + min + "}]}";
    }

    static Catalog v3(String... modules) throws Catalog.Bad {
        return Catalog.parse("{\"format\": 3, \"serial\": 1796900000, \"modules\": [" + String.join(", ", modules) + "]}", KEY);
    }

    static void bad(String... modules) {
        assertThrows(Catalog.Bad.class, () -> v3(modules));
    }

    // ------------------------------------------------------------------ catalog format 3
    @Test
    public void readsCoreBuilds() throws Exception {
        Catalog c = v3(coreModule("", coreBuild(201, "\"g0082\"", 7, DUMP + ", " + CEC)));
        Catalog.Module m = c.module("core");
        assertThat(m.kind).isEqualTo(Catalog.Kind.CORE);
        assertThat(m.kind.token()).isEqualTo("core");
        Catalog.Build b = m.builds.get(0);
        assertThat(b.coreApi).isEqualTo(7);
        assertThat(b.permissions).containsExactly("android.permission.DUMP", "android.permission.HDMI_CEC").inOrder();
        assertThat(Catalog.FORMAT).isEqualTo(4);
    }

    @Test
    public void refusesWhatACoreEntryMayNotBe() {
        bad(coreModule("", coreBuild(201, "\"g0082\"", 7, DUMP)).replace("\"preinstalled\": true,", ""));      // a new app
        bad(coreModule("", coreBuild(201, "\"g0082\"", 7, DUMP)).replace("\"required\"", "\"optional\""));    // optional
        bad(coreModule("", coreBuild(201, "\"g0082\"", 7, DUMP)).replace(OTHER, KEY));                        // module key
        bad(coreModule("", coreBuild(201, "\"g0082\"", 0, DUMP)));                                            // no API
        bad(coreModule("", coreBuild(201, "\"g0082\"", 1001, DUMP)));
        bad(coreModule("", coreBuild(201, "\"g0082\"", 7, DUMP).replace(", \"core_api\": 7", "")));
        bad(coreModule("", coreBuild(201, "\"g0082\"", 7, DUMP).replace(", \"permissions\": [" + DUMP + "]", "")));
        bad(coreModule("", coreBuild(201, "\"g0082\"", 7, DUMP + ", " + DUMP)));                             // twice
        bad(coreModule("", coreBuild(201, "\"g0082\"", 7, "\"not a permission\"")));
        bad(coreModule("", coreBuild(201, "\"g0082\"", 7, "7")));
        // core keys on another kind's build
        bad(moduleNeeding(6).replace("\"min_core\": 6", "\"min_core\": 6, \"core_api\": 7"));
        bad(moduleNeeding(6).replace("\"min_core\": 6", "\"min_core\": 6, \"permissions\": []"));
        // format 2 knows no kind core (the address of format 2 serves Stores that refuse it)
        assertThrows(Catalog.Bad.class, () -> Catalog.parse("{\"format\": 2, \"serial\": 5, \"modules\": ["
                + coreModule("", coreBuild(201, "\"g0082\"", 7, DUMP)) + "]}", KEY));
        assertThrows(Catalog.Bad.class, () -> Catalog.parse("{\"format\": 5, \"serial\": 5, \"modules\": []}", KEY));
    }

    // ------------------------------------------------------------------ offers
    static Access.Installed image(long vc, String signer) { return new Access.Installed(true, vc, set(signer), true); }

    @Test
    public void offersOnlyAnUpdateOfTheImagesOwnCore() throws Exception {
        Catalog.Module m = v3(coreModule("", coreBuild(201, "\"g0082\"", 7, DUMP))).module("core");
        Access.Offer up = Access.decide(m, Z9X, image(200, OTHER), KEY);
        assertThat(up.state).isEqualTo(Access.State.UPDATE);
        assertThat(Access.waiting(Collections.singletonList(up))).isEqualTo(1);   // waits for the user, never by itself
        assertThat(up.removable).isFalse();
        assertThat(up.kept).isEqualTo(Access.Kept.BUILT_IN);
        assertThat(up.build.versionCode).isEqualTo(201);
        assertThat(Access.decide(m, Z9X, image(201, OTHER), KEY).state).isEqualTo(Access.State.INSTALLED);
        assertThat(Access.decide(m, Z9X, image(202, OTHER), KEY).state).isEqualTo(Access.State.INSTALLED);
        assertThat(Access.decide(m, Z9X, image(201, OTHER), KEY).kept).isEqualTo(Access.Kept.BUILT_IN);
        // never installed new, never over a Core that is not the image's or not signed by the build's key
        assertThat(Access.decide(m, Z9X, Access.ABSENT, KEY).state).isEqualTo(Access.State.HIDDEN);
        assertThat(Access.decide(m, Z9X, new Access.Installed(true, 200, set(OTHER), false), KEY).state).isEqualTo(Access.State.REFUSED);
        assertThat(Access.decide(m, Z9X, image(200, KEY), KEY).state).isEqualTo(Access.State.REFUSED);
        // another model's build is not this unit's
        assertThat(Access.decide(m, X50, image(200, OTHER), KEY).state).isEqualTo(Access.State.INSTALLED);
    }

    @Test
    public void neverWithoutTheWatchdogNorARolledBackVersion() throws Exception {
        Catalog.Module m = v3(coreModule("", coreBuild(201, "\"g0082\"", 7, DUMP) + ", " + coreBuild(202, "\"g0082\"", 7, DUMP)))
                .module("core");
        Access.Unit noWatch = new Access.Unit("g0082", 150, 6, "", NONE, false);
        assertThat(Access.decide(m, noWatch, image(200, OTHER), KEY).state).isEqualTo(Access.State.INSTALLED);
        Access.Unit refused = new Access.Unit("g0082", 150, 6, "", longs(202L), true);
        Access.Offer o = Access.decide(m, refused, image(200, OTHER), KEY);
        assertThat(o.state).isEqualTo(Access.State.UPDATE);
        assertThat(o.build.versionCode).isEqualTo(201);                       // the older one, not the rolled back one
        Access.Unit both = new Access.Unit("g0082", 150, 6, "", longs(201L, 202L), true);
        assertThat(Access.decide(m, both, image(200, OTHER), KEY).state).isEqualTo(Access.State.INSTALLED);
        // the refusal is Core's only: a module build of the same number stays
        Catalog.Module mod = v3(moduleNeeding(1)).module("modes3d");
        assertThat(Access.pick(mod, new Access.Unit("g0082", 150, 6, "", longs(2L), false)).versionCode).isEqualTo(2);
    }

    @Test
    public void coreFirstForAModulesMinCore() throws Exception {
        Catalog c = v3(coreModule("", coreBuild(201, "\"g0082\"", 7, DUMP)), moduleNeeding(7));
        Access.Offer core = Access.decide(c.module("core"), Z9X, image(200, OTHER), KEY);
        Access.Offer mod = Access.decide(c.module("modes3d"), Z9X, Access.ABSENT, KEY);
        assertThat(mod.state).isEqualTo(Access.State.HIDDEN);                 // Core API 6 < min_core 7
        List<Access.Offer> out = Access.coreFirst(Arrays.asList(core, mod), Z9X, null);
        assertThat(out.get(0).state).isEqualTo(Access.State.UPDATE);
        assertThat(out.get(1).state).isEqualTo(Access.State.NEEDS_CORE);
        assertThat(out.get(1).build.minCore).isEqualTo(7);
        // Update Lumen Core on the module's page opens the Core's page: the user confirms the Core's own build there
        assertThat(Access.confirmPage(out.get(1), out)).isSameInstanceAs(out.get(0));
        assertThat(Access.confirmPage(out.get(0), out)).isSameInstanceAs(out.get(0));
        assertThat(Access.waiting(out)).isEqualTo(1);                          // the Core update; NEEDS_CORE waits for it
        assertThat(Access.coreFor(out.get(1), out)).isSameInstanceAs(out.get(0));
        assertThat(Access.coreFor(out.get(0), out)).isNull();
        // a Core update that does not answer the module's level: the module stays hidden
        Catalog low = v3(coreModule("", coreBuild(201, "\"g0082\"", 6, DUMP)), moduleNeeding(7));
        List<Access.Offer> lowOut = Access.coreFirst(Arrays.asList(Access.decide(low.module("core"), Z9X, image(200, OTHER), KEY),
                Access.decide(low.module("modes3d"), Z9X, Access.ABSENT, KEY)), Z9X, null);
        assertThat(lowOut.get(1).state).isEqualTo(Access.State.HIDDEN);
        // no Core update for this unit (another model's build only): hidden
        List<Access.Offer> other = Access.coreFirst(Arrays.asList(Access.decide(c.module("core"), X50, image(200, OTHER), KEY),
                Access.decide(c.module("modes3d"), X50, Access.ABSENT, KEY)), X50, null);
        assertThat(other.get(1).state).isEqualTo(Access.State.HIDDEN);
        // a module hidden for another reason (its model) stays hidden
        Access.Unit third = new Access.Unit("g0130", 150, 6, "", NONE, true);
        Catalog thirdCat = v3(coreModule("", coreBuild(201, "\"g0130\"", 7, DUMP)), moduleNeeding(7));
        List<Access.Offer> thirdOut = Access.coreFirst(Arrays.asList(Access.decide(thirdCat.module("core"), third, image(200, OTHER), KEY),
                Access.decide(thirdCat.module("modes3d"), third, Access.ABSENT, KEY)), third, null);
        assertThat(thirdOut.get(0).state).isEqualTo(Access.State.UPDATE);
        assertThat(thirdOut.get(1).state).isEqualTo(Access.State.HIDDEN);
        // the unit's Core already answers it: an ordinary install
        Access.Unit seven = new Access.Unit("g0082", 150, 7, "", NONE, true);
        assertThat(Access.decide(c.module("modes3d"), seven, Access.ABSENT, KEY).state).isEqualTo(Access.State.INSTALL);
        assertThat(Access.needsCore(c.module("modes3d"), seven)).isNull();
    }

    @Test
    public void theHighestCoreUpdateComesFirstAndTheEdgesHold() throws Exception {
        // two Core updates on offer (a second Core package in one catalog): the one answering the highest level is used
        String second = coreModule("", coreBuild(301, "\"g0082\"", 9, DUMP)).replace("\"id\": \"core\"", "\"id\": \"core-two\"")
                .replace("org.lumen.projector", "org.lumen.two.projector");
        Catalog c = v3(coreModule("", coreBuild(201, "\"g0082\"", 7, DUMP)), second, moduleNeeding(8));
        Access.Offer low = Access.decide(c.module("core"), Z9X, image(200, OTHER), KEY);
        Access.Offer high = Access.decide(c.module("core-two"), Z9X, image(300, OTHER), KEY);
        Access.Offer mod = Access.decide(c.module("modes3d"), Z9X, Access.ABSENT, KEY);
        List<Access.Offer> out = Access.coreFirst(Arrays.asList(low, high, mod), Z9X, null);
        assertThat(out.get(2).state).isEqualTo(Access.State.NEEDS_CORE);
        assertThat(Access.coreFor(out.get(2), out).module.id).isEqualTo("core-two");
        List<Access.Offer> lowFirst = Access.coreFirst(Arrays.asList(high, low, mod), Z9X, null);
        assertThat(Access.coreFor(lowFirst.get(2), lowFirst).module.id).isEqualTo("core-two");
        // where both answer it, the higher one as well, whichever the catalog has first, and of two equal ones the first
        Access.Offer seven = Access.decide(v3(moduleNeeding(7)).module("modes3d"), Z9X, Access.ABSENT, KEY);
        for (List<Access.Offer> order : Arrays.asList(Arrays.asList(low, high, seven), Arrays.asList(high, low, seven))) {
            List<Access.Offer> both = Access.coreFirst(order, Z9X, null);
            assertThat(both.get(2).state).isEqualTo(Access.State.NEEDS_CORE);
            assertThat(Access.coreFor(both.get(2), both)).isSameInstanceAs(high);
            assertThat(Access.coreFor(both.get(2), Arrays.asList(new Access.Offer(high.module, high.state, high.build, false), high)))
                    .isNotSameInstanceAs(high);
        }
        // a Core update below the level the module needs is never the one installed first
        List<Access.Offer> onlyLow = Arrays.asList(low, out.get(2));
        assertThat(Access.coreFor(out.get(2), onlyLow)).isNull();
        // the edges of a level and of a Lumen OS: equal is enough
        Access.Unit eight = new Access.Unit("g0082", 150, 8, "", NONE, true);
        assertThat(Access.needsCore(c.module("modes3d"), eight)).isNull();
        Access.Unit atOs = new Access.Unit("g0082", 140, 6, "", NONE, true);
        assertThat(Access.needsCore(c.module("modes3d"), atOs)).isNotNull();
        Access.Unit belowOs = new Access.Unit("g0082", 139, 6, "", NONE, true);
        assertThat(Access.needsCore(c.module("modes3d"), belowOs)).isNull();
        // core_api bounds, a permission name's length
        assertThat(v3(coreModule("", coreBuild(201, "\"g0082\"", 1, DUMP))).module("core").builds.get(0).coreApi).isEqualTo(1);
        assertThat(v3(coreModule("", coreBuild(201, "\"g0082\"", 1000, DUMP))).module("core").builds.get(0).coreApi).isEqualTo(1000);
        String p200 = "a." + "b".repeat(198), p201 = "a." + "b".repeat(199);
        assertThat(v3(coreModule("", coreBuild(201, "\"g0082\"", 7, "\"" + p200 + "\""))).module("core").builds.get(0).permissions)
                .containsExactly(p200);
        bad(coreModule("", coreBuild(201, "\"g0082\"", 7, "\"" + p201 + "\"")));
    }

    @Test
    public void needsCorePicksTheLowestLevel() throws Exception {
        String two = moduleNeeding(9).replace("]}", ", {\"version_code\": 1, \"version_name\": \"1.1\", \"url\": \"https://api.lumen-os.net/store/v3/apk/m1.apk\","
                + " \"sha256\": \"" + SHA + "\", \"size\": 10, \"signer\": \"" + KEY + "\", \"models\": [\"g0082\"],"
                + " \"min_os\": \"1.0.10-beta50\", \"min_os_code\": 140, \"min_core\": 7}]}");
        Catalog.Module m = v3(two).module("modes3d");
        assertThat(Access.needsCore(m, Z9X).minCore).isEqualTo(7);
        // of builds that need the same level the newest, whichever the catalog has first
        Catalog.Build b7 = Access.needsCore(m, Z9X);
        Catalog.Build newer = sameLevel(b7, 5, "a"), twin = sameLevel(b7, 5, "b");
        for (List<Catalog.Build> order : Arrays.asList(Arrays.asList(b7, newer, twin), Arrays.asList(newer, b7, twin))) {
            assertThat(Access.needsCore(new Catalog.Module(m.id, m.pkg, m.kind, m.level, false, "Lumen", m.name, m.summary, order), Z9X))
                    .isSameInstanceAs(newer);
        }
        // a build the unit's Lumen OS is too old for is not a Core matter
        Access.Unit old = new Access.Unit("g0082", 100, 6, "", NONE, true);
        assertThat(Access.needsCore(m, old)).isNull();
    }

    /** A build as {@code b} with another version. */
    private static Catalog.Build sameLevel(Catalog.Build b, long vc, String name) {
        return new Catalog.Build(vc, name, b.url, b.sha256, b.size, b.signer, b.models, b.minLumen, 0, b.minCore, set(), b.minOs);
    }

    @Test
    public void aStagedUpdateWaitsForTheRestart() throws Exception {
        Catalog c = v3(coreModule("", coreBuild(201, "\"g0082\"", 7, DUMP)), moduleNeeding(7));
        Access.Offer core = Access.decide(c.module("core"), Z9X, image(200, OTHER), KEY);
        Access.Offer mod = Access.decide(c.module("modes3d"), Z9X, Access.ABSENT, KEY);
        Map<String, Long> staged = new HashMap<>();
        staged.put("org.lumen.projector", 201L);
        List<Access.Offer> out = Access.coreFirst(Arrays.asList(core, mod), Z9X, staged);
        assertThat(out.get(0).state).isEqualTo(Access.State.RESTART);
        assertThat(Access.waiting(out)).isEqualTo(0);                          // not staged twice, nothing to confirm
        assertThat(out.get(1).state).isEqualTo(Access.State.HIDDEN);           // nothing to offer first any more
        assertThat(out.get(0).build).isSameInstanceAs(core.build);
        // Android takes no second one before the restart, so an older staged one still waits for it, and the page names no version of the catalog
        for (long other : new long[] {199L, 0L}) {
            staged.put("org.lumen.projector", other);
            Access.Offer older = Access.coreFirst(Arrays.asList(core, mod), Z9X, staged).get(0);
            assertThat(older.state).isEqualTo(Access.State.RESTART);
            assertThat(older.build).isNull();
            assertThat(StoreView.of(Arrays.asList(older), Collections.emptyMap(), Collections.emptyMap()).installed.get(0).version).isEmpty();
        }
        // and also when the catalog has gone back to the Core of the image
        Access.Offer same = Access.decide(c.module("core"), Z9X, image(201, OTHER), KEY);
        assertThat(same.state).isEqualTo(Access.State.INSTALLED);
        assertThat(Access.coreFirst(Arrays.asList(same), Z9X, staged).get(0).state).isEqualTo(Access.State.RESTART);
        assertThat(Access.coreFirst(Arrays.asList(same), Z9X, null).get(0).state).isEqualTo(Access.State.INSTALLED);
        // the Store screen: RESTART is installed with its line, NEEDS_CORE is available with the Core action
        List<Access.Offer> needs = Access.coreFirst(Arrays.asList(core, mod), Z9X, null);
        StoreView v = StoreView.of(Access.coreFirst(Arrays.asList(core, mod), Z9X, Collections.singletonMap("org.lumen.projector", 201L)),
                Collections.emptyMap(), Collections.emptyMap());
        assertThat(v.installed.get(0).line).isEqualTo(StoreView.Line.RESTART);
        StoreView w = StoreView.of(needs, Collections.emptyMap(), Collections.emptyMap());
        assertThat(w.available.get(0).line).isEqualTo(StoreView.Line.NEEDS_CORE);
        assertThat(StoreView.actions(w.available.get(0))).containsExactly(StoreView.Action.UPDATE_CORE, StoreView.Action.BACK).inOrder();
        assertThat(StoreView.actions(w.installed.get(0))).containsExactly(StoreView.Action.UPDATE, StoreView.Action.KEPT,
                StoreView.Action.BACK).inOrder();
        assertThat(StoreView.actions(v.installed.get(0))).containsExactly(StoreView.Action.KEPT, StoreView.Action.BACK).inOrder();
    }

    // ------------------------------------------------------------------ permissions
    @Test
    public void theStoreChecksTheDownloadAgainstTheUnitsImageCore() throws Exception {
        Catalog.Build b = v3(coreModule("", coreBuild(201, "\"g0082\"", 7, DUMP + ", " + CEC))).module("core").builds.get(0);
        Set<String> image = set("android.permission.DUMP", "android.permission.HDMI_CEC", "android.permission.REBOOT");
        assertThat(Access.checkCore(b, set("android.permission.DUMP", "android.permission.HDMI_CEC"), image)).isNull();
        // the APK asks for something its row does not say
        assertThat(Access.checkCore(b, set("android.permission.DUMP"), image)).isEqualTo("permissions");
        assertThat(Access.checkCore(b, set("android.permission.DUMP", "android.permission.HDMI_CEC", "android.permission.REBOOT"), image))
                .isEqualTo("permissions");
        // the unit's image Core never asked for it: Android would not grant it to the update
        assertThat(Access.checkCore(b, set("android.permission.DUMP", "android.permission.HDMI_CEC"), set("android.permission.DUMP")))
                .isEqualTo("permissions");
        assertThat(Access.checkCore(b, null, image)).isEqualTo("permissions");
        assertThat(Access.checkCore(b, set("android.permission.DUMP", "android.permission.HDMI_CEC"), null)).isEqualTo("permissions");
        assertThat(CoreUpdate.newPermissions(set("a.b.C", "a.b.D"), set("a.b.C"))).containsExactly("a.b.D");
        assertThat(CoreUpdate.newPermissions(null, set("a.b.C"))).isEmpty();
        assertThat(CoreUpdate.newPermissions(set("a.b.C"), null)).containsExactly("a.b.C");
    }

    static final String TABLE = "# t\n"
            + "family\tcore\tg0082\tg0063\n"
            + "perm\tcore\tandroid.permission.DUMP\n"
            + "perm\tcore\tandroid.permission.HDMI_CEC\n"
            + "family\thost\tg0111\n"
            + "perm\thost\tandroid.permission.DUMP\n";

    @Test
    public void theCatalogCheckRefusesANewImagePermission() throws Exception {
        CoreUpdate.ImagePermissions t = CoreUpdate.ImagePermissions.parse(TABLE);
        assertThat(t.familyOf("G0082")).isEqualTo("core");
        assertThat(t.familyOf("g0130")).isNull();
        assertThat(CoreUpdate.problems(v3(coreModule("", coreBuild(201, "\"g0082\", \"g0063\"", 7, DUMP + ", " + CEC))), t)).isEmpty();
        assertThat(CoreUpdate.problems(v3(coreModule("", coreBuild(201, "\"g0111\"", 7, DUMP))), t)).isEmpty();
        List<String> p = CoreUpdate.problems(v3(coreModule("", coreBuild(201, "\"g0111\"", 7, DUMP + ", " + CEC))), t);
        assertThat(p).hasSize(1);
        assertThat(p.get(0)).contains("android.permission.HDMI_CEC");
        assertThat(CoreUpdate.problems(v3(coreModule("", coreBuild(201, "\"g0082\", \"g0111\"", 7, DUMP))), t).get(0))
                .contains("2 Core recipes");
        assertThat(CoreUpdate.problems(v3(coreModule("", coreBuild(201, "\"g0130\"", 7, DUMP))), t).get(0)).contains("g0130");
        assertThat(CoreUpdate.problems(v3(coreModule("", coreBuild(201, "\"*\"", 7, DUMP))), t).get(0)).contains("names its models");
        // other kinds are not Core's matter
        assertThat(CoreUpdate.problems(v3(moduleNeeding(7)), t)).isEmpty();
        // the table itself, strictly
        for (String badRow : Arrays.asList("perm\tnope\tandroid.permission.DUMP\n", "family\tcore\tg0082\n",
                "family\tx\tg0082\n", "perm\tcore\tandroid.permission.DUMP\n", "perm\tcore\tnot one\n", "what\tcore\tg1\n",
                "family\tY\tg0001\n", "family\tz\tG0001\n")) {
            Catalog.Bad e = assertThrows(Catalog.Bad.class, () -> CoreUpdate.ImagePermissions.parse(TABLE + badRow), badRow);
            assertThat(e).hasMessageThat().contains("core_permissions.tsv:7");     // the line behind the table
        }
    }

    @Test
    public void requestedPermissionsOfAManifest() {
        String mf = "<manifest>\n  <uses-permission android:name=\"a.b.ONE\" />\n  <uses-permission-sdk-23 android:name=\"a.b.TWO\" />\n"
                + "  <permission android:name=\"a.b.OWN\" />\n</manifest>\n";
        assertThat(CoreUpdate.requested(mf)).containsExactly("a.b.ONE", "a.b.TWO");
    }

    // ------------------------------------------------------------------ the tree
    static Path root() {
        return Paths.get(System.getProperty("lumen.gsi"));            // lumen.readsTree in test/build.gradle.kts
    }

    static String read(String rel) throws Exception {
        return new String(Files.readAllBytes(root().resolve(rel)), StandardCharsets.UTF_8);
    }

    /** The image table equals what every Core manifest of the tree requests: a new uses-permission needs its row. */
    @Test
    public void theImageTableIsTheTreesCoreManifests() throws Exception {
        CoreUpdate.ImagePermissions t = CoreUpdate.ImagePermissions.parse(read("apps/store/core_permissions.tsv"));
        assertThat(t.modelsOf.keySet()).containsExactly("core", "host", "g0058", "g0130", "kd11cn");
        for (String f : t.modelsOf.keySet()) {
            for (String model : t.modelsOf.get(f)) {
                String manifest = Files.readString(Paths.get(System.getProperty("lumen.manifests"), model, "LumenProjector.xml"));
                assertWithMessage(model).that(CoreUpdate.requested(manifest)).containsExactlyElementsIn(t.permissionsOf.get(f));
            }
        }
        // every model with an image Core is in one recipe (the device folders of the projectors)
        for (String model : Arrays.asList("g0082", "g0111", "g0155", "g0058", "g0130", "kd11cn", "g0067", "h0062")) {
            assertWithMessage(model).that(t.familyOf(model)).isNotNull();
        }
    }

    // ------------------------------------------------------------------ the watchdog of the image
    private static final String PKG = "org.lumen.projector";

    /** The programs of the projector that the watchdog calls: properties are files, and its update of Core stands under /data until pm takes it away. */
    private static final Map<String, String> PROGRAMS = Map.of("getprop", "cat \"$UNIT/$1\" 2>/dev/null || true", "setprop", "printf %s \"$2\" > \"$UNIT/$1\"",
            "sleep", "exit 0", "date", "echo 1765600000", "content", "exit 0", "pidof", "echo 4100",
            "pm", "case $1 in path) echo package:/data/app/x/base.apk ;; list) [ \"$3\" = -s ] && echo package:" + PKG + " || echo package:" + PKG
                    + " versionCode:201 ;; *) cp \"$UNIT/" + CoreHealth.PROP_ROLLBACK + "\" \"$UNIT/while-it-goes\"; echo Success ;; esac");

    /** A boot with version 201 of Core from the Store, up to the verdict of the watchdog. */
    private static void boot(Path unit) throws Exception {
        for (Map.Entry<String, String> p : PROGRAMS.entrySet()) {
            Path f = Files.writeString(Files.createDirectories(unit.resolve("bin")).resolve(p.getKey()), "#!/bin/sh\n" + p.getValue() + "\n");
            assertThat(f.toFile().setExecutable(true)).isTrue();
        }
        // it looks once a minute here, every two seconds on a projector
        Path script = Files.writeString(unit.resolve("watch.sh"), read("platform/image/lumen_core_watch.sh").replace("\nSTEP_S=2\n", "\nSTEP_S=60\n"));
        ProcessBuilder b = new ProcessBuilder("sh", script.toString()).redirectErrorStream(true);
        b.environment().put("UNIT", unit.toString());
        b.environment().put("LUMEN_CORE_WATCH_ROOT", unit.toString());
        b.environment().merge("PATH", unit.resolve("bin").toString(), (path, bin) -> bin + ":" + path);
        Process p = b.start();
        String said = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertWithMessage(said).that(p.waitFor()).isEqualTo(0);
    }

    private static String prop(Path unit, String name) throws Exception { return Files.exists(unit.resolve(name)) ? Files.readString(unit.resolve(name)) : ""; }

    @Test
    public void aCoreThatDoesNotStartIsTakenAwayAndNeverOfferedAgain(@TempDir Path unit) throws Exception {
        String line = CoreHealth.line(PKG, 201);
        boot(unit);
        assertThat(CoreUpdate.refused(prop(unit, CoreUpdate.PROP_REFUSED))).containsExactly(201L);
        assertThat(prop(unit, CoreUpdate.PROP_ROLLBACK)).startsWith(line);
        assertWithMessage("a Core that is alive meanwhile has to know").that(CoreHealth.condemned(prop(unit, "while-it-goes"), line)).isTrue();
        assertThat(CoreHealth.rolledBack(prop(unit, CoreHealth.PROP_WATCH), line)).isTrue();
    }

    @Test
    public void aHealthyCoreStays(@TempDir Path unit) throws Exception {
        String line = CoreHealth.line(PKG, 201);
        Files.writeString(unit.resolve(CoreHealth.PROP), line);
        boot(unit);
        assertThat(CoreUpdate.refused(prop(unit, CoreUpdate.PROP_REFUSED))).isEmpty();
        assertThat(CoreHealth.judged(prop(unit, CoreHealth.PROP_WATCH), line)).isTrue();
        assertThat(CoreHealth.counts(prop(unit, CoreHealth.PROP_TRIAL), line)).isFalse();
    }

    @Test
    public void theVersionsThatWereTakenAway() {
        assertThat(CoreUpdate.refused(" 12 x 0 -3 12,15\n")).containsExactly(12L, 15L).inOrder();
        assertThat(CoreUpdate.refused(null)).isEmpty();
    }

    /**
     * What Android and init read in the image, so nothing but the text can say it: without the first two Android refuses every update of Core, and
     * without the watchdog at this place the Store offers none.
     */
    @Test
    public void theImageLetsTheStoreUpdateCore() throws Exception {
        assertThat(read("platform/image/etc/sysconfig-nogms.xml")).contains("<whitelisted-staged-installer package=\"org.lumen.store\" />");
        assertThat(read("apps/store/AndroidManifest.xml")).contains("android.permission.INSTALL_PACKAGES");
        assertThat(read("platform/image/lumen_core_watch.rc")).contains(CoreUpdate.WATCH_SCRIPT);
    }
}
