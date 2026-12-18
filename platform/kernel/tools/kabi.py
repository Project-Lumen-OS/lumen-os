#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-2.0
"""Kernel identity of an arm64 Android kernel Image (or a boot image): banner parts, embedded config, the exported
symbol CRC table (ksymtab + kcrctab, 5.15 PREL32 layout), and the check of kernel modules (vermagic, __versions)
against it. Read-only analysis tool.

kabi.py id KERNEL|BOOT...           banner, sizes, config digest, ABI digest
kabi.py table KERNEL|BOOT           the table: gpl name ns crc
kabi.py mods KERNEL|BOOT KO...      check modules (vermagic + every CRC against kernel or other modules' exports)
kabi.py config KERNEL|BOOT          the embedded config text
kabi.py diff A B                    byte ranges that differ between two kernels
"""
import gzip, hashlib, re, struct, sys, zlib

def kernel_bytes(path):
    d = open(path, 'rb').read()
    if d[:8] == b'ANDROID!':
        ks = struct.unpack_from('<I', d, 8)[0]
        ver = struct.unpack_from('<I', d, 40)[0]
        page = 4096 if ver >= 3 else struct.unpack_from('<I', d, 36)[0]
        return d[page:page + ks]
    return d

def banner(k):
    m = re.search(rb'Linux version [0-9]', k)
    if not m: return None
    e = m.start()
    while e < len(k) and k[e] not in (0, 10): e += 1
    return k[m.start():e].decode('ascii', 'replace'), m.start(), k[e:e + 2]

def split_banner(b):
    # Linux version REL (USER@HOST) (COMPILER) #N STAMP
    m = re.match(r'Linux version (\S+) \((\S+)\) \((.*)\) (#\S+ .*)$', b)
    return m.groups() if m else None

def config(k):
    a = k.find(b'IKCFG_ST')
    if a < 0: return None
    e = k.find(b'IKCFG_ED', a)
    return gzip.decompress(k[a + 8:e]).decode()

def ident(b, at):
    if at <= 0 or at >= len(b): return None
    c = b[at]
    if not (c == 95 or 65 <= c <= 90 or 97 <= c <= 122): return None
    e = b.find(b'\0', at, at + 200)
    if e < 0: return None
    s = b[at:e]
    if not re.fullmatch(rb'[A-Za-z_][A-Za-z0-9_.$]*', s): return None
    return s.decode()

