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
    static final int ET_REL = 1, SHT_SYMTAB = 2, SHN_UNDEF = 0, MAX_SECTIONS = 4096;
    /** the first word of an ELF file, and the two bytes behind it: 32 or 64 bit, little-endian */
    private static final long ELF = 0x464c457fL;
    private static final int LITTLE_32 = 0x0101, LITTLE_64 = 0x0102;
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
        if (b == null || b.length > MAX_BYTES) throw new Bad("size");
        if (u32(b, 0) != ELF) throw new Bad("not ELF");
        int kind = u16(b, 4);
        if (kind != LITTLE_32 && kind != LITTLE_64) throw new Bad("ELF class or byte order");
        boolean is64 = kind == LITTLE_64;
        if (u16(b, 16) != ET_REL) throw new Bad("not a relocatable module");
        int machine = u16(b, 18);
        int shentsize = u16(b, is64 ? 0x3a : 0x2e);
        int shnum = u16(b, is64 ? 0x3c : 0x30);
        int shstrndx = u16(b, is64 ? 0x3e : 0x32);
        if (shentsize != (is64 ? 64 : 40) || shnum > MAX_SECTIONS || shstrndx >= shnum) throw new Bad("sections");
        int table = index(word(b, is64 ? 0x28 : 0x20, is64), 0, b.length);
        long[] name = new long[shnum], type = new long[shnum], link = new long[shnum];
        long[] off = new long[shnum], size = new long[shnum], entsize = new long[shnum];
        for (int i = 0; i < shnum; i++) {
            int h = table + i * shentsize;
            name[i] = u32(b, h);
            type[i] = u32(b, h + 4);
            off[i] = word(b, h + (is64 ? 0x18 : 0x10), is64);
            size[i] = word(b, h + (is64 ? 0x20 : 0x14), is64);
            link[i] = u32(b, h + (is64 ? 0x28 : 0x18));
            entsize[i] = word(b, h + (is64 ? 0x38 : 0x24), is64);
        }
        Text names = new Text(b, off[shstrndx], size[shstrndx]);
        Map<String, List<String>> info = new LinkedHashMap<>();
        Map<String, Long> versions = new LinkedHashMap<>();
        long thisModule = -1;
        List<String> undef = new ArrayList<>();
        for (int i = 0; i < shnum; i++) {
            String sn = names.at(name[i]);
            if (".modinfo".equals(sn)) {
                modinfo(new String(b, index(off[i], size[i], b.length), (int) size[i], StandardCharsets.UTF_8), info);
            } else if ("__versions".equals(sn)) {
                int o = index(off[i], size[i], b.length);
                if (size[i] % VERSION_ENTRY != 0) throw new Bad("__versions size");
                int crcLen = is64 ? 8 : 4;
                for (int e = o; e < o + size[i]; e += VERSION_ENTRY) {
                    versions.put(new Text(b, e + crcLen, VERSION_ENTRY - crcLen).at(0), word(b, e, is64));
                }
            } else if (".gnu.linkonce.this_module".equals(sn)) {
                thisModule = size[i];
            } else if (type[i] == SHT_SYMTAB) {
                if (link[i] >= shnum) throw new Bad("symtab without its names");
                int to = (int) link[i];
                symbols(b, is64, off[i], size[i], entsize[i], new Text(b, off[to], size[to]), undef);
            }
        }
        return new KoFile(is64, machine, Collections.unmodifiableMap(info), Collections.unmodifiableMap(versions),
                thisModule, Collections.unmodifiableList(undef));
    }

    /** The undefined symbols; the first entry is the null symbol, which has no name like every other to skip. */
    private static void symbols(byte[] b, boolean is64, long off, long size, long entsize, Text names, List<String> undef)
            throws Bad {
        int es = is64 ? 24 : 16;
        if (entsize != es || size % es != 0) throw new Bad("symtab");
        int o = index(off, size, b.length);
        for (int s = o; s < o + size; s += es) {
            long nm = u32(b, s);
            if (nm != 0 && u16(b, s + (is64 ? 6 : 14)) == SHN_UNDEF) undef.add(names.at(nm));
        }
    }

    private static void modinfo(String section, Map<String, List<String>> out) {
        for (String kv : section.split("\0")) {
            int eq = kv.indexOf('=');
            if (eq > 0) out.computeIfAbsent(kv.substring(0, eq), k -> new ArrayList<>()).add(kv.substring(eq + 1));
        }
    }

    /** A part of the file with names that each end with a 0. */
    private static final class Text {
        private final byte[] b;
        private final int from;
        private final long size;

        Text(byte[] b, long off, long size) throws Bad {
            this.b = b;
            this.from = index(off, size, b.length);
            this.size = size;
        }

        /** The name that begins {@code at} bytes from the start and ends inside. */
        String at(long at) throws Bad {
            for (long e = at; e < size; e++) {
                if (b[(int) (from + e)] == 0) return new String(b, (int) (from + at), (int) (e - at), StandardCharsets.UTF_8);
            }
            throw new Bad("a name that does not end in its table");
        }
    }

    /** {@code off} as an index when all of {@code len} bytes from there lie in the file; both as unsigned as the file has them. */
    private static int index(long off, long len, int total) throws Bad {
        if (Long.compareUnsigned(off, total) > 0 || Long.compareUnsigned(len, total - off) > 0) throw new Bad("outside the file");
        return (int) off;
    }

    static int u16(byte[] b, int o) throws Bad {
        if (o + 2 > b.length) throw new Bad("outside the file");
        return (b[o] & 0xff) | (b[o + 1] & 0xff) << 8;
    }

    static long u32(byte[] b, int o) throws Bad {
        return u16(b, o) | (long) u16(b, o + 2) << 16;
    }

    /** An unsigned long of the kernel that the file is for. */
    private static long word(byte[] b, int o, boolean is64) throws Bad {
        return is64 ? u32(b, o) | u32(b, o + 4) << 32 : u32(b, o);
    }

    /** The first .modinfo value of {@code key}, null when none. */
    public String info(String key) {
        List<String> v = modinfo.get(key);
        return v == null ? null : v.get(0);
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
        return v == null ? null : v.replaceFirst("^[^ ]*", "");
    }

    /** The modules this one imports from (modpost's depends=), empty when only the kernel. */
    public List<String> depends() {
        String d = info("depends");
        if (d == null) return Collections.emptyList();
        List<String> out = new ArrayList<>();
        for (String s : d.split(",")) if (!s.isEmpty()) out.add(s);
        return out;
    }
}
