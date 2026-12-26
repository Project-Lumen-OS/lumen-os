#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""codes_table.py: the per-device HAL code tables devices/<codename>/hal/codes.tsv (library of vendors/xgimi/tools/hal/gen_codes.py,
no main). The rules of the packages (./gradlew :image-plan:appRules) hold every row to the stock table of its model.

A table holds every HAL code the Lumen apps of one device send, one named constant per row:

  java<TAB>APP<TAB>PATH[<TAB>public]     the generated class of APP (package from PATH after src/, class = file name;
                                         package-private unless 'public': only for an app whose other packages
                                         name the codes, e.g. a read schedule)
  stock<TAB>INTERFACE|*<TAB>TABLE[<TAB>PROXY]   the stock code table the rows of INTERFACE (* = every AIDL service) are
                                         proven against; several lines for one interface = every table must agree
  variant<TAB>SUFFIX<TAB>TABLE[<TAB>PROXY]   an older firmware whose table puts a method at another code: a row NAME
                                         that ends in _SUFFIX is that firmware's code of the method, proven against
                                         TABLE only (not the stock lines), unique among the rows of that variant
  # ...                                  comments
  INTERFACE NAME CODE METHOD ARGS KIND APPS SOURCE [VALUES]   (tab separated)

INTERFACE: AIDL service name of the stock table (DisplayManager, ...), '-' for the AIDL meta calls, or the HIDL
interface IGmpf / IGmpf2 / IBase. NAME = a prefix for the interface (DM, TV, GMPF, GMPF2 ...) + '_' + the stock method in
capitals, underscores only for reading. CODE decimal or 0x hex.
KIND get / set / call / meta. APPS: comma list of apps that send it (each named on a java line). SOURCE: evidence.
VALUES, for the HIDL interfaces: what the arguments may be, in the grammar of org.lumen.hal.ArgSpec, one word for each argument. The
transport refuses anything else before it is sent. Without it the typed method of the client alone decides. An AIDL call has it in its enum.
"""
import glob
import os
import re

HEADER = "# interface\tNAME\tcode\tmethod\targs\tkind\tapps\tsource"
VALUES_HEADER = HEADER + "\tvalues"
HIDL = {"IGmpf", "IGmpf2", "IBase"}
INT_RE = re.compile(r"^(0x[0-9a-fA-F]+|\d+)$")
VARIANT_RE = re.compile(r"^V\d+$")


class TableError(Exception):
    pass


def tables(root):
    """[(codename, path)] of every devices/<codename>/hal/codes.tsv, then every family table of the vendor layer
    vendors/<v>/<axis>/<f>/hal/codes.tsv as ('vendors/<v>/<axis>/<f>', path), sorted."""
    out = []
    d = os.path.join(root, "devices")
    for c in sorted(os.listdir(d)):
        p = os.path.join(d, c, "hal", "codes.tsv")
        if os.path.isfile(p):
            out.append((c, p))
    for p in sorted(glob.glob(os.path.join(root, "vendors", "*", "*", "*", "hal", "codes.tsv"))):
        out.append((os.path.relpath(os.path.dirname(os.path.dirname(p)), root).replace(os.sep, "/"), p))
    return out


def folder(label):
    """The folder of a table's label: devices/<codename>, or the family folder a family label names."""
    return label if label.startswith("vendors/") else "devices/" + label


