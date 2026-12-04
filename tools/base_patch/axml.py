# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""The few manifest additions a base APK fix needs (README.md, "Manifest additions"), made in the compiled binary
AndroidManifest.xml of the base APK: the code of a fix can only replace classes, an app's components live in its
manifest.

A fix folder may hold manifest.json:
  {"ops": [ {"op": "clone", "tag": T, "name": N, "set": {ATTR: VALUE, ...}, "children": false},
            {"op": "filter", "tag": T, "name": N, "action": A} ]}
  clone   copies the element <T android:name=N> (with its children when "children" is true) right after it, or after
          the element "after": {"tag", "name"} (an activity-alias must come after its target activity: Android parses
          the manifest in order), with the android: attributes of "set" changed (a string, or true / false for a
          boolean attribute). Only attributes the element already has are changed, so the attribute set and its
          resource id order stay aapt2's.
  filter  adds to <T android:name=N> a copy of its first <intent-filter> with one action, A (its other actions
          dropped, its categories and priority kept), as the element's last child.
Every op refuses a document it was not written for: an element missing or there twice, an attribute it lacks, an
element of the new name already there. New strings are appended to the string pool, so the indices the resource map
covers (the attribute names) and every existing index stay as they were.

    python3 axml.py dump APK|AndroidManifest.xml           element tree with android: attributes (to check a result)
    python3 axml.py apply manifest.json IN.xml OUT.xml
