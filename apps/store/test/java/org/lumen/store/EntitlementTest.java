// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.store;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.cert.X509Certificate;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.Test;

/**
 * Entitlement (catalog format 4 {@code access}): a free entry is offered as before; an entitled entry is invisible and
 * cannot be installed or updated on a unit without a token that holds there; a token holds only when the Lumen module
 * key signed it, for that entry, that unit (its UnitId, never the serial) and that model, before its expiry; an entitled
 * APK never carries a kernel part.
 */
public final class EntitlementTest {
    static final KeyPair LUMEN, OTHER;

    static {
        try {
            KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
            g.initialize(2048);
            LUMEN = g.generateKeyPair();
            OTHER = g.generateKeyPair();
        } catch (Exception e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    static final List<X509Certificate> CERTS = Collections.singletonList(CatalogSigTest.certOf(LUMEN.getPublic()));
    static final String ITEM = "sample", UNIT = "3fa9", MODEL = "g0111";
    static final long NOW = 1_800_000_000L, UNTIL = NOW + 30 * 86_400L;

    /** A token of {@code payload} text as {@code key} signs it (any text: the malformed ones too). */
    static String signed(KeyPair key, String payload) throws Exception {
        return Entitlement.token(payload, CatalogSigTest.sign(key.getPrivate(), payload.getBytes(StandardCharsets.UTF_8)));
    }

    static String issue(KeyPair key, String item, String unit, String model, long expires) throws Exception {
        return signed(key, Entitlement.payload(item, unit, model, expires));
    }

    static String good() throws Exception { return issue(LUMEN, ITEM, UNIT, MODEL, UNTIL); }

    // ------------------------------------------------------------------ the token
    @Test
    public void readsWhatTheModuleKeySigned() throws Exception {
        String t = good();
        assertThat(Entitlement.payload(ITEM, UNIT, MODEL, UNTIL))
                .isEqualTo("lumen-entitlement 1\nitem sample\nunit 3fa9\nmodel g0111\nexpires " + UNTIL);
        Entitlement e = Entitlement.read(t, CERTS);
        assertThat(e.item).isEqualTo(ITEM);
        assertThat(e.unit).isEqualTo(UNIT);
        assertThat(e.model).isEqualTo(MODEL);
        assertThat(e.expires).isEqualTo(UNTIL);
        assertThat(Entitlement.read("  " + t + "\n", CERTS).item).isEqualTo(ITEM);          // a kept file's line end
        assertThat(t).doesNotContain("=");                                              // base64url, no padding
        assertThat(t.chars().filter(c -> c == '.').count()).isEqualTo(1);
        assertThat(Entitlement.HEADER).isEqualTo("X-Lumen-Entitlement");
        // a UnitId of any width the privacy rules may pick (16 bits to 256)
        assertThat(Entitlement.read(issue(LUMEN, ITEM, "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef", MODEL,
                UNTIL), CERTS).unit).hasLength(64);
    }

    @Test
    public void holdsOnlyForItsEntryUnitAndModelBeforeItsExpiry() throws Exception {
        Entitlement e = Entitlement.read(good(), CERTS);
        assertThat(e.holds(ITEM, UNIT, MODEL, NOW)).isTrue();
        assertThat(e.holds(ITEM, UNIT, MODEL, UNTIL - 1)).isTrue();
        assertThat(e.holds(ITEM, UNIT, MODEL, UNTIL)).isFalse();                        // expired at that second
        assertThat(e.holds(ITEM, UNIT, MODEL, UNTIL + 86_400)).isFalse();
        assertThat(e.holds("other", UNIT, MODEL, NOW)).isFalse();                       // another entry
        assertThat(e.holds(ITEM, "3fa8", MODEL, NOW)).isFalse();                        // another unit
        assertThat(e.holds(ITEM, UNIT, "g0082", NOW)).isFalse();                        // the same unit value, another model
        assertThat(e.holds(ITEM, "", MODEL, NOW)).isFalse();                            // a unit that does not know its UnitId
        assertThat(e.holds(ITEM, null, MODEL, NOW)).isFalse();
        assertThat(e.holds(ITEM, UNIT, null, NOW)).isFalse();
        assertThat(e.holds(ITEM, " 3FA9 ", "G0111", NOW)).isTrue();                      // as Core may write them
    }

    static void bad(String token, String why) {
        Entitlement.Bad e = assertThrows(Entitlement.Bad.class, () -> Entitlement.read(token, CERTS), token);
        assertThat(e.getMessage()).contains(why);
    }

    @Test
    public void refusesForgedForeignAndBrokenTokens() throws Exception {
        String t = good();
        int dot = t.indexOf('.');
        String payload = t.substring(0, dot), sig = t.substring(dot + 1);
        Base64.Encoder b64 = Base64.getUrlEncoder().withoutPadding();
        bad(issue(OTHER, ITEM, UNIT, MODEL, UNTIL), "signature");                       // not the module key
        String otherUnit = b64.encodeToString(Entitlement.payload(ITEM, "3fa8", MODEL, UNTIL).getBytes(StandardCharsets.UTF_8));
        bad(otherUnit + "." + sig, "signature");                                        // the unit changed under the signature
        String later = b64.encodeToString(Entitlement.payload(ITEM, UNIT, MODEL, UNTIL + 1).getBytes(StandardCharsets.UTF_8));
        bad(later + "." + sig, "signature");                                            // the expiry moved
        bad(payload + "." + payload, "signature");
        bad(payload + ".", "signature");
        Entitlement.Bad noPayload = assertThrows(Entitlement.Bad.class, () -> Entitlement.read("." + sig, CERTS));
        assertThat(noPayload).hasMessageThat().isEqualTo("signature");                  // read, then refused by the key
        bad(payload + sig, "not payload.signature");
        bad(payload + "." + sig + ".x", "not payload.signature");
        bad(payload + ".a+b/", "not base64url");
        bad(payload + "." + "a".repeat(Entitlement.MAX_TOKEN), "longer than");
        String longest = payload + "." + "a".repeat(Entitlement.MAX_TOKEN - payload.length() - 1);
        assertThat(longest).hasLength(Entitlement.MAX_TOKEN);
        Entitlement.Bad atMost = assertThrows(Entitlement.Bad.class, () -> Entitlement.read(longest, CERTS));
        assertThat(atMost).hasMessageThat().doesNotContain("longer");                   // the longest read is still read
        bad(null, "no token");
        assertThat(Entitlement.read(t, CERTS)).isNotNull();
        assertThrows(Entitlement.Bad.class, () -> Entitlement.read(t, Collections.emptyList()));
        assertThrows(Entitlement.Bad.class, () -> Entitlement.read(t, null));
    }

    @Test
    public void refusesWhatTheModuleKeySignedThatIsNoEntitlement() throws Exception {
        String ok = Entitlement.payload(ITEM, UNIT, MODEL, UNTIL);
        bad(signed(LUMEN, "{\"format\": 4, \"serial\": 1, \"modules\": []}"), "not an entitlement");   // a catalog
        bad(signed(LUMEN, ok.replace("lumen-entitlement 1", "lumen-entitlement 2")), "not an entitlement");
        bad(signed(LUMEN, ok + "\n"), "not an entitlement");
        bad(signed(LUMEN, ok + "\nprice 5"), "not an entitlement");
        bad(signed(LUMEN, ok.replace("\nmodel g0111", "")), "not an entitlement");
        bad(signed(LUMEN, ok.replace("item sample\nunit 3fa9", "unit 3fa9\nitem sample")), "item");
        bad(signed(LUMEN, ok.replace("item sample", "item Sample")), "item");
        bad(signed(LUMEN, ok.replace("item sample", "items sample")), "item");
        bad(signed(LUMEN, ok.replace("unit 3fa9", "unit 3FA9")), "unit");
        bad(signed(LUMEN, ok.replace("unit 3fa9", "unit 3f9")), "unit");
        bad(signed(LUMEN, ok.replace("unit 3fa9", "unit SN2024ABCDEF")), "unit");       // never a serial
        bad(signed(LUMEN, ok.replace("model g0111", "model G0111")), "model");
        bad(signed(LUMEN, ok.replace("model g0111", "model *")), "model");
        bad(signed(LUMEN, ok.replace("expires " + UNTIL, "expires 0")), "expires");
        bad(signed(LUMEN, ok.replace("expires " + UNTIL, "expires 0" + UNTIL)), "expires");
        bad(signed(LUMEN, ok.replace("expires " + UNTIL, "expires 1234567890123")), "expires");
        bad(signed(LUMEN, ok.replace("expires " + UNTIL, "expires -1")), "expires");
        bad(signed(LUMEN, ok.replace("expires " + UNTIL, "expires  " + UNTIL)), "expires");
        assertThat(Entitlement.read(signed(LUMEN, ok.replace("expires " + UNTIL, "expires 999999999999")), CERTS).expires)
                .isEqualTo(999_999_999_999L);
    }

    @Test
    public void payloadRefusesWhatNoTokenMayName() throws Exception {
        assertThrows(Entitlement.Bad.class, () -> Entitlement.payload("Sample", UNIT, MODEL, UNTIL));
        assertThrows(Entitlement.Bad.class, () -> Entitlement.payload(null, UNIT, MODEL, UNTIL));
        assertThrows(Entitlement.Bad.class, () -> Entitlement.payload(ITEM, "", MODEL, UNTIL));
        assertThrows(Entitlement.Bad.class, () -> Entitlement.payload(ITEM, null, MODEL, UNTIL));
        assertThrows(Entitlement.Bad.class, () -> Entitlement.payload(ITEM, UNIT, "*", UNTIL));
        assertThrows(Entitlement.Bad.class, () -> Entitlement.payload(ITEM, UNIT, null, UNTIL));
        assertThrows(Entitlement.Bad.class, () -> Entitlement.payload(ITEM, UNIT, MODEL, 0));
        assertThat(Entitlement.payload(ITEM, UNIT, MODEL, 1)).endsWith("\nexpires 1");     // the first second is one
    }

    @Test
    public void bestIsTheLongestTokenThatHoldsHere() throws Exception {
        String shortOne = good(), longOne = issue(LUMEN, ITEM, UNIT, MODEL, UNTIL + 86_400);
        List<String> kept = Arrays.asList("junk", issue(OTHER, ITEM, UNIT, MODEL, UNTIL + 99_999),
                issue(LUMEN, ITEM, "3fa8", MODEL, UNTIL + 99_999), issue(LUMEN, "other", UNIT, MODEL, UNTIL + 99_999),
                issue(LUMEN, ITEM, UNIT, MODEL, NOW), shortOne, longOne + "\n", null);
        assertThat(Entitlement.best(kept, ITEM, UNIT, MODEL, NOW, CERTS)).isEqualTo(longOne);
        assertThat(Entitlement.best(Arrays.asList(longOne, shortOne), ITEM, UNIT, MODEL, NOW, CERTS)).isEqualTo(longOne);
        assertThat(Entitlement.best(Arrays.asList(shortOne), ITEM, UNIT, MODEL, NOW, CERTS)).isEqualTo(shortOne);
        assertThat(Entitlement.best(kept, ITEM, UNIT, MODEL, UNTIL + 86_400, CERTS)).isNull();   // all expired by then
        assertThat(Entitlement.best(kept, ITEM, "", MODEL, NOW, CERTS)).isNull();
        assertThat(Entitlement.best(Collections.emptyList(), ITEM, UNIT, MODEL, NOW, CERTS)).isNull();
        assertThat(Entitlement.best(null, ITEM, UNIT, MODEL, NOW, CERTS)).isNull();
        // two keys may sign, while one takes the place of the other: of two that run as long the first is kept
        List<X509Certificate> two = Arrays.asList(CERTS.get(0), CatalogSigTest.certOf(OTHER.getPublic()));
        String second = issue(OTHER, ITEM, UNIT, MODEL, UNTIL);
        assertThat(Entitlement.best(Arrays.asList(shortOne, second), ITEM, UNIT, MODEL, NOW, two)).isEqualTo(shortOne);
        assertThat(Entitlement.best(Arrays.asList(second, shortOne), ITEM, UNIT, MODEL, NOW, two)).isEqualTo(second);
    }

    // ------------------------------------------------------------------ the catalog and the offers
    static String entry(String access, String url, String level) {
        return "{\"id\": \"sample\", \"package\": \"org.lumen.module.sample\", \"kind\": \"module\", \"level\": \"" + level + "\""
                + access + ", \"name\": {\"en\": \"Sample\"}, \"builds\": [" + build(4, url) + "]}";
    }

    static String build(int vc, String url) {
        return "{\"version_code\": " + vc + ", \"version_name\": \"1." + vc + "\", \"url\": \"" + url + "\", \"sha256\": \""
                + CatalogTest.SHA + "\", \"size\": 4096, \"signer\": \"" + CatalogTest.KEY + "\", \"models\": [\"*\"],"
                + " \"min_os\": \"1.0.10-beta40\", \"min_os_code\": 1001040}";
    }

    static final String FREE_URL = "https://api.lumen-os.net/store/v4/apk/sample/sample-4.apk";
    static final String ENTITLED_URL = "https://api.lumen-os.net/store/v4/entitled/sample/sample-4.apk";

    static String catalog(int format, String modules) {
        return "{\"format\": " + format + ", \"serial\": 7, \"modules\": [" + modules + "]}";
    }

    static Catalog.Module parse(String module) throws Catalog.Bad {
        return Catalog.parse(catalog(4, module), CatalogTest.KEY).modules.get(0);
    }

    static void badCatalog(String json, String why) {
        Catalog.Bad e = assertThrows(Catalog.Bad.class, () -> Catalog.parse(json, CatalogTest.KEY), json);
        assertThat(e.getMessage()).contains(why);
    }

    @Test
    public void accessIsAFormatFourKeyFreeByDefault() throws Exception {
        assertThat(Catalog.FORMAT_ACCESS).isEqualTo(4);
        assertThat(parse(entry("", FREE_URL, "optional")).access).isEqualTo(Catalog.Terms.FREE);
        assertThat(parse(entry(", \"access\": \"free\"", FREE_URL, "optional")).access).isEqualTo(Catalog.Terms.FREE);
        assertThat(parse(entry(", \"access\": \"entitled\"", ENTITLED_URL, "optional")).access).isEqualTo(Catalog.Terms.ENTITLED);
        assertThat(Catalog.Terms.ENTITLED.token()).isEqualTo("entitled");
        assertThat(Catalog.Terms.FREE.token()).isEqualTo("free");
        // a format 3 catalog never carries it: the Stores of earlier betas refuse an unknown key (store/v3 stays theirs)
        badCatalog(catalog(3, entry(", \"access\": \"free\"", FREE_URL, "optional")), "access is a format 4 key");
        badCatalog(catalog(3, entry(", \"access\": \"entitled\"", ENTITLED_URL, "optional")), "access is a format 4 key");
        assertThat(Catalog.parse(catalog(3, entry("", FREE_URL, "optional")), CatalogTest.KEY).modules.get(0).access)
                .isEqualTo(Catalog.Terms.FREE);
        badCatalog(catalog(4, entry(", \"access\": \"paid\"", FREE_URL, "optional")), "access");
        badCatalog(catalog(4, entry(", \"access\": true", FREE_URL, "optional")), "access");
    }

    @Test
    public void onlyAnEntryTheUserMayTakeOffCanBeEntitled() {
        String e = ", \"access\": \"entitled\"";
        badCatalog(catalog(4, entry(e, ENTITLED_URL, "required")), "a required entry is never entitled");
        badCatalog(catalog(4, entry(e + ", \"preinstalled\": true", ENTITLED_URL, "optional")), "the image carries");
        String core = "{\"id\": \"core\", \"package\": \"org.lumen.projector\", \"kind\": \"core\", \"level\": \"required\","
                + " \"preinstalled\": true, \"access\": \"entitled\", \"name\": {\"en\": \"Lumen Core\"}, \"builds\": []}";
        badCatalog(catalog(4, core), "Lumen Core is never entitled");
    }

    @Test
    public void anEntitledBuildIsServedOnlyByTheEndpointThatChecksTheToken() throws Exception {
        String e = ", \"access\": \"entitled\"";
        badCatalog(catalog(4, entry(e, FREE_URL, "optional")), "builds[0]: an entitled build is served at /entitled/sample/");
        badCatalog(catalog(4, entry(e, "https://api.lumen-os.net/store/v4/entitled/other/sample-4.apk", "optional")),
                "/entitled/sample/");
        badCatalog(catalog(4, entry("", ENTITLED_URL, "optional")), "/entitled/ serves entitled entries only");
        badCatalog(catalog(4, entry(", \"access\": \"free\"", ENTITLED_URL, "optional")), "/entitled/ serves entitled entries only");
        String two = entry(e, ENTITLED_URL, "optional").replace("]}", ", " + build(5, FREE_URL) + "]}");
        badCatalog(catalog(4, two), "builds[1]: an entitled build is served at");
        assertThat(parse(entry(e, ENTITLED_URL, "additional")).level).isEqualTo(Catalog.Level.ADDITIONAL);
        assertThat(Catalog.ENTITLED_PATH).isEqualTo("/entitled/");
    }

    static final Access.Unit HERE = new Access.Unit(MODEL, 1001040, 6, "");

    static Access.Installed installed(long vc) {
        return new Access.Installed(true, vc, Collections.singleton(CatalogTest.KEY), false);
    }

    @Test
    public void anEntitledEntryIsInvisibleAndUninstallableWithoutAToken() throws Exception {
        Catalog.Module m = parse(entry(", \"access\": \"entitled\"", ENTITLED_URL, "optional"));
        Catalog.Module hidden = Entitlement.gate(m, false);
        assertThat(hidden.builds).isEmpty();
        assertThat(hidden.id).isEqualTo(m.id);
        assertThat(hidden.pkg).isEqualTo(m.pkg);
        assertThat(hidden.kind).isEqualTo(m.kind);
        assertThat(hidden.level).isEqualTo(m.level);
        assertThat(hidden.access).isEqualTo(Catalog.Terms.ENTITLED);
        assertThat(hidden.name("en")).isEqualTo("Sample");
        assertThat(hidden.category).isEqualTo(m.category);
        // not installed: nothing shown, nothing offered (no greyed line of a newer Lumen OS either)
        Access.Offer none = Access.decide(hidden, HERE, Access.ABSENT, CatalogTest.KEY);
        assertThat(none.state).isEqualTo(Access.State.HIDDEN);
        assertThat(none.build).isNull();
        Access.Unit old = new Access.Unit(MODEL, 1001000, 6, "");
        assertThat(Access.decide(hidden, old, Access.ABSENT, CatalogTest.KEY).state).isEqualTo(Access.State.HIDDEN);
        assertThat(Access.coreFirst(Collections.singletonList(none), HERE, null).get(0).state).isEqualTo(Access.State.HIDDEN);
        // installed (a token that ran out): it stays, the user may remove it, no update comes
        Access.Offer kept = Access.decide(hidden, HERE, installed(3), CatalogTest.KEY);
        assertThat(kept.state).isEqualTo(Access.State.INSTALLED);
        assertThat(kept.build).isNull();
        assertThat(kept.removable).isTrue();
    }

    @Test
    public void aHeldEntitlementOffersTheEntryLikeAFreeOne() throws Exception {
        Catalog.Module m = parse(entry(", \"access\": \"entitled\"", ENTITLED_URL, "optional"));
        assertThat(Entitlement.gate(m, true)).isSameInstanceAs(m);
        Access.Offer install = Access.decide(Entitlement.gate(m, true), HERE, Access.ABSENT, CatalogTest.KEY);
        assertThat(install.state).isEqualTo(Access.State.INSTALL);
        assertThat(install.build.versionCode).isEqualTo(4);
        Access.Offer update = Access.decide(Entitlement.gate(m, true), HERE, installed(3), CatalogTest.KEY);
        assertThat(update.state).isEqualTo(Access.State.UPDATE);
    }

    @Test
    public void freeEntriesAreUnaffected() throws Exception {
        for (String access : new String[] {"", ", \"access\": \"free\""}) {
            Catalog.Module m = parse(entry(access, FREE_URL, "optional"));
            assertThat(Entitlement.gate(m, false)).isSameInstanceAs(m);
            assertThat(Entitlement.gate(m, true)).isSameInstanceAs(m);
            assertThat(Access.decide(Entitlement.gate(m, false), HERE, Access.ABSENT, CatalogTest.KEY).state)
                    .isEqualTo(Access.State.INSTALL);
            assertThat(Access.decide(Entitlement.gate(m, false), HERE, installed(3), CatalogTest.KEY).state)
                    .isEqualTo(Access.State.UPDATE);
        }
        // the catalogs of formats 1 to 3 read exactly as before: every entry free, its builds all there
        Catalog old = Catalog.parse(CatalogTest.catalog(CatalogTest.module("", CatalogTest.build(""))), CatalogTest.KEY);
        assertThat(old.modules.get(0).access).isEqualTo(Catalog.Terms.FREE);
        assertThat(Entitlement.gate(old.modules.get(0), false).builds).hasSize(1);
    }

    // ------------------------------------------------------------------ GPL: no kernel part in an entitled APK
    static byte[] zip(Object... nameThenBytes) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(out)) {
            for (int i = 0; i < nameThenBytes.length; i += 2) {
                z.putNextEntry(new ZipEntry((String) nameThenBytes[i]));
                z.write((byte[]) nameThenBytes[i + 1]);
                z.closeEntry();
            }
        }
        return out.toByteArray();
    }

