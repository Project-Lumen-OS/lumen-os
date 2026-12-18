#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""lumen-sensors data and wiring checks: every devices/*/sensors.tsv names only SensorItem tokens and never a forbidden
vendor call (IGmpf 194, IGmpf 275, IGmpf2 252), every recipe with the signal panel also has the sensor card and its
table, every reader stays off the forbidden getters, English and Russian texts have the same keys, the old LumenSensors
app is gone."""
import glob, os, re, sys

HERE = os.path.dirname(os.path.abspath(__file__))
M = os.path.dirname(HERE)
G = os.path.normpath(os.path.join(M, "..", "..", ".."))
bad = []
items = re.findall(r'^\s+([A-Z_]+)\("([a-z_]+)"', open(os.path.join(M, "src/org/lumen/sensors/SensorItem.java")).read(), re.M)
tokens = {t for _, t in items}
FORBIDDEN = [r"\bIGmpf 194\b", r"\bIGmpf 275\b", r"\bIGmpf2 252\b"]
for tsv in sorted(glob.glob(os.path.join(G, "devices/*/sensors.tsv")) + glob.glob(os.path.join(G, "vendors/*/*/*/sensors.tsv"))):
    for n, line in enumerate(open(tsv, encoding="utf-8"), 1):
        if line.startswith("#") or line.startswith("item\t") or not line.strip():
            continue
        tok = line.split("\t")[0]
        if tok not in tokens:
            bad.append(f"{tsv}:{n}: unknown item {tok}")
        for f in FORBIDDEN:
            if re.search(f, line.split("#")[0]):
                bad.append(f"{tsv}:{n}: forbidden call {line.strip()}")
# a model recipe (devices/<c>/app) reads its own table, a family recipe (vendors/<v>/<axis>/<f>/app) the model's
# {device}/sensors.tsv or the one model table it shares
for lay in sorted(glob.glob(os.path.join(G, "devices/*/app/*.layers")) + glob.glob(os.path.join(G, "vendors/*/*/*/app/*.layers"))):
    s = open(lay).read()
    if "lumen-signal" in s:
        c = lay.split(os.sep)[-3]
        own = f"devices/{c}/sensors.tsv assets/lumen_sensors/items.tsv" in s if os.path.relpath(lay, G).startswith("devices/") \
            else re.search(r"^file\s+(\{device\}|devices/[^/\s]+)/sensors\.tsv assets/lumen_sensors/items\.tsv$", s, re.M)
        if "module    lumen-sensors" not in s or not own:
            bad.append(f"{lay}: the signal panel without the sensor card or its table")
# forbidden getters: the stock names of the three codes (codes tables), never called by a reader
names = set()
for codes in glob.glob(os.path.join(G, "devices/*/hal/codes.tsv")):
    for line in open(codes, encoding="utf-8"):
        c = line.split("\t")
        if len(c) > 3 and ((c[0] == "IGmpf" and c[2] in ("194", "275")) or (c[0] == "IGmpf2" and c[2] == "252")):
            names.add(c[3])
readers = [os.path.join(G, p) for p in ("apps/LumenProjector/core/src/org/lumen/projector/panel/GmpfSensorReader.java",
           "vendors/xgimi/hal/play6-hidl/src/org/lumen/projector/panel/Play6SensorReader.java",
           "vendors/xgimi/hal/mt9681-aidl/src/org/lumen/x50/projector/X50SensorReader.java")]
for r in readers + glob.glob(os.path.join(M, "src/org/lumen/sensors/*.java")):
    if not os.path.exists(r):
        bad.append(f"missing {r}")
        continue
    s = open(r).read()
    for nm in names:
        if re.search(r"\b" + re.escape(nm) + r"\b", s):
            bad.append(f"{r}: calls the forbidden {nm}")
# every HAL item a model's table names is read by its family's reader: in the reader's ITEMS and stored in its field
FIELD = {"TEMP_SYSTEM": "tempSystem", "TEMP_LIGHT": "tempLight", "TEMP_DMD": "tempDmd", "TOF": "tofMm", "MOTION": "accel"}
FAMILY_READER = {"vendors/xgimi/platforms/mt9681/sensors.tsv": readers[2], "devices/g0082/sensors.tsv": readers[0],
                 "vendors/xgimi/lines/hb/sensors.tsv": readers[0], "devices/g0058/sensors.tsv": readers[1]}
hal_tokens = {t: n for n, t in items if n in FIELD}
for tsv, rd in FAMILY_READER.items():
    if not os.path.exists(os.path.join(G, tsv)) or not os.path.exists(rd):
        bad.append(f"missing {tsv} or {rd}")
        continue
    src = open(rd).read()
    m = re.search(r"ITEMS\s*=[^;]*EnumSet\.of\(([^;]*)\)\);", src, re.S)
    offered = set(re.findall(r"SensorItem\.([A-Z_]+)", m.group(1))) if m else set()
    for n in offered:
        if n in FIELD and not re.search(r"\bv\." + FIELD[n] + r"\s*=", src):
            bad.append(f"{rd}: offers {n} but never stores v.{FIELD[n]}")
    for line in open(os.path.join(G, tsv), encoding="utf-8"):
        tok = line.split("\t")[0]
        if tok in hal_tokens and hal_tokens[tok] not in offered:
            bad.append(f"{tsv}: {tok} is not read by {os.path.basename(rd)}")
def keys(p):
    return set(re.findall(r'name="(lumen_sensors_[a-z_]+)"', open(p, encoding="utf-8").read()))
en, ru = keys(os.path.join(M, "res/values/lumen_sensors_strings.xml")), keys(os.path.join(M, "res/values-ru/lumen_sensors_strings.xml"))
if en != ru:
    bad.append(f"texts differ: {sorted(en ^ ru)}")
if os.path.exists(os.path.join(G, "apps/LumenSensors")):
    bad.append("apps/LumenSensors still there (the card replaces it)")
for b in bad:
    print("FAIL", b)
print(("ok   " if not bad else "FAIL ") + f"check_sensors: {len(glob.glob(os.path.join(G, 'devices/*/sensors.tsv')) + glob.glob(os.path.join(G, 'vendors/*/*/*/sensors.tsv')))} tables, {len(names)} forbidden getters named")
sys.exit(1 if bad else 0)