def read(path):
    """{'java': [(app, rel path)], 'stock': [(iface, rel table, proxy)], 'variant': {suffix: (rel table, proxy)},
    'rows': [dict]} or TableError."""
    java, stock, rows, errs, public, variant = [], [], [], [], set(), {}
    seen_header = False
    for n, line in enumerate(open(path, encoding="utf-8").read().split("\n"), 1):
        if not line:
            continue
        if line in (HEADER, VALUES_HEADER):
            seen_header = True
            continue
        if line.startswith("#"):
            continue
        f = line.split("\t")
        if f[0] == "java":
            if len(f) not in (3, 4) or not f[2].endswith(".java") or "/src/" not in f[2] or f[3:] not in ([], ["public"]):
                errs.append("%s:%d: java line needs APP and PATH .../src/<package>/<Class>.java [public]" % (path, n))
            else:
                java.append((f[1], f[2]))
                if f[3:] == ["public"]:
                    public.add(f[2])
            continue
        if f[0] == "stock":
            if len(f) not in (3, 4):
                errs.append("%s:%d: stock line needs INTERFACE|* and TABLE [PROXY]" % (path, n))
            else:
                stock.append((f[1], f[2], f[3] if len(f) == 4 else ""))
            continue
        if f[0] == "variant":
            if len(f) not in (3, 4) or not VARIANT_RE.match(f[1]) or f[1] in variant:
                errs.append("%s:%d: variant line needs a new SUFFIX (V + digits) and TABLE [PROXY]" % (path, n))
            else:
                variant[f[1]] = (f[2], f[3] if len(f) == 4 else "")
            continue
        if not seen_header:
            errs.append("%s:%d: a row before the header line %r" % (path, n, HEADER))
            continue
        if len(f) not in (8, 9) or len(f) == 9 and (f[0] not in HIDL or not f[8]):
            errs.append("%s:%d: %d columns, 8 expected (interface NAME code method args kind apps source), and the values of a HIDL call"
                        % (path, n, len(f)))
            continue
        iface, name, code, method, args, kind, apps, source = f[:8]
        if not INT_RE.match(code):
            errs.append("%s:%d: code %r is not an integer" % (path, n, code))
            continue
        rows.append({"line": n, "iface": iface, "name": name, "code": int(code, 0), "code_text": code,
                     "method": method, "args": args, "kind": kind, "apps": apps.split(","), "source": source,
                     "values": f[8] if len(f) == 9 else None})
    if not seen_header:
        errs.append("%s: no header line %r" % (path, HEADER))
    if errs:
        raise TableError("\n".join(errs))
    return {"java": java, "stock": stock, "variant": variant, "rows": rows, "public": public}


def render(codename, table, app, path):
    """The Java source of the HalCodes class of app (rows listing it), deterministic."""
    pkg = os.path.dirname(path.split("/src/", 1)[1]).replace("/", ".")
    cls = os.path.basename(path)[:-len(".java")]
    rows = [r for r in table["rows"] if app in r["apps"]]
    out = ["/*",
           " * GENERATED by vendors/xgimi/tools/hal/gen_codes.py from %s/hal/codes.tsv: do not edit. Change the table, then run" % folder(codename),
           " * python3 vendors/xgimi/tools/hal/gen_codes.py --write.",
           " * The HAL transaction codes %s sends: one constant per call, named by the interface and the stock method." % app,
           " * Each value is the stock code, held to the stock table by ./gradlew :image-plan:appRules; if a call does not work, the",
           " * table row of its constant is the place to look. No HAL call of this app takes a number of its own.",
           " */",
           "package %s;" % pkg,
           "",
           "%sfinal class %s {" % ("public " if path in table.get("public", ()) else "", cls),
           "    private %s() {}" % cls]
    last = None
    width = max([len(r["name"]) + len(r["code_text"]) for r in rows] or [0])
    for r in rows:
        if r["iface"] != last:
            out.append("")
            out.append("    // %s" % ({"-": "AIDL meta calls (every interface)", "IBase": "android.hidl.base@1.0::IBase"}
                                       .get(r["iface"], r["iface"])))
            last = r["iface"]
        shown = "public " if path in table.get("public", ()) else ""
        if r["iface"] in HIDL:   # a call of its own type, so nothing else can be handed to the transport
            v = next((x for x in table["variant"] if r["name"].endswith("_" + x)), None)   # the same call with the number of another firmware
            of = next(x for x in rows if x["name"] == r["name"][:-len(v) - 1]) if v else r
            values = "null" if of["values"] is None else '"%s"' % of["values"]
            out.append("    %sstatic final HidlCode %s = new HidlCode(%s, \"%s\", %s);" % (shown, r["name"], r["code_text"], r["method"], values))
            continue
        decl = "    %sstatic final int %s = %s;" % (shown, r["name"], r["code_text"])
        pad = " " * (width - len(r["name"]) - len(r["code_text"]) + 1)
        args = "" if r["args"] in ("", "-") else "  " + r["args"]
        out.append("%s%s// %s%s" % (decl, pad, r["method"], args))
    out.append("}")
    return "\n".join(out) + "\n"


def generated(root):
    """[(codename, app, abs path, java text)] of every java line of every table (TableError on a bad table)."""
    out = []
    for c, p in tables(root):
        t = read(p)
        for app, rel in t["java"]:
            out.append((c, app, os.path.join(root, rel), render(c, t, app, rel)))
    return out
