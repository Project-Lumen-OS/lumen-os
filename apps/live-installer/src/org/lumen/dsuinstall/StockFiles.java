// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** The files of the stock slot, read only: its partitions and APEXes mounted or read where they are, its links followed inside of it. */
final class StockFiles implements Blobs.StockView {
    /** Stock partitions the stock root mounts below / (system-as-root). */
    private static final List<String> STOCK_PARTS = Arrays.asList("system_ext", "product", "vendor", "odm");
    /** Stock partitions a running DSU system uses as they are (its /vendor, /odm); all else there is the GSI's. */
    private static final List<String> RUNNING_STOCK = Arrays.asList("vendor", "odm");

    /** the stock slot, _a or _b */
    private final String slot;
    private final Lp.Metadata table;
    private final Device d;
    private final Engine.Listener l;
    private final Map<String, String> mounted = new HashMap<>();
    final Map<String, String> apexRoots = new HashMap<>();
    /**
     * Stock APEXes whose payload is ext4, read in-process (no loop device, no mount): name -> reader. Live Z9X
     * 2026-11-11: the trial's check failed on /apex/com.android.vndk.v34/... because the loop mount of the payload
     * did not work there. Their files are copied to the work dir (apexRoots holds that folder), then hashed.
     */
    final Map<String, Ext4> apexImages = new HashMap<>();
    /** the stock APEX file each name was found in (for messages) */
    final Map<String, String> apexFrom = new HashMap<>();
    /** why a stock APEX of that name is not usable (no such APEX, unreadable payload, ...) */
    final Map<String, String> apexWhy = new HashMap<>();
    /** why the last resolve() of a path found nothing, for the check's message (see {@link #why}) */
    final Map<String, String> whyOf = new HashMap<>();
    String current;

    StockFiles(Device d, Engine.Listener l, String slot, Lp.Metadata table) { this.d = d; this.l = l; this.slot = slot; this.table = table; }

    void because(String why) { if (current != null && !whyOf.containsKey(current)) whyOf.put(current, why); }

    @Override public String why(String stockPath) { return whyOf.get(stockPath); }

    String part(String base) throws IOException {
        if (mounted.containsKey(base)) return mounted.get(base);
        Lp.Partition lp = table.find(base + slot);
        String dir = null;
        if (lp != null && !lp.extents.isEmpty()) {
            String dev = d.mapper(base + slot);
            if (!d.exists(dev)) {
                List<long[]> ex = new ArrayList<>();
                for (Lp.Extent e : lp.extents) ex.add(new long[] {e.targetData, e.numSectors});
                dev = d.dmCreate("lumen_dsu_ro_" + base, ex, true);
            }
            // t12 (t11 live, X50): the running Lumen uses the stock vendor_a as its /vendor, and a second mount of it
            // is refused ("Device or resource busy"): read the files where it is already mounted (read-only)
            // only a stock vendor / odm is read where the running DSU system uses it; its system, system_ext and
            // product are the GSI's own (live HB beta4): those are mounted from the stock slot or not read at all
            String run = RUNNING_STOCK.contains(base) ? d.runningMountOf(dev) : null;
            if (run != null) {
                d.log("stock " + base + slot + " is the running " + run + ": read there, not mounted again");
                dir = run;
            } else {
                try {
                    dir = d.mountRo(dev, base);
                } catch (IOException e) {
                    // live HB (beta3 trial): "Device or resource busy" for vendor_a, which the running /vendor holds
                    // through a dm-verity layer; read where it runs when that mount stacks exactly this partition
                    String held = RUNNING_STOCK.contains(base) ? heldBy(e, base) : null;
                    if (held == null) throw e;
                    dir = held;
                }
            }
        }
        mounted.put(base, dir);
        return dir;
    }

    /**
     * After a refused mount: the folder of the running /BASE when the refusal is "busy" and the device-mapper
     * stack mounted there contains this stock partition (BASE + the stock suffix), else null (the error stands).
     * The files are checked against the allow-list sha256 as from a mount of our own.
     */
    String heldBy(IOException e, String base) throws IOException {
        if (!String.valueOf(e.getMessage()).toLowerCase(java.util.Locale.ROOT).contains("busy")) return null;
        String mp = "/" + base;
        List<String> st = d.dmStackOf(mp);
        if (!st.contains(base + slot)) return null;
        String path = d.mountPointPath(mp);
        if (path == null) return null;
        d.log("stock " + base + slot + " is busy and stacked under the running " + mp + " " + st + ": read there");
        return path;
    }

