// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.store;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.ByteBuffer;

import org.junit.jupiter.api.Test;
import org.lumen.moduleapi.ModuleRows;
import org.lumen.moduleapi.Signers;

/**
 * Catalog format 3, the module's own look: a build's art (a PNG checked by size, sha256 and its picture size before it
 * is drawn) and its rows (the APK's rows.tsv, so the menu row preview shows the real control before install), and
 * what the preview shows of them (RowPreview: the row, its control's state, the pin places when Core serves rows).
 */
public final class ArtRowsTest {
    static final String KEY = CatalogTest.KEY;

    /** A PNG start of w x h: signature, IHDR length and type, width, height (what the Store reads of it). */
    static byte[] png(long w, long h, int extra) {
        ByteBuffer b = ByteBuffer.allocate(24 + extra);
        b.put(new byte[] {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n', 0, 0, 0, 13, 'I', 'H', 'D', 'R'});
        b.putInt((int) w).putInt((int) h);
        return b.array();
    }

    static String art(String body) {
        return ", \"art\": {" + body + "}";
    }

    static String artOf(byte[] data) {
        return art("\"url\": \"https://api.lumen-os.net/store/v3/art/cg-3.png\", \"sha256\": \"" + Signers.sha256Hex(data)
                + "\", \"size\": " + data.length);
    }

    static final String ROWS = ", \"rows\": \"row picture clipguard toggle cg_title\\ndefault clipguard on\\npin clipguard quick keys\\n\"";

    static Catalog.Build build(String extra) throws Catalog.Bad {
        return Catalog.parse(ShelfCatalogTest.catalog(3, ShelfCatalogTest.module("", ShelfCatalogTest.build(extra))), KEY)
                .modules.get(0).builds.get(0);
    }

    static void refused(int format, String extra, String why) {
        Catalog.Bad b = assertThrows(Catalog.Bad.class,
                () -> Catalog.parse(ShelfCatalogTest.catalog(format, ShelfCatalogTest.module("", ShelfCatalogTest.build(extra))), KEY));
        assertThat(b).hasMessageThat().contains(why);
    }

    // ------------------------------------------------------------------ the catalog keys
    @Test
    public void aBuildNamesItsArt() throws Exception {
        byte[] data = png(1152, 384, 9);
        Catalog.Build b = build(artOf(data));
        assertThat(b.art.url).isEqualTo("https://api.lumen-os.net/store/v3/art/cg-3.png");
        assertThat(b.art.sha256).isEqualTo(Signers.sha256Hex(data));
        assertThat(b.art.size).isEqualTo(33);
        assertThat(b.art.problem(data)).isNull();
        String upper = art("\"url\": \"https://a.org/x.png\", \"sha256\": \"" + Signers.sha256Hex(data).toUpperCase() + "\", \"size\": 33");
        assertThat(build(upper).art.sha256).isEqualTo(Signers.sha256Hex(data));       // read as the APK's sha256 is
        assertThat(build("").art).isNull();
        assertThat(build(art("\"url\": \"https://a.org/x.png\", \"sha256\": \"" + CatalogTest.SHA + "\", \"size\": "
                + Catalog.ART_MAX_BYTES)).art.size).isEqualTo(Catalog.ART_MAX_BYTES);
        assertThat(build(art("\"url\": \"https://a.org/x.png\", \"sha256\": \"" + CatalogTest.SHA + "\", \"size\": 1")).art.size)
                .isEqualTo(1);
    }

    @Test
    public void badArtRefusesTheCatalog() {
        String sha = "\"sha256\": \"" + CatalogTest.SHA + "\"";
        refused(3, art("\"url\": \"http://a.org/x.png\", " + sha + ", \"size\": 10"), "url");
        refused(3, art("\"url\": \"https://a.org/x.png\", \"sha256\": \"xyz\", \"size\": 10"), "sha256");
        refused(3, art("\"url\": \"https://a.org/x.png\", " + sha + ", \"size\": 0"), "size");
        refused(3, art("\"url\": \"https://a.org/x.png\", " + sha + ", \"size\": " + (Catalog.ART_MAX_BYTES + 1)), "size");
        refused(3, art("\"url\": \"https://a.org/x.png\", " + sha + ", \"size\": 10, \"width\": 5"), "unknown key width");
        refused(3, art("\"url\": \"https://a.org/x.png\", " + sha), "size");
        refused(3, ", \"art\": \"https://a.org/x.png\"", "not an object");
        refused(2, art("\"url\": \"https://a.org/x.png\", " + sha + ", \"size\": 10"), "unknown key art");   // store/v2 Stores
    }

    @Test
    public void aBuildNamesItsRows() throws Exception {
        Catalog.Build b = build(ROWS);
        assertThat(b.rows.rows()).hasSize(1);
        ModuleRows.Row r = b.rows.rows().get(0);
        assertThat(r.kind).isEqualTo(ModuleRows.Kind.TOGGLE);
        assertThat(r.section).isEqualTo("picture");
        assertThat(r.pinnable(ModuleRows.Pin.KEYS)).isTrue();
        assertThat(build("").rows.rows()).isEmpty();
        refused(3, ", \"rows\": \"row picture clipguard dial cg_title\\n\"", "builds[0].rows");     // the menu's grammar
        refused(3, ", \"rows\": \"\"", "rows");
        refused(3, ", \"rows\": \"#" + "x".repeat(Catalog.ROWS_MAX) + "\"", "rows");
        assertThat(build(", \"rows\": \"#" + "x".repeat(Catalog.ROWS_MAX - 1) + "\"").rows.rows()).isEmpty();
        refused(2, ROWS, "unknown key rows");
    }

    @Test
    public void theArtOfAModule() throws Exception {
        String a1 = "{\"url\": \"https://a.org/1.png\", \"sha256\": \"" + "11".repeat(32) + "\", \"size\": 5}";
        String a2 = "{\"url\": \"https://a.org/2.png\", \"sha256\": \"" + "22".repeat(32) + "\", \"size\": 5}";
        String builds = ShelfCatalogTest.build(", \"art\": " + a1) + ", "
                + ShelfCatalogTest.build("").replace("\"version_code\": 3", "\"version_code\": 4") + ", "
                + ShelfCatalogTest.build(", \"art\": " + a2).replace("\"version_code\": 3", "\"version_code\": 5");
        Catalog.Module m = Catalog.parse(ShelfCatalogTest.catalog(3, ShelfCatalogTest.module("", builds)), KEY).modules.get(0);
        assertThat(m.art(m.builds.get(2)).url).isEqualTo("https://a.org/2.png");      // the build's own
        assertThat(m.art(m.builds.get(1)).url).isEqualTo("https://a.org/1.png");      // none: the first that has one
        assertThat(m.art(null).url).isEqualTo("https://a.org/1.png");
        Catalog.Module none = Catalog.parse(ShelfCatalogTest.catalog(3, ShelfCatalogTest.module("", ShelfCatalogTest.build(""))), KEY)
                .modules.get(0);
        assertThat(none.art(none.builds.get(0))).isNull();
        assertThat(none.art(null)).isNull();
    }

    // ------------------------------------------------------------------ the picture's check
    @Test
    public void theArtIsCheckedBeforeItIsDrawn() throws Exception {
        byte[] data = png(1152, 384, 0);                                     // 24 bytes: the shortest a check reads
        Catalog.Art a = build(artOf(data)).art;
        assertThat(a.problem(data)).isNull();
        assertThat(a.problem(null)).isEqualTo("size -1, not 24");
        assertThat(a.problem(png(1152, 384, 1))).isEqualTo("size 25, not 24");
        byte[] other = data.clone();
        other[23]++;
        assertThat(a.problem(other)).isEqualTo("sha256");
        byte[] notPng = data.clone();
        notPng[1] = 'J';
        Catalog.Art b = build(artOf(notPng)).art;
        assertThat(b.problem(notPng)).isEqualTo("not a PNG");
        byte[] last = data.clone();
        last[15] = 'X';                                                      // IHDR's last letter
        assertThat(build(artOf(last)).art.problem(last)).isEqualTo("not a PNG");
        byte[] shortOne = new byte[23];
        System.arraycopy(data, 0, shortOne, 0, 23);
        assertThat(build(artOf(shortOne)).art.problem(shortOne)).isEqualTo("not a PNG");
    }

    @Test
    public void thePictureSizeIsBounded() {
        assertThat(Catalog.Art.png(png(1, 1, 0))).isNull();
        assertThat(Catalog.Art.png(png(Catalog.ART_MAX_W, Catalog.ART_MAX_H, 0))).isNull();
        assertThat(Catalog.Art.png(png(0, 384, 0))).isEqualTo("picture 0x384");
        assertThat(Catalog.Art.png(png(1152, 0, 0))).isEqualTo("picture 1152x0");
        assertThat(Catalog.Art.png(png(Catalog.ART_MAX_W + 1, 384, 0))).isEqualTo("picture 2049x384");
        assertThat(Catalog.Art.png(png(1152, Catalog.ART_MAX_H + 1, 0))).isEqualTo("picture 1152x1025");
        // every byte of the big-endian sizes counts, read unsigned
        assertThat(Catalog.Art.png(png(0x00010000L, 384, 0))).isEqualTo("picture 65536x384");
        assertThat(Catalog.Art.png(png(0x01000000L, 384, 0))).isEqualTo("picture 16777216x384");
        assertThat(Catalog.Art.png(png(0x80000001L, 384, 0))).isEqualTo("picture 2147483649x384");
        assertThat(Catalog.Art.png(png(384, 0x00010203L, 0))).isEqualTo("picture 384x66051");
        assertThat(Catalog.Art.png(png(0x0480, 0x0180, 0))).isNull();      // 1152 x 384
    }

    // ------------------------------------------------------------------ how tall the art is drawn
    @Test
    public void theArtTakesItsAspectOrTheRoomLeft() {
        assertThat(ArtFit.height(576, 1152, 384, 240, -1)).isEqualTo(192);          // the aspect at the width
        assertThat(ArtFit.height(577, 1152, 384, 240, -1)).isEqualTo(192);          // rounded: 192.33
        assertThat(ArtFit.height(578, 1152, 384, 240, -1)).isEqualTo(193);          // rounded: 192.67
        assertThat(ArtFit.height(900, 1152, 384, 240, -1)).isEqualTo(240);          // at most the largest
        assertThat(ArtFit.height(720, 1152, 384, 240, -1)).isEqualTo(240);          // exactly the largest
        assertThat(ArtFit.height(576, 1152, 384, 240, 500)).isEqualTo(192);         // room enough: its own height
        assertThat(ArtFit.height(576, 1152, 384, 240, 192)).isEqualTo(192);
        assertThat(ArtFit.height(576, 1152, 384, 240, 150)).isEqualTo(150);         // squeezed into the room
        assertThat(ArtFit.height(576, 1152, 384, 240, 96)).isEqualTo(96);           // down to half
        assertThat(ArtFit.height(576, 1152, 384, 240, 95)).isEqualTo(0);            // below half: none
        assertThat(ArtFit.height(576, 1152, 384, 240, 0)).isEqualTo(0);
    }

    // ------------------------------------------------------------------ the modules' own art in the tree
    /** The art each Store module of the tree ships with (its folder's store/art.png, the source next to it as art.svg). */
    static final String[] TREE_ART = {"apps/airplay", "apps/modules/auto3d", "apps/modules/black-frame",
            "apps/modules/clipguard", "apps/modules/dynamic-light", "apps/modules/lumen-hdr", "apps/modules/mcpcm",
            "apps/modules/modes3d", "apps/modules/netapi", "apps/modules/soundinfo"};

    @Test
    public void everyModuleArtOfTheTreePassesTheStoreCheck() throws Exception {
        java.nio.file.Path root = CoreUpdateTest.root();
        int checked = 0;
        for (String m : TREE_ART) {
            // a private module's files stay out of the public export (PUBLISH_MANIFEST EXCLUDE): nothing to check there
            boolean png = java.nio.file.Files.isRegularFile(root.resolve(m + "/store/art.png"));
            boolean src = java.nio.file.Files.isRegularFile(root.resolve(m + "/store/art.svg"));
            assertThat(png).isEqualTo(src);                               // the picture never without its source
            if (!png) continue;
            checked++;
            byte[] data = java.nio.file.Files.readAllBytes(root.resolve(m + "/store/art.png"));
            assertThat(data.length).isAtMost(Catalog.ART_MAX_BYTES);
            assertThat(Catalog.Art.png(data)).isNull();
            // a catalog row of it passes the Store's whole check: what kt store-catalog row writes for it
            String row = "\"url\": \"https://api.lumen-os.net/store/v3/art/x.png\", \"sha256\": \"" + Signers.sha256Hex(data)
                    + "\", \"size\": " + data.length;
            assertThat(build(art(row)).art.problem(data)).isNull();
            // the picture is the passport's: three times as wide as high (ArtView scales it to the column)
            assertThat(u32(data, 16)).isEqualTo(3 * u32(data, 20));
            String svg = new String(java.nio.file.Files.readAllBytes(root.resolve(m + "/store/art.svg")),
                    java.nio.charset.StandardCharsets.UTF_8);
            assertThat(svg).startsWith("<svg");
            // no words, one picture for every language: a text is at most a signal's code (3D, 2D, HDR, 5.1)
            java.util.regex.Matcher t = java.util.regex.Pattern.compile("<text[^>]*>([^<]*)<").matcher(svg);
            while (t.find()) assertThat(t.group(1)).matches("[0-9A-Z.]{1,4}");
        }
        // the public export keeps every public module's art (only the private ones leave with their folders)
        assertThat(checked).isAtLeast(TREE_ART.length - PRIVATE_ART);
    }

    /** How many of TREE_ART are private modules (PUBLISH_MANIFEST EXCLUDE): mcpcm. */
    static final int PRIVATE_ART = 1;

    private static long u32(byte[] d, int at) {
        return ((d[at] & 0xffL) << 24) | ((d[at + 1] & 0xffL) << 16) | ((d[at + 2] & 0xffL) << 8) | (d[at + 3] & 0xffL);
    }

    // ------------------------------------------------------------------ the preview
    static ModuleRows rows(String text) throws ModuleRows.Bad {
        return ModuleRows.parse(text);
    }

    @Test
    public void theRowThePreviewShows() throws Exception {
        ModuleRows own = rows("row picture dl choice dl_title off=a balanced=b\nrow sound x toggle x_title\n");
        Catalog.Build withRows = build(ROWS);
        assertThat(RowPreview.row(own, withRows).id).isEqualTo("dl");          // the installed module's own first
        assertThat(RowPreview.row(ModuleRows.none(), withRows).id).isEqualTo("clipguard");   // else the catalog's
        assertThat(RowPreview.row(ModuleRows.none(), build(""))).isNull();
        assertThat(RowPreview.row(ModuleRows.none(), null)).isNull();
        assertThat(RowPreview.row(own, null).id).isEqualTo("dl");
    }

    @Test
    public void pinPlacesOnlyWhereCoreServesRows() throws Exception {
        ModuleRows.Row quick = rows("row picture cg screen cg_title .S\npin cg quick\n").rows().get(0);
        ModuleRows.Row both = rows("row picture bf toggle t\npin bf quick keys\n").rows().get(0);
        ModuleRows.Row none = rows("row general net toggle t\n").rows().get(0);
        assertThat(RowPreview.pin(quick, ModuleRows.Pin.QUICK, true)).isTrue();
        assertThat(RowPreview.pin(quick, ModuleRows.Pin.KEYS, true)).isFalse();
        assertThat(RowPreview.pin(both, ModuleRows.Pin.KEYS, true)).isTrue();
        assertThat(RowPreview.pin(both, ModuleRows.Pin.QUICK, false)).isFalse();   // an older Core: no module rows
        assertThat(RowPreview.pin(both, ModuleRows.Pin.KEYS, false)).isFalse();
        assertThat(RowPreview.pin(none, ModuleRows.Pin.QUICK, true)).isFalse();
        assertThat(RowPreview.pin(null, ModuleRows.Pin.QUICK, true)).isFalse();
    }

    @Test
    public void theControlAtItsValue() throws Exception {
        ModuleRows.Row choice = rows("row picture dl choice t off=a subtle=b balanced=c\ndefault dl balanced\n").rows().get(0);
        assertThat(RowPreview.choice(choice, null)).isEqualTo(2);
        assertThat(RowPreview.choice(choice, "subtle")).isEqualTo(1);
        assertThat(RowPreview.choice(choice, "off")).isEqualTo(0);
        assertThat(RowPreview.choice(choice, "bogus")).isEqualTo(2);           // not one of them: the default
        ModuleRows.Row slider = rows("row sound gain slider t 0 100 10\ndefault gain 30\n").rows().get(0);
        assertThat(RowPreview.slider(slider, null)).isWithin(1e-6f).of(0.3f);
        assertThat(RowPreview.slider(slider, "100")).isWithin(1e-6f).of(1f);
        assertThat(RowPreview.slider(slider, "0")).isWithin(1e-6f).of(0f);
        assertThat(RowPreview.slider(slider, "55")).isWithin(1e-6f).of(0.3f);  // off the step: the default
        ModuleRows.Row centred = rows("row sound bal slider t -10 10\n").rows().get(0);
        assertThat(RowPreview.slider(centred, "0")).isWithin(1e-6f).of(0.5f);
        assertThat(RowPreview.slider(centred, "5")).isWithin(1e-6f).of(0.75f);
        assertThat(RowPreview.slider(centred, null)).isWithin(1e-6f).of(0f);   // no default: MIN
    }
}
