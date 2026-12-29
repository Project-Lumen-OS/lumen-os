// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import static com.google.common.truth.Truth.assertWithMessage;
import static org.lumen.dsuinstall.Installs.checkOk;
import static org.lumen.dsuinstall.Installs.dir;
import static org.lumen.dsuinstall.Installs.failing;
import static org.lumen.dsuinstall.Installs.plan;
import static org.lumen.dsuinstall.Installs.scenario;
import static org.lumen.dsuinstall.Installs.z9x;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.lumen.areas.Bin;

/** The library that the stock keeps inside of an APEX: its ext4 payload is read without a mount, for the mount did not work in the trial of a Z9X. */
@ExtendWith(FreshFolder.class)
final class StockApexTest {
    static final Random RND = new Random(34);

    static byte[] rnd(int n) { byte[] b = new byte[n]; RND.nextBytes(b); return b; }

    static void write(File f, byte[] b) throws IOException {
        f.getParentFile().mkdirs();
        Files.write(f.toPath(), b);
    }

    static void link(File f, String target) throws IOException {
        f.getParentFile().mkdirs();
        Files.createSymbolicLink(f.toPath(), new File(target).toPath());
    }

    static Check blobsCheck(Plan p) {
        for (Check c : p.checks) if (c.id.equals("blobs")) return c;
        return null;
    }

    static boolean logHas(Scenario s, String part) {
        for (String l : s.d.log) if (l.contains(part)) return true;
        return false;
    }

    static boolean eventHas(Scenario s, String part) {
        for (String e : s.d.events) if (e.contains(part)) return true;
        return false;
    }


    /**
     * The allow-list of an image on the fake of its projector, with made-up bytes: every source where that stock keeps it, the libraries of
     * the Z9X and the X50 inside the ext4 payload of an APEX file, those of the HB in a flattened folder, the others in the stock system,
     * system_ext, product and the running stock vendor. Another kind of path in a list fails here, for the installer has no rule for it.
     */
    private static void everySource(String model, String list) throws Exception {
        Scenario s = scenario(model, false);
        boolean flat = model.equals("hb");
        File sys = new File(s.root, "stock/system"), apex = dir();
        List<String> lines = Files.readAllLines(new File(System.getProperty("lumen.root"), list).toPath());
        StringBuilder out = new StringBuilder();
        int n = 0, inApex = 0;
        for (String line : lines) {
            if (line.isBlank() || line.startsWith("#")) continue;
            if (line.startsWith("set=")) { out.append(line).append('\n'); continue; }
            n++;
            String[] f = line.trim().split("\\s+");
            byte[] content = ("fixture " + line).getBytes(StandardCharsets.US_ASCII), placed = content;
            StringBuilder options = new StringBuilder();
            for (String o : Arrays.asList(f).subList(3, f.length)) {
                if (o.startsWith("from=")) {
                    String sed = o.substring(o.indexOf(':') + 1);
                    byte[] original = ("another stock " + sed).getBytes(StandardCharsets.US_ASCII);
                    if (placed == content) {
                        StringBuilder b = new StringBuilder();
                        for (int k = 1; k <= 800; k++) b.append("<line ").append(k).append("/>\n");
                        original = placed = b.toString().getBytes(StandardCharsets.US_ASCII);
                        content = Blobs.deleteLines(placed, sed);
                    }
                    o = "from=" + Bin.hex(Bin.sha256(original)) + ":" + sed;
                }
                options.append(' ').append(o);
            }
            String src = f[2], vndk = "/apex/" + s.vndkName + "/";
            if (src.startsWith(vndk)) {
                inApex++;
                write(new File(flat ? new File(sys, "system/apex/com.android.vndk.current") : apex, src.substring(vndk.length())), placed);
            } else if (src.startsWith("/vendor/")) write(new File(s.vendorDir, src.substring(8)), placed);
            else if (src.startsWith("/system_ext/") || src.startsWith("/product/")) write(new File(s.root, "stock" + src), placed);
            else if (src.startsWith("/system/")) write(new File(sys, src), placed);
            else throw new AssertionError(model + ": no rule for " + src);
            out.append(Bin.hex(Bin.sha256(content))).append(' ').append(f[1]).append(' ').append(src).append(options).append('\n');
        }
        assertWithMessage(model + ": libraries in an APEX").that(inApex).isGreaterThan(0);
        if (!flat) s.stockApexPayload(ApexPayload.apexPayload(apex));
        s.put(s.allowPath(), out.toString().getBytes(StandardCharsets.US_ASCII));
        Plan p = plan(s);
        assertWithMessage(model).that(failing(p)).isNull();
        assertWithMessage(model).that(p.blobs.rels).hasSize(n);
        assertWithMessage(model).that(logHas(s, flat ? "the flattened" : "ext4 payload read in-process")).isTrue();
        assertWithMessage(model).that(eventHas(s, "mount-image")).isFalse();
    }

