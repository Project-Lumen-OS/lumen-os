// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.store;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

/**
 * Catalog: the modules and their builds, read strictly. Every refusal case is a typo or a forgery the
 * server could carry; none of them may reach the projector as a partly read catalog.
 */
public final class CatalogTest {
    static final String KEY = "69314f6e631a3746f160b9c38f9dd975e640e0396571b0e9616f78ef2370cecc";
    static final String OTHER = "43690bdf8027f77c41b365c1b83da1cf340d030db98a4524575dbc6417ecb320";
    static final String SHA = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad";

    static final String MIN_OS = ", \"min_os\": \"1.0.10-beta32\", \"min_os_code\": 100";

    static String build(String extra) {
        return "{\"version_code\": 3, \"version_name\": \"1.0.2\", \"url\": \"https://api.lumen-os.net/store/v4/apk/dl-3.apk\","
                + " \"sha256\": \"" + SHA + "\", \"size\": 4096, \"signer\": \"" + KEY + "\", \"models\": [\"g0111\", \"h0062\"]"
                + MIN_OS + extra + "}";
    }

    static String module(String extra, String builds) {
        return "{\"id\": \"dynamic-light\", \"package\": \"org.lumen.module.dynamiclight\", \"kind\": \"module\","
                + " \"level\": \"optional\", \"name\": {\"en\": \"Dynamic laser\", \"ru\": \"Динамический лазер\"},"
                + " \"summary\": {\"en\": \"Darker dark scenes\"}" + extra + ", \"builds\": [" + builds + "]}";
    }

    static String catalog(String modules) {
        return "{\"format\": 4, \"serial\": 1796850000, \"modules\": [" + modules + "]}";
    }

    static final String AIRPLAY = "{\"id\": \"airplay\", \"package\": \"org.lumen.airplay\", \"kind\": \"app\", \"level\": \"required\","
            + " \"preinstalled\": true, \"name\": {\"en\": \"AirPlay\"}, \"builds\": []}";

    static Catalog ok(String json) throws Catalog.Bad {
        return Catalog.parse(json, KEY);
    }

    @Test
    public void readsModulesAndBuilds() throws Exception {
        Catalog c = ok(catalog(module(", \"developer\": \"Lumen\"", build(", \"max_lumen_code\": 200, \"min_core\": 1")) + ", " + AIRPLAY));
        assertThat(c.serial).isEqualTo(1796850000L);
        assertThat(c.modules).hasSize(2);
        Catalog.Module m = c.module("dynamic-light");
        assertThat(m.pkg).isEqualTo("org.lumen.module.dynamiclight");
        assertThat(m.kind).isEqualTo(Catalog.Kind.MODULE);
        assertThat(m.level).isEqualTo(Catalog.Level.OPTIONAL);
        assertThat(m.preinstalled).isFalse();
        assertThat(m.developer).isEqualTo("Lumen");
        assertThat(m.name("ru")).isEqualTo("Динамический лазер");
        assertThat(m.name("de")).isEqualTo("Dynamic laser");
        assertThat(m.name(null)).isEqualTo("Dynamic laser");
        assertThat(m.summary("ru")).isEqualTo("Darker dark scenes");
        Catalog.Build b = m.builds.get(0);
        assertThat(b.versionCode).isEqualTo(3);
        assertThat(b.versionName).isEqualTo("1.0.2");
        assertThat(b.size).isEqualTo(4096);
        assertThat(b.signer).isEqualTo(KEY);
        assertThat(b.models).containsExactly("g0111", "h0062").inOrder();
        assertThat(b.minLumen).isEqualTo(100);
        assertThat(b.maxLumen).isEqualTo(200);
        assertThat(b.minCore).isEqualTo(1);
        Catalog.Module a = c.module("airplay");
        assertThat(a.kind).isEqualTo(Catalog.Kind.APP);
        assertThat(a.preinstalled).isTrue();
        assertThat(a.level).isEqualTo(Catalog.Level.REQUIRED);
        assertThat(a.builds).isEmpty();
        assertThat(a.developer).isEqualTo("Lumen");
        assertThat(a.summary("en")).isEqualTo("");
        assertThat(c.module("nope")).isNull();
    }

    @Test
    public void defaultsOfABuild() throws Exception {
        Catalog.Build b = ok(catalog(module("", build("")))).modules.get(0).builds.get(0);
        assertThat(b.maxLumen).isEqualTo(0);
        assertThat(b.minCore).isEqualTo(1);
    }