    @Override public File resolve(String path) throws IOException {
        if (path.contains("..")) return null;
        current = path;
        whyOf.remove(path);
        File f = stockFile(path, 0);
        if (f == null) return null;
        if (!underStock(f)) {
            d.log("refused " + path + ": " + f + " is outside the stock slot's mounts");
            return null;
        }
        return f;
    }

    /**
     * A stock absolute path to its file in the stock slot's own mounts, or null. The stock system image is the
     * stock root (system-as-root), its partitions sit at /system_ext, /product, /vendor, /odm, an APEX at
     * /apex/NAME. Symbolic links are followed by hand inside that stock tree (an absolute target is a stock path
     * again), never through the running system: live HB beta4, the stock /system/system_ext -> /system_ext link
     * led the APEX search into the running DSU's own /system_ext and the GSI's VNDK v33 copy.
     */
    File stockFile(String path, int depth) throws IOException {
        if (depth > 16 || !path.startsWith("/")) return null;
        List<String> c = new ArrayList<>();
        for (String x : path.split("/")) {
            if (x.isEmpty() || x.equals(".")) continue;
            if (x.equals("..")) {
                if (c.isEmpty()) return null;
                c.remove(c.size() - 1);
            } else c.add(x);
        }
        if (c.isEmpty()) return null;
        String sys = part("system");
        if (sys == null) return null;
        boolean sar = new File(sys, "system").isDirectory();
        String c0 = c.get(0);
        File root;
        String prefix;
        int from;
        if (c0.equals("apex")) {
            if (c.size() < 2) return null;
            String r = apex(c.get(1));
            if (r == null) {
                because(apexWhy.getOrDefault(c.get(1), "no stock APEX " + c.get(1)));
                return null;
            }
            Ext4 img = apexImages.get(c.get(1));
            if (img != null) return inImage(c.get(1), img, c, depth);
            root = new File(r); prefix = "/apex/" + c.get(1); from = 2;
        } else if (STOCK_PARTS.contains(c0) && part(c0) != null) {
            root = new File(part(c0)); prefix = "/" + c0; from = 1;
        } else if (sar) {
            root = new File(sys); prefix = ""; from = 0;
        } else if (c0.equals("system")) {
            root = new File(sys); prefix = "/system"; from = 1;
        } else return null;
        File cur = root;
        for (int i = from; i < c.size(); i++) {
            File next = new File(cur, c.get(i));
            String parent = prefix;
            prefix = prefix + "/" + c.get(i);
            if (Files.isSymbolicLink(next.toPath())) {
                String t = Files.readSymbolicLink(next.toPath()).toString();
                StringBuilder n = new StringBuilder(t.startsWith("/") ? t : parent + "/" + t);
                for (int k = i + 1; k < c.size(); k++) n.append('/').append(c.get(k));
                return stockFile(n.toString(), depth + 1);
            }
            cur = next;
        }
        return cur.exists() ? cur : null;
    }

    /**
     * A file of a stock APEX with an ext4 payload, read in-process: walked like a mounted tree (links followed by
     * hand, an absolute target is a stock path again), the regular file copied into the APEX's folder in the work
     * dir (apexRoots, so underStock accepts it), which Blobs.collect then hashes against the allow-list.
     */
    File inImage(String name, Ext4 x, List<String> c, int depth) throws IOException {
        Ext4.Inode cur = x.root();
        String in = "";
        for (int i = 2; i < c.size(); i++) {
            String parent = "/apex/" + name + in;
            if (!cur.isDir()) { because(in + " in the stock APEX " + name + " is not a folder"); return null; }
            Long ino = x.child(cur, c.get(i));
            in = in + "/" + c.get(i);
            if (ino == null) { because("the stock APEX " + name + " (" + apexFrom.get(name) + ") has no " + in.substring(1)); return null; }
            Ext4.Inode next = x.inode(ino);
            if (next.isLink()) {
                String t = x.linkTarget(next);
                StringBuilder n = new StringBuilder(t.startsWith("/") ? t : parent + "/" + t);
                for (int k = i + 1; k < c.size(); k++) n.append('/').append(c.get(k));
                return stockFile(n.toString(), depth + 1);
            }
            cur = next;
        }
        if (!cur.isFile()) { because((in.isEmpty() ? "/" : in) + " in the stock APEX " + name + " is not a file"); return null; }
        byte[] data;
        try {
            data = x.read(cur, 64L << 20);
        } catch (IOException e) {
            because(in.substring(1) + " in the stock APEX " + name + ": " + e.getMessage());
            return null;
        }
        File out = new File(apexRoots.get(name), in.substring(1));
        File dir = out.getParentFile();
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("cannot make " + dir);
        Files.write(out.toPath(), data);
        return out;
    }

