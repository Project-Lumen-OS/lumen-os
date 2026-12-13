// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * What the kernel reads of a loadable module before it runs a line of it (kernel/module.c load_module), from the .ko
 * file: ELF class and machine, the .modinfo strings (vermagic, name, depends, license, import_ns), the __versions table
 * (the CRC of every imported symbol, module_layout first), the size of .gnu.linkonce.this_module (sizeof(struct module)
 * of the kernel it was built for) and the undefined symbols. Only little-endian relocatable ELF (every kernel module of
 * our kernels); any read outside the file or a field out of range is {@link Bad}. Plain Java.
 */
public final class KoFile {
    public static final int EM_ARM = 40, EM_AARCH64 = 183;
    static final int ET_REL = 1, SHT_SYMTAB = 2, SHN_UNDEF = 0;
    /** one __versions entry: unsigned long crc + char name[64 - sizeof(unsigned long)] */
    static final int VERSION_ENTRY = 64;
    /** larger files are not read (our modules are well under 1 MiB; the largest stock vendor module about 12 MiB) */
    public static final int MAX_BYTES = 16 * 1024 * 1024;

    public static final class Bad extends Exception {
        private static final long serialVersionUID = 1L;

        Bad(String why) {
            super(why);
        }
    }

    public final boolean is64;
    public final int machine;
    /** .modinfo: every value per key, in file order */
    private final Map<String, List<String>> modinfo;
    /** __versions: symbol -> CRC */
    private final Map<String, Long> versions;
    /** size of .gnu.linkonce.this_module, -1 when the section is missing */
    public final long thisModuleSize;
    private final List<String> undefined;

    private KoFile(boolean is64, int machine, Map<String, List<String>> modinfo, Map<String, Long> versions,
            long thisModuleSize, List<String> undefined) {
        this.is64 = is64;
        this.machine = machine;
        this.modinfo = modinfo;
        this.versions = versions;
        this.thisModuleSize = thisModuleSize;
        this.undefined = undefined;
    }

    public static KoFile parse(byte[] b) throws Bad {
        if (b == null || b.length < 52 || b.length > MAX_BYTES) throw new Bad("size");
        if (b[0] != 0x7f || b[1] != 'E' || b[2] != 'L' || b[3] != 'F') throw new Bad("not ELF");
        if (b[4] != 1 && b[4] != 2) throw new Bad("ELF class");
        boolean is64 = b[4] == 2;
        if (b[5] != 1) throw new Bad("not little-endian");
        if (u16(b, 16) != ET_REL) throw new Bad("not a relocatable module");
        int machine = u16(b, 18);
        long shoff = is64 ? u64(b, 0x28) : u32(b, 0x20);
        int shentsize = u16(b, is64 ? 0x3a : 0x2e);
        int shnum = u16(b, is64 ? 0x3c : 0x30);
        int shstrndx = u16(b, is64 ? 0x3e : 0x32);
        if (shentsize != (is64 ? 64 : 40) || shnum == 0 || shnum > 4096 || shstrndx >= shnum) throw new Bad("sections");
        long[] off = new long[shnum], size = new long[shnum];
        int[] name = new int[shnum], type = new int[shnum], link = new int[shnum];
        long[] entsize = new long[shnum];
        for (int i = 0; i < shnum; i++) {
            int h = index(shoff + (long) i * shentsize, shentsize, b.length);
            name[i] = (int) u32(b, h);
            type[i] = (int) u32(b, h + 4);
            off[i] = is64 ? u64(b, h + 0x18) : u32(b, h + 0x10);
            size[i] = is64 ? u64(b, h + 0x20) : u32(b, h + 0x14);
            link[i] = (int) u32(b, h + (is64 ? 0x28 : 0x18));
            entsize[i] = is64 ? u64(b, h + 0x38) : u32(b, h + 0x24);
        }
        int strOff = index(off[shstrndx], size[shstrndx], b.length);
        Map<String, List<String>> info = new LinkedHashMap<>();
        Map<String, Long> versions = new LinkedHashMap<>();
        long thisModule = -1;
        List<String> undef = new ArrayList<>();
        for (int i = 0; i < shnum; i++) {
            String sn = cstr(b, strOff + checkedName(name[i], size[shstrndx]), strOff + (int) size[shstrndx]);
            if (".modinfo".equals(sn)) {
                int o = index(off[i], size[i], b.length);
                modinfo(b, o, o + (int) size[i], info);
            } else if ("__versions".equals(sn)) {
                int o = index(off[i], size[i], b.length);
                if (size[i] % VERSION_ENTRY != 0) throw new Bad("__versions size");
                int crcLen = is64 ? 8 : 4;
                for (int e = o; e < o + size[i]; e += VERSION_ENTRY) {
                    long crc = is64 ? u64(b, e) & 0xffffffffL : u32(b, e);
                    versions.put(cstr(b, e + crcLen, e + VERSION_ENTRY), crc);
                }
            } else if (".gnu.linkonce.this_module".equals(sn)) {
                thisModule = size[i];
            } else if (type[i] == SHT_SYMTAB) {
                int ln = link[i];                                       // a u32: negative or past the table = none
                boolean has = ln >= 0 && ln < shnum;
                symbols(b, is64, off[i], size[i], entsize[i], has ? off[ln] : -1, has ? size[ln] : 0, undef);
            }
        }
        return new KoFile(is64, machine, Collections.unmodifiableMap(info), Collections.unmodifiableMap(versions),
                thisModule, Collections.unmodifiableList(undef));
    }