"""
import json
import struct
import sys
import zipfile

RES_STRING_POOL, RES_XML, RES_XML_RESOURCE_MAP = 0x0001, 0x0003, 0x0180
XML_START_NS, XML_END_NS, XML_START_EL, XML_END_EL, XML_CDATA = 0x0100, 0x0101, 0x0102, 0x0103, 0x0104
ANDROID_NS = "http://schemas.android.com/apk/res/android"
T_REF, T_STRING, T_BOOL = 0x01, 0x03, 0x12
UTF8_FLAG, SORTED_FLAG = 0x100, 0x1
NONE = 0xFFFFFFFF


class Stop(Exception):
    pass


# ------------------------------------------------------------------ string pool
def _read_pool(buf, off):
    _, hsize, size, count, styles, flags, sstart, _ = struct.unpack_from("<HHIIIIII", buf, off)
    if styles:
        raise Stop("a string pool with styles: not a manifest this tool knows")
    utf8 = bool(flags & UTF8_FLAG)
    offs = struct.unpack_from("<%dI" % count, buf, off + hsize)
    base, out = off + sstart, []
    for o in offs:
        p = base + o
        if utf8:
            n = buf[p]
            p += 2 if n & 0x80 else 1
            n = buf[p]
            p += 1
            if n & 0x80:
                n = ((n & 0x7F) << 8) | buf[p]
                p += 1
            out.append(buf[p:p + n].decode("utf-8"))
        else:
            n = struct.unpack_from("<H", buf, p)[0]
            p += 2
            if n & 0x8000:
                n = ((n & 0x7FFF) << 16) | struct.unpack_from("<H", buf, p)[0]
                p += 2
            out.append(buf[p:p + 2 * n].decode("utf-16-le"))
    return out, flags, size


def _len8(n):
    return bytes([n]) if n < 0x80 else bytes([0x80 | (n >> 8), n & 0xFF])


def _write_pool(strings, flags):
    utf8 = bool(flags & UTF8_FLAG)
    data, offs = bytearray(), []
    for s in strings:
        offs.append(len(data))
        if utf8:
            b = s.encode("utf-8")
            if len(s) >= 0x8000 or len(b) >= 0x8000:
                raise Stop("string too long for the pool: %r" % s[:40])
            data += _len8(len(s)) + _len8(len(b)) + b + b"\0"
        else:
            b = s.encode("utf-16-le")
            n = len(b) // 2
            if n >= 0x8000:
                raise Stop("string too long for the pool: %r" % s[:40])
            data += struct.pack("<H", n) + b + b"\0\0"
    while len(data) % 4:
        data += b"\0"
    hsize = 28
    sstart = hsize + 4 * len(strings)
    size = sstart + len(data)
    head = struct.pack("<HHIIIIII", RES_STRING_POOL, hsize, size, len(strings), 0, flags & ~SORTED_FLAG, sstart, 0)
    return head + struct.pack("<%dI" % len(strings), *offs) + bytes(data)


# ------------------------------------------------------------------ document
class Doc:
    """A binary XML document: its strings, resource map and nodes (chunks, element starts decoded)."""

    def __init__(self, buf):
        typ, hsize, total = struct.unpack_from("<HHI", buf, 0)
        if typ != RES_XML or total != len(buf):
            raise Stop("not a binary XML document")
        off = hsize
        ctype, _, csize = struct.unpack_from("<HHI", buf, off)
        if ctype != RES_STRING_POOL:
            raise Stop("no string pool first")
        self.strings, self.flags, _ = _read_pool(buf, off)
        off += csize
        ctype, chs, csize = struct.unpack_from("<HHI", buf, off)
        if ctype != RES_XML_RESOURCE_MAP:
            raise Stop("no resource map")
        self.resmap = bytes(buf[off:off + csize])
        self.mapped = (csize - chs) // 4
        off += csize
        self.nodes = []
        while off < total:
            ctype, chs, csize = struct.unpack_from("<HHI", buf, off)
            if csize < 8 or off + csize > total:
                raise Stop("bad chunk at %d" % off)
            raw = bytes(buf[off:off + csize])
            self.nodes.append(Start(raw) if ctype == XML_START_EL else Node(ctype, raw))
            off += csize
        self.ns = self.index(ANDROID_NS)

    def index(self, s):
        try:
            return self.strings.index(s)
        except ValueError:
            return -1

    def intern(self, s):
        i = self.index(s)
        if i >= 0:
            return i
        self.strings.append(s)
        return len(self.strings) - 1

    def string(self, i):
        return self.strings[i] if 0 <= i < len(self.strings) else None

    def tag(self, n):
        return self.string(n.name) if isinstance(n, Start) else None

    def attr(self, n, key):
        """(position, raw, type, data) of the android: attribute key of element start n, None when it has none."""
        for i, a in enumerate(n.attrs):
            if a[0] == self.ns and self.string(a[1]) == key:
                return (i,) + tuple(a[2:])
        return None

    def name_of(self, n):
        a = self.attr(n, "name")
        return self.string(a[3]) if a and a[2] == T_STRING else None

    def end_of(self, i):
        """index of the end chunk of the element starting at node i"""
        depth = 0
        for j in range(i, len(self.nodes)):
            t = self.nodes[j].type
            if t == XML_START_EL:
                depth += 1
            elif t == XML_END_EL:
                depth -= 1
                if depth == 0:
                    return j
        raise Stop("element without its end")

    def find(self, tag, name):
        hits = [i for i, n in enumerate(self.nodes) if self.tag(n) == tag and self.name_of(n) == name]
        if len(hits) != 1:
            raise Stop("<%s android:name=%s> found %d times, the edit is written for exactly one" % (tag, name, len(hits)))
        return hits[0]

    def children(self, i):
        """indices of the direct child elements of the element starting at node i"""
        out, j, end = [], i + 1, self.end_of(i)
        while j < end:
            if self.nodes[j].type == XML_START_EL:
                out.append(j)
                j = self.end_of(j) + 1
            else:
                j += 1
        return out

    def set(self, n, key, value):
        a = self.attr(n, key)
        if a is None:
            raise Stop("<%s> has no android:%s to change" % (self.tag(n), key))
        pos, _raw, typ, _data = a
        if isinstance(value, bool):
            if typ != T_BOOL:
                raise Stop("android:%s of <%s> is no boolean" % (key, self.tag(n)))
            n.attrs[pos][2:] = [NONE, T_BOOL, NONE if value else 0]
        else:
            if typ != T_STRING:
                raise Stop("android:%s of <%s> is no string" % (key, self.tag(n)))
            s = self.intern(str(value))
            n.attrs[pos][2:] = [s, T_STRING, s]

    def to_bytes(self):
        pool = _write_pool(self.strings, self.flags)
        body = b"".join(n.to_bytes() for n in self.nodes)
        total = 8 + len(pool) + len(self.resmap) + len(body)
        return struct.pack("<HHI", RES_XML, 8, total) + pool + self.resmap + body


class Node:
    def __init__(self, ctype, raw):
        self.type = ctype
        self.raw = raw

    def to_bytes(self):
        return self.raw

    def copy(self):
        return Node(self.type, self.raw)


class Start(Node):
    """An element start: header (16 bytes), ns, name, attribute layout, then attributes [ns, name, raw, type, data]."""

    def __init__(self, raw):
        super().__init__(XML_START_EL, raw)
        _, chs, _ = struct.unpack_from("<HHI", raw, 0)
        self.head = raw[:chs]
        self.nsi, self.name, astart, asize, count, self.idx, self.cls, self.sty = struct.unpack_from("<IIHHHHHH", raw, chs)
        if astart != 20 or asize != 20:
            raise Stop("element layout %d/%d, not aapt2's 20/20" % (astart, asize))
        self.attrs = []
        for k in range(count):
            ans, aname, rawv, vsize, res0, typ, data = struct.unpack_from("<IIIHBBI", raw, chs + 20 + 20 * k)
            if vsize != 8 or res0 != 0:
                raise Stop("attribute value layout not aapt2's")
            self.attrs.append([ans, aname, rawv, typ, data])

    def to_bytes(self):
        ext = struct.pack("<IIHHHHHH", self.nsi, self.name, 20, 20, len(self.attrs), self.idx, self.cls, self.sty)
        at = b"".join(struct.pack("<IIIHBBI", a[0], a[1], a[2], 8, 0, a[3], a[4]) for a in self.attrs)
        size = len(self.head) + len(ext) + len(at)
        return self.head[:4] + struct.pack("<I", size) + self.head[8:] + ext + at

    def copy(self):
        c = Start(self.to_bytes())
        return c


# ------------------------------------------------------------------ ops
def op_clone(doc, o):
    i = doc.find(o["tag"], o["name"])
    new = o["set"].get("name")
    if new and any(doc.tag(n) == o["tag"] and doc.name_of(n) == new for n in doc.nodes):
        raise Stop("<%s android:name=%s> is there already" % (o["tag"], new))
    end = doc.end_of(i)
    if o.get("children"):
        copy = [n.copy() for n in doc.nodes[i:end + 1]]
    else:
        copy = [doc.nodes[i].copy(), doc.nodes[end].copy()]
    for k, v in o["set"].items():
        doc.set(copy[0], k, v)
    at = end
    if o.get("after"):                                        # an alias goes after its target (Android parses in order)
        at = doc.end_of(doc.find(o["after"]["tag"], o["after"]["name"]))
    doc.nodes[at + 1:at + 1] = copy


def op_filter(doc, o):
    i = doc.find(o["tag"], o["name"])
    filters = [j for j in doc.children(i) if doc.tag(doc.nodes[j]) == "intent-filter"]
    if not filters:
        raise Stop("<%s android:name=%s> has no intent-filter to copy" % (o["tag"], o["name"]))
    f = filters[0]
    keep, first = [], True
    for j in [f] + doc.children(f):
        n = doc.nodes[j]
        if j != f and doc.tag(n) == "action":
            if not first:
                continue
            first = False
        keep.append(j)
    start = doc.nodes[f].copy()
    body = []
    for j in keep[1:]:
        body += [n.copy() for n in doc.nodes[j:doc.end_of(j) + 1]]
    action = next(n for n in body if doc.tag(n) == "action")
    doc.set(action, "name", o["action"])
    if any(doc.tag(n) == "action" and doc.name_of(n) == o["action"] for n in doc.nodes[i:doc.end_of(i)]):
        raise Stop("%s already has an intent-filter for %s" % (o["name"], o["action"]))
    end = doc.end_of(i)
    doc.nodes[end:end] = [start] + body + [doc.nodes[doc.end_of(f)].copy()]


OPS = {"clone": op_clone, "filter": op_filter}


def apply(spec, xml):
    """the manifest bytes xml with the ops of spec (a manifest.json dict) applied"""
    doc = Doc(xml)
    for o in spec.get("ops", []):
        f = OPS.get(o.get("op"))
        if f is None:
            raise Stop("unknown op %r" % o.get("op"))
        f(doc, o)
    out = doc.to_bytes()
    Doc(out)                                                  # the result parses again
    return out


def dump(xml):
    doc = Doc(xml)
    depth, lines = 0, []
    for n in doc.nodes:
        if n.type == XML_START_EL:
            at = []
            for a in n.attrs:
                k = doc.string(a[1]) or "?"
                if a[3] == T_STRING:
                    v = doc.string(a[4])
                elif a[3] == T_BOOL:
                    v = "true" if a[4] else "false"
                elif a[3] == T_REF:
                    v = "@0x%08x" % a[4]
                else:
                    v = "0x%x" % a[4]
                at.append("%s=%s" % (k, v))
            lines.append("  " * depth + str(doc.string(n.name)) + " " + " ".join(at))
            depth += 1
        elif n.type == XML_END_EL:
            depth -= 1
    return "\n".join(lines)


def manifest_of(path):
    if path.endswith(".apk"):
        with zipfile.ZipFile(path) as z:
            return z.read("AndroidManifest.xml")
    return open(path, "rb").read()


def main(a):
    try:
        if len(a) == 2 and a[0] == "dump":
            print(dump(manifest_of(a[1])))
            return 0
        if len(a) == 4 and a[0] == "apply":
            out = apply(json.load(open(a[1])), manifest_of(a[2]))
            open(a[3], "wb").write(out)
            return 0
    except Stop as e:
        print("axml: %s" % e, file=sys.stderr)
        return 1
    print(__doc__, file=sys.stderr)
    return 2


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
