// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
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
    static final int SHT_SYMTAB = 2, ET_REL = 1, MAX_SECTIONS = 4096;
    private static final int SHN_UNDEF = 0;
    /** the first word of an ELF file, and the two bytes behind it: 32 or 64 bit, little-endian */
    private static final int ELF = 0x464c457f;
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
    private final Map<String, List<String>> modinfo = new HashMap<>();
    /** __versions: symbol -> CRC */
    private final Map<String, Long> versions = new HashMap<>();
    private final List<String> undefined = new ArrayList<>();
    private long thisModuleSize = -1;

    private record Section(long name, int type, long offset, long size, int link, long entry) { }

    /** All of it. Whoever reads behind its end gets an exception from it, which {@link #parse} turns into {@link Bad}. */
    private final ByteBuffer file;

    public static KoFile parse(byte[] b) throws Bad {
        if (b == null || b.length > MAX_BYTES) throw new Bad("size");
        try {
            return new KoFile(ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN));
        } catch (IndexOutOfBoundsException e) {
            throw new Bad("outside the file");
        }
    }

    private KoFile(ByteBuffer file) throws Bad {
        this.file = file;
        if (file.getInt(0) != ELF) throw new Bad("not ELF");
        int kind = u16(4);
        if (kind != LITTLE_32 && kind != LITTLE_64) throw new Bad("ELF class or byte order");
        is64 = kind == LITTLE_64;
        if (u16(16) != ET_REL) throw new Bad("not a relocatable module");
        machine = u16(18);
        int header = is64 ? 64 : 40, count = u16(is64 ? 0x3c : 0x30), names = u16(is64 ? 0x3e : 0x32);
        if (u16(is64 ? 0x3a : 0x2e) != header || count > MAX_SECTIONS || names >= count) throw new Bad("sections");
        ByteBuffer headers = part(word(is64 ? 0x28 : 0x20), (long) count * header);
        List<Section> sections = new ArrayList<>();
        for (int i = 0; i < count; i++) sections.add(section(headers.slice(i * header, header).order(ByteOrder.LITTLE_ENDIAN)));
        ByteBuffer text = part(sections.get(names));
        for (Section s : sections) {
            switch (name(text, s.name())) {
                case ".modinfo" -> modinfo(StandardCharsets.UTF_8.decode(part(s)).toString());
                case "__versions" -> versions(part(s));
                case ".gnu.linkonce.this_module" -> thisModuleSize = s.size();
                default -> {
                    if (s.type() != SHT_SYMTAB) break;
                    if (Integer.compareUnsigned(s.link(), count) >= 0) throw new Bad("symtab without its names");
                    symbols(s, part(sections.get(s.link())));
                }
            }
        }
    }

    private Section section(ByteBuffer h) {
        return is64 ? new Section(h.getInt(0) & U32, h.getInt(4), h.getLong(0x18), h.getLong(0x20), h.getInt(0x28), h.getLong(0x38))
                : new Section(h.getInt(0) & U32, h.getInt(4), h.getInt(0x10) & U32, h.getInt(0x14) & U32, h.getInt(0x18), h.getInt(0x24) & U32);
    }

    private void modinfo(String section) {
        for (String pair : section.split("\0")) {
            String[] kv = pair.split("=", 2);
            if (kv.length == 2 && !kv[0].isEmpty()) modinfo.computeIfAbsent(kv[0], k -> new ArrayList<>()).add(kv[1]);
        }
    }

    private void versions(ByteBuffer section) throws Bad {
        if (section.limit() % VERSION_ENTRY != 0) throw new Bad("__versions size");
        int crc = is64 ? 8 : 4;
        for (int at = 0; at < section.limit(); at += VERSION_ENTRY) {
            versions.put(name(section.slice(at + crc, VERSION_ENTRY - crc), 0), is64 ? section.getLong(at) : section.getInt(at) & U32);
        }
    }

    /** The undefined symbols; the first entry is the null symbol, which has no name like every other to skip. */
    private void symbols(Section s, ByteBuffer names) throws Bad {
        ByteBuffer table = part(s);
        int entry = is64 ? 24 : 16;
        if (s.entry() != entry || table.limit() % entry != 0) throw new Bad("symtab");
        for (int at = 0; at < table.limit(); at += entry) {
            long name = table.getInt(at) & U32;
            if (name != 0 && table.getShort(at + (is64 ? 6 : 14)) == SHN_UNDEF) undefined.add(name(names, name));
        }
    }

    // ---- bytes

    private static final long U32 = 0xffffffffL;

    private int u16(int at) { return file.getShort(at) & 0xffff; }

    /** An unsigned long of the kernel that the file is for. */
    private long word(int at) { return is64 ? file.getLong(at) : file.getInt(at) & U32; }

    private ByteBuffer part(Section s) throws Bad { return part(s.offset(), s.size()); }

    /** That part of the file, when all of it lies there; both numbers are unsigned. */
    private ByteBuffer part(long offset, long size) throws Bad {
        int all = file.limit();
        if (Long.compareUnsigned(offset, all) > 0 || Long.compareUnsigned(size, all - offset) > 0) throw new Bad("outside the file");
        return file.slice((int) offset, (int) size).order(ByteOrder.LITTLE_ENDIAN);
    }

    /** The name that begins at {@code at} of a table of names that each end with a 0. */
    private static String name(ByteBuffer names, long at) throws Bad {
        for (long end = at; end < names.limit(); end++) {
            if (names.get((int) end) == 0) return StandardCharsets.UTF_8.decode(names.slice((int) at, (int) (end - at))).toString();
        }
        throw new Bad("a name that does not end in its table");
    }

    // ---- what the kernel asks

    /** The size of .gnu.linkonce.this_module, -1 when the section is missing. */
    public long thisModuleSize() {
        return thisModuleSize;
    }

    /** The first .modinfo value of {@code key}, null when none. */
    public String info(String key) {
        List<String> all = infos(key);
        return all.isEmpty() ? null : all.get(0);
    }

    /** Every .modinfo value of {@code key} (import_ns can repeat), empty when none. */
    public List<String> infos(String key) {
        return modinfo.getOrDefault(key, List.of());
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
        return d == null ? List.of() : Arrays.stream(d.split(",")).filter(s -> !s.isEmpty()).toList();
    }
}
