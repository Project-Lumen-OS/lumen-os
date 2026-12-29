// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;

import org.lumen.areas.Ext4;
import org.lumen.areas.Lp;

/** The files of the stock slot, read only: its partitions and APEXes mounted or read where they are, its links followed inside of it. */
final class StockFiles implements Blobs.StockView {
    /** Stock partitions the stock root mounts below / (system-as-root). */
    private static final List<String> STOCK_PARTS = List.of("system_ext", "product", "vendor", "odm");
    /** Stock partitions a running DSU system uses as they are (its /vendor, /odm); all else there is the GSI's. */
    private static final List<String> RUNNING_STOCK = List.of("vendor", "odm");
    private static final List<String> APEX_FOLDERS = List.of("/system/apex", "/system/system_ext/apex", "/system_ext/apex", "/product/apex", "/vendor/apex");
    private static final int MAX_LINKS = 16;

    /**
     * What the search for a stock APEX has found: the folder with its files and the APEX file, or why there is none. An ext4 payload is read
     * in-process (no loop device, no mount), and the folder then gets only the files that are asked for. Live Z9X
     * 2026-11-11: the trial's check failed on /apex/com.android.vndk.v34/... because the loop mount of the payload
     * did not work there.
     */
    private record StockApex(String root, Ext4 payload, String from, String why) {
        static StockApex none(String why) { return new StockApex(null, null, null, why); }
    }

    /** a folder with files of the stock, the stock path that it stands for, and how many names of a path lead there */
    private record Root(String folder, String path, int names) { }

    /** the stock slot, _a or _b */
    private final String slot;
    private final Lp.Metadata table;
    private final Device d;
    private final Engine.Listener l;
    /** where each partition is read, null for one that the slot does not have */
    private final Map<String, String> mounted = new HashMap<>();
    private final Map<String, StockApex> apexes = new HashMap<>();
    /** why the last resolve() found nothing, null when the file is simply not there */
    private String why;

    StockFiles(Device d, Engine.Listener l, String slot, Lp.Metadata table) { this.d = d; this.l = l; this.slot = slot; this.table = table; }

    /** the first reason counts */
    private File nothing(String because) {
        if (why == null) why = because;
        return null;
    }

    @Override public String why() { return why; }

    @Override public File resolve(String path) throws IOException {
        why = null;
        if (path.contains("..")) return null;
        File f = stockFile(path, 0);
        if (f == null || underStock(f)) return f;
        d.log("refused " + path + ": " + f + " is outside the stock slot's mounts");
        return null;
    }

    /** Defence in depth: the file lies under a mount of the stock slot (or a stock APEX of ours). */
    private boolean underStock(File f) throws IOException {
        String file = f.getCanonicalPath();
        for (String r : Stream.concat(mounted.values().stream(), apexes.values().stream().map(StockApex::root)).filter(Objects::nonNull).toList()) {
            String root = new File(r).getCanonicalPath();
            if (file.equals(root) || file.startsWith(root.endsWith("/") ? root : root + "/")) return true;
        }
        return false;
    }

    // ---- partitions

    private String part(String base) throws IOException {
        if (!mounted.containsKey(base)) mounted.put(base, mount(base));
        return mounted.get(base);
    }

    /** where the partition is read, null when the slot does not have it */
    private String mount(String base) throws IOException {
        Lp.Partition lp = table.find(base + slot);
        if (lp == null || lp.extents.isEmpty()) return null;
        String dev = d.mapper(base + slot);
        if (!d.exists(dev)) dev = d.dmCreate("lumen_dsu_ro_" + base, lp.sectors(), true);
        // the running Lumen uses the stock vendor_a as its /vendor, and a second mount of it
        // is refused ("Device or resource busy"): read the files where it is already mounted (read-only)
        // only a stock vendor / odm is read where the running DSU system uses it; its system, system_ext and
        // product are the GSI's own: those are mounted from the stock slot or not read at all
        boolean mayRun = RUNNING_STOCK.contains(base);
        String run = mayRun ? d.runningMountOf(dev) : null;
        if (run != null) {
            d.log("stock " + base + slot + " is the running " + run + ": read there, not mounted again");
            return run;
        }
        try {
            return d.mountRo(dev, base);
        } catch (IOException e) {
            // on the HB "Device or resource busy" for vendor_a, which the running /vendor holds
            // through a dm-verity layer; read where it runs when that mount stacks exactly this partition
            String held = mayRun ? heldBy(e, base) : null;
            if (held == null) throw e;
            return held;
        }
    }

