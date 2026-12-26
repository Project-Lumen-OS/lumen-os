// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;

/**
 * What the installer writes, as files for the programs of the image and for erofs-utils (test/readers.sh):
 *   gapps ALLOW ZIP OUT       the image of Google services, "sha256 bytes inodes"
 *   blobs ALLOW FILES OUT N   the partition of N bytes with the files of the stock, each from FILES/its path
 *   install MODEL OUT         an install on the made-up projector: super.img up to the end of the tables and of the first block of the stock
 *                             system, lumen_blobs_b.img, vbmeta_a.img and allow.txt, as the new system finds them on its first start
 */
public final class Cli {
    private Cli() {}

    public static void main(String[] a) throws Exception {
        switch (a[0]) {
            case "gapps": {
                Google.Zip z = Google.parseAllow(text(a[1])).get(0);
                String bad = Google.checkZip(new File(a[2]), z);
                if (bad != null) throw new IOException(bad);
                Erofs.Layout l = Erofs.layout(Google.items(z));
                System.out.println(GoogleKit.build(l, new File(a[2]), new File(a[3])) + " " + l.bytes() + " " + l.inodes());
                break;
            }
            case "blobs": {
                Blobs.Allow allow = Blobs.parse(text(a[1]));
                Blobs.Collected c = Blobs.collect(allow, path -> {
                    for (Blobs.Line l : allow.lines) if (l.src.equals(path)) return new File(a[2], l.rel);
                    return null;
                });
                Files.write(new File(a[3]).toPath(), Blobs.image(c, Integer.parseInt(a[4])));
                break;
            }
            case "install": {
                File out = new File(a[2]);
                Installs.folder = out;
                Scenario s = Installs.scenario(a[1], false);
                Installs.install(s);
                byte[] sup = s.superBytes();
                Lp.Partition blobs = Lp.readSlot(sup, 1, false).find("lumen_blobs_b"), stock = Lp.readSlot(sup, 0, false).find("system_a");
                long end = Math.max(Lp.metadataAreaBytes(Lp.geometry(sup)), stock.extents.get(0).targetData * 512 + 4096);
                Files.write(new File(out, "super.img").toPath(), Arrays.copyOf(sup, (int) end));
                Files.write(new File(out, "lumen_blobs_b.img").toPath(), Installs.viaTable(sup, blobs, (int) blobs.bytes()));
                Files.write(new File(out, "vbmeta_a.img").toPath(), s.read("vbmeta_a"));
                Files.write(new File(out, "allow.txt").toPath(), s.d.readFile(s.allowPath()));
                break;
            }
            default:
                throw new IllegalArgumentException(a[0]);
        }
    }

    private static String text(String file) throws IOException { return new String(Files.readAllBytes(new File(file).toPath()), StandardCharsets.UTF_8); }
}
