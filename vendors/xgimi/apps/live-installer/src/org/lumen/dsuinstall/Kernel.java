// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;

import org.lumen.areas.Bin;
import org.lumen.areas.Blk;

/**
 * What the kernel inside an Android boot image is, read only ({@link SlotSet}): its banner split into the release, who
 * built it with which compiler, and the build stamp; the sha256 of its embedded config (CONFIG_IKCONFIG); the sha256
 * of its module interface, every exported symbol with its CRC (CONFIG_MODVERSIONS).
 *
 * <p>Why these: a vendor module loads into a kernel when the vermagic after its release word matches (kernel/module.c
 * same_magic skips the release of a module that carries CRCs) and every symbol it uses carries the CRC the module was
 * built against. The Z9X proves it: 24 of the 176 modules its vendor loads were built in another kernel tree
 * (vermagic 5.15.167-android14-11-g3d764660fc5b-dirty) and load on every stock kernel, none is signed and signatures
 * are not forced (CONFIG_MODULE_SIG_FORCE off). So two kernels with the same config and the same table run the same
 * vendor modules; {@link #differsFrom} asks for the same release, compiler and build second on top.
 *
 * <p>The table is read in the layout of a 5.15 arm64 Image (include/asm-generic/vmlinux.lds.h, include/linux/export.h):
 * __ksymtab then __ksymtab_gpl, each sorted by name, entries of three 32-bit offsets relative to themselves (value,
 * name, namespace; a namespace offset 0 = none, as an export from assembly writes it); then __kcrctab and __kcrctab_gpl with one 32-bit CRC per entry in the same order; then the names
 * (__ksymtab_strings). The Image is the kernel as it sits in memory from its first byte, so an offset that is relative
 * in memory is relative in the file too. Anything else (no table, two sort breaks, CRCs that do not end where the
 * names start, too few symbols) leaves {@link #abi} null and the caller refuses.
 */
