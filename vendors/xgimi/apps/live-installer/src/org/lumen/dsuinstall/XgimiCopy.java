// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;

import org.lumen.fwcopy.Blocks;
import org.lumen.fwcopy.BootAreas;
import org.lumen.fwcopy.FwCopy;
import org.lumen.fwcopy.FwModel;
import org.lumen.fwcopy.FwPlan;
import org.lumen.fwcopy.FwSet;
import org.lumen.fwcopy.Halves;
import org.lumen.fwcopy.Journal;
import org.lumen.fwcopy.Mode;
import org.lumen.fwcopy.PostWrite;

/** The shared copy of the XGIMI set (vendors/xgimi/modules/lumen-fwcopy) on this projector: its partitions, boot areas and slots. */
final class XgimiCopy {
    private final Device d;
    private final Engine.Listener l;

    XgimiCopy(Device d, Engine.Listener l) { this.d = d; this.l = l; }

    /**
     * The shared copy over this projector: partitions by name through the write guard (w null: read only), slot t
     * unbootable through the boot HAL read back in misc, the journal in the DSU's own /data, the eMMC boot areas of the
     * first-stage copy ({@link #bootAreas}).
     */
    FwCopy over(Writer w, String misc) {
        Blocks blocks = new Blocks() {
            @Override public boolean exists(String name) { return d.exists(d.byName(name)); }

            @Override public Handle open(String name, boolean write) throws IOException {
                String path = d.byName(name);
                if (write && (w == null || !w.real)) throw new IOException("refused a write: " + name + " (read only)");
                Blk b = d.open(path, write);
                return new Handle() {
                    @Override public long size() throws IOException { return b.size(); }

                    @Override public void read(long off, byte[] buf, int o, int n) throws IOException { b.readFully(off, buf, o, n); }

                    @Override public void write(long off, byte[] buf, int o, int n) throws IOException {
                        try {
                            w.g.allow(path, off, n);
                        } catch (Engine.Failure f) {
                            throw new IOException(f.getMessage());
                        }
                        b.write(off, buf, o, n);
                    }

                    @Override public void sync() throws IOException { b.sync(); }

                    @Override public void close() throws IOException { b.close(); }
                };
            }
        };
        Halves halves = half -> {
            if (w == null || !w.real) return false;
            try {
                w.g.unbootable(half);
            } catch (Engine.Failure f) {
                throw new IOException(f.getMessage());
            }
            Misc.Slot now = Engine.bootRecord(d, misc).slots[half];
            if (now.tries == 0 && now.successful == 0) return true;   // the install's own step did it already
            if (!d.hal().setUnbootable(half)) return false;
            now = Engine.bootRecord(d, misc).slots[half];
            return now.tries == 0 && now.successful == 0;
        };
        Journal journal = new Journal.OnFile(new File(d.workDir(), "fwcopy.state"));
        return new FwCopy(blocks, halves, journal, new FwCopy.Log() {
            @Override public void line(String s) { l.line(s); }

            @Override public void progress(long done, long total) { l.progress(done, total); }
        }, bootAreas(w));
    }

    /**
     * The eMMC boot areas for the first-stage copy: by-name links resolved, EXT_CSD[179] from the kernel's debugfs (read
     * live this way on the HB trial), force_ro in sysfs (cleared only for the plan's own target area, through the write
     * guard; w null or a dry run: nothing written), files only under /vendor.
     */
    BootAreas bootAreas(Writer w) {
        return new BootAreas() {
            @Override public String node(String name) throws IOException { return new File(d.realPath(d.byName(name))).getName(); }

            @Override public int partitionConfig(String disk) throws IOException {
                String card = new File(d.realPath("/sys/block/" + disk + "/device")).getName();
                int c = card.indexOf(':');
                if (c <= 0) throw new IOException("/sys/block/" + disk + "/device is " + card);
                return BootAreas.parseExtCsd(new String(d.readFile("/sys/kernel/debug/" + card.substring(0, c) + "/" + card + "/ext_csd"),
                        StandardCharsets.US_ASCII));
            }

            @Override public boolean readOnly(String node) throws IOException {
                return "1".equals(new String(d.readFile("/sys/block/" + node + "/force_ro"), StandardCharsets.US_ASCII).trim());
            }

            @Override public void setReadOnly(String node, boolean ro) throws IOException {
                if (w == null || !w.real) throw new IOException("refused force_ro of " + node + " (read only)");
                if (!ro) {
                    try {
                        w.g.allowWritable(node);
                    } catch (Engine.Failure f) {
                        throw new IOException(f.getMessage());
                    }
                }
                d.writeSys("/sys/block/" + node + "/force_ro", ro ? "1" : "0");
            }

            @Override public byte[] vendorFile(String path) throws IOException {
                if (!path.startsWith("/vendor/")) throw new IOException(path + " is no file of the vendor");
                return d.readFile(path);
            }
        };
    }

    /** the report line of the eMMC boot area EXT_CSD[179] enables now (read only) */
    String bootAreaNow(PostWrite pw) {
        try {
            int pc = bootAreas(null).partitionConfig(pw.disk());
            return "EXT_CSD[179] of " + pw.disk() + " now 0x" + Integer.toHexString(pc) + ": boot area " + BootAreas.bootEnable(pc) + " starts the projector";
        } catch (IOException e) {
            return "EXT_CSD[179] of " + pw.disk() + " cannot be read now: " + e.getMessage();
        }
    }

    /**
     * Read only, on any system with root (stock or a trial): the XGIMI set of this projector, both slots hashed, and
     * the dry run of a copy (every read of the real one, every write a WOULD line). Returns the plan, null when this
     * projector has no set.
     */
    FwPlan dry() throws IOException {
        String m = Engine.model(d);
        FwModel fm = FwModel.of(m);
        String s = d.prop("ro.boot.slot_suffix");
        if (fm == null || (!"_a".equals(s) && !"_b".equals(s))) { l.line("no XGIMI set for model " + m + " slot '" + s + "'"); return null; }
        FwSet set = FwSet.of(fm, d.list(d.byName("")));
        for (FwSet.Entry e : set.entries) l.line("SET\t" + e.name + "\t" + e.verdict + "\t" + e.why);
        FwCopy fc = over(null, null);
        FwPlan p = fc.plan(set, s, "_a".equals(s) ? "_b" : "_a", new HashMap<>());
        for (String line : p.report()) l.line(line);
        l.line("plan " + p.id());
        l.line("dry run: " + fc.run(p, Mode.DRY, true));
        return p;
    }
}
