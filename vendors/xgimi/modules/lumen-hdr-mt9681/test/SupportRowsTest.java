// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.module.hdr;

import java.io.File;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;

/**
 * The MT9681 table of Lumen HDR (assets/lumen_hdr/support.rows) read by the Store module's parser (Support.java):
 * real readings of an X50 Ultra on stock v1.3.38 under Lumen OS (the probe's output on the unit the kernel module ran
 * live on) match its row, the other models of that stock package do, the TITAN overseas v1.3.44 does (the same set:
 * kernel/prebuilt/README.md), other models, kernels and driver builds do not,
 * and every row's kernel module file is here with the row's sha256.
 */
public final class SupportRowsTest {
    private static int pass, fail;

    private static void check(String name, boolean ok) {
        if (ok) {
            pass++;
            System.out.println("ok   " + name);
        } else {
            fail++;
            System.out.println("FAIL " + name);
        }
    }

    static final String X50 = "model=G0111\nlumen=1.0.10-beta27\nkrel=5.15.192-android14-11-gc245c06d4331-dirty\nmdis=0\n"
            + "drv_kdrv_xc=7c9d72baa62ce2acd1606a8ae458d2575ca8de61a7a947fddd9b395fbbc41ca4\n"
            + "drv_utpa2k=5ce28a2bade2cca16e72c296a8809ccb9b1253d5a5e2cd523f327eafe52f9833\n"
            + "drv_mik=89c8d9238f38e044de37e100bec7861bcbfdd571c037bdc36299c14e7e41eddc\nuid=2000\nloaded=0\n";

    static String sha256(File f) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        try (InputStream in = Files.newInputStream(f.toPath())) {
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
        }
        StringBuilder sb = new StringBuilder();
        for (byte x : md.digest()) sb.append(String.format("%02x", x));
        return sb.toString();
    }

    public static void main(String[] args) throws Exception {
        File dir = new File(args[0]);
        Support.Table t = Support.load(new String(Files.readAllBytes(new File(dir, Support.TABLE).toPath()),
                StandardCharsets.UTF_8));
        check("the model code comes from the vendor's property", t.modelProp.equals("ro.boot.xgimi.modelname")
                && t.probe.contains("getprop ro.boot.xgimi.modelname"));
        Support.Match m = Support.match(t, Support.parse(X50));
        check("X50 Ultra on v1.3.38: supported, the 5.15.192 kernel module", m.verdict == Support.Verdict.OK
                && m.row.asset.equals("lumen_hdr_k5.15.192.ko"));
        for (String code : new String[]{"G0100", "H0061", "H0062", "H0063"}) {
            check(code + " (same stock package): supported",
                    Support.match(t, Support.parse(X50.replace("G0111", code))).verdict == Support.Verdict.OK);
        }
        for (String code : new String[]{"G0082", "G0155", "G0170", "G0130", "G0058", "KD11CN"}) {
            check(code + ": other model", Support.match(t, Support.parse(X50.replace("G0111", code))).verdict
                    == Support.Verdict.MODEL);
        }
        // a TITAN Noir Max under Lumen OS on the stock v1.3.44 vendor (the uname of report LR-MXYJYJ, the driver modules
        // of the v1.3.44 FULL OTA)
        String stock1344 = "model=H0063\nlumen=\nkrel=5.15.192-android14-11-gc245c06d4331-dirty\nmdis=0\n"
                + "drv_kdrv_xc=7c9d72baa62ce2acd1606a8ae458d2575ca8de61a7a947fddd9b395fbbc41ca4\n"
                + "drv_utpa2k=5ce28a2bade2cca16e72c296a8809ccb9b1253d5a5e2cd523f327eafe52f9833\n"
                + "drv_mik=89c8d9238f38e044de37e100bec7861bcbfdd571c037bdc36299c14e7e41eddc\nuid=2000\nloaded=0\n";
        Support.Match m1344 = Support.match(t, Support.parse(stock1344));
        check("TITAN Noir Max on v1.3.44: the v1.3.38 row (same kernel release and driver modules)",
                m1344.verdict == Support.Verdict.OK && m1344.row == m.row && t.rows.length == 1);
        check("X50 on another kernel build: kernel", Support.match(t, Support.parse(X50.replace("gc245c06d4331",
                "g0000000000"))).verdict == Support.Verdict.KERNEL);
        check("X50 on other display drivers: driver", Support.match(t, Support.parse(X50.replace("5ce28a2b",
                "00000000"))).verdict == Support.Verdict.DRIVER);
        check("kernel module pinned to the live-proven build", t.rows[0].assetSha.equals(
                "b7d62849d4d635c7257778acc8357b8ba6bf37b7c3dde2a58a3385289eef2a22"));
        for (Support.Row r : t.rows) {
            File ko = new File(dir, r.asset);
            check("row " + r.id + ": its kernel module is here with the row's sha256", ko.isFile()
                    && sha256(ko).equals(r.assetSha));
        }
        check("the guard is here", new File(dir, GUARD).isFile());
        System.out.println("SupportRowsTest: " + pass + " ok, " + fail + " failed");
        System.exit(fail == 0 ? 0 : 1);
    }

    /** The guard's file name (LegacyRootLoader.GUARD; LegacyRootLoader is not compiled here). */
    static final String GUARD = "lumen_hdr_guard.sh";
}
