// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.module.hdr;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * assets/lumen_kmod/kmod.rows of this vendor module against the Store module's code that asks Lumen Core for it
 * (apps/modules/lumen-hdr KmodLoader): every row is the kernel module KmodLoader names, its file is in the assets with
 * the row's sha256, it declares exactly the parameters KmodLoader sets, in the same order with enable last (Core sets
 * them after a load in the row's order: a curve's settings before it is switched on), and it takes the hub's stage
 * pq.tmo_lut with API major 1. The file's insmod checks against the stock kernels are the gate record's
 * (tools/kt/kt kmod gate).
 */
public final class KmodRowsTest {
    private static int pass, fail;

    private static void check(String name, boolean ok) {
        if (ok) pass++;
        else fail++;
        System.out.println((ok ? "ok   " : "FAIL ") + name);
    }

    public static void main(String[] args) throws Exception {
        File assets = new File(args[0]);
        File rows = new File(assets, "lumen_kmod/kmod.rows");
        List<String> want = new ArrayList<>(KmodLoader.params("200").keySet());
        check("KmodLoader sets enable last", want.get(want.size() - 1).equals("enable"));
        check("both levels set the same parameters", want.equals(new ArrayList<>(KmodLoader.params("340").keySet())));
        int n = 0;
        for (String raw : new String(Files.readAllBytes(rows.toPath()), StandardCharsets.UTF_8).split("\n")) {
            String l = raw.replaceAll("#.*", "").trim();
            if (l.isEmpty()) continue;
            n++;
            String[] w = l.split("[ \t]+");
            check("row " + n + ": a ko row of " + KmodLoader.NAME, w.length >= 5 && w[0].equals("ko")
                    && w[1].equals(KmodLoader.NAME));
            File f = new File(assets, w[3]);
            check("row " + n + ": " + w[3] + " present with the row's sha256", f.isFile() && sha256(f).equals(w[4]));
            List<String> opts = Arrays.asList(w).subList(5, w.length);
            check("row " + n + ": hub API 1", opts.contains("api=1"));
            check("row " + n + ": the hub stage pq.tmo_lut", opts.contains("stage=pq.tmo_lut:100"));
            String params = "";
            for (String o : opts) if (o.startsWith("params=")) params = o.substring(7);
            check("row " + n + ": the parameters KmodLoader sets, in its order", Arrays.asList(params.split(",")).equals(want));
        }
        check("kmod.rows has a row (k192)", n > 0);
        System.out.println("KmodRowsTest: " + pass + " ok, " + fail + " failed");
        System.exit(fail == 0 ? 0 : 1);
    }

    static String sha256(File f) throws Exception {
        StringBuilder sb = new StringBuilder();
        for (byte x : MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(f.toPath()))) {
            sb.append(String.format("%02x", x));
        }
        return sb.toString();
    }
}