    /** Z9X check reads the stock VNDK APEX in-process (ext4 payload), no loop mount */
    @Test
    void theApexOfTheStockNeedsNoMount() throws Exception {
        Scenario s = z9x();
        checkOk(s);
        assertWithMessage("no loop mount: " + s.d.events).that(eventHas(s, "mount-image")).isFalse();
        assertWithMessage("log names the in-process read").that(logHas(s, "ext4 payload read in-process")).isTrue();
        Plan p = plan(s);
        int i = p.blobs.rels.indexOf("etc/xgimi/libstagefright_foundation.so");
        assertWithMessage("collected").that(i >= 0).isTrue();
        assertWithMessage("source").that(p.blobs.sources.get(i)).isEqualTo("/apex/com.android.vndk.v34/lib/libstagefright_foundation.so");
    }

    /** a payload that is not ext4 (erofs) still goes through the read-only loop mount */
    @Test
    void anotherKindOfPayloadIsMounted() throws Exception {
        Scenario s = z9x();
        byte[] pl = rnd(64 * 1024);
        s.stockApexPayload(pl);
        s.d.payloadDirs.put(Bin.hex(Bin.sha256(pl)), s.stockApexDir.getPath());
        checkOk(s);
        assertWithMessage("loop mount used: " + s.d.events).that(eventHas(s, "mount-image apex_com.android.vndk.v34")).isTrue();
    }

    /** an unreadable stock APEX: the blobs line says why (not only 'not found') */
    @Test
    void aDamagedApexSaysWhy() throws Exception {
        Scenario s = z9x();
        byte[] pl = ApexPayload.apexPayload(s.stockApexDir).clone();
        Bin.put32le(pl, 1024 + 4, 0x7ffffff0L);   // blocks_count far beyond the payload
        s.stockApexPayload(pl);
        String f = failing(plan(s));
        assertWithMessage("blobs fails: " + f).that(f != null && f.startsWith("blobs:")).isTrue();
        assertWithMessage("reason: " + f).that(f.contains("/apex/com.android.vndk.v34/lib/libstagefright_foundation.so") && f.contains("cannot be read") && f.contains("do not fit")).isTrue();
    }

    /** no stock VNDK APEX, or the file missing in it: the blobs line says which */
    @Test
    void aMissingApexSaysWhich() throws Exception {
        Scenario s = z9x();
        s.deleteStockVndk();
        String f = failing(plan(s));
        assertWithMessage("no APEX: " + f).that(f != null && f.contains("no stock APEX named com.android.vndk.v34")).isTrue();
        Scenario s2 = z9x();
        File t2 = dir();
        write(new File(t2, "lib/other.so"), rnd(100));
        s2.stockApexPayload(ApexPayload.apexPayload(t2));
        String f2 = failing(plan(s2));
        assertWithMessage("missing file: " + f2).that(f2 != null && f2.contains("has no lib/libstagefright_foundation.so")).isTrue();
    }

    /** links in the stock APEX: relative stays in the APEX, absolute is a stock path (never the running system) */
    @Test
    void linksInsideAnApex() throws Exception {
        for (boolean abs : new boolean[] {false, true}) {
            Scenario s = z9x();
            byte[] foundation = Files.readAllBytes(new File(s.stockApexDir, "lib/libstagefright_foundation.so").toPath());
            File t2 = dir();
            if (abs) {
                link(new File(t2, "lib/libstagefright_foundation.so"), "/system_ext/lib/foundation_stock.so");
                write(new File(s.root, "stock/system_ext/lib/foundation_stock.so"), foundation);
                write(new File(s.root, "running/system_ext/lib/foundation_stock.so"), "GSI copy".getBytes(StandardCharsets.US_ASCII));
                write(new File(t2, "lib/keep"), new byte[1]);
            } else {
                write(new File(t2, "lib64/real.so"), foundation);
                link(new File(t2, "lib/libstagefright_foundation.so"), "../lib64/real.so");
            }
            s.stockApexPayload(ApexPayload.apexPayload(t2));
            Plan p = plan(s);
            Check b = blobsCheck(p);
            assertWithMessage((abs ? "absolute" : "relative") + " link: " + failing(p)).that(b != null && b.level == Check.OK).isTrue();
        }
    }

    /** every source of the real allow-lists resolves the way that stock keeps it (Z9X, X50, HB) */
    @Test
    void everySourceOfTheListsIsFound() throws Exception {
        everySource("z9x", "release/ota/image/blobs_allow.txt");
        everySource("x50", "vendors/xgimi/lines/x50/image/x50_blobs_allow.txt");
        everySource("hb", "vendors/xgimi/lines/hb/image/blobs_allow.txt");
    }
}
