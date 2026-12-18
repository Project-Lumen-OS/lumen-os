// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;

/**
 * Small entry points for the shell side of the host tests (test/run.sh):
 *   Cli plan HEAD SIZE              flasherlib's shape (system fresh, every other _a shared): "<sha> <start>"
 *   Cli blobsimg ALLOW FILES OUT [SIZE]  the lumen_blobs partition (default 4 MiB) from FILES/<path> of every line
 *   Cli hbinstall OUT               the fake HB of Scenario installed by the engine (check + install); OUT gets what
 *                                   lumen_ota.sh stock_record reads on the installed slot b: super.img (up to the end
 *                                   of the metadata area or of system_a's first 4096 bytes), lumen_blobs_b.img (through
 *                                   the new slot-b table), vbmeta_a.img; prints the stock record
 */
public final class Cli {
    public static void main(String[] a) throws Exception {
        switch (a[0]) {
            case "gappsimg": {   // Cli gappsimg ALLOW ZIP OUT: the Google services add-on image (GoogleTests.cli)
                GoogleTests.cli(a[1], a[2], a[3]);
                break;
            }
            case "plan": {
                byte[] head = Files.readAllBytes(new File(a[1]).toPath());
                Lp.Metadata src = Lp.readSlot(head, 0, false);
                Lp.Spec sp = new Lp.Spec();
                sp.fresh.put("system", Long.parseLong(a[2]));
                for (Lp.Partition p : src.parts)
                    if (p.name.endsWith("_a") && !p.name.equals("system_a")) sp.share.add(p.name.substring(0, p.name.length() - 2));
                Lp.Plan pl = Lp.planInactive(head, sp);
                System.out.println(pl.newTableSha256 + " " + pl.placed.get("system_b").startSector);
                break;
            }
            case "blobsimg": {
                Blobs.Allow al = Blobs.parse(new String(Files.readAllBytes(new File(a[1]).toPath()), StandardCharsets.UTF_8));
                File files = new File(a[2]);
                Blobs.Collected c = Blobs.collect(al, path -> {
                    for (Blobs.Line l : al.lines) if (l.src.equals(path)) return new File(files, l.rel);
                    return null;
                });
                Files.write(new File(a[3]).toPath(), Blobs.image(c, a.length > 4 ? Integer.parseInt(a[4]) : 4 << 20));
                break;
            }
            case "z9xinstall": {   // Cli z9xinstall OUT: the fake Z9X installed with Google yes (Z9xTests.cli)
                Z9xTests.cli(a[1]);
                break;
            }
            case "hbinstall": {
                File out = new File(a[1]);
                File root = new File(out, "scenario");
                if (!root.mkdirs() && !root.isDirectory()) throw new IOException("cannot make " + root);
                Scenario s = new Scenario(root);
                PrintStream q = new PrintStream(new ByteArrayOutputStream());
                if (RootMain.run(s.d, "check", null, q) != 0) throw new IllegalStateException("check failed: " + s.d.log);
                String id = s.d.prop("sys.lumen.dsu.plan");
                s.d.props.put(Engine.FW_CONSENT, id);   // the user allowed the copy of the XGIMI files
                if (RootMain.run(s.d, "install", id, q) != 0) throw new IllegalStateException("install failed: " + s.d.log);
                byte[] sup = s.superBytes();
                Lp.Partition bl = Lp.readSlot(sup, 1, false).find("lumen_blobs_b");
                Lp.Partition sa = Lp.readSlot(sup, 0, false).find("system_a");
                ByteArrayOutputStream img = new ByteArrayOutputStream();
                for (Lp.Extent e : bl.extents) img.write(sup, (int) (e.targetData * 512), (int) (e.numSectors * 512));
                long end = Math.max(Lp.metadataAreaBytes(Lp.geometry(sup)), sa.extents.get(0).targetData * 512 + 4096);
                Files.write(new File(out, "super.img").toPath(), Arrays.copyOf(sup, (int) end));
                Files.write(new File(out, "lumen_blobs_b.img").toPath(), img.toByteArray());
                Files.copy(s.d.f(s.d.byName("vbmeta_a")).toPath(), new File(out, "vbmeta_a.img").toPath());
                String m = new String(img.toByteArray(), StandardCharsets.ISO_8859_1);
                int i = m.indexOf("stock_slot=");
                System.out.print(i < 0 ? "no record\n" : m.substring(i, m.indexOf("\n", m.indexOf("stock_table=", i)) + 1));
                break;
            }
            default:
                throw new IllegalArgumentException(a[0]);
        }
    }
}