    /** A tester's build names its units by their UnitId (lumen-privacy UnitId), never by a hash of the serial. */
    @Test
    public void testerBuildsNameTheirUnitsByUnitId() throws Exception {
        java.util.function.Function<String, String> tester = units -> catalog(module("", build(units)).replace("\"optional\"", "\"tester\""));
        Catalog.Module m = ok(tester.apply(", \"units\": [\"7175\", \"0a1f\"]")).modules.get(0);
        assertThat(m.level).isEqualTo(Catalog.Level.TESTER);
        Catalog.Build b = m.builds.get(0);
        assertThat(b.units).containsExactly("7175", "0a1f").inOrder();
        assertThat(ok(catalog(module("", build("")))).modules.get(0).builds.get(0).units).isEmpty();
        for (String junk : new String[] {"[]", "[\"7175\", \"7175\"]", "[\"7175A\"]", "[\"717\"]", "[\"ABCD\"]", "[7175]",
                "[\"" + SHA + "\"]", "[\"TESTSN000001\"]", "\"7175\""}) {
            bad(tester.apply(", \"units\": " + junk));
        }
        bad(tester.apply(""));                                                              // nobody named
        bad(tester.apply("").replace("\"tester\"", "\"developer\""));
        bad(tester.apply(", \"serials\": [\"" + SHA + "\"]"));                          // the hash of a serial gives the serial back
        // the Stores of format 3 refuse the key, so their catalog never carries it
        bad(StoreAppsTest.catalog(3, module("", build(", \"units\": [\"7175\"]"))));
    }

    /** The log of the Store is all that there is of a refusal, so it says what is wrong and where. */
    @Test
    public void aRefusalSaysWhatAndWhere() {
        String b = build("");
        assertThat(why(catalog(module("", build(", \"units\": []"))), KEY)).contains("units names no unit");
        assertThat(why(catalog(module("", b) + ", " + module("", b).replace("module.dynamiclight", "module.other")), KEY)).contains("id dynamic-light twice");
        assertThat(why(catalog(module("", b)), null)).contains("no module key");
        String colour = why(catalog(module("", build(", \"colour\": \"red\""))), KEY);
        assertThat(colour).contains("modules[0].builds[0]");
        assertThat(colour).doesNotContain("catalog");
    }

    private static String why(String json, String key) { return assertThrows(Catalog.Bad.class, () -> Catalog.parse(json, key)).getMessage(); }

    @Test
    public void levelTokens() {
        assertThat(Catalog.Level.REQUIRED.token()).isEqualTo("required");
        assertThat(Catalog.Level.TESTER.named()).isTrue();
        assertThat(Catalog.Level.DEVELOPER.named()).isTrue();
        assertThat(Catalog.Level.ADDITIONAL.named()).isFalse();
        assertThat(Catalog.Level.OPTIONAL.named()).isFalse();
        assertThat(Catalog.Level.REQUIRED.named()).isFalse();
    }

    static void bad(String json) {
        assertThrows(Catalog.Bad.class, () -> Catalog.parse(json, KEY), json);
    }

