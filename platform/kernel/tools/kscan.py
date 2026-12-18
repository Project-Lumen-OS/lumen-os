#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-2.0
"""kscan.py OUTDIR FILE...: runtime module-loading profile of stock kernels. Read-only analysis.

FILE = boot image (Android header v0..v4) or a raw kernel (arm64 Image, arm32 Image/zImage, gzip).
Per distinct kernel (sha256 of the raw kernel) writes OUTDIR/<tag>/:
  profile.json   banner, arch, header cmdline + dtb /chosen bootargs, module/sig/lockdown/selinux config options,
                 signing-key evidence, ksymtab count + ABI digest, ramdisk modules (vermagic, this_module size,
                 init/exit offsets, module_layout CRC)
  Module.symvers the kernel's own export table (crc, name, vmlinux, kind, namespace) read from __ksymtab/__kcrctab
  ref.ko         one ramdisk module (reference for struct module layout), when the ramdisk has one
  config         the embedded IKCONFIG
and prints one summary line per input.
"""
import gzip, hashlib, json, lzma, os, re, struct, sys, zlib

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import kabi  # arm64 PREL32 ksymtab reader (kabi.py next to this file)

OPTS = ('MODULES', 'MODULE_UNLOAD', 'MODULE_FORCE_LOAD', 'MODULE_FORCE_UNLOAD', 'MODVERSIONS', 'ASM_MODVERSIONS',
        'MODULE_SRCVERSION_ALL', 'MODULE_SIG', 'MODULE_SIG_FORCE', 'MODULE_SIG_ALL', 'MODULE_SIG_SHA1',
        'MODULE_SIG_SHA256', 'MODULE_SIG_SHA512', 'MODULE_SIG_HASH', 'MODULE_SIG_KEY', 'MODULE_SIG_PROTECT',
        'MODULE_SCMVERSION', 'MODULE_COMPRESS', 'MODULE_COMPRESS_NONE', 'MODULE_ALLOW_BTF_MISMATCH',
        'TRIM_UNUSED_KSYMS', 'UNUSED_KSYMS_WHITELIST', 'SYSTEM_TRUSTED_KEYRING', 'SYSTEM_TRUSTED_KEYS',
        'SYSTEM_DATA_VERIFICATION', 'SECURITY_LOCKDOWN_LSM', 'SECURITY_LOCKDOWN_LSM_EARLY',
        'LOCK_DOWN_KERNEL_FORCE_NONE', 'LOCK_DOWN_KERNEL_FORCE_INTEGRITY', 'LOCK_DOWN_KERNEL_FORCE_CONFIDENTIALITY',
        'SECURITY_LOADPIN', 'SECURITY_LOADPIN_ENFORCE', 'SECURITY_SELINUX', 'SECURITY_SELINUX_DEVELOP',
        'SECURITY_SELINUX_BOOTPARAM', 'SECURITY_SELINUX_DISABLE', 'LSM', 'DEFAULT_SECURITY_SELINUX',
        'STATIC_USERMODEHELPER', 'STATIC_USERMODEHELPER_PATH', 'KALLSYMS', 'KALLSYMS_ALL', 'KPROBES', 'FTRACE',
        'CFI_CLANG', 'CFI_PERMISSIVE', 'LTO_CLANG_THIN', 'LTO_CLANG_FULL', 'SHADOW_CALL_STACK', 'STACKPROTECTOR',
        'STACKPROTECTOR_STRONG', 'STRICT_MODULE_RWX', 'ARM64', 'ARM', 'VMSPLIT_3G', 'PAGE_OFFSET', 'ARM_MODULE_PLTS',
        'ARM64_MODULE_PLTS', 'RANDOMIZE_BASE', 'ANDROID_VENDOR_HOOKS', 'DEBUG_INFO_BTF', 'DEBUG_INFO_BTF_MODULES',
        'IKHEADERS', 'IKCONFIG_PROC', 'CC_VERSION_TEXT', 'LOCALVERSION', 'LOCALVERSION_AUTO', 'SMP', 'PREEMPT',
        'THUMB2_KERNEL', 'ARM_UNWIND', 'KASAN', 'GCOV_KERNEL', 'MODULE_UNLOAD_TAINT_TRACKING', 'PROC_KCORE',
        'DEVMEM', 'STRICT_DEVMEM', 'KEXEC', 'BPF_SYSCALL', 'KPROBE_EVENTS', 'LIVEPATCH', 'SECURITY_YAMA')


