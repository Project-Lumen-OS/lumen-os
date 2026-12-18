#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""strings_check.py: the user texts of both installer apps (apps/installer, apps/live-installer) are plain
sentences for people (2026-11-11: "we are not robots"):

  - no ';', no em dash (U+2014), no en dash (U+2013) in any string of any locale;
  - no technical words (DSU, vbmeta, slot, gsid, AVB, root, partition, checksum, boot loader, fastboot, ... and the
    Russian ones, partition and slot in the other languages of the details) in any string;
  - every locale has exactly the keys of values/ with the same placeholders (%1$s ...);
  - every R.string.<name> the sources use exists; LumenDsuInstall: a step_<id> for every Engine.STEPS id and a
    chk_<id> for every check id the engine can fail on (the app shows those instead of the engine's own lines);
  - every res/values*/strings*.xml file has exactly the keys of the same file in values/;
  - one language per screen (2026-11-18): every language folder of an app (both installer apps and LumenDump),
    counting the texts the app takes from shared modules by its app.layers (lumen-about rows in the Installer),
    carries every text of the default. An app shows the system language only when it is translated in full, else
    English for everything: a partial translation is deleted, never kept as a mix of two languages on one screen;
  - Lumen Installer's ui_lang of each folder names that folder's language (the catalog notes are read in it);
  - LumenDsuInstall puts no engine text on screen: no details(...) of a report line, the engine message or a download
    error, and the check details come only from CheckText (the technical text goes to the saved report for help);
  - product names (2026-11-26): the app on the XGIMI system is "Lumen OS Live" (launcher label and title, never
    translated), the app inside it offers "Install Lumen OS permanently". No visible trial, Installer or DSU word (nor
    the Russian ones) in any text either app takes, its shared module texts included, nor in a literal the sources put
    on screen (setText, toasts, notifications, dialogs). Ids, package and file names keep their old words.

    python3 apps/live-installer/test/strings_check.py GSI_DIR      exit 0 when everything holds
"""
import os
import re
import sys
import xml.etree.ElementTree as ET

APPS = ("apps/installer", "apps/live-installer")
BANNED = [
    (r"\bDSU\b", 0), (r"vbmeta", re.I), (r"\bslots?\b", re.I), (r"\bgsid\b", re.I), (r"gsi_tool", re.I), (r"\bAVB\b", 0),
    (r"\bGSI\b", 0), (r"\broot\b", re.I), (r"hash ?tree", re.I), (r"boot ?loader", re.I), (r"fastboot", re.I),
    (r"partition", re.I), (r"\bBCB\b", 0), (r"\bmisc\b", re.I), (r"checksum", re.I), (r"\bsha-?256\b", re.I),
    (r"\bdm-", re.I), (r"\bLP\b", 0), (r"\bflags?\b", re.I), (r"\bfooter\b", re.I), (r"\bimage\b", re.I),
    (r"слот", re.I), (r"раздел", re.I), (r"загрузчик", re.I), (r"контрольн", re.I), (r"х[еэ]ш", re.I), (r"\bрут\b", re.I),
    (r"образ", re.I),
    # the same jargon in the other languages of the check details (review F9)
    (r"partici[oó]n", re.I), (r"partizion", re.I), (r"parti[çc][ãa]o", re.I), (r"partycj", re.I), (r"bölüm", re.I),
    (r"раздзел", re.I), (r"розділ", re.I), (r"分区", 0), (r"分割區", 0), (r"パーティション", 0), (r"파티션", 0),
    (r"スロット", 0), (r"插槽", 0), (r"슬롯", 0),
]
# the old names of the two apps and of Lumen OS Live (2026-11-26), in every text the assembled app holds
NAME_BANNED = [(r"\bDSU\b", re.I), (r"\btrial", re.I), (r"installer", re.I), (r"пробн", re.I), (r"\bпроб[аеуы]\b", re.I),
               (r"установщик", re.I), (r"инсталлятор", re.I)]
# the fixed names: (app, folder, key) -> text, the same in every language of the app (a product name is not translated)
LIVE = "Lumen OS Live"
NAMES = {("apps/installer", None, "app_name"): LIVE, ("apps/installer", None, "title"): LIVE,
         ("apps/live-installer", "values", "offer_title"): "Install Lumen OS permanently",
         ("apps/live-installer", "values-ru", "offer_title"): "Установить Lumen OS насовсем"}
# the calls that put a literal of the sources on screen
SHOWN = re.compile(r"\b(?:setText|makeText|setContentTitle|setContentText|setTicker|setTitle|setMessage|setSubText)\s*\(([^;]*)")
PH = re.compile(r"%(\d+)\$[sd]")
# the apps whose language folders must be complete (one language per screen)
ONE_LANGUAGE = APPS + ("support/apps/LumenDump",)
LOCALE = re.compile(r"values-([a-z]{2,3}(-r[A-Z]{2})?|b\+[A-Za-z0-9+]+)$")


def load(path):
    out = {}
    root = ET.parse(path).getroot()
    for s in root.findall("string"):
        out[s.get("name")] = "".join(s.itertext())
    return out


def texts(path):
    """the names of the translatable texts of one values file (string, plurals, string-array)"""
    return {e.get("name") for e in ET.parse(path).getroot()
            if e.tag in ("string", "plurals", "string-array") and e.get("translatable") != "false"}


def layer_res(gsi, app):
    """(folder, file) of every res/values*/*.xml the assembled app holds: its own and what its app.layers takes from
    shared modules (module, base with or without a list, file lines). A layer folder that is absent gives nothing."""
    out = []

    def take(folder, only=None):
        r = os.path.join(gsi, folder, "res")
        for d in sorted(os.listdir(r)) if os.path.isdir(r) else []:
            if d.startswith("values") and os.path.isdir(os.path.join(r, d)):
                out.extend((d, os.path.join(r, d, f)) for f in sorted(os.listdir(os.path.join(r, d)))
                           if f.endswith(".xml") and (only is None or "res/%s/%s" % (d, f) in only))
    recipe = os.path.join(gsi, app, "app.layers")
    if not os.path.isfile(recipe):
        take(app)
        return out
    for line in open(recipe, encoding="utf-8"):
        w = line.split("#")[0].split()
        if len(w) < 2:
            continue
        if w[0] == "module":
            take(w[1] if "/" in w[1] else "apps/core/" + w[1])
        elif w[0] == "base":
            only = None
            if len(w) > 2:
                lst = open(os.path.join(gsi, w[2]), encoding="utf-8").read().splitlines()
                only = {x.split("#")[0].strip() for x in lst} - {""}
            take(w[1], only)
        elif w[0] == "top":
            take(w[1])
        elif w[0] == "file" and len(w) > 2 and re.match(r"res/values[^/]*/[^/]+\.xml$", w[2]):
            out.append((w[2].split("/")[1], os.path.join(gsi, w[1])))
    return out


def one_language(gsi, bad):
    for app in ONE_LANGUAGE:
        by = {}
        for d, f in layer_res(gsi, app):
            by.setdefault(d, set()).update(texts(f))
        full = by.get("values", set())
        for d in sorted(x for x in by if LOCALE.match(x) and by[x]):
            missing, extra = sorted(full - by[d]), sorted(by[d] - full)
            if missing or extra:
                bad.append("%s/%s: %d of %d texts, a screen would mix this language with English: translate all of them "
                           "or delete the folder (missing %s%s, extra %s)" % (app, d, len(full & by[d]), len(full),
                                                                            missing[:6], " ..." if len(missing) > 6 else "", extra[:6]))
        if app.endswith("apps/installer"):
            for d in ["values"] + sorted(x for x in by if LOCALE.match(x)):
                p = os.path.join(gsi, app, "res", d, "strings.xml")
                got = load(p).get("ui_lang") if os.path.isfile(p) else None
                want = "en" if d == "values" else d[len("values-"):]
                if got != want:
                    bad.append("%s/%s: ui_lang is %r, not %r (the catalog notes would come in another language)" % (app, d, got, want))


def names(gsi, bad):
    """the product names in every text and on-screen literal of both apps (NAME_BANNED, NAMES)"""
    for app in APPS:
        for d, f in layer_res(gsi, app):
            if not LOCALE.match(d) and d != "values":
                continue
            root = ET.parse(f).getroot()
            for e in root.iter():
                if e.tag not in ("string", "item") or e.text is None and not len(e):
                    continue
                v = "".join(e.itertext())
                for rx, fl in NAME_BANNED:
                    if re.search(rx, v, fl):
                        bad.append("%s/%s/%s %s: old name /%s/ in '%s'" % (app, d, os.path.basename(f), e.get("name"), rx, v[:80]))
        own = {}
        for d, f in layer_res(gsi, app):
            if f.startswith(os.path.join(gsi, app, "res")):
                for k, v in load(f).items():
                    own[(d, k)] = v
        for (a, d, k), want in NAMES.items():
            if a != app:
                continue
            for (dd, kk), v in sorted(own.items()):
                if kk == k and (d is None or dd == d) and v != want:
                    bad.append("%s/%s %s: '%s', the name is '%s'" % (app, dd, k, v, want))
            if not any(kk == k and (d is None or dd == d) for dd, kk in own):
                bad.append("%s: no %s %s" % (app, d or "", k))
        srcs = [os.path.join(gsi, app, "src")] + ([os.path.join(gsi, app, "contrib")] if app.endswith("apps/installer") else [])
        for top in srcs:
            for dp, _, fs in os.walk(top):
                for fn in fs:
                    if not fn.endswith(".java"):
                        continue
                    src = open(os.path.join(dp, fn), encoding="utf-8").read()
                    for m in SHOWN.finditer(src):
                        for lit in re.findall(r'"((?:[^"\\]|\\.)*)"', m.group(1)):
                            for rx, fl in NAME_BANNED:
                                if re.search(rx, lit, fl):
                                    bad.append("%s/%s: old name /%s/ on screen in \"%s\"" % (app, fn, rx, lit[:80]))
    man = os.path.join(gsi, "apps/installer/AndroidManifest.xml")
    if 'android:label="@string/app_name"' not in open(man, encoding="utf-8").read():
        bad.append("apps/installer: the launcher label is not @string/app_name")


def files(d):
    return sorted(f for f in os.listdir(d) if f.startswith("strings") and f.endswith(".xml")) if os.path.isdir(d) else []


def main(gsi):
    bad = []
    one_language(gsi, bad)
    names(gsi, bad)
    for app in APPS:
        res = os.path.join(gsi, app, "res")
        bases = {f: load(os.path.join(res, "values", f)) for f in files(os.path.join(res, "values"))}
        base = {}
        for b in bases.values():
            base.update(b)
        locs = sorted(d for d in os.listdir(res) if d.startswith("values") and files(os.path.join(res, d)))
        for loc in locs:
            s = {}
            for fn in files(os.path.join(res, loc)):
                part = load(os.path.join(res, loc, fn))
                if fn not in bases:
                    bad.append("%s/%s/%s: no such file in values/" % (app, loc, fn))
                elif set(part) != set(bases[fn]):
                    bad.append("%s/%s/%s: keys differ from values/: missing %s, extra %s" % (app, loc, fn, sorted(set(bases[fn]) - set(part)), sorted(set(part) - set(bases[fn]))))
                s.update(part)
            for k, v in s.items():
                where = "%s/%s %s" % (app, loc, k)
                if ";" in v:
                    bad.append(where + ": semicolon")
                if "\u2014" in v or "\u2013" in v:
                    bad.append(where + ": long dash")
                for rx, fl in BANNED:
                    if re.search(rx, v, fl):
                        bad.append("%s: technical word /%s/ in '%s'" % (where, rx, v[:80]))
                if k in base and sorted(set(PH.findall(v))) != sorted(set(PH.findall(base[k]))):
                    bad.append(where + ": placeholders %s, values/ has %s" % (sorted(set(PH.findall(v))), sorted(set(PH.findall(base[k])))))
        # extra string files (strings_<topic>.xml): a text added in more languages than strings.xml carries
        for loc in sorted(d for d in os.listdir(res) if d.startswith("values")):
            for f in sorted(os.listdir(os.path.join(res, loc))):
                if not (f.startswith("strings_") and f.endswith(".xml")):
                    continue
                for k, v in load(os.path.join(res, loc, f)).items():
                    where = "%s/%s/%s %s" % (app, loc, f, k)
                    if k not in base:
                        bad.append(where + ": not in values/strings.xml")
                    if ";" in v:
                        bad.append(where + ": semicolon")
                    if "\u2014" in v or "\u2013" in v:
                        bad.append(where + ": long dash")
                    for rx, fl in BANNED:
                        if re.search(rx, v, fl):
                            bad.append("%s: technical word /%s/ in '%s'" % (where, rx, v[:80]))
                    if k in base and sorted(set(PH.findall(v))) != sorted(set(PH.findall(base[k]))):
                        bad.append(where + ": placeholders differ from values/")
        used = set()
        for dp, _, fs in os.walk(os.path.join(gsi, app, "src")):
            for f in fs:
                if f.endswith(".java"):
                    used |= set(re.findall(r"R\.string\.([a-z0-9_]+)", open(os.path.join(dp, f), encoding="utf-8").read()))
        for k in sorted(used - set(base)):
            bad.append("%s: R.string.%s used but not in values/strings.xml" % (app, k))
        if app.endswith("live-installer"):
            eng = open(os.path.join(gsi, app, "src/org/lumen/dsuinstall/Engine.java"), encoding="utf-8").read()
            steps = re.search(r"STEPS = \{([^}]*)\}", eng).group(1)
            for sid in re.findall(r'"([a-z_]+)"', steps):
                if "step_" + sid not in base:
                    bad.append("%s: no step_%s" % (app, sid))
            for cid in sorted(set(re.findall(r'add\(p, "([a-z_]+)", (?:FAIL|[a-z]+ \? OK : FAIL|[^,]*FAIL)', eng))):
                if cid != "google" and "chk_" + cid not in base:
                    bad.append("%s: no chk_%s for a check the engine can fail on" % (app, cid))
            ct = open(os.path.join(gsi, app, "src/org/lumen/dsuinstall/CheckText.java"), encoding="utf-8").read()
            for k in sorted(set(re.findall(r'"((?:det|chk|gate)_[a-z_]+|plan_only)"', ct))):
                if k not in base:
                    bad.append("%s: CheckText names %s, which is not a string" % (app, k))
            ia = open(os.path.join(gsi, app, "src/org/lumen/dsuinstall/InstallActivity.java"), encoding="utf-8").read()
            for arg in re.findall(r"\bdetails\((.*)\);", ia):
                if arg != "plainDetails(rep)" and (re.search(r"\b(rep|why|report|SystemProperties)\b", arg)
                                                   or any(t in arg for t in ("f[2]", "msg", "getMessage"))):
                    bad.append("%s: engine text on screen: details(%s)" % (app, arg))
            pd = re.search(r"CharSequence plainDetails\(String\[\] rep\) \{(.*?)\n    \}", ia, re.S)
            # the lines come from CheckText.screen (one line per text, CheckText.key inside it), never the engine text
            if not pd or "CheckText.screen(rep)" not in pd.group(1) or "text(f[1], other)" not in pd.group(1) \
                    or "f[2]" in pd.group(1) \
                    or "String k = key(f[0], f[1], f[2]);" not in ct:
                bad.append("%s: the check details on screen do not come from CheckText" % app)
            for m in re.finditer(r"\bbody\((.*)\);", ia):
                if ("f[2]" in m.group(1) and "reason(f[1], f[2])" not in m.group(1)) or re.search(r'"msg"|getMessage', m.group(1)):
                    bad.append("%s: engine text on screen: body(%s)" % (app, m.group(1)))
    for b in bad:
        print("FAIL " + b)
    n = sum(len(load(os.path.join(gsi, a, "res", d, f))) for a in APPS
            for d in os.listdir(os.path.join(gsi, a, "res")) for f in files(os.path.join(gsi, a, "res", d)))
    print("strings: %d texts checked, %d problems" % (n, len(bad)))
    return 1 if bad else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1] if len(sys.argv) > 1 else os.path.abspath(os.path.join(os.path.dirname(__file__), "..", "..", ".."))))
