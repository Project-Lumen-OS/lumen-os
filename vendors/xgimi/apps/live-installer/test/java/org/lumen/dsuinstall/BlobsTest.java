// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import static com.google.common.truth.Truth.assertWithMessage;
import static org.lumen.dsuinstall.Installs.dir;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.lumen.areas.Bin;

/** The files that an image takes from the stock slot: the allow-lists of the images and what they accept. */
@ExtendWith(FreshFolder.class)
final class BlobsTest {
    /** from= deletes exactly the lines sed 'N,Md' deletes */
    @Test
    void linesAreDeletedAsSedDoes() throws Exception {
        File d = dir();
        StringBuilder b = new StringBuilder();
        for (int i = 1; i <= 500; i++) b.append("line ").append(i).append('\n');
        b.append("no newline at the end");
        File in = new File(d, "in");
        Files.write(in.toPath(), b.toString().getBytes(StandardCharsets.US_ASCII));
        String cmd = "113,115d;182,184d;254,256d;386,389d;464,465d";
        Process p = new ProcessBuilder("sed", cmd, in.getPath()).start();
        byte[] want = p.getInputStream().readAllBytes();
        p.waitFor();
        assertWithMessage("differs from sed").that(Arrays.equals(Blobs.deleteLines(b.toString().getBytes(StandardCharsets.US_ASCII), cmd), want)).isTrue();
    }