# ------------------------------------------------------------------ decompressors
def lz4_block(src, out=None):
    out = bytearray() if out is None else out
    i = 0; n = len(src)
    while i < n:
        tok = src[i]; i += 1
        ln = tok >> 4
        if ln == 15:
            while True:
                b = src[i]; i += 1; ln += b
                if b != 255: break
        out += src[i:i + ln]; i += ln
        if i >= n: break
        off = src[i] | (src[i + 1] << 8); i += 2
        ml = tok & 15
        if ml == 15:
            while True:
                b = src[i]; i += 1; ml += b
                if b != 255: break
        ml += 4
        st = len(out) - off
        if off >= ml:
            out += out[st:st + ml]
        else:
            for k in range(ml): out.append(out[st + k])
    return out


def lz4_any(d):
    m = struct.unpack_from('<I', d, 0)[0]
    out = bytearray()
    if m == 0x184C2102:  # legacy
        i = 4
        while i + 4 <= len(d):
            sz = struct.unpack_from('<I', d, i)[0]
            if sz == 0x184C2102: i += 4; continue
            if sz == 0 or i + 4 + sz > len(d): break
            lz4_block(d[i + 4:i + 4 + sz], out); i += 4 + sz
        return bytes(out)
    if m == 0x184D2204:  # frame
        flg = d[4]; i = 6
        if flg & 8: i += 8
        if flg & 1: i += 4
        i += 1
        while i + 4 <= len(d):
            sz = struct.unpack_from('<I', d, i)[0]; i += 4
            if sz == 0: break
            raw = sz & 0x80000000; sz &= 0x7fffffff
            blk = d[i:i + sz]; i += sz
            if raw: out += blk
            else: lz4_block(blk, out)
            if flg & 0x10: i += 4
        return bytes(out)
    raise ValueError('not lz4')


def unpack_any(d):
    """raw bytes of a gzip/lz4/xz/plain blob"""
    if d[:2] == b'\x1f\x8b':
        return zlib.decompressobj(31).decompress(d)
    if d[:4] in (b'\x02\x21\x4c\x18', b'\x04\x22\x4d\x18'):
        return lz4_any(d)
    if d[:6] == b'\xfd7zXZ\x00':
        return lzma.LZMADecompressor().decompress(d)
    return d


def arm32_zimage(d):
    """payload of an arm32 zImage (magic 0x016f2818 at 0x24); the first stream that decodes to a kernel"""
    for sig in (b'\x1f\x8b\x08', b'\x02\x21\x4c\x18', b'\xfd7zXZ\x00'):
        p = d.find(sig, 0x30)
        while 0 <= p < 0x100000:
            try:
                k = unpack_any(d[p:])
                if b'Linux version' in k:
                    return k
            except Exception:
                pass
            p = d.find(sig, p + 1)
    return None


# ------------------------------------------------------------------ boot image
def boot_parts(d):
    if d[:8] != b'ANDROID!':
        return None
    ver = struct.unpack_from('<I', d, 40)[0]
    r = {'header_version': ver}
    if ver >= 3:
        ks, rs = struct.unpack_from('<II', d, 8)
        page = 4096
        cmd = d[44:44 + 1536]
        r['cmdline'] = cmd.split(b'\0')[0].decode('latin-1')
        k_off = page
        r_off = k_off + (ks + page - 1) // page * page
        r['kernel'] = d[k_off:k_off + ks]; r['ramdisk'] = d[r_off:r_off + rs]
        return r
    ks, ka, rs, ra, ss, sa, ta, page = struct.unpack_from('<8I', d, 8)
    r['cmdline'] = (d[64:64 + 512].split(b'\0')[0] + d[608:608 + 1024].split(b'\0')[0]).decode('latin-1')
    r['load'] = {'kernel_addr': hex(ka), 'ramdisk_addr': hex(ra), 'tags_addr': hex(ta), 'page': page}
    up = lambda x: (x + page - 1) // page * page
    k_off = page
    r_off = k_off + up(ks)
    s_off = r_off + up(rs)
    r['kernel'] = d[k_off:k_off + ks]; r['ramdisk'] = d[r_off:r_off + rs]
    off = s_off + up(ss)
    if ver >= 1:
        rdsz = struct.unpack_from('<I', d, 1632)[0]
        off += up(rdsz)
    if ver >= 2:
        dsz = struct.unpack_from('<I', d, 1648)[0]
        r['dtb'] = d[off:off + dsz]
    return r


