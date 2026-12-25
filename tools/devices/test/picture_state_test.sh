#!/bin/sh
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# picture_state_test.sh: the read-only proof of tools/devices/diag/picture_state/PictureState.java.
# Every row of its READS table must be a getter of the stock Z9X (vendors/xgimi/hal-tables/gmpf-hidl/z9x-v6.15.62.tsv): the same
# interface, code and method name, a name that starts with get / is / Get, and as many int32 as it sends. No row may carry a code
# of the never-send power list, the three rows the project rules forbid on the Z9X must be gated, and the source must have exactly
# one transact call and no setter name. Also: picture_state_diff.sh on two synthetic dumps.
#   sh tools/devices/test/picture_state_test.sh
set -u
G=$(cd "$(dirname "$0")/../../.." && pwd)
D=$G/tools/devices/diag/picture_state
W=$(mktemp -d "${TMPDIR:-/tmp}/picture_state_test.XXXXXX")
trap 'rm -rf "$W"' EXIT
python3 -B - "$D/PictureState.java" "$G/vendors/xgimi/hal-tables/gmpf-hidl/z9x-v6.15.62.tsv" <<'PY' || exit 1
import os, re, sys
src = open(sys.argv[1], encoding="utf-8").read()
bad = []
body = src[src.index("static final String[][] READS"):]
rows = re.findall(r'\{"(\d)", "(\d+)", "(\w+)", "([\w,]*)", "([\w+:]+)", "([sv])", "([\w-]*)"\},', body[:body.index("};")])
if len(rows) < 80: bad.append("only %d rows parsed" % len(rows))
never = set(int(x) for x in re.search(r"NEVER = \{([\d, ]+)\}", src).group(1).split(","))
if never != {241, 422, 229, 233, 543}: bad.append("NEVER list changed: %s" % sorted(never))
seen = set()
for i, code, name, args, reply, sect, gate in rows:
    k = (i, int(code))
    if k in seen: bad.append("duplicate %s %s" % k)
    seen.add(k)
    if int(code) in never: bad.append("%s %s is on the never-send power list" % (name, code))
    if not re.match(r"(get|is|Get)[A-Z0-9]", name): bad.append("%s %s is not a getter name" % (code, name))
for k, n in ((("1", 194), "isPlayingHDRVideo"), (("1", 275), "getAmbientLight"), (("2", 252), "getCurHwCurrent")):
    g = [r[6] for r in rows if (r[0], int(r[1])) == k]
    if g != ["never-send"]: bad.append("%s must stay gated never-send, is %s" % (n, g))
if len(re.findall(r"\.transact\(", src)) != 1: bad.append("more than one transact call site")
if re.search(r'"(set|enable|start|stop|reset|connect|goTo|wakeUp|factory)[A-Z]\w*"', src): bad.append("a non-getter method name in the source")
if re.search(r"\b(su|setprop|settings put|input |am |pm |cmd )\b", re.sub(r"(?s)/\*.*?\*/|//[^\n]*", "", src)): bad.append("a shell command that is not a read")
stock = {}
for l in open(sys.argv[2], encoding="utf-8"):
    m = re.fullmatch(r"BpHwGmpf(2?)\t(\d+)\t_hidl_(\w+)\((.*)\)", l.rstrip("\n"))
    if m: stock[(m.group(1) or "1", int(m.group(2)))] = m.groups()[2:]
if len(stock) < 1000: bad.append("only %d stock methods read" % len(stock))
for i, code, name, args, reply, sect, gate in rows:
    s = stock.get((i, int(code)))
    if s is None: bad.append("%s %s %s: not in the stock table" % (i, code, name)); continue
    if s[0] != name: bad.append("%s %s: stock names it %s, not %s" % (i, code, s[0], name))
    sent, _, back = s[1].partition("std::__1::function<")   # a struct comes back through a callback
    ints = [x for x in sent.split(",") if x.strip()]
    if any(x.strip() != "int" for x in ints) or len(ints) != len([a for a in args.split(",") if a]):
        bad.append("%s %s %s: stock takes (%s), the row sends %s" % (i, code, name, sent.rstrip(", "), args or "nothing"))
    if (reply in ("u8", "i8", "bool", "i32")) == bool(back): bad.append("%s %s %s: the row reads %s, stock answers %s" % (i, code, name, reply, "a struct" if back else "a number"))
print("stock table: %d rows checked against %d stock methods" % (len(rows), len(stock)))
for b in bad: print("FAIL " + b)
print("picture_state rows: %d, %s" % (len(rows), "FAIL" if bad else "ok"))
sys.exit(1 if bad else 0)
PY
mk() { printf '# picture_state 1\n[meta]\nuid=%s\n[hal]\nIGmpf  154 getALOnOff() = %s\nIGmpf  177 getDlpLumensLevel() = 10\n[hal-volatile]\nIGmpf  438 getSystemTemperature() = %s\n[props]\n[surfaceflinger]\n[settings]\n[xgimiconfig]\nabc  system.ini\n# done\n[context]\nid=x\n' "$1" "$2" "$3"; }
mk 2000 false 40 > "$W/a"; mk 0 false 55 > "$W/b"; mk 2000 true 40 > "$W/c"
sh "$D/picture_state_diff.sh" "$W/a" "$W/b" > "$W/o1" 2>&1 || { echo "FAIL diff: volatile-only change must be equal"; cat "$W/o1"; exit 1; }
sh "$D/picture_state_diff.sh" "$W/a" "$W/c" > "$W/o2" 2>&1 && { echo "FAIL diff: a [hal] change must be red"; exit 1; }
grep -q '^> IGmpf  154 getALOnOff() = true' "$W/o2" || { echo "FAIL diff: the changed row is not shown"; cat "$W/o2"; exit 1; }
echo "picture_state_diff: ok"
