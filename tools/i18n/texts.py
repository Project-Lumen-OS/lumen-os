#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""texts.py: every text people see is there in every language. A translation lives beside its English text and nowhere
else: res/values/FILE.xml is the English, res/values-<locale>/FILE.xml the same names in that language. Edit these files.

  python3 tools/i18n/texts.py [ROOT]      exit 0 green, 1 red (one line for each finding)

Read are all res/values*/ folders of apps/, vendors/, devices/, platform/ and support/. The rules:
  - each file with English texts has its twin in all 17 locale folders, with exactly its names: an alias
    (@string/lumen_x, a text of apps/core/lumen-common-strings or of another module) and a text marked
    translatable="false" stand in res/values only;
  - the same placeholders (%1$s, %d) as the English, no empty text, the plural forms that CLDR has for the language;
  - no bare ASCII quotation mark (aapt2 drops it: use the typographic ones, or \\");
  - an alias names a text that exists.
FEWER names the folders that speak fewer languages, FOREIGN the files that come from other projects with languages of
their own. A row that is no longer needed is red too.
"""
import os
import re
import sys
import xml.etree.ElementTree as ET

LOCALES = ["ar", "be", "de", "es", "fr", "it", "ja", "kk", "ko", "pl", "pt", "pt-rBR", "ru", "tr", "uk", "zh-rCN",
           "zh-rTW"]
# the plural forms of CLDR for whole and broken numbers, as Android 14 (ICU 72) asks for them
PLURALS = {"ru": "one few many other", "uk": "one few many other", "be": "one few many other",
           "pl": "one few many other", "kk": "one other", "de": "one other", "tr": "one other", "fr": "one many other",
           "es": "one many other", "it": "one many other", "pt": "one many other", "pt-rBR": "one many other",
           "zh-rCN": "other", "zh-rTW": "other", "ja": "other", "ko": "other", "ar": "zero one two few many other"}
FEWER = {
    "apps/core/lumen-module-web/res": (["ru"], "a page of the Store modules, not translated further yet"),
    "apps/core/lumen-sensors/res": (["ru"], "not translated further yet"),
    "apps/core/lumen-signal/res": (["ru"], "not translated further yet"),
    "apps/live-installer/res": (["ru"], "not translated further yet: one language on a screen, so all of it or none"),
    "support/apps/LumenInfo/res": (["ru"], "an app for developers"),
}
FOREIGN = {
    "apps/keyboard/res/values/strings.xml": "the keyboard of AOSP with its own translations",
    "apps/overlays/lineage-platform/res/values/strings.xml": "the texts of LineageOS in its own languages, gen_lineage_rro.py",
    "apps/overlays/tvsettings/stub/res/values/stub.xml": "names for the linker, never in an image",
}
TOPS = ("apps", "vendors", "devices", "platform", "support")
SKIP = {"build", "out", "test", "tests", ".git", "sdk", "third_party"}
ALIAS = re.compile(r"@string/(\w+)")
PLACE = re.compile(r"%(?:(\d+)\$)?[-#+ 0,(]*\d*(?:\.\d+)?([sdfxXc%])")
QUOTE = re.compile(r'(?<!\\)"')


def places(text):
    return sorted((m.group(1) or "", m.group(2)) for m in PLACE.finditer(text) if m.group(2) != "%")


def read(path):
    """{name: text, or {form: text} of a plural}, {name: target of an alias}, {names not to be translated}"""
    texts, aliases, fixed = {}, {}, set()
    for el in ET.parse(path).getroot():
        name = el.get("name")
        if el.tag == "string":
            text = "".join(el.itertext())
            alias = ALIAS.fullmatch(text.strip())
            if el.get("translatable") == "false":
                fixed.add(name)
            elif alias:
                aliases[name] = alias.group(1)
            else:
                texts[name] = text
        elif el.tag in ("plurals", "string-array"):
            if el.get("translatable") == "false":
                fixed.add(name)
            else:
                keys = [i.get("quantity") or str(n) for n, i in enumerate(el)]
                texts[name] = dict(zip(keys, ("".join(i.itertext()) for i in el)))
    return texts, aliases, fixed


def res_folders(root):
    for top in TOPS:
        for d, dirs, _ in os.walk(os.path.join(root, top)):
            dirs[:] = sorted(x for x in dirs if x not in SKIP)
            if os.path.basename(d) == "res" and os.path.isdir(os.path.join(d, "values")):
                yield d


def xml_files(folder):
    return sorted(f for f in os.listdir(folder) if f.endswith(".xml")) if os.path.isdir(folder) else []


def compare(english, other, locale):
    """What is wrong with one translated text."""
    if isinstance(english, dict) != isinstance(other, dict):
        return ["is a plural in one language and none in the other"]
    if not isinstance(english, dict):
        english, other = {"": english}, {"": other}
    elif "other" in english:
        want = set(PLURALS[locale].split())
        if set(other) != want:
            return ["has the plural forms %s, %s needs %s" % (" ".join(sorted(other)), locale, " ".join(sorted(want)))]
        english = dict.fromkeys(want, english["other"])
    elif set(english) != set(other):
        return ["has %d items, the English %d" % (len(other), len(english))]
    out = []
    for form, text in sorted(other.items()):
        if not text.strip():
            out.append("is empty")
        elif places(text) != places(english[form]) and not (locale == "ar" and form in ("one", "two") and not places(text)):
            out.append("has other placeholders than the English: %s" % text.strip())     # Arabic: one, two without a number
    return out


def quotes(texts):
    return [n for n, t in texts.items() if any(QUOTE.search(x) for x in (t.values() if isinstance(t, dict) else [t]))]


def check(root, fewer=None, foreign=None):
    fewer, foreign = FEWER if fewer is None else fewer, FOREIGN if foreign is None else foreign
    bad, names, aliased, used = [], {}, [], set()
    n = 0
    for res in res_folders(root):
        rel = os.path.relpath(res, root).replace(os.sep, "/")
        languages = fewer[rel][0] if rel in fewer else LOCALES
        folders = sorted(d for d in os.listdir(res) if d.startswith("values-"))
        for f in sorted({f for d in folders + ["values"] for f in xml_files(os.path.join(res, d))}):
            where = "%s/values/%s" % (rel, f)
            path = os.path.join(res, "values", f)
            english, aliases, fixed = read(path) if os.path.isfile(path) else ({}, {}, set())
            names.setdefault(rel, set()).update(english, aliases, fixed)
            aliased += [(rel, where, name, target) for name, target in sorted(aliases.items())]
            if where in foreign:
                used.add(where)
                continue
            n += len(english)
            bad += ["%s: %s: a bare quotation mark" % (where, name) for name in quotes(english)]
            if rel in fewer and english:
                used.add(rel)
            seen = {}
            for d in folders:
                locale = d[len("values-"):]
                twin = os.path.join(res, d, f)
                texts, extra, marked = read(twin) if os.path.isfile(twin) else ({}, {}, set())
                if locale not in languages:
                    if texts or extra or marked:
                        bad.append("%s/%s/%s: no language of these texts" % (rel, d, f))
                    continue
                seen[locale] = texts
                here = "%s/%s/%s" % (rel, d, f)
                for name in sorted(set(extra) | marked | (set(texts) - set(english))):
                    bad.append("%s: %s: %s" % (here, name, "an alias or a fixed text stands in values/ only"
                                               if name in aliases or name in fixed else "no such English text"))
                bad += ["%s: %s: a bare quotation mark" % (here, name) for name in quotes(texts)]
                for name in english:
                    if name in texts:
                        bad += ["%s: %s: %s" % (here, name, why) for why in compare(english[name], texts[name], locale)]
            for locale in languages:
                missing = sorted(set(english) - set(seen.get(locale, {})))
                if missing:
                    bad.append("%s/values-%s/%s: missing: %s" % (rel, locale, f, " ".join(missing)))
    shared = set().union(*(v for k, v in names.items() if k.startswith("apps/core/")), set())
    bad += ["%s: %s: no text %s" % (where, name, target) for rel, where, name, target in aliased
            if target not in names[rel] and target not in shared]
    bad += ["texts.py: %s needs no row in FEWER or FOREIGN any more" % x for x in sorted((set(fewer) | set(foreign)) - used)]
    return bad, n


def main(argv):
    root = argv[1] if len(argv) > 1 else os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..")
    bad, n = check(root)
    for b in bad:
        print("texts: " + b)
    print("texts: %d English texts, %s" % (n, "%d finding(s)" % len(bad) if bad else "every language complete"))
    return 1 if bad or not n else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