def fdt_chosen(dtb):
    """{prop: value} of /chosen of the first FDT in dtb (strings only)"""
    if dtb is None or dtb[:4] != b'\xd0\x0d\xfe\xed':
        return {}
    tot, ost, ostr = struct.unpack_from('>III', dtb, 4)
    p = ost; depth = 0; path = []; res = {}
    while p < tot:
        tag = struct.unpack_from('>I', dtb, p)[0]; p += 4
        if tag == 1:
            e = dtb.index(b'\0', p); nm = dtb[p:e].decode('latin-1'); p = (e + 4) & ~3
            path.append(nm)
        elif tag == 2:
            path.pop()
        elif tag == 3:
            ln, no = struct.unpack_from('>II', dtb, p); p += 8
            val = dtb[p:p + ln]; p = (p + ln + 3) & ~3
            if path == ['', 'chosen']:
                e = dtb.index(b'\0', ostr + no)
                res[dtb[ostr + no:e].decode()] = val.rstrip(b'\0').decode('latin-1', 'replace')
        elif tag == 4:
            continue
        elif tag == 9:
            break
    return res


def cpio_files(blob):
    """{name: bytes} of a newc cpio (possibly several concatenated archives)"""
    out = {}; p = 0
    while p + 110 <= len(blob):
        if blob[p:p + 6] not in (b'070701', b'070702'):
            q = blob.find(b'0707', p + 1)
            if q < 0: break
            p = q; continue
        f = [int(blob[p + 6 + 8 * i:p + 14 + 8 * i], 16) for i in range(13)]
        nsz, fsz, mode = f[11], f[6], f[1]
        nm = blob[p + 110:p + 110 + nsz - 1].decode('latin-1')
        p = (p + 110 + nsz + 3) & ~3
        if nm == 'TRAILER!!!':
            p = (p + 3) & ~3
            continue
        if (mode & 0o170000) == 0o100000:
            out[nm] = blob[p:p + fsz]
        p = (p + fsz + 3) & ~3
    return out


