// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A kernel module file for the tests: a little-endian relocatable ELF (64-bit aarch64 or 32-bit arm) with the sections
 * the kernel reads before it runs a module (.modinfo, __versions, .gnu.linkonce.this_module, .symtab / .strtab), laid
 * out as modpost and the linker write them. Defaults = a good Lumen port client of profile "k64" (module_layout
 * 834ce987, struct module 896).
 */
final class TestKo {
    boolean is64 = true;
    int machine = KoFile.EM_AARCH64;
    int type = KoFile.ET_REL;
    long thisModule = 896;
    final Map<String, String> modinfo = new LinkedHashMap<>();
    final Map<String, Long> versions = new LinkedHashMap<>();
    final List<String> undefined = new ArrayList<>();
    /** the section (its number below) that lies behind the section headers, up to the very end of the file; 0 = none */
    int last;
    /** empty sections more */
    int spare;
    /** extra .modinfo entries (a key may repeat: import_ns) */
    final List<String> extraInfo = new ArrayList<>();

    TestKo() {
        modinfo.put("license", "GPL");
        modinfo.put("depends", "lumen_port");
        modinfo.put("name", "lumen_test");
        modinfo.put("vermagic", "5.15.192-android14-11-gaaaa-dirty SMP preempt mod_unload modversions aarch64");
        extraInfo.add("import_ns=LUMEN_PORT");
        versions.put("module_layout", 0x834ce987L);
        versions.put("lumen_port_v1_register", 0x11111111L);
        versions.put("printk", 0x22222222L);
        undefined.add("lumen_port_v1_register");
        undefined.add("printk");
    }

    static TestKo stock() {
        TestKo k = new TestKo();
        k.modinfo.put("name", "stock_drv");
        k.modinfo.put("depends", "");
        k.modinfo.put("license", "Proprietary");
        k.modinfo.put("vermagic", "5.15.192-android14-11-gbbbb-dirty SMP preempt mod_unload modversions aarch64");
        k.extraInfo.clear();
        k.versions.remove("lumen_port_v1_register");
        k.undefined.remove("lumen_port_v1_register");
        return k;
    }

    TestKo arm32() {
        is64 = false;
        machine = KoFile.EM_ARM;
        return this;
    }

    byte[] bytes() {
        // section contents
        ByteArrayOutputStream info = new ByteArrayOutputStream();
        for (Map.Entry<String, String> e : modinfo.entrySet()) cstr(info, e.getKey() + "=" + e.getValue());
        for (String s : extraInfo) cstr(info, s);
        int crcLen = is64 ? 8 : 4;
        ByteBuffer ver = le(versions.size() * KoFile.VERSION_ENTRY);
        for (Map.Entry<String, Long> e : versions.entrySet()) {
            int at = ver.position();
            if (is64) ver.putLong(e.getValue());
            else ver.putInt((int) (long) e.getValue());
            byte[] n = e.getKey().getBytes(StandardCharsets.UTF_8);
            ver.put(n);
            ver.position(at + KoFile.VERSION_ENTRY);
        }
        ByteArrayOutputStream strtab = new ByteArrayOutputStream();
        strtab.write(0);
        int symSize = is64 ? 24 : 16;
        List<String> syms = new ArrayList<>(undefined);
        syms.add("__this_module");
        ByteBuffer symtab = le(symSize * (syms.size() + 1));
        symtab.position(symSize);
        for (String s : syms) {
            int nameOff = strtab.size();
            cstr(strtab, s);
            int shndx = "__this_module".equals(s) ? 4 : 0;
            int at = symtab.position();
            symtab.putInt(nameOff);
            if (is64) {
                symtab.put((byte) 0x10).put((byte) 0).putShort((short) shndx).putLong(0).putLong(0);
            } else {
                symtab.putInt(0).putInt(0).put((byte) 0x10).put((byte) 0).putShort((short) shndx);
            }
            symtab.position(at + symSize);
        }
        String[] names = {"", ".shstrtab", ".modinfo", "__versions", ".gnu.linkonce.this_module", ".symtab", ".strtab"};
        ByteArrayOutputStream shstr = new ByteArrayOutputStream();
        int[] nameOff = new int[names.length];
        for (int i = 0; i < names.length; i++) {
            nameOff[i] = shstr.size();
            cstr(shstr, names[i]);
        }
        byte[][] data = {new byte[0], shstr.toByteArray(), info.toByteArray(), ver.array(),
                new byte[(int) thisModule], symtab.array(), strtab.toByteArray()};
        int[] types = {0, 3, 1, 1, 1, KoFile.SHT_SYMTAB, 3};
        int ehsize = is64 ? 64 : 52, shentsize = is64 ? 64 : 40;
        int[] off = new int[names.length];
        int pos = ehsize;
        for (int i = 0; i < names.length; i++) {
            if (i == last) continue;
            off[i] = pos;
            pos += data[i].length;
        }
        int shoff = (pos + 7) & ~7, shnum = names.length + spare, end = shoff + shentsize * shnum;
        if (last != 0) off[last] = end;
        ByteBuffer b = le(last == 0 ? end : end + data[last].length);
        b.put(new byte[] {0x7f, 'E', 'L', 'F', (byte) (is64 ? 2 : 1), 1, 1});
        b.position(16);
        b.putShort((short) type).putShort((short) machine).putInt(1);
        if (is64) {
            b.putLong(0).putLong(0).putLong(shoff).putInt(0).putShort((short) ehsize).putShort((short) 0)
                    .putShort((short) 0).putShort((short) shentsize).putShort((short) shnum).putShort((short) 1);
        } else {
            b.putInt(0).putInt(0).putInt(shoff).putInt(0).putShort((short) ehsize).putShort((short) 0)
                    .putShort((short) 0).putShort((short) shentsize).putShort((short) shnum).putShort((short) 1);
        }
        for (int i = 0; i < names.length; i++) {
            b.position(off[i]);
            b.put(data[i]);
        }
        for (int i = 0; i < names.length; i++) {
            b.position(shoff + i * shentsize);
            int link = i == 5 ? 6 : 0;
            long entsize = i == 5 ? symSize : 0;
            long size = i == 0 ? 0 : data[i].length;
            if (is64) {
                b.putInt(nameOff[i]).putInt(types[i]).putLong(0).putLong(0).putLong(i == 0 ? 0 : off[i]).putLong(size)
                        .putInt(link).putInt(0).putLong(1).putLong(entsize);
            } else {
                b.putInt(nameOff[i]).putInt(types[i]).putInt(0).putInt(0).putInt(i == 0 ? 0 : off[i]).putInt((int) size)
                        .putInt(link).putInt(0).putInt(1).putInt((int) entsize);
            }
        }
        return b.array();
    }

    private static ByteBuffer le(int n) {
        return ByteBuffer.allocate(n).order(ByteOrder.LITTLE_ENDIAN);
    }

    private static void cstr(ByteArrayOutputStream o, String s) {
        byte[] b = s.getBytes(StandardCharsets.UTF_8);
        o.write(b, 0, b.length);
        o.write(0);
    }
}