def table(k):
    n = len(k)
    # name field of a candidate entry at p is at p+4
    good = bytearray(n // 4 + 1)
    for p in range(0, n - 12, 4):
        off = struct.unpack_from('<i', k, p + 4)[0]
        q = p + 4 + off
        if 0 < q < n:
            c = k[q]
            if c == 95 or 65 <= c <= 90 or 97 <= c <= 122:
                good[p // 4] = 1
    best = (0, 0)
    for r in range(3):
        run = 0; start = 0
        i = r
        while i < len(good):
            if good[i]:
                if run == 0: start = i
                run += 1
            else:
                if run > best[1]: best = (start, run)
                run = 0
            i += 3
        if run > best[1]: best = (start, run)
    start, cnt = best[0] * 4, best[1]
    ents = []
    for j in range(cnt):
        p = start + 12 * j
        vo, no, so = struct.unpack_from('<iii', k, p)
        name = ident(k, p + 4 + no)
        ns_at = p + 8 + so
        ns = '' if k[ns_at] == 0 else ident(k, ns_at)
        if name is None or ns is None: raise SystemExit('bad entry at %x' % p)
        ents.append((name, ns, p + 4 + no))
    resets = [j for j in range(1, cnt) if ents[j][0].encode() < ents[j - 1][0].encode()]
    if len(resets) > 1: raise SystemExit('more than one sort reset: %s' % resets[:5])
    nnorm = resets[0] if resets else cnt
    crc_at = start + 12 * cnt
    crcs = struct.unpack_from('<%dI' % cnt, k, crc_at)
    strings_lo = min(e[2] for e in ents)
    return dict(start=start, count=cnt, normal=nnorm, crc_at=crc_at, strings_lo=strings_lo,
                rows=[('gpl' if j >= nnorm else 'std', ents[j][0], ents[j][1], crcs[j]) for j in range(cnt)])

def abi_digest(t):
    h = hashlib.sha256()
    for g, name, ns, crc in t['rows']: h.update(('%s %s %s %08x\n' % (g, name, ns, crc)).encode())
    return h.hexdigest()

def cmd_id(paths):
    for p in paths:
        k = kernel_bytes(p)
        b, at, end = banner(k)
        cfg = config(k)
        t = table(k)
        print('==', p)
        print(' kernel sha256', hashlib.sha256(k).hexdigest(), 'size', len(k))
        print(' banner at %d ends %r' % (at, end))
        print(' banner', b)
        print(' parts', split_banner(b))
        print(' config', 'none' if cfg is None else hashlib.sha256(cfg.encode()).hexdigest())
        print(' ksymtab at %x: %d entries (%d std, %d gpl), kcrctab at %x, strings from %x (crc end %x)' % (
            t['start'], t['count'], t['normal'], t['count'] - t['normal'], t['crc_at'], t['strings_lo'], t['crc_at'] + 4 * t['count']))
        print(' abi', abi_digest(t))

def elf_sections(d):
    shoff = struct.unpack_from('<Q', d, 0x28)[0]
    shentsize, shnum, shstrndx = struct.unpack_from('<HHH', d, 0x3a)
    secs = []
    for i in range(shnum):
        o = shoff + i * shentsize
        name, typ, flags, addr, off, size = struct.unpack_from('<IIQQQQ', d, o)
        secs.append([name, typ, off, size])
    so = secs[shstrndx][2]
    out = {}
    for name, typ, off, size in secs:
        nm = d[so + name:d.index(b'\0', so + name)].decode()
        out[nm] = d[off:off + size]
    return out

def cmd_mods(kpath, kos):
    k = kernel_bytes(kpath)
    t = table(k)
    rel = split_banner(banner(k)[0])[0]
    kcrc = {name: crc for g, name, ns, crc in t['rows']}
    mods = {}
    exp = {}
    for ko in kos:
        d = open(ko, 'rb').read()
        s = elf_sections(d)
        info = dict(x.split('=', 1) for x in s.get('.modinfo', b'').decode('ascii', 'replace').split('\0') if '=' in x)
        vers = s.get('__versions', b'')
        need = [(struct.unpack_from('<Q', vers, o)[0], vers[o + 8:vers.index(b'\0', o + 8)].decode()) for o in range(0, len(vers), 64)]
        mods[ko] = (info.get('vermagic'), need)
        # module exports: __ksymtab_strings names + __kcrctab
        ks = s.get('__ksymtab_strings', b'')
        for nm in (x.decode() for x in ks.split(b'\0') if x):
            exp.setdefault(nm, ko)
    bad_magic = [m for m, (vm, _) in mods.items() if not vm or vm.split(' ')[0] != rel]
    miss = []; mism = []; okk = 0; viamod = 0
    for m, (vm, need) in mods.items():
        for crc, name in need:
            if name in kcrc:
                if kcrc[name] != (crc & 0xffffffff): mism.append((m.split('/')[-1], name, hex(crc), hex(kcrc[name])))
                else: okk += 1
            elif name in exp: viamod += 1
            else: miss.append((m.split('/')[-1], name))
    print('kernel', kpath, 'release', rel)
    print('modules', len(mods), 'vermagic other than release:', len(bad_magic), bad_magic[:3])
    print('crc refs to the kernel: equal', okk, 'differ', len(mism), 'to other modules', viamod, 'nowhere', len(miss))
    for x in mism[:20]: print('  DIFF', x)
    for x in miss[:20]: print('  MISSING', x)
    vms = set(vm for vm, _ in mods.values())
    print('vermagic values', vms)

def cmd_diff(a, b):
    ka, kb = kernel_bytes(a), kernel_bytes(b)
    print('sizes', len(ka), len(kb))
    n = min(len(ka), len(kb))
    i = 0; ranges = []
    while i < n:
        if ka[i] != kb[i]:
            j = i
            while j < n and (ka[j] != kb[j] or (j + 16 < n and ka[j:j + 16] != kb[j:j + 16])): j += 1
            ranges.append((i, j)); i = j
        else: i += 1
    tot = sum(e - s for s, e in ranges)
    print('ranges', len(ranges), 'bytes', tot)
    for s, e in ranges[:40]: print('  %x..%x (%d) a=%s b=%s' % (s, e, e - s, ka[s:min(e, s + 24)].hex(), kb[s:min(e, s + 24)].hex()))

if __name__ == '__main__':
    c = sys.argv[1]
    if c == 'id': cmd_id(sys.argv[2:])
    elif c == 'table':
        for r in table(kernel_bytes(sys.argv[2]))['rows']: print('%s %s %s %08x' % r)
    elif c == 'mods': cmd_mods(sys.argv[2], sys.argv[3:])
    elif c == 'config': print(config(kernel_bytes(sys.argv[2])))
    elif c == 'diff': cmd_diff(sys.argv[2], sys.argv[3])
