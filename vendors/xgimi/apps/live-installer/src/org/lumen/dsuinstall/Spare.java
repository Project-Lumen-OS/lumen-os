// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;

import org.lumen.areas.AreaNote;
import org.lumen.areas.Bin;
import org.lumen.areas.Lp;
import org.lumen.areas.Sectors;
import org.lumen.areas.SpareFile;
import org.lumen.areas.SpareTable;

/**
 * The part of a {@link Plan} for a projector with one half ({@link Profile#spare}): Lumen OS goes into a file on a partition that the stock hardly
 * uses, and both copies of the one table that starts get this file as the partition {@code system}. Nothing of the stock in super is written, and the
 * other table keeps the stock's: an older one there ({@link #older}) gets the running one first. {@link SpareCheck} fills it. Where the file lies is known only once it is written:
 * {@link #image} says it then, and before that {@link WriteGuard} lets nobody near the tables, the note or the data.
 */
final class Spare {
    /** the table that starts on a projector without slots, and the one that keeps the system before it */
    static final int TABLE = SpareTable.STARTS, KEEPS = SpareTable.BEFORE;
    /** Android formats the data anew when they begin with this many zeros (fs_mgr, a partition with "formattable") */
    static final int DATA_HEAD = 4096;
    static final String DATA = "userdata";

    /** the partition, where the trial has it mounted, and its size */
    final String partition, mount;
    final long partitionBytes;
    /** both copies of {@link #TABLE}, those of {@link #KEEPS}, and the room of each */
    final long[] copies, kept;
    final int maxSize;
    final String tableSha;
    /** The running table as it lies there. */
    final byte[] running;
    /** The other table is not the running one. The updater of the stock writes the one that starts alone, so after an update over the air the other one is that of the version before. */
    final boolean older;
    /** The second copy of the table that starts is not the running one: a run was cut off between the two copies. Nobody reads it as long as the first one is whole. */
    final boolean cutOff;
    /** the pieces of the partition that hold the image, and the new table, null until {@link #image} */
    private List<Sectors> places;
    private byte[] blob;

    Spare(byte[] head, String partition, String mount, long partitionBytes) throws Lp.LpException {
        this.partition = partition; this.mount = mount; this.partitionBytes = partitionBytes;
        Lp.Geometry g = Lp.geometry(head);
        copies = Lp.slotOffsets(g, TABLE);
        kept = Lp.slotOffsets(g, KEEPS);
        maxSize = g.maxSize;
        tableSha = Lp.readSlot(head, TABLE, false).sha256;
        running = copy(head, copies[0]);
        older = !isRunning(head, KEEPS, false) || !isRunning(head, KEEPS, true);
        cutOff = !isRunning(head, TABLE, true);
    }

    private boolean isRunning(byte[] head, int table, boolean backup) {
        Lp.Metadata other = Lp.slotOrNull(head, table, backup);
        return other != null && other.sha256.equals(tableSha);
    }

    /** what the stock has in this copy of the table that starts, or should have */
    byte[] stock(byte[] head, int copy) { return copy == 1 && cutOff ? running : copy(head, copies[copy]); }

    /** a copy of a table as it lies at {@code off} */
    byte[] copy(byte[] head, long off) { return Bin.slice(head, (int) off, maxSize); }

    String path() { return mount + SpareFile.IMAGE; }

    /** the image lies there: from now on the new table can be written */
    void image(byte[] head, List<Sectors> at, long bytes) throws Lp.LpException {
        byte[] made = SpareTable.of(head, partition, partitionBytes, at, bytes);
        if (made.length > maxSize) throw new Lp.LpException("new table " + made.length + " bytes > metadata_max_size");
        places = List.copyOf(at);
        blob = Arrays.copyOf(made, maxSize);
    }

    boolean isPlaced() { return blob != null; }

    List<Sectors> places() { return places; }

    /** a whole copy, as long as the room for one */
    byte[] blob() { return blob; }

    /** What the installed system reads at each start until one is complete: which table it came with, and which one brings the stock back. */
    AreaNote note(byte[] head) { return AreaNote.first(blob, older ? running : copy(head, kept[0])); }

    /** null when this write is in the plan, else why not. {@code switched}: the new table starts already */
    String why(String name, long off, long len, boolean switched) {
        boolean note = name.equals(AreaNote.PARTITION) && off == AreaNote.OFFSET;
        if (name.equals("misc") && !note) return WriteGuard.whyStatistics(off, len);
        if (!note && !name.equals("super") && !name.equals(DATA)) return name + " is not in the plan";
        if (!isPlaced()) return name + ": the image does not lie on " + partition + " yet";
        if (name.equals(DATA)) return off == 0 && len == DATA_HEAD ? null : name + ": only its first " + DATA_HEAD + " bytes";
        if (note) return len == AreaNote.SIZE && !switched ? null : "misc: the note is one sector, and before the switch";
        if (len > maxSize) return "super: " + len + " bytes > one metadata copy";
        if (older && !switched && isOneOf(kept, off)) return null;
        return isOneOf(copies, off) ? null : "super: only the two copies of the table that starts" + (older ? ", and before it those of the older one" : "");
    }

    private static boolean isOneOf(long[] places, long off) { return Arrays.stream(places).anyMatch(c -> c == off); }

    /** what the id of the plan says of it */
    String id(Plan p) {
        String all = "v1\nmodel=" + p.model + "\nserial=" + p.serial + "\nspare=" + partition + ':' + partitionBytes + ':' + path() + "\ntable=" + tableSha + (older ? "\nkept=older" : "") + (cutOff ? "\nsecond=other" : "")
                + "\nsource=" + p.sourcePath + ':' + p.sourceBytes + ':' + (p.hashtree == null ? "-" : Bin.hex(p.hashtree.rootDigest)) + '\n';
        return Bin.hex(Bin.sha256(all.getBytes(StandardCharsets.UTF_8)));
    }
}