    private static void symbols(byte[] b, boolean is64, long off, long size, long entsize, long strOff, long strSize,
            List<String> undef) throws Bad {
        int es = is64 ? 24 : 16;
        if (entsize != es || size % es != 0) throw new Bad("symtab");
        int o = index(off, size, b.length);
        int so = index(strOff, strSize, b.length);
        for (int s = o + es; s < o + size; s += es) {          // entry 0 is the null symbol
            int nm = (int) u32(b, s);
            int shndx = u16(b, s + (is64 ? 6 : 14));
            if (shndx != SHN_UNDEF || nm == 0) continue;
            undef.add(cstr(b, so + checkedName(nm, strSize), so + (int) strSize));
        }
    }

    private static int checkedName(int n, long tableSize) throws Bad {
        if (n < 0 || n >= tableSize) throw new Bad("name offset");
        return n;
    }

    private static void modinfo(byte[] b, int from, int to, Map<String, List<String>> out) throws Bad {
        int s = from;
        for (int i = from; i <= to; i++) {
            if (i == to || b[i] == 0) {
                if (i > s) {
                    String kv = new String(b, s, i - s, StandardCharsets.UTF_8);
                    int eq = kv.indexOf('=');
                    if (eq > 0) out.computeIfAbsent(kv.substring(0, eq), k -> new ArrayList<>()).add(kv.substring(eq + 1));
                }
                s = i + 1;
            }
        }
    }

    private static int index(long off, long len, int total) throws Bad {
        if (off < 0 || len < 0 || off > total || len > total - off) throw new Bad("outside the file");
        return (int) off;
    }

    private static String cstr(byte[] b, int from, int limit) throws Bad {
        if (from < 0 || from > limit || limit > b.length) throw new Bad("string outside the file");
        int e = from;
        while (e < limit && b[e] != 0) e++;
        if (e == limit) throw new Bad("unterminated string");
        return new String(b, from, e - from, StandardCharsets.UTF_8);
    }

    static int u16(byte[] b, int o) throws Bad {
        if (o < 0 || o + 2 > b.length) throw new Bad("outside the file");
        return (b[o] & 0xff) | (b[o + 1] & 0xff) << 8;
    }

    static long u32(byte[] b, int o) throws Bad {
        if (o < 0 || o + 4 > b.length) throw new Bad("outside the file");
        return (b[o] & 0xffL) | (b[o + 1] & 0xffL) << 8 | (b[o + 2] & 0xffL) << 16 | (b[o + 3] & 0xffL) << 24;
    }

    static long u64(byte[] b, int o) throws Bad {
        long lo = u32(b, o), hi = u32(b, o + 4);
        if (hi > Integer.MAX_VALUE) throw new Bad("offset out of range");
        return lo | hi << 32;
    }

    /** The first .modinfo value of {@code key}, null when none. */
    public String info(String key) {
        List<String> v = modinfo.get(key);
        return v == null || v.isEmpty() ? null : v.get(0);
    }

    /** Every .modinfo value of {@code key} (import_ns can repeat), empty when none. */
    public List<String> infos(String key) {
        List<String> v = modinfo.get(key);
        return v == null ? Collections.emptyList() : v;
    }

    /** The CRC __versions holds for {@code symbol}, null when it is not there. */
    public Long crc(String symbol) {
        return versions.get(symbol);
    }

    public List<String> undefined() {
        return undefined;
    }

    /** What the kernel compares of vermagic under MODVERSIONS: the text after the first blank (the release may differ). */
    public String vermagicTail() {
        String v = info("vermagic");
        if (v == null) return null;
        int sp = v.indexOf(' ');
        return sp < 0 ? "" : v.substring(sp);
    }

    /** The modules this one imports from (modpost's depends=), empty when only the kernel. */
    public List<String> depends() {
        String d = info("depends");
        List<String> out = new ArrayList<>();
        if (d == null || d.isEmpty()) return out;
        for (String s : d.split(",")) if (!s.isEmpty()) out.add(s);
        return out;
    }
}