    /** An ELF header: {@code data} 1 little endian, 2 big endian; {@code type} 1 relocatable (a kernel module), 3 shared. */
    static byte[] elf(int data, int type) {
        byte[] h = new byte[64];
        h[0] = 0x7f;
        h[1] = 'E';
        h[2] = 'L';
        h[3] = 'F';
        h[4] = 2;
        h[5] = (byte) data;
        if (data == 2) h[17] = (byte) type;
        else h[16] = (byte) type;
        return h;
    }

    static final byte[] TEXT = "text".getBytes(StandardCharsets.UTF_8);

    static String part(byte[] apk) throws Exception {
        return Entitlement.kernelPart(new ByteArrayInputStream(apk));
    }

    @Test
    public void findsKernelModulesByNameAndByWhatTheyAre() throws Exception {
        byte[] clean = zip("AndroidManifest.xml", TEXT, "classes.dex", TEXT, "lib/arm64-v8a/libx.so", elf(1, 3),
                "lib/armeabi-v7a/liby.so", elf(2, 3), "META-INF/app.kotlin_module", TEXT, "assets/kofi.txt", TEXT,
                "assets/a.kob", TEXT, "assets/short.bin", Arrays.copyOf(elf(1, 1), 17));
        assertThat(part(clean)).isNull();
        assertThat(part(zip("a.txt", TEXT, "assets/lumen_hdr/lumen_hdr_k5.15.192.ko", TEXT))).isEqualTo("assets/lumen_hdr/lumen_hdr_k5.15.192.ko");
        assertThat(part(zip("assets/X.KO", TEXT))).isEqualTo("assets/X.KO");
        assertThat(part(zip("x.ko.xz", TEXT))).isEqualTo("x.ko.xz");
        assertThat(part(zip("assets/blob.bin", elf(1, 1)))).isEqualTo("assets/blob.bin");       // renamed, little endian
        assertThat(part(zip("assets/blob.bin", elf(2, 1)))).isEqualTo("assets/blob.bin");       // big endian
        byte[] swapped = elf(1, 0);
        swapped[17] = 1;                                                                    // 256 little endian: not REL
        assertThat(part(zip("assets/blob.bin", swapped))).isNull();
        byte[] bothLe = elf(1, 1), bothBe = elf(2, 1);
        bothLe[17] = 1;                                                                     // 257 either way: not REL
        bothBe[16] = 1;
        assertThat(part(zip("assets/a.bin", bothLe, "assets/b.bin", bothBe))).isNull();
        assertThat(part(zip("assets/blob.bin", Arrays.copyOf(elf(1, 1), 18)))).isEqualTo("assets/blob.bin");   // header enough
        byte[] notElf = elf(1, 1);
        notElf[1] = 'X';
        assertThat(part(zip("assets/blob.bin", notElf))).isNull();
        assertThat(part("not a zip".getBytes(StandardCharsets.UTF_8))).isNull();
        assertThat(Entitlement.koName("a/b.ko")).isTrue();
        assertThat(Entitlement.koName("a.ko/readme")).isFalse();
    }

