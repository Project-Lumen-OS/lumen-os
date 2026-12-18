// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.store;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

/**
 * Catalog format 3, the showcase's keys: a module's category (the Store's tab, a default by kind when none) and a
 * build's changes. Earlier Stores refuse unknown keys, so format 2 refuses them too (kt store-catalog check runs this
 * same reader): they never reach store/v2.
 */
public final class ShelfCatalogTest {
    static final String KEY = CatalogTest.KEY;

    static String build(String extra) {
        return "{\"version_code\": 3, \"version_name\": \"1.2\", \"url\": \"https://api.lumen-os.net/store/v3/apk/cg-3.apk\","
                + " \"sha256\": \"" + CatalogTest.SHA + "\", \"size\": 57767, \"signer\": \"" + KEY + "\", \"models\": [\"g0111\"],"
                + " \"min_os\": \"1.0.10-beta32\", \"min_os_code\": 132" + extra + "}";
    }

    static String module(String extra, String build) {
        return "{\"id\": \"clipguard\", \"package\": \"org.lumen.module.clipguard\", \"kind\": \"module\", \"level\": \"optional\","
                + " \"developer\": \"FenceMan\", \"name\": {\"en\": \"ClipGuard\"}" + extra + ", \"builds\": [" + build + "]}";
    }

    static String catalog(int format, String modules) {
        return "{\"format\": " + format + ", \"serial\": 7, \"modules\": [" + modules + "]}";
    }

    @Test
    public void formatThreeNamesTheCategoryAndTheChanges() throws Exception {
        String changes = ", \"changes\": {\"en\": \"FenceMan's numbers.\\nDBLE comes back after 32 frames.\\n\\n\","
                + " \"ru\": \"Числа FenceMan.\\nDBLE возвращается через 32 кадра.\"}";
        Catalog c = Catalog.parse(catalog(3, module(", \"category\": \"picture\"", build(changes))), KEY);
        Catalog.Module m = c.modules.get(0);
        assertThat(m.category).isEqualTo(Catalog.Category.PICTURE);
        Catalog.Build b = m.builds.get(0);
        assertThat(b.changes(null)).containsExactly("FenceMan's numbers.", "DBLE comes back after 32 frames.").inOrder();
        assertThat(b.changes("ru")).containsExactly("Числа FenceMan.", "DBLE возвращается через 32 кадра.").inOrder();
        assertThat(b.changes("de")).hasSize(2);                                 // English when the language has none
        Catalog plain = Catalog.parse(catalog(3, module("", build(""))), KEY);
        assertThat(plain.modules.get(0).category).isEqualTo(Catalog.Category.OTHER);   // a module names none: Other
        assertThat(plain.modules.get(0).builds.get(0).changes("en")).isEmpty();
        assertThat(Catalog.FORMAT).isEqualTo(4);
        for (Catalog.Category k : Catalog.Category.values()) {
            if (k == Catalog.Category.APPS) continue;              // the Apps tab: format 4, apps only (StoreAppsTest)
            Catalog x = Catalog.parse(catalog(3, module(", \"category\": \"" + k.token() + "\"", build(""))), KEY);
            assertThat(x.modules.get(0).category).isEqualTo(k);
        }
        assertThat(Catalog.Category.STEREO.token()).isEqualTo("3d");
        assertThat(Catalog.Category.SYSTEM.token()).isEqualTo("system");
    }

    @Test
    public void formatThreeNamesTheTileGlyph() throws Exception {
        Catalog c = Catalog.parse(catalog(3, module(", \"category\": \"picture\", \"icon\": \"black_frame\"", build(""))), KEY);
        assertThat(c.modules.get(0).icon).isEqualTo("black_frame");
        assertThat(Catalog.parse(catalog(3, module("", build(""))), KEY).modules.get(0).icon).isEmpty();
        assertThat(Catalog.parse(CatalogTest.catalog(CatalogTest.AIRPLAY), KEY).modules.get(0).icon).isEmpty();
        assertThat(Catalog.parse(catalog(3, module(", \"icon\": \"3d\"", build(""))), KEY).modules.get(0).icon).isEqualTo("3d");
        for (String bad : new String[] {"\"Black_Frame\"", "\"black-frame\"", "\"_x\"", "\"\"", "3", "\"" + "a".repeat(41) + "\""}) {
            assertThrows(Catalog.Bad.class, () -> Catalog.parse(catalog(3, module(", \"icon\": " + bad, build(""))), KEY), bad);
        }
        Catalog.Bad two = assertThrows(Catalog.Bad.class,
                () -> Catalog.parse(catalog(2, module(", \"icon\": \"highlight\"", build(""))), KEY));
        assertThat(two).hasMessageThat().contains("icon is a format 3 key");
        assertThat("a".repeat(40)).matches(Catalog.ICON);
    }

    @Test
    public void defaultsByKind() throws Exception {
        assertThat(Catalog.Category.byDefault(Catalog.Kind.MODULE)).isEqualTo(Catalog.Category.OTHER);
        assertThat(Catalog.Category.byDefault(Catalog.Kind.APP)).isEqualTo(Catalog.Category.SYSTEM);
        Catalog c = Catalog.parse(CatalogTest.catalog(CatalogTest.AIRPLAY), KEY);           // format 1: no key at all
        assertThat(c.modules.get(0).category).isEqualTo(Catalog.Category.SYSTEM);
        Catalog d = Catalog.parse(catalog(3, CatalogTest.AIRPLAY.replace("\"builds\"", "\"category\": \"control\", \"builds\"")), KEY);
        assertThat(d.modules.get(0).category).isEqualTo(Catalog.Category.CONTROL);
    }

    @Test
    public void earlierFormatsAndBadValuesRefuse() {
        // format 2 is what Stores of earlier betas read: a key they do not know refuses their whole catalog
        Catalog.Bad two = assertThrows(Catalog.Bad.class,
                () -> Catalog.parse(catalog(2, module(", \"category\": \"picture\"", build(""))), KEY));
        assertThat(two).hasMessageThat().contains("category is a format 3 key");
        assertThrows(Catalog.Bad.class, () -> Catalog.parse(catalog(2, module("", build(", \"changes\": {\"en\": \"x\"}"))), KEY));
        assertThrows(Catalog.Bad.class, () -> Catalog.parse(catalog(3, module(", \"category\": \"games\"", build(""))), KEY));
        assertThrows(Catalog.Bad.class, () -> Catalog.parse(catalog(3, module(", \"category\": \"Picture\"", build(""))), KEY));
        assertThrows(Catalog.Bad.class, () -> Catalog.parse(catalog(3, module(", \"category\": 3", build(""))), KEY));
        assertThrows(Catalog.Bad.class, () -> Catalog.parse(catalog(3, module("", build(", \"changes\": {\"ru\": \"x\"}"))), KEY));
        assertThrows(Catalog.Bad.class, () -> Catalog.parse(catalog(3, module("", build(", \"changes\": \"x\""))), KEY));
        assertThrows(Catalog.Bad.class, () -> Catalog.parse(catalog(5, module("", build(""))), KEY));
        assertThrows(Catalog.Bad.class, () -> Catalog.parse(catalog(0, module("", build(""))), KEY));
        assertThrows(IllegalArgumentException.class, () -> Catalog.Category.parse("games"));
    }
}
