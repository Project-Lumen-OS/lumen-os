// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;

import org.lumen.areas.Bin;
import org.lumen.areas.Lp;
import org.lumen.areas.Sectors;
import org.lumen.areas.SpareFile;
import org.lumen.areas.SpareTable;

/**
 * The part of a {@link Plan} for a projector with one half ({@link Profile#spare}): Lumen OS goes into a file on a partition that the stock hardly
 * uses, and both copies of the one table that starts get this file as the partition {@code system}. Nothing of the stock in super is written, and the
 * other table keeps the stock's. {@link SpareCheck} fills it. Where the file lies is known only once it is written: {@link #image} says it then, and
 * before that {@link WriteGuard} lets nobody near the table or the data.
 */
final class Spare {
    /** the table that starts on a projector without slots */
    static final int TABLE = SpareTable.STARTS;
    /** Android formats the data anew when they begin with this many zeros (fs_mgr, a partition with "formattable") */
    static final int DATA_HEAD = 4096;
    static final String DATA = "userdata";

    /** the partition, where the trial has it mounted, and its size */
    final String partition, mount;
    final long partitionBytes;
    /** both copies of {@link #TABLE}, and the room of each */
    final long[] copies;
    final int maxSize;
    final String tableSha;
    /** the pieces of the partition that hold the image, and the new table, null until {@link #image} */
    private List<Sectors> places;
    private byte[] blob;

    Spare(byte[] head, String partition, String mount, long partitionBytes) throws Lp.LpException {
        this.partition = partition; this.mount = mount; this.partitionBytes = partitionBytes;
        Lp.Geometry g = Lp.geometry(head);
        copies = Lp.slotOffsets(g, TABLE);
        maxSize = g.maxSize;
        tableSha = Lp.readSlot(head, TABLE, false).sha256;
    }

    String path() { return mount + SpareFile.IMAGE; }

    /** the image lies there: from now on the new table can be written */
    void image(byte[] head, List<Sectors> at, long bytes) throws Lp.LpException {
        byte[] made = SpareTable.of(head, partition, partitionBytes, at, bytes);
        if (made.length > maxSize) throw new Lp.LpException("new table " + made.length + " bytes > metadata_max_size");
        places = List.copyOf(at);
        blob = made;
    }

    boolean isPlaced() { return blob != null; }

    List<Sectors> places() { return places; }

    byte[] blob() { return blob; }

    /** null when this write is in the plan, else why not */
    String why(String name, long off, long len) {
        if (name.equals("misc")) return WriteGuard.whyStatistics(off, len);
        if (!name.equals("super") && !name.equals(DATA)) return name + " is not in the plan";
        if (!isPlaced()) return name + ": the image does not lie on " + partition + " yet";
        if (name.equals(DATA)) return off == 0 && len == DATA_HEAD ? null : name + ": only its first " + DATA_HEAD + " bytes";
        if (len > maxSize) return "super: " + len + " bytes > one metadata copy";
        return Arrays.stream(copies).anyMatch(c -> c == off) ? null : "super: only the two copies of the table that starts";
    }

    /** what the id of the plan says of it */
    String id(Plan p) {
        String all = "v1\nmodel=" + p.model + "\nserial=" + p.serial + "\nspare=" + partition + ':' + partitionBytes + ':' + path() + "\ntable=" + tableSha
                + "\nsource=" + p.sourcePath + ':' + p.sourceBytes + ':' + (p.hashtree == null ? "-" : Bin.hex(p.hashtree.rootDigest)) + '\n';
        return Bin.hex(Bin.sha256(all.getBytes(StandardCharsets.UTF_8)));
    }
}