final class Kernel {
    /** a real kernel exports thousands of symbols (the Z9X 14526): fewer is no table */
    static final int MIN_SYMBOLS = 1000;
    /** a kernel larger than this is not read (the Z9X kernel is 31209480 bytes) */
    static final int MAX_BYTES = 64 << 20;
    private static final byte[] LINUX = "Linux version ".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] CFG_ST = "IKCFG_ST".getBytes(StandardCharsets.US_ASCII), CFG_ED = "IKCFG_ED".getBytes(StandardCharsets.US_ASCII);
    private static final int ENTRY = 12, NAME_MAX = 256, CONFIG_MAX = 8 << 20, STRAY = 3;

    /** the whole banner; its release; "(user@host) (compiler)"; "#1 SMP PREEMPT date" */
    final String banner, release, compiler, stamp;
    /** sha256 of the embedded config, null when it has none (why in {@link #why}) */
    final String config;
    /** sha256 of the module interface (lines "std|gpl name namespace crc"), null when unreadable (why in {@link #why}) */
    final String abi;
    final int symbols;
    /** why config or abi is null, "" when both were read */
    final String why;

    private Kernel(String banner, String config, String abi, int symbols, String why) {
        this.banner = banner; this.config = config; this.abi = abi; this.symbols = symbols; this.why = why;
        String rest = banner.substring(LINUX.length);
        int sp = rest.indexOf(' ');
        this.release = sp < 0 ? rest : rest.substring(0, sp);
        String tail = sp < 0 ? "" : rest.substring(sp + 1);
        int hash = tail.lastIndexOf(") #");
        this.compiler = hash < 0 ? tail : tail.substring(0, hash + 1);
        this.stamp = hash < 0 ? "" : tail.substring(hash + 2);
    }

    /**
     * The kernel of an Android boot image (header v0..v2: page size from the header, v3 / v4: 4096), null when it is
     * not a boot image or its kernel holds no plain banner (a compressed kernel: nothing can be compared).
     */
    static Kernel of(Blk b) throws IOException {
        long size = b.size();
        if (size < 4096) return null;
        byte[] h = b.read(0, 48);
        if (!"ANDROID!".equals(new String(h, 0, 8, StandardCharsets.US_ASCII))) return null;
        long ks = Bin.u32le(h, 8), version = Bin.u32le(h, 40);
        long page = version >= 3 ? 4096 : Bin.u32le(h, 36);
        if (page < 2048 || page > 65536 || ks <= 0 || ks > MAX_BYTES || page + ks > size) return null;
        return parse(b.read(page, (int) ks));
    }

    /** the kernel Image k; null when it holds no plain banner */
    static Kernel parse(byte[] k) {
        String banner = banner(k);
        if (banner == null) return null;
        String config, why = "";
        try {
            config = config(k);
            if (config == null) why = "no embedded config";
        } catch (IOException e) {
            config = null;
            why = "its config cannot be read: " + e.getMessage();
        }
        Table t = table(k);
        if (t.digest == null) why += (why.isEmpty() ? "" : ", ") + t.why;
        return new Kernel(banner, config, t.digest, t.count, why);
    }

    /** "Linux version <digit>..." up to the end of its line, null when absent */
    static String banner(byte[] k) {
        for (int at = indexOf(k, LINUX, 0); at >= 0; at = indexOf(k, LINUX, at + 1)) {
            int d = at + LINUX.length;
            if (d >= k.length || k[d] < '0' || k[d] > '9') continue;
            int e = d;
            while (e < k.length && e - at < 512 && k[e] != 0 && k[e] != '\n') e++;
            return new String(k, at, e - at, StandardCharsets.US_ASCII);
        }
        return null;
    }

    /** sha256 of the config text between IKCFG_ST and IKCFG_ED (gzip), null when there is none */
    static String config(byte[] k) throws IOException {
        int st = indexOf(k, CFG_ST, 0);
        if (st < 0) return null;
        int from = st + CFG_ST.length, ed = indexOf(k, CFG_ED, from);
        if (ed < 0) throw new IOException("its config has no end mark");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (GZIPInputStream in = new GZIPInputStream(new ByteArrayInputStream(k, from, ed - from))) {
            byte[] buf = new byte[64 * 1024];
            for (int n; (n = in.read(buf)) > 0; ) {
                out.write(buf, 0, n);
                if (out.size() > CONFIG_MAX) throw new IOException("its config is too large");
            }
        }
        return Bin.hex(Bin.sha256(out.toByteArray()));
    }

    /** The exported symbol table with its CRCs (class comment); without a digest it has why it is not there. */
    record Table(int start, int count, int gpl, String digest, String why) {
        static Table none(String why) { return new Table(-1, 0, 0, null, why); }
    }

    /** {@code count} entries of 12 bytes, the last one ending at {@code end} */
    private record Run(int end, int count) {
        int start() { return end - ENTRY * count; }
    }

    static Table table(byte[] k) {
        Run run = longestRun(k);
        if (run.count < MIN_SYMBOLS) return Table.none("no table of exported symbols (" + run.count + " entries)");
        Run table = beforeItsCrcs(k, run);
        if (table == null) return Table.none("the CRCs of its " + run.count + " exported symbols do not sit between the table and the names");
        int count = table.count, start = table.start();
        String[] names = new String[count], ns = new String[count];
        for (int j = 0; j < count; j++) {
            int p = start + ENTRY * j;
            names[j] = name(k, p + 4L + s32(k, p + 4), false);
            ns[j] = s32(k, p + 8) == 0 ? "" : name(k, nsAt(k, p), true);
            if (names[j] == null || ns[j] == null) return Table.none("entry " + j + " of its symbol table names no symbol");
        }
        int gplFrom = count;
        for (int j = 1; j < count; j++)
            if (names[j].compareTo(names[j - 1]) < 0) {
                if (gplFrom != count) return Table.none("its symbol table is not two sorted lists");
                gplFrom = j;
            }
        MessageDigest md = Bin.sha256();
        for (int j = 0; j < count; j++) {
            long crc = Bin.u32le(k, table.end + 4 * j);
            md.update(String.format(Locale.ROOT, "%s %s %s %08x\n", j < gplFrom ? "std" : "gpl", names[j], ns[j], crc).getBytes(StandardCharsets.US_ASCII));
        }
        return new Table(start, count, count - gplFrom, Bin.hex(md.digest()), null);
    }

    /** the longest run of entries whose name offset lands on the first letter of a name */
    private static Run longestRun(byte[] k) {
        Run best = new Run(0, 0);
        for (int phase = 0; phase < ENTRY; phase += 4) {
            int run = 0, p = phase;
            for (; p + ENTRY <= k.length; p += ENTRY) {
                if (nameStart(k, p + 4)) { run++; continue; }
                if (run > best.count) best = new Run(p, run);
                run = 0;
            }
            if (run > best.count) best = new Run(p, run);
        }
        return best;
    }

    /**
     * The CRCs end where the names start: the table is the longest part of the run that meets that (bytes before
     * or after it can look like an entry by chance: up to STRAY of them at the end, any number at the start). Null when no part does.
     */
    private static Run beforeItsCrcs(byte[] k, Run run) {
        Run table = null;
        for (int stray = 0; stray <= STRAY && stray < run.count; stray++) {
            int end = run.end - ENTRY * stray;
            long names = Long.MAX_VALUE;                  // where the first name of the entries so far begins
            for (int count = 1; count <= run.count - stray; count++) {
                int p = end - ENTRY * count;
                names = Math.min(names, Math.min(p + 4L + s32(k, p + 4), nsAt(k, p)));
                if (count >= MIN_SYMBOLS && (table == null || count > table.count) && names == end + 4L * count) table = new Run(end, count);
            }
        }
        return table;
    }

    private static int s32(byte[] k, int o) { return (int) Bin.u32le(k, o); }

    /** where the namespace of the entry at p is; offset 0 = none (an export from assembly: kernel_symbol_namespace) */
    private static long nsAt(byte[] k, int p) {
        int o = s32(k, p + 8);
        return o == 0 ? Long.MAX_VALUE : p + 8L + o;
    }

    private static boolean letter(byte c) { return c == '_' || (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z'); }

    private static boolean nameStart(byte[] k, int field) {
        long q = field + (long) s32(k, field);
        return q > 0 && q < k.length && letter(k[(int) q]);
    }

    /** the symbol name at q (letters, digits, '_', '.', '$', NUL-terminated); empty allowed for a namespace */
    private static String name(byte[] k, long q, boolean empty) {
        if (q <= 0 || q >= k.length) return null;
        int a = (int) q, e = a;
        while (e < k.length && e - a < NAME_MAX && k[e] != 0) {
            byte c = k[e];
            if (!(letter(c) || (e > a && ((c >= '0' && c <= '9') || c == '.' || c == '$')))) return null;
            e++;
        }
        if (e >= k.length || k[e] != 0) return null;
        if (e == a) return empty ? "" : null;
        return new String(k, a, e - a, StandardCharsets.US_ASCII);
    }

    static int indexOf(byte[] h, byte[] n, int from) {
        outer:
        for (int i = Math.max(0, from); i + n.length <= h.length; i++) {
            for (int j = 0; j < n.length; j++) if (h[i + j] != n[j]) continue outer;
            return i;
        }
        return -1;
    }

    /** the build stamp without the time zone name before the year ("... 13:52:29 HKT 2025" -> "... 13:52:29 * 2025") */
    static String zoneless(String stamp) { return ZONE.matcher(stamp).replaceFirst("$1 * $2"); }

    private static final Pattern ZONE = Pattern.compile("( \\d{2}:\\d{2}:\\d{2}) [A-Z]{2,5} (\\d{4})$");

    /**
     * null when this kernel is the running kernel's build as far as the bytes prove it, else the first difference in
     * words. The same release, compiler and build stamp to the second; only the time zone name in the stamp may differ
     * (the build reads its time from the source, SOURCE_DATE_EPOCH, and prints it in the build machine's zone: the
     * user's factory kernel of 2025-10-21 says CST where the OTA kernels say HKT, both UTC+8). Config and module
     * interface: equal when both kernels have them; one kernel with and the other without is a difference.
     */
    String differsFrom(Kernel run) {
        if (!release.equals(run.release)) return "it is release " + release + ", the running kernel is " + run.release;
        if (!compiler.equals(run.compiler)) return "it was built with " + SlotSet.cut(compiler) + ", the running kernel with " + SlotSet.cut(run.compiler);
        if (!zoneless(stamp).equals(zoneless(run.stamp))) return "it was built as " + stamp + ", the running kernel as " + run.stamp;
        if ((config == null) != (run.config == null))
            return config == null ? "it has no readable config, the running kernel has one (" + why + ")" : "it has a config, the running kernel has none (" + run.why + ")";
        if (config != null && !config.equals(run.config))
            return "it was built with another config (" + config.substring(0, 16) + ", the running kernel " + run.config.substring(0, 16) + ")";
        if ((abi == null) != (run.abi == null))
            return abi == null ? "its module table cannot be read, the running kernel's can (" + why + ")" : "the running kernel's module table cannot be read, its own can (" + run.why + ")";
        if (abi != null && !abi.equals(run.abi)) return "its exported symbols and their CRCs differ (" + symbols + " symbols " + abi.substring(0, 16)
                + ", the running kernel " + run.symbols + " symbols " + run.abi.substring(0, 16) + "): the vendor's modules would not load";
        return null;
    }

    /** what of the module interface the comparison proved, for the report */
    String proven() {
        return (config == null ? "no config in either kernel" : "the same config") + ", "
                + (abi == null ? "no module table in either kernel (" + why + ")" : "the same " + symbols + " exported symbols and CRCs");
    }

    /** the report line of the kernel of boot + slot */
    String reportLine(String part) {
        return "KERNEL\t" + part + "\trelease=" + release + " stamp=" + stamp + " config=" + (config == null ? "none" : config)
                + " abi=" + (abi == null ? "none" : abi) + " symbols=" + symbols + (why.isEmpty() ? "" : " why=" + why) + "\tbanner=" + banner;
    }
}