# ------------------------------------------------------------------ kernel tables
def arm32_table(k, rel):
    """{name: (crc, gpl, ns)} of an arm32 kernel: absolute ksymtab entries (5.x: value,name,namespace = 12 B;
    4.x: value,name = 8 B) followed by __kcrctab. Base address found by trying the usual ones."""
    ent = 12 if not rel.startswith('4.') else 8
    ident = re.compile(rb'[A-Za-z_][A-Za-z0-9_.$]*\Z')
    best = None
    n = len(k)
    for base in (0xc0008000, 0xc0208000, 0xc0108000, 0x80008000, 0xc0000000, 0xbf000000 + 0x1008000):
        end = base + n
        def cs(va):
            o = va - base
            if o <= 0 or o >= n: return None
            e = k.find(b'\0', o, o + 200)
            if e <= o: return None
            s = k[o:e]
            return s.decode() if ident.match(s) else None
        for phase in range(0, ent, 4):
            i = phase; start = None; names = []
            while i + ent <= n:
                w = struct.unpack_from('<%dI' % (ent // 4), k, i)
                s = cs(w[1]) if base <= w[1] < end else None
                okns = True
                if s is not None and ent == 12 and w[2] != 0:
                    o2 = w[2] - base
                    okns = 0 <= o2 < n and (k[o2] == 0 or cs(w[2]) is not None)
                if s is not None and okns:
                    if start is None: start = i; names = []
                    names.append((s, w[2] if ent == 12 else 0))
                else:
                    if start is not None and len(names) > 1000 and (best is None or len(names) > len(best[2])):
                        best = (base, start, names)
                    start = None
                i += ent
                if start is None and best is None and i > n:  # pragma: no cover
                    break
        if best and len(best[2]) > 3000:
            break
    if not best:
        raise ValueError('no arm32 ksymtab')
    base, start, names = best
    resets = [j for j in range(1, len(names)) if names[j][0].encode() < names[j - 1][0].encode()]
    # 4.19 Play 6 has one duplicate (add_timestamp) giving an extra "reset" of equal names: keep strict resets only
    resets = [j for j in resets if names[j][0] != names[j - 1][0]]
    nnorm = resets[0] if resets else len(names)
    cnt = len(names)
    crcs = struct.unpack_from('<%dI' % cnt, k, start + ent * cnt)
    def nsname(p):
        if not p: return ''
        o = p - base; e = k.find(b'\0', o, o + 200); return k[o:e].decode()
    t = {}
    for j, (nm, nsp) in enumerate(names):
        t.setdefault(nm, (crcs[j], j >= nnorm, nsname(nsp)))
    return t, {'base': hex(base), 'ksymtab_off': hex(start), 'entries': cnt, 'gpl_from': nnorm,
               'resets': resets[:4]}


# ------------------------------------------------------------------ modules
def ko_info(d):
    """vermagic, this_module size, init/exit offsets, module_layout crc of an ELF32/ELF64 module"""
    cls = d[4]
    if cls == 2:
        shoff = struct.unpack_from('<Q', d, 0x28)[0]; shentsize, shnum, shstrndx = struct.unpack_from('<HHH', d, 0x3a)
        def sh(i):
            return struct.unpack_from('<IIQQQQIIQQ', d, shoff + i * shentsize)
    else:
        shoff = struct.unpack_from('<I', d, 0x20)[0]; shentsize, shnum, shstrndx = struct.unpack_from('<HHH', d, 0x2e)
        def sh(i):
            return struct.unpack_from('<10I', d, shoff + i * shentsize)
    secs = []
    for i in range(shnum):
        nm, typ, fl, ad, off, size, link, info, al, es = sh(i)
        secs.append(dict(nm=nm, type=typ, off=off, size=size, link=link, info=info))
    so = secs[shstrndx]['off']
    for s in secs:
        s['name'] = d[so + s['nm']:d.index(b'\0', so + s['nm'])].decode()
    by = {s['name']: s for s in secs}
    info = {}
    mi = by.get('.modinfo')
    if mi:
        for x in d[mi['off']:mi['off'] + mi['size']].split(b'\0'):
            if b'=' in x:
                a, b = x.decode('latin-1').split('=', 1); info.setdefault(a, b)
    vers = {}
    v = by.get('__versions')
    if v:
        for o in range(v['off'], v['off'] + v['size'], 64):
            crc = struct.unpack_from('<Q' if cls == 2 else '<I', d, o)[0] & 0xffffffff
            no = o + (8 if cls == 2 else 4)
            vers[d[no:d.index(b'\0', no)].decode()] = crc
    tm = by.get('.gnu.linkonce.this_module')
    tmi = secs.index(tm) if tm else None
    st = next(s for s in secs if s['type'] == 2)
    strtab = secs[st['link']]
    esz = 24 if cls == 2 else 16
    symname = {}
    for i in range(st['size'] // esz):
        o = st['off'] + esz * i
        no = struct.unpack_from('<I', d, o)[0]
        symname[i] = d[strtab['off'] + no:d.index(b'\0', strtab['off'] + no)].decode() if no else ''
    ie = {}
    for s in secs:
        if s['type'] in (4, 9) and s['info'] == tmi:
            rs = (24 if s['type'] == 4 else 16) if cls == 2 else (12 if s['type'] == 4 else 8)
            for o in range(s['off'], s['off'] + s['size'], rs):
                if cls == 2:
                    r_off, r_info = struct.unpack_from('<QQ', d, o); si = r_info >> 32
                else:
                    r_off, r_info = struct.unpack_from('<II', d, o); si = r_info >> 8
                nm = symname.get(si, '')
                if nm in ('init_module', 'cleanup_module'):
                    ie[nm] = r_off
    return {'vermagic': info.get('vermagic'), 'name': info.get('name'), 'license': info.get('license'),
            'this_module_size': tm['size'] if tm else None, 'init_exit': ie,
            'module_layout': ('%08x' % vers['module_layout']) if 'module_layout' in vers else None,
            'versions': len(vers), 'signed': d.endswith(b'~Module signature appended~\n'),
            'elf': 'ELF64' if cls == 2 else 'ELF32'}


def main():
    outdir = sys.argv[1]
    os.makedirs(outdir, exist_ok=True)
    seen = {}
    for path in sys.argv[2:]:
        try:
            d = open(path, 'rb').read()
        except Exception as e:
            print('ERR', path, e); continue
        bp = boot_parts(d)
        k = bp['kernel'] if bp else d
        if k[:2] == b'\x1f\x8b':
            k = unpack_any(k)
        arch = None
        if len(k) > 0x40 and k[0x38:0x3c] == b'ARM\x64':
            arch = 'arm64'
        elif len(k) > 0x30 and struct.unpack_from('<I', k, 0x24)[0] == 0x016f2818:
            arch = 'arm32'
            z = arm32_zimage(k)
            if z: k = z
        else:
            arch = 'arm32?'
        h = hashlib.sha256(k).hexdigest()
        b = kabi.banner(k)
        ban = b[0] if b else None
        rel = ban.split()[2] if ban else '?'
        if arch == 'arm32?' and ban:
            arch = 'arm32'
        cfg = kabi.config(k) or ''
        vals = dict(re.findall(r'^CONFIG_(\w+)=(.*)$', cfg, re.M))
        opts = {o: vals.get(o, 'n') for o in OPTS}
        tag = '%s_%s' % (rel, h[:8])
        prof = seen.get(h)
        if prof is None:
            od = os.path.join(outdir, tag); os.makedirs(od, exist_ok=True)
            open(os.path.join(od, 'config'), 'w').write(cfg)
            tinfo = {}
            try:
                if arch == 'arm64':
                    t = kabi.table(k)
                    tab = {}
                    for (g, n, ns, c) in t['rows']:
                        tab.setdefault(n, (c, g == 'gpl', ns))
                    tinfo = {'count': t['count'], 'abi': kabi.abi_digest(t)[:8]}
                else:
                    tab, tinfo = arm32_table(k, rel)
                    tinfo['count'] = len(tab)
                    tinfo['abi'] = hashlib.sha256(''.join('%s %08x %d %s\n' % (n, c, g, ns) for n, (c, g, ns) in
                                                          sorted(tab.items())).encode()).hexdigest()[:8]
                with open(os.path.join(od, 'Module.symvers'), 'w') as f:
                    for n, (c, g, ns) in sorted(tab.items()):
                        f.write('0x%08x\t%s\tvmlinux\t%s\t%s\n' % (c, n, 'EXPORT_SYMBOL_GPL' if g else 'EXPORT_SYMBOL', ns))
                tinfo['module_layout'] = '%08x' % tab['module_layout'][0] if 'module_layout' in tab else None
            except BaseException as e:
                tinfo = {'error': str(e)[:200]}
            keys = {'autogen_key_string': k.count(b'Build time autogenerated kernel key'),
                    'x509_hint': k.count(b'Build time autogenerated kernel key') > 0}
            prof = {'tag': tag, 'sha256': h, 'banner': ban, 'release': rel, 'arch': arch, 'config_sha': hashlib.sha256(cfg.encode()).hexdigest()[:8] if cfg else None,
                    'opts': opts, 'ksym': tinfo, 'keys': keys, 'inputs': []}
            seen[h] = prof
        ent = {'path': path}
        if bp:
            ent['cmdline'] = bp.get('cmdline')
            ent['header_version'] = bp['header_version']
            ch = fdt_chosen(bp.get('dtb'))
            if ch:
                ent['dtb_chosen'] = {k_: v for k_, v in ch.items() if k_ in ('bootargs', 'bootargs_ext')}
            rd = bp.get('ramdisk') or b''
            try:
                files = cpio_files(unpack_any(rd)) if rd else {}
            except Exception as e:
                files = {}; ent['ramdisk_err'] = str(e)[:100]
            kos = sorted(n for n in files if n.endswith('.ko'))
            ent['ramdisk_ko'] = len(kos)
            if kos:
                od = os.path.join(outdir, prof['tag'])
                ref = os.path.join(od, 'ref.ko')
                if not os.path.exists(ref):
                    # smallest module: the plainest reference
                    pick = min(kos, key=lambda n: len(files[n]))
                    open(ref, 'wb').write(files[pick]); prof['ref_ko'] = pick
                infos = {}
                for n in kos:
                    try:
                        infos[os.path.basename(n)] = ko_info(files[n])
                    except Exception as e:
                        infos[os.path.basename(n)] = {'err': str(e)[:80]}
                ent['ramdisk_mod_summary'] = {
                    'vermagic_tails': sorted({(i.get('vermagic') or '').split(' ', 1)[-1] for i in infos.values()}),
                    'this_module_sizes': sorted({i.get('this_module_size') or 0 for i in infos.values()}),
                    'init_exit': sorted({json.dumps(i.get('init_exit'), sort_keys=True) for i in infos.values()}),
                    'module_layout': sorted({i.get('module_layout') or '-' for i in infos.values()}),
                    'signed': sum(1 for i in infos.values() if i.get('signed'))}
            for n in ('modules.load', 'lib/modules/modules.load'):
                if n in files: ent['ramdisk_modules_load'] = files[n].decode().split()
        prof['inputs'].append(ent)
        print('%-58s %-7s %s ksym=%s/%s MODVERSIONS=%s SIG=%s FORCE=%s LOCKDOWN=%s %s' % (
            prof['tag'], arch, (ban or '?')[:0], prof['ksym'].get('count'), prof['ksym'].get('abi'),
            opts['MODVERSIONS'], opts['MODULE_SIG'], opts['MODULE_SIG_FORCE'], opts['SECURITY_LOCKDOWN_LSM'], path))
    for h, p in seen.items():
        json.dump(p, open(os.path.join(outdir, p['tag'], 'profile.json'), 'w'), indent=1, sort_keys=True)


if __name__ == '__main__':
    main()