    @Test
    public void refusesForgeriesAndTypos() {
        String b = build("");
        bad("not json");
        bad("[]");
        for (String format : new String[] {"0", "1", "2", "5", "\"4\""}) bad(catalog(module("", b)).replace("\"format\": 4", "\"format\": " + format));
        bad(catalog(module("", b)).replace("\"serial\": 1796850000", "\"serial\": 0"));
        bad(catalog(module("", b)).replace("\"serial\": 1796850000", "\"serial\": \"1\""));
        bad(catalog(module("", b)).replace("\"modules\"", "\"mods\""));
        bad(catalog(module("", b)).replace("\"format\": 4,", "\"format\": 4, \"extra\": 1,"));
        bad(catalog(module("", build("").replace(KEY, OTHER))));                         // a module not signed by Lumen
        bad(catalog(module(", \"colour\": \"red\"", b)));                                // unknown module key
        bad(catalog(module("", build(", \"min_core\": 0"))));
        bad(catalog(module("", build(", \"max_lumen_code\": 99"))));
        bad(catalog(module("", build(", \"max_lumen_code\": -1"))));
        bad(catalog(module("", build(", \"min_lumen_code\": 100"))));                 // the key of the first format
        bad(catalog(module("", build(", \"turbo\": true"))));                            // unknown build key
        bad(catalog(module("", build("").replace("https://", "http://"))));
        bad(catalog(module("", build("").replace(SHA, "00"))));
        bad(catalog(module("", build("").replace("\"size\": 4096", "\"size\": 0"))));
        bad(catalog(module("", build("").replace("\"version_code\": 3", "\"version_code\": 0"))));
        bad(catalog(module("", build("").replace("\"g0111\", \"h0062\"", ""))));         // no model
        bad(catalog(module("", build("").replace("\"g0111\", \"h0062\"", "\"*\", \"g0111\""))));
        bad(catalog(module("", build("").replace("\"g0111\"", "\"G0111\""))));
        bad(catalog(module("", b).replace("\"dynamic-light\"", "\"Dynamic\"")));
        bad(catalog(module("", b).replace("org.lumen.module.dynamiclight", "nodots")));
        bad(catalog(module("", b).replace("\"kind\": \"module\"", "\"kind\": \"plugin\"")));
        bad(catalog(module("", b).replace("\"level\": \"optional\"", "\"level\": \"extra\"")));
        bad(catalog(module("", b).replace("{\"en\": \"Dynamic laser\", \"ru\": \"Динамический лазер\"}", "{\"ru\": \"Лазер\"}")));
        bad(catalog(module("", b).replace("\"Darker dark scenes\"", "\"\"")));
        bad(catalog(module("", "")));                                                   // a module without a build
        bad(catalog(module(", \"preinstalled\": \"yes\"", b)));
        bad(catalog(AIRPLAY.replace("\"preinstalled\": true", "\"preinstalled\": false")));   // an app that the Store installs, without a build
        bad(catalog(module("", b) + ", " + module("", b)));                              // one id twice
        bad(catalog(module("", b) + ", " + module("", b).replace("\"dynamic-light\"", "\"dl2\"")));   // one package twice
        bad(catalog(module("", b + ", " + build("").replace("\"g0111\", \"h0062\"", "\"*\""))));     // one code twice: every model
        bad(catalog(module("", build("").replace("\"g0111\", \"h0062\"", "\"*\"") + ", " + b)));
        bad(catalog(module("", b + ", " + build("").replace("\"g0111\", \"h0062\"", "\"h0062\""))));  // ... one model
        bad(catalog(module("", b).replace("\"Dynamic laser\"", "\"" + "x".repeat(401) + "\"")));
        bad(catalog(module("", build(", \"min_core\": 1001"))));
        bad(catalog(module("", b)).replace("\"serial\": 1796850000", "\"serial\": -1"));
        assertThrows(Catalog.Bad.class, () -> Catalog.parse(catalog(module("", b)), "not a key"));
    }

    @Test
    public void boundaries() throws Exception {
        assertThat(ok(catalog(module("", build(""))).replace("\"serial\": 1796850000", "\"serial\": 1")).serial).isEqualTo(1);
        Catalog.Build b = ok(catalog(module("", build(", \"min_core\": 1000").replace("\"version_code\": 3", "\"version_code\": 1")
                .replace("\"size\": 4096", "\"size\": 1")))).modules.get(0).builds.get(0);
        assertThat(b.minCore).isEqualTo(1000);
        assertThat(b.versionCode).isEqualTo(1);
        assertThat(b.size).isEqualTo(1);
        assertWithMessage("its name on a USB stick").that(b.file()).isEqualTo("dl-3.apk");
        String long400 = "x".repeat(400);
        assertThat(ok(catalog(module("", build("")).replace("Darker dark scenes", long400))).modules.get(0).summary("en"))
                .hasLength(400);
        Catalog two = ok(catalog(module("", build("") + ", " + build("").replace("\"g0111\", \"h0062\"", "\"g0082\""))));
        assertThat(two.modules.get(0).builds).hasSize(2);                               // one code, other models: fine
    }

    @Test
    public void badNamesWhere() {
        Catalog.Bad e = assertThrows(Catalog.Bad.class, () -> ok(catalog(module("", build("").replace(KEY, OTHER)))));
        assertThat(e.getMessage()).contains("modules[0].builds[0]");
        assertThat(e.getMessage()).contains("Lumen module key");
    }

    @Test
    public void appBuildsKeepTheirModelKey() throws Exception {
        String app = AIRPLAY.replace("\"builds\": []", "\"builds\": [" + build("").replace(KEY, OTHER) + "]");
        assertThat(ok(catalog(app)).modules.get(0).builds.get(0).signer).isEqualTo(OTHER);
    }
}