    /** the real X50 allow-list parses (label=, mode=, need=eye) with all eleven lines */
    @Test
    void theListOfTheX50() throws Exception {
        String g = System.getProperty("lumen.root");
        File f = new File(g, "vendors/xgimi/lines/x50/image/x50_blobs_allow.txt");
        assertWithMessage("no " + f).that(f.isFile()).isTrue();
        Blobs.Allow al = Blobs.parse(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
        assertWithMessage("lines").that(al.lines.size()).isEqualTo(11);
        assertWithMessage("nativeui line").that(al.lines.stream().anyMatch(l -> l.rel.equals("bin/nativeui"))).isTrue();
        // stock v1.2.54 (stock analysis) and the overseas v1.2.99: only the
        // eye-protection pair has its own copy there
        assertWithMessage("set").that(al.set).isEqualTo("x50-v1264-c");
        for (Blobs.Line l : al.lines) {
            boolean pair = l.rel.equals("bin/nativeui") || l.rel.equals("lib64/xgimi.hardware.gmpf-V1-ndk.so");
            assertWithMessage("need=eye " + l.rel).that(l.eye).isEqualTo(pair);
            assertWithMessage("alt= of " + l.rel).that(l.alts.size()).isEqualTo(pair ? 4 : 0);
            if (pair) {
                boolean nui = l.rel.equals("bin/nativeui");
                assertWithMessage("v1.2.54 copy of " + l.rel).that(l.alts.get("v1.2.54")).startsWith(nui ? "bd9b56a0" : "00a7ceba");
                assertWithMessage("v1.2.99 copy of " + l.rel).that(l.alts.get("v1.2.99")).startsWith(nui ? "edd1d8c6" : "78599a56");
                // stock v1.3.38 (stock analysis): the nine sources unchanged, its own eye pair
                assertWithMessage("v1.3.38 copy of " + l.rel).that(l.alts.get("v1.3.38")).startsWith(nui ? "3fc2bf2d" : "e033e75a");
                // the overseas TITAN v1.3.44 (stock analysis): the nine sources unchanged, its own eye pair
                assertWithMessage("v1.3.44 copy of " + l.rel).that(l.alts.get("v1.3.44")).startsWith(nui ? "51a474e3" : "cf900c10");
            }
        }
        try { Blobs.parse("set=x\n" + "0".repeat(64) + " a /system/a evil=1\n"); throw new AssertionError("unknown option accepted"); } catch (IOException ok) { }
    }

    /** what is deleted from the original of the stock whose sha256 begins like this */
    private static String deletes(Blobs.Line l, String original) {
        return l.froms.entrySet().stream().filter(from -> from.getKey().startsWith(original)).map(Map.Entry::getValue).findFirst().orElse(null);
    }

    /** the real Z9X and HB allow-lists parse */
    @Test
    void theListsOfTheZ9xAndTheHb() throws Exception {
        String g = System.getProperty("lumen.root");
        for (String a : new String[] {"release/ota/image/blobs_allow.txt", "vendors/xgimi/lines/hb/image/blobs_allow.txt"}) {
            Blobs.Allow al = Blobs.parse(new String(Files.readAllBytes(new File(g, a).toPath()), StandardCharsets.UTF_8));
            assertWithMessage(a + ": " + al.lines.size() + " lines").that(al.lines.size() >= 2).isTrue();
        }
        // the HB audio policy: one from= per stock firmware (V6.16.24 d4783b3e, V6.17.12 93a25325 with the 3 Dusun
        // lines more), both giving the one allow-listed file 1f5cb656
        Blobs.Allow hb = Blobs.parse(new String(Files.readAllBytes(new File(g, "vendors/xgimi/lines/hb/image/blobs_allow.txt").toPath()), StandardCharsets.UTF_8));
        Blobs.Line ap = hb.lines.stream().filter(l -> l.rel.equals("etc/xgimi/hb_audio_policy_configuration.xml")).findFirst().orElse(null);
        assertWithMessage("HB audio policy line").that(ap != null && ap.sha256.startsWith("1f5cb656")).isTrue();
        assertWithMessage("HB audio policy sources").that(ap.froms.size()).isEqualTo(2);
        assertWithMessage("6.16.24 source").that(deletes(ap, "d4783b3e")).isEqualTo("282,285d;402,403d");
        assertWithMessage("6.17.12 source").that(deletes(ap, "93a25325")).isEqualTo("282,285d;402,403d;440,442d");
        assertWithMessage("the set id of the file set (the same two files from either firmware)").that(hb.set).isEqualTo("hb-v61624-a");
        try {
            Blobs.parse("set=x\n" + "0".repeat(64) + " a /vendor/a from=" + "1".repeat(64) + ":1d from=" + "1".repeat(64) + ":2d\n");
            throw new AssertionError("the same from= source twice accepted");
        } catch (IOException ok) { }
    }

    /** the RS 20 models on v1.6.52, where XGIMI changed the audio policy: that file has its own original, and everything else is as on the Z9X */
    @Test
    void theListOfTheRs20OnItsNewerStock() throws Exception {
        File g = new File(System.getProperty("lumen.root"));
        Blobs.Allow z9x = Blobs.parse(Files.readString(new File(g, "release/ota/image/blobs_allow.txt").toPath()));
        Blobs.Allow rs20 = Blobs.parse(Files.readString(new File(g, "vendors/xgimi/firmware/rs20-1.6.52/image/rs20_1652_blobs_allow.txt").toPath()));
        assertWithMessage("set").that(rs20.set).isEqualTo("rs20-v1652-a");
        assertWithMessage("lines").that(rs20.lines.size()).isEqualTo(z9x.lines.size());
        for (int i = 0; i < z9x.lines.size(); i++) {
            Blobs.Line a = z9x.lines.get(i), b = rs20.lines.get(i);
            assertWithMessage("place of " + a.rel).that(b.rel + " " + b.src).isEqualTo(a.rel + " " + a.src);
            if (!a.rel.equals("etc/xgimi/audio_policy_configuration.xml")) { assertWithMessage(a.rel).that(b.sha256).isEqualTo(a.sha256); continue; }
            assertWithMessage("the two results").that(b.sha256).isNotEqualTo(a.sha256);
            assertWithMessage("one original").that(b.froms.size()).isEqualTo(1);
            assertWithMessage("v1.6.50 and the Z9X").that(deletes(a, "19b9d27d")).isEqualTo("113,115d;182,184d;254,256d;386,389d;464,465d");
            assertWithMessage("v1.6.52").that(deletes(b, "e038bbf4")).isEqualTo("113,115d;182,184d;254,256d;396,399d;472,473d");
        }
    }

    /** several from= sources: each stock original gives the file, another original is refused */
    @Test
    void onlyAListedOriginalGivesTheFile() throws Exception {
        File d = dir();
        byte[] a = "1\n2\nx\n3\n".getBytes(StandardCharsets.US_ASCII), b = "1\n2\nx\n3\ny\nz\n".getBytes(StandardCharsets.US_ASCII);
        byte[] want = "1\n2\n3\n".getBytes(StandardCharsets.US_ASCII);
        String allow = "set=t\n" + Bin.hex(Bin.sha256(want)) + " etc/p.xml /vendor/p.xml from=" + Bin.hex(Bin.sha256(a)) + ":3d from="
                + Bin.hex(Bin.sha256(b)) + ":3d;5,6d\n";
        for (byte[][] c : new byte[][][] {{a, "derived from " .getBytes()}, {b, null}, {"1\n2\n3\nq\n".getBytes(StandardCharsets.US_ASCII), null}}) {
            File v = new File(d, "v" + Arrays.hashCode(c[0]));
            new File(v, "vendor").mkdirs();
            Files.write(new File(v, "vendor/p.xml").toPath(), c[0]);
            Blobs.StockView sv = p -> new File(v, p);
            boolean other = c[0] != a && c[0] != b;
            try {
                Blobs.Collected col = Blobs.collect(Blobs.parse(allow), sv, null, "");
                assertWithMessage("an unknown original was accepted").that(other).isFalse();
                assertWithMessage("derived bytes").that(Arrays.equals(col.data.get(0), want)).isTrue();
                assertWithMessage("source " + col.sources).that(col.sources.get(0).contains("derived from " + Bin.hex(Bin.sha256(c[0])).substring(0, 8))).isTrue();
            } catch (IOException e) {
                assertWithMessage("a listed original refused: " + e).that(other).isTrue();
            }
        }
    }

    /** alt= copies (X50 v1.2.54 eye pair): only on exactly that firmware, never mixed with base copies */
    @Test
    void anotherCopyCountsOnlyOnItsFirmware() throws Exception {
        File d = dir();
        byte[] nb = "nui base\n".getBytes(StandardCharsets.US_ASCII), na = "nui v1.2.54\n".getBytes(StandardCharsets.US_ASCII);
        byte[] lb = "lib base\n".getBytes(StandardCharsets.US_ASCII), la = "lib v1.2.54\n".getBytes(StandardCharsets.US_ASCII);
        byte[] cx = "codec\n".getBytes(StandardCharsets.US_ASCII);
        String allow = "set=t\n" + Bin.hex(Bin.sha256(cx)) + " lib/c.so /system/lib/c.so\n"
                + Bin.hex(Bin.sha256(nb)) + " bin/nativeui /system/bin/nativeui label=nativeui_main_exec mode=0755 need=eye alt=v1.2.54:"
                + Bin.hex(Bin.sha256(na)) + "\n"
                + Bin.hex(Bin.sha256(lb)) + " lib64/g.so /system/lib64/g.so need=eye alt=v1.2.54:" + Bin.hex(Bin.sha256(la)) + "\n";
        Blobs.Allow al = Blobs.parse(allow);
        // {nativeui, library, firmware, accepted?}
        Object[][] cases = {
                {nb, lb, "v1.2.64", true}, {nb, lb, "v1.2.54", true}, {nb, lb, "", true},
                {na, la, "v1.2.54", true}, {na, la, "1.2.54", true}, {na, la, "V1.2.54 ", true},
                {na, la, "v1.2.64", false}, {na, la, "", false}, {na, la, "v1.2.5", false}, {na, la, "v1.2.540", false},
                {na, lb, "v1.2.54", false}, {nb, la, "v1.2.54", false}};
        int n = 0;
        for (Object[] c : cases) {
            File v = new File(d, "v" + (n++));
            new File(v, "system/bin").mkdirs(); new File(v, "system/lib").mkdirs(); new File(v, "system/lib64").mkdirs();
            Files.write(new File(v, "system/lib/c.so").toPath(), cx);
            Files.write(new File(v, "system/bin/nativeui").toPath(), (byte[]) c[0]);
            Files.write(new File(v, "system/lib64/g.so").toPath(), (byte[]) c[1]);
            Blobs.StockView sv = q -> new File(v, q);
            try {
                Blobs.Collected col = Blobs.collect(al, sv, null, (String) c[2]);
                assertWithMessage("accepted on " + c[2] + ": " + col.sources).that((Boolean) c[3]).isTrue();
                assertWithMessage("bytes").that(Arrays.equals(col.data.get(1), (byte[]) c[0]) && Arrays.equals(col.data.get(2), (byte[]) c[1])).isTrue();
                assertWithMessage("manifest names the copy taken").that(new String(Blobs.manifest(col), StandardCharsets.US_ASCII).contains("bin/nativeui " + Bin.hex(Bin.sha256((byte[]) c[0])))).isTrue();
            } catch (IOException e) {
                assertWithMessage("refused on " + c[2] + ": " + e.getMessage()).that((Boolean) c[3]).isFalse();
            }
        }
        // the source slot's own lumen_blobs partition: the same rule
        Map<String, byte[]> part = new HashMap<>();
        part.put("lib/c.so", cx); part.put("bin/nativeui", na); part.put("lib64/g.so", la);
        File empty = new File(d, "empty"); empty.mkdirs();
        Blobs.collect(al, q -> new File(empty, q), part, "v1.2.54");
        try { Blobs.collect(al, q -> new File(empty, q), part, "v1.2.64"); throw new AssertionError("partition alt on v1.2.64"); }
        catch (IOException ok) { }
        for (String bad : new String[] {"alt=1.2.54:" + "1".repeat(64), "alt=v1.2.54:" + "1".repeat(63), "alt=v1.2.54",
                "alt=v1.2.54:" + "1".repeat(64) + " alt=v1.2.54:" + "2".repeat(64), "alt=v1.2.54:" + "0".repeat(64)}) {
            try { Blobs.parse("set=x\n" + "0".repeat(64) + " a /system/a " + bad + "\n"); throw new AssertionError("accepted " + bad); }
            catch (IOException ok) { }
        }
    }

    /** the TITAN v1.3.38 FULL OTA: its eleven blobs sources pass the image's allow-list on v1.3.38, the eye pair only there */
    @Test
    void theFilesOfTheTitanStock() throws Exception {
        File gsi = new File(System.getProperty("lumen.root"));
        byte[] img = Files.readAllBytes(new File(gsi, "vendors/xgimi/lines/x50/image/x50_blobs_allow.txt").toPath());
        Blobs.Allow a = Blobs.parse(new String(img, StandardCharsets.UTF_8));
        assertWithMessage("set of the row").that(a.set).isEqualTo(Scenario.X50_SET);
        for (String m : new String[] {"H0061", "H0062", "H0063"})
            assertWithMessage(m).that(Revisions.lookup(Profile.of(m).id, m, "1.3.38").blobsSet).isEqualTo(a.set);
        // sha256 of each stock source in XGIMI_HORSEPOPULAR_XR03EOS_FULL_V1.3.38.zip (the official FULL package)
        String[][] ota = {
                {"/system_ext/lib/libc2plugin_store.so", "4d848dec4b480ed37690095d67702466bb1d17e924c6af42fa7e2c50e784b0ea"},
                {"/system_ext/lib64/libc2plugin_store.so", "4f6d375fb4d7c0aae92ccd901ca01e9a0a8c368c145c1c45a666a8a1c0f66d5c"},
                {"/system_ext/lib/vendor.mediatek.hardware.c2.info@1.0.so", "e8eb86b04fa79f33739df5a417381be8125938b7692ba29270b20c1790fbeaaa"},
                {"/system_ext/lib64/vendor.mediatek.hardware.c2.info@1.0.so", "f1e325c8955b1af57dafadc77bdd09efc9f8b3cd0119b1846d606abc34385c65"},
                {"/system/lib/libcodec2_soft_common.so", "66e9a1676bcaa8a7dddb724eab3e5d9f4b474ea857bf09eca1ea2e2372953b83"},
                {"/system/lib64/libcodec2_soft_common.so", "21dffeba0d3fae032d53b607d838141d58aea2e826a0a44e803d9ae73e260645"},
                {"/apex/com.android.vndk.v34/lib/libstagefright_foundation.so", "d6cd92ce457c6594866bca064cce52ae69d16f89e1e7379f2d1f7db229601727"},
                {"/apex/com.android.vndk.v34/lib64/libstagefright_foundation.so", "8e36f8eafb74db1f6b4db15bec3adad99a9811f14e9ce3bcd9f0e357c8d5a65c"},
                {"/vendor/etc/audio_policy_configuration.xml", "19b9d27d55ddef1408094b2ea7d09d0b73462aac992ed42ce89512797f312cbe"},
                {"/system/bin/nativeui", "3fc2bf2dfd0658fd236256af1330e08dbdf111497b6e5b5ac95b465d2f7ad7ea"},
                {"/system/lib64/xgimi.hardware.gmpf-V1-ndk.so", "e033e75aefa2bec21cc6e7a6c93ea45715f6b74450ccd934044c02b020b581f0"}};
        assertWithMessage("one OTA source per allow-list line").that(a.lines.size()).isEqualTo(ota.length);
        for (String[] o : ota) {
            Blobs.Line l = null;
            for (Blobs.Line x : a.lines) if (x.src.equals(o[0])) l = x;
            assertWithMessage("no allow-list line for " + o[0]).that(l).isNotNull();
            assertWithMessage(o[0] + ": the TITAN v1.3.38 copy is refused").that(Blobs.accepts(l, o[1], "v1.3.38") || l.froms.containsKey(o[1])).isTrue();
            if (l.eye) assertWithMessage(o[0] + ": eye file taken only as the v1.3.38 alt= copy").that(!Blobs.accepts(l, o[1], "v1.2.64") && Blobs.altOf(l, o[1], "v1.3.38")).isTrue();
        }
    }

}
