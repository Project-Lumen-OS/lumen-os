#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""texts_test.py: tools/i18n/texts.py is green on the tree and names each kind of broken text on a small one.

    python3 tools/i18n/test/texts_test.py [ROOT]
"""
import os
import shutil
import sys
import tempfile

sys.dont_write_bytecode = True
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.dirname(HERE))
import texts  # noqa: E402

APP, SHARED = "apps/a/res", "apps/core/lumen-common-strings/res"
fails = []


def ok(what, good, out=""):
    print(("ok   " if good else "FAIL ") + what)
    if not good:
        fails.append(what)
        print("     %s" % (out,))


def plural(locale):
    return '<plurals name="days">%s</plurals>' % "".join(
        '<item quantity="%s">%%1$d d</item>' % q for q in texts.PLURALS[locale].split())


def small_tree():
    """An app with a text, a placeholder, a plural, a fixed name and an alias, complete in every language."""
    files = {(APP, "values"): ['<string name="hello">Hello</string>', '<string name="left">%1$s, %2$d left</string>',
                               '<plurals name="days"><item quantity="one">%1$d day</item><item quantity="other">%1$d days</item></plurals>',
                               '<string name="brand" translatable="false">Lumen</string>', '<string name="off">@string/lumen_off</string>'],
             (SHARED, "values"): ['<string name="lumen_off">Off</string>']}
    for loc in texts.LOCALES:
        files[(APP, "values-" + loc)] = ['<string name="hello">X</string>', '<string name="left">%2$d: %1$s</string>', plural(loc)]
        files[(SHARED, "values-" + loc)] = ['<string name="lumen_off">X</string>']
    return files


def findings(files, fewer=None, foreign=None):
    root = tempfile.mkdtemp(prefix="texts.")
    try:
        for (res, folder), rows in files.items():
            os.makedirs(os.path.join(root, res, folder))
            with open(os.path.join(root, res, folder, "strings.xml"), "w", encoding="utf-8") as f:
                f.write("<resources>\n%s\n</resources>\n" % "\n".join(rows))
        return texts.check(root, fewer or {}, foreign or {})[0]
    finally:
        shutil.rmtree(root)


def broken(what, word, folder, change, fewer=None):
    files = small_tree()
    change(files[(APP, folder)])
    out = findings(files, fewer)
    ok("%s is named" % what, len(out) == 1 and word in out[0], out)


def replace(row, text):
    return lambda rows: rows.__setitem__(row, text)


def main(argv):
    root = argv[1] if len(argv) > 1 else os.path.join(HERE, "..", "..", "..")
    bad, n = texts.check(root)
    ok("every text of the tree is there in every language (%d texts)" % n, not bad and n > 1000, "\n     ".join(bad))
    ok("a complete app is green", findings(small_tree()) == [], findings(small_tree()))
    broken("a missing translation", "missing: hello", "values-de", lambda rows: rows.pop(0))
    broken("a translation without English", "no such English text", "values-de", lambda rows: rows.append('<string name="old">X</string>'))
    broken("a translated alias", "stands in values/ only", "values-de", lambda rows: rows.append('<string name="off">Aus</string>'))
    broken("a translated fixed name", "stands in values/ only", "values-de", lambda rows: rows.append('<string name="brand">Lümen</string>'))
    broken("a lost placeholder", "other placeholders", "values-ru", replace(1, '<string name="left">%1$s</string>'))
    broken("a placeholder of another kind", "other placeholders", "values-ru", replace(1, '<string name="left">%1$s %2$s</string>'))
    broken("a missing plural form", "ru needs few many one other", "values-ru",
           replace(2, plural("ru").replace('<item quantity="many">%1$d d</item>', "")))
    broken("an empty text", "is empty", "values-ko", replace(0, '<string name="hello"> </string>'))
    broken("a bare quotation mark", "bare quotation mark", "values-ko", replace(0, '<string name="hello">"X"</string>'))
    broken("an alias to nothing", "no text lumen_of", "values", replace(4, '<string name="off">@string/lumen_of</string>'))
    files = small_tree()
    files[(APP, "values-ar")][2] = plural("ar").replace('"one">%1$d d', '"one">day')
    ok("Arabic may say one without a number", findings(files) == [], findings(files))
    files = {k: v for k, v in small_tree().items() if k[0] != APP or k[1] in ("values", "values-ru")}
    ok("an app with one more language needs a row", len(findings(files)) == 16, findings(files))
    ok("with the row it is green", findings(files, {APP: (["ru"], "why")}) == [], findings(files, {APP: (["ru"], "why")}))
    ok("a row nobody needs is named", any("needs no row" in x for x in findings(small_tree(), foreign={"apps/b/res/values/strings.xml": "why"})))
    print("texts_test: %d failed" % len(fails) if fails else "texts_test: GREEN")
    return 1 if fails else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