    @Test
    public void looksInsideZipsTheApkCarries() throws Exception {
        byte[] inner = zip("drivers/x.ko", TEXT);
        assertThat(part(zip("assets/pack.zip", inner))).isEqualTo("assets/pack.zip!/drivers/x.ko");
        assertThat(part(zip("assets/pack.dat", zip("blob", elf(1, 1))))).isEqualTo("assets/pack.dat!/blob");
        assertThat(part(zip("a.zip", zip("b.zip", inner)))).isEqualTo("a.zip!/b.zip!/drivers/x.ko");
        // three zips deep is where it stops opening (an APK carries no such nesting)
        assertThat(part(zip("a.zip", zip("b.zip", zip("c.zip", inner))))).isNull();
        assertThat(Entitlement.NESTED).isEqualTo(3);
        // a clean zip inside does not end the look at the APK's own entries after it
        assertThat(part(zip("assets/clean.zip", zip("a.txt", TEXT), "assets/later.ko", TEXT))).isEqualTo("assets/later.ko");
    }

    @Test
    public void anEntitledApkNeverCarriesAKernelPartAFreeOneMay() throws Exception {
        Catalog.Module entitled = parse(entry(", \"access\": \"entitled\"", ENTITLED_URL, "optional"));
        Catalog.Module free = parse(entry("", FREE_URL, "optional"));
        byte[] withKo = zip("assets/hdr.ko", TEXT), clean = zip("classes.dex", TEXT);
        assertThat(Entitlement.apkProblem(entitled, new ByteArrayInputStream(withKo))).isEqualTo("kernel part assets/hdr.ko");
        assertThat(Entitlement.apkProblem(entitled, new ByteArrayInputStream(clean))).isNull();
        assertThat(Entitlement.apkProblem(free, new ByteArrayInputStream(withKo))).isNull();       // Lumen HDR: free, public
    }
}
