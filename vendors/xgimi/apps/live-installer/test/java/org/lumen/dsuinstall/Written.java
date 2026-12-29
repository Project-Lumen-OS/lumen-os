// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Arrays;

import org.lumen.areas.Lp;

/** What the installer writes, for the scripts of the images that read it: their tests are in release/ota/image/test. */
public final class Written {
    private Written() {}

    /** The partition of so many bytes with the files that the owner's stock has, each of them here at its path of the list below files. */
    public static byte[] ownFiles(String list, File files, int bytes) throws Exception {
        Blobs.Allow allow = Blobs.parse(list);
        return Blobs.image(Blobs.collect(allow, path -> allow.lines.stream().filter(l -> l.src.equals(path)).map(l -> new File(files, l.rel)).findFirst().orElse(null), null, ""), bytes);
    }

    /** The image of Google services out of the zip that the list names first, in out. */
    public static void google(String list, File zip, File out) throws Exception {
        Google.Zip known = Google.parseAllow(list).get(0);
        String bad = Google.checkZip(zip, known);
        if (bad != null) throw new IOException(bad);
        GoogleKit.build(Erofs.layout(Google.items(known)), zip, out);
    }

    /**
     * An installation on the made-up projector of a model, as the new system finds it on its first start: super.img up to the end of the tables and of the first block of the stock
     * system, lumen_blobs_b.img, vbmeta_a.img and the list allow.txt, in out.
     */
    public static synchronized void installation(String model, File out) throws Exception {
        System.setProperty("installer.recorded", System.getProperty("lumen.tree") + "/vendors/xgimi/apps/live-installer/test/recorded");
        Installs.folder = out;
        Scenario s = Installs.scenario(model, false);
        Installs.install(s);
        byte[] sup = s.superBytes();
        Lp.Partition blobs = Lp.readSlot(sup, 1, false).find("lumen_blobs_b"), stock = Lp.readSlot(sup, 0, false).find("system_a");
        long end = Math.max(Lp.metadataAreaBytes(Lp.geometry(sup)), stock.extents.get(0).targetData * 512 + 4096);
        Files.write(new File(out, "super.img").toPath(), Arrays.copyOf(sup, (int) end));
        Files.write(new File(out, "lumen_blobs_b.img").toPath(), Installs.viaTable(sup, blobs, (int) blobs.bytes()));
        Files.write(new File(out, "vbmeta_a.img").toPath(), s.read("vbmeta_a"));
        Files.write(new File(out, "allow.txt").toPath(), s.d.readFile(s.allowPath()));
    }
}