    /**
     * After a refused mount: the folder of the running /BASE when the refusal is "busy" and the device-mapper
     * stack mounted there contains this stock partition (BASE + the stock suffix), else null (the error stands).
     * The files are checked against the allow-list sha256 as from a mount of our own.
     */
    private String heldBy(IOException e, String base) throws IOException {
        if (!String.valueOf(e.getMessage()).toLowerCase(Locale.ROOT).contains("busy")) return null;
        String mp = "/" + base;
        List<String> stack = d.dmStackOf(mp);
        String path = stack.contains(base + slot) ? d.mountPointPath(mp) : null;
        if (path != null) d.log("stock " + base + slot + " is busy and stacked under the running " + mp + " " + stack + ": read there");
        return path;
    }

    // ---- paths

    /**
     * A stock absolute path to its file in the stock slot's own mounts, or null. The stock system image is the
     * stock root (system-as-root), its partitions sit at /system_ext, /product, /vendor, /odm, an APEX at
     * /apex/NAME. Symbolic links are followed by hand inside that stock tree (an absolute target is a stock path
     * again), never through the running system: there the stock /system/system_ext -> /system_ext link leads
     * into the running DSU's own /system_ext and to the GSI's VNDK v33 copy.
     */
    private File stockFile(String path, int links) throws IOException {
        List<String> names = links > MAX_LINKS || !path.startsWith("/") ? List.of() : names(path);
        if (names.isEmpty() || part("system") == null) return null;
        if (!names.get(0).equals("apex")) return walk(root(names.get(0)), names, links);
        if (names.size() < 2) return null;
        String name = names.get(1);
        StockApex apex = apex(name);
        if (apex.root == null) return nothing(apex.why);
        return apex.payload != null ? inPayload(name, apex, names, links) : walk(new Root(apex.root, "/apex/" + name, 2), names, links);
    }

    /** the names of the path, "." and ".." resolved; none for one that leads above the root */
    private static List<String> names(String path) {
        List<String> out = new ArrayList<>();
        for (String x : path.split("/")) {
            if (x.isEmpty() || x.equals(".")) continue;
            if (!x.equals("..")) out.add(x);
            else if (out.isEmpty()) return out;
            else out.remove(out.size() - 1);
        }
        return out;
    }

    private Root root(String first) throws IOException {
        if (STOCK_PARTS.contains(first) && part(first) != null) return new Root(part(first), "/" + first, 1);
        String system = part("system");
        if (new File(system, "system").isDirectory()) return new Root(system, "", 0);
        return first.equals("system") ? new Root(system, "/system", 1) : null;
    }

    private File walk(Root root, List<String> names, int links) throws IOException {
        if (root == null) return null;
        File at = new File(root.folder);
        String path = root.path;
        for (int i = root.names; i < names.size(); i++) {
            at = new File(at, names.get(i));
            if (Files.isSymbolicLink(at.toPath())) return follow(Files.readSymbolicLink(at.toPath()).toString(), path, names, i, links);
            path += "/" + names.get(i);
        }
        return at.exists() ? at : null;
    }

    /** the link with this target, found in the folder {@code parent} as the name i of a path: the rest of the path goes on behind it */
    private File follow(String target, String parent, List<String> names, int i, int links) throws IOException {
        List<String> rest = names.subList(i + 1, names.size());
        return stockFile((target.startsWith("/") ? target : parent + "/" + target) + (rest.isEmpty() ? "" : "/" + String.join("/", rest)), links + 1);
    }

    // ---- APEXes