    /** Defence in depth: the file lies under a mount of the stock slot (or a stock APEX of ours). */
    boolean underStock(File f) throws IOException {
        String cf = f.getCanonicalPath();
        List<String> roots = new ArrayList<>();
        for (String r : mounted.values()) if (r != null) roots.add(r);
        for (String r : apexRoots.values()) if (r != null) roots.add(r);
        for (String r : roots) {
            String cr = new File(r).getCanonicalPath();
            if (cf.equals(cr) || cf.startsWith(cr.endsWith("/") ? cr : cr + "/")) return true;
        }
        return false;
    }

    /**
     * The stock APEX of that name, its root: a flattened APEX folder (the stock HB, Android 13 without updatable
     * APEXes: /system/apex/com.android.vndk.current is com.android.vndk.v33 by its apex_manifest), or the payload
     * of an .apex / .capex file (com.android.vndk.v34 = /system/apex/com.android.vndk.current.apex): an ext4 payload
     * read in-process (its files copied to apex/files/NAME in the work dir, which is the root returned), another
     * payload type mounted read-only through a loop device.
     */
    String apex(String name) throws IOException {
        if (apexRoots.containsKey(name)) return apexRoots.get(name);
        apexRoots.put(name, null);   // a link back into /apex/NAME during the search finds nothing
        String found = null;
        List<File> dirs = new ArrayList<>();
        List<String> seen = new ArrayList<>();
        for (String sp : new String[] {"/system/apex", "/system/system_ext/apex", "/system_ext/apex", "/product/apex", "/vendor/apex"}) {
            File dir = stockFile(sp, 0);
            if (dir == null || !dir.isDirectory()) continue;
            String cd = dir.getCanonicalPath();
            if (seen.contains(cd)) continue;
            seen.add(cd);
            dirs.add(dir);
        }
        for (File dir : dirs) {
            File[] fs = dir.listFiles();
            if (fs == null) continue;
            Arrays.sort(fs);
            for (File f : fs) {
                if (Files.isSymbolicLink(f.toPath())) continue;
                String n = f.getName();
                if (f.isDirectory()) {
                    if (name.equals(Apex.flatName(f))) {
                        d.log("stock APEX " + name + ": the flattened " + f);
                        found = f.getPath();
                        break;
                    }
                    continue;
                }
                if (!n.endsWith(".apex") && !n.endsWith(".capex")) continue;
                boolean match = false;
                try {
                    if (!name.equals(Apex.nameOf(f))) continue;
                    match = true;
                    File w = new File(d.workDir(), "apex");
                    if (!w.isDirectory() && !w.mkdirs()) throw new IOException("cannot make " + w);
                    Apex.Payload pl = Apex.payload(f, w);
                    if (Ext4.isExt4(pl.file, pl.offset, pl.size)) {
                        // the stock Z9X / X50 VNDK APEX: ext4 payload, read in-process (live Z9X 2026-11-11)
                        Ext4 x = Ext4.open(pl.file, pl.offset, pl.size);
                        x.list(x.root());
                        if (!name.matches("[A-Za-z0-9_][A-Za-z0-9._-]*")) throw new IOException("unusual APEX name " + name);
                        File files = new File(w, "files/" + name);
                        wipeTree(files);
                        if (!files.mkdirs()) throw new IOException("cannot make " + files);
                        apexImages.put(name, x);
                        apexFrom.put(name, f.getPath());
                        found = files.getPath();
                        d.log("stock APEX " + name + ": " + f + ", ext4 payload read in-process");
                    } else {
                        // another payload type (erofs): loop-mounted read-only
                        found = d.mountImageRo(pl.file.getPath(), pl.offset, pl.size, "apex_" + name);
                        apexFrom.put(name, f.getPath());
                    }
                } catch (IOException e) {
                    l.line("apex " + f + ": " + e.getMessage());
                    if (match) apexWhy.put(name, "the stock APEX " + f.getName() + " cannot be read: " + e.getMessage());
                }
                if (found != null) break;
            }
            if (found != null) break;
        }
        if (found == null && !apexWhy.containsKey(name)) {
            List<String> where = new ArrayList<>();
            for (File dir : dirs) where.add(dir.getPath());
            apexWhy.put(name, "no stock APEX named " + name + (where.isEmpty() ? " (no APEX folder in the stock slot)" : " in " + where));
        }
        apexRoots.put(name, found);
        return found;
    }

    /** delete a file or folder tree (links themselves, never what they point at) */
    static void wipeTree(File f) throws IOException {
        if (!Files.isSymbolicLink(f.toPath()) && f.isDirectory()) {
            File[] k = f.listFiles();
            if (k != null) for (File x : k) wipeTree(x);
        }
        Files.deleteIfExists(f.toPath());
    }
}