    /**
     * A file of a stock APEX with an ext4 payload, read in-process: walked like a mounted tree (links followed by
     * hand, an absolute target is a stock path again), the regular file copied into the APEX's folder in the work
     * dir (its root, so underStock accepts it), which Blobs.collect then hashes against the allow-list.
     */
    private File inPayload(String name, StockApex apex, List<String> names, int links) throws IOException {
        Ext4 x = apex.payload;
        Ext4.Inode at = x.root();
        String in = "";
        for (int i = 2; i < names.size(); i++) {
            if (!at.isDir()) return nothing(in + " in the stock APEX " + name + " is not a folder");
            Long ino = x.child(at, names.get(i));
            if (ino == null) return nothing("the stock APEX " + name + " (" + apex.from + ") has no " + (in + "/" + names.get(i)).substring(1));
            at = x.inode(ino);
            if (at.isLink()) return follow(x.linkTarget(at), "/apex/" + name + in, names, i, links);
            in += "/" + names.get(i);
        }
        if (!at.isFile()) return nothing((in.isEmpty() ? "/" : in) + " in the stock APEX " + name + " is not a file");
        byte[] data;
        try {
            data = x.read(at, 64L << 20);
        } catch (IOException e) {
            return nothing(in.substring(1) + " in the stock APEX " + name + ": " + e.getMessage());
        }
        File out = new File(apex.root, in.substring(1));
        Files.createDirectories(out.getParentFile().toPath());
        Files.write(out.toPath(), data);
        return out;
    }

    private StockApex apex(String name) throws IOException {
        if (!apexes.containsKey(name)) {
            apexes.put(name, StockApex.none("no stock APEX " + name));   // a link back into /apex/NAME during the search finds nothing
            apexes.put(name, search(name));
        }
        return apexes.get(name);
    }

    /**
     * The stock APEX of that name: a flattened APEX folder (the stock HB, Android 13 without updatable
     * APEXes: /system/apex/com.android.vndk.current is com.android.vndk.v33 by its apex_manifest), or the payload
     * of an .apex / .capex file (com.android.vndk.v34 = /system/apex/com.android.vndk.current.apex).
     */
    private StockApex search(String name) throws IOException {
        StockApex broken = null;
        List<File> folders = apexFolders();
        for (File folder : folders)
            for (File f : sorted(folder)) {
                if (Files.isSymbolicLink(f.toPath())) continue;
                if (f.isDirectory()) {
                    if (!name.equals(Apex.flatName(f))) continue;
                    d.log("stock APEX " + name + ": the flattened " + f);
                    return new StockApex(f.getPath(), null, f.getPath(), null);
                }
                if (!f.getName().endsWith(".apex") && !f.getName().endsWith(".capex")) continue;
                boolean named = false;
                try {
                    named = name.equals(Apex.nameOf(f));
                    if (named) return open(name, f);
                } catch (IOException e) {
                    l.line("apex " + f + ": " + e.getMessage());
                    if (named) broken = StockApex.none("the stock APEX " + f.getName() + " cannot be read: " + e.getMessage());
                }
            }
        return broken != null ? broken : StockApex.none("no stock APEX named " + name + (folders.isEmpty() ? " (no APEX folder in the stock slot)" : " in " + folders));
    }

    private static List<File> sorted(File folder) {
        File[] all = folder.listFiles();
        if (all == null) return List.of();
        Arrays.sort(all);
        return List.of(all);
    }

    /** the folders of the stock with APEXes, each once: some are links to another one */
    private List<File> apexFolders() throws IOException {
        Map<String, File> out = new LinkedHashMap<>();
        for (String path : APEX_FOLDERS) {
            File folder = stockFile(path, 0);
            if (folder != null && folder.isDirectory()) out.putIfAbsent(folder.getCanonicalPath(), folder);
        }
        return List.copyOf(out.values());
    }

    /** the payload of an APEX file: ext4 (the VNDK APEX of the stock Z9X and X50) read in-process, another type (erofs) mounted read-only through a loop device */
    private StockApex open(String name, File apex) throws IOException {
        File work = new File(d.workDir(), "apex");
        Files.createDirectories(work.toPath());
        Apex.Payload pl = Apex.payload(apex, work);
        if (!Ext4.isExt4(pl.file(), pl.offset(), pl.size()))
            return new StockApex(d.mountImageRo(pl.file().getPath(), pl.offset(), pl.size(), "apex_" + name), null, apex.getPath(), null);
        Ext4 x = Ext4.open(pl.file(), pl.offset(), pl.size());
        x.list(x.root());
        if (!name.matches("[A-Za-z0-9_][A-Za-z0-9._-]*")) throw new IOException("unusual APEX name " + name);
        File files = new File(work, "files/" + name);
        wipeTree(files);
        Files.createDirectories(files.toPath());
        d.log("stock APEX " + name + ": " + apex + ", ext4 payload read in-process");
        return new StockApex(files.getPath(), x, apex.getPath(), null);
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
