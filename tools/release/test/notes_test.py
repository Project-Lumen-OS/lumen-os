#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""notes_test.py: the notes of the releases (notes.py) out of changes/notes.toml: which model is told what, both forms, and what the
check of the source refuses: python3 tools/release/test/notes_test.py"""
import copy
import json
import os
import re
import sys
import tempfile
import unittest

H = os.path.dirname(os.path.abspath(__file__))
R = os.path.dirname(H)
sys.path.insert(0, R)
import naming  # noqa: E402
import notes  # noqa: E402

NAME = naming.brand_label(naming.devices.get(naming.G, "g0111"))
FAMILIES = {"x50": "g0111 g0100", "rs30": "g0114 g0155", "hb": "g0130"}


def note(i, day="2026-12-24", who="all", **more):
    return dict({"id": i, "day": day, "for": who, "en": "English %s." % i, "ru": "Русский %s." % i}, **more)


def row(m, last="1.0.10-beta4", day="2026-12-19", new="1.0.10-beta5", way="ota"):
    return {"model": m, "last": last, "day": day, "next": new, "way": way, "group": "1", "decision": "open"}


def source(*ns, **left):
    return {"families": dict(FAMILIES), "left_out": left, "note": list(ns)}


class Notes(unittest.TestCase):
    def ids(self, src, r):
        return [n["id"] for n in notes.of_model(src, r)]

    def test_who_is_told_what(self):
        src = source(note("all"), note("older", "2026-12-18"), note("same", "2026-12-19"), note("x50", who="x50"), note("one", who="rs30 -g0155"),
                     note("ota", way="ota"), note("live", way="live"), note("moved", had="2026-12-18"))
        self.assertEqual(self.ids(src, row("g0111")), ["all", "x50", "ota", "moved"])
        self.assertEqual(self.ids(src, row("g0114", way="live")), ["all", "one", "live", "moved"])
        self.assertEqual(self.ids(src, row("g0155", day="2026-12-13", way="live")), ["all", "older", "same", "live"])
        self.assertEqual(self.ids(src, row("g0130", last="-", day="-")), [])

    def test_the_two_languages_and_the_updater(self):
        src = source(note("a", short=["Short a.", "Коротко а."]), note("b"))
        md = notes.markdown(src, row("g0111"))
        ru, en = md.split("\n\n---\n\n")
        self.assertTrue(ru.startswith("**Бета 5 для %s.**\n" % NAME) and en.startswith("**Beta 5 for %s.**\n" % NAME))
        self.assertIn("Что нового с беты 4\n* Русский a.\n* Русский b.\n", ru)
        self.assertIn("What is new since beta 4\n* English a.\n* English b.\n", en)
        self.assertIn("V1.2.66 или V1.3.38. Установка стирает", ru)
        c = notes.changelog(src, row("g0111"))
        self.assertEqual(c["en"], "Lumen OS 1.0.10 beta 5. Short a. The full update is downloaded, your data stays.")
        self.assertEqual(c["ru"], "Lumen OS 1.0.10 бета 5. Коротко а. Обновление скачивается целиком, ваши данные сохраняются.")

    def test_lumen_os_live_alone_promises_no_install(self):
        md = notes.markdown(source(note("a")), row("g0114", way="live"))
        self.assertIn("Только Lumen OS Live.", md)
        self.assertIn("This beta cannot be installed for good.", md)
        for word in ("Насовсем ставится", "It can be installed", "Lumen OS update in the settings"):
            self.assertNotIn(word, md)

    def test_a_first_beta_says_what_is_inside(self):
        md = notes.markdown(source(note("a")), row("g0168", last="-", day="-", new="1.0.10-beta1", way="live"))
        self.assertIn("Первая бета для этого проектора. Что внутри\n* ", md)
        self.assertNotIn("English a", md)
        self.assertNotRegex(md, "Что нового|What is new since")

    def test_what_the_check_refuses(self):
        wave = {"g0111": row("g0111"), "g0114": row("g0114", way="live")}
        good = source(note("a", **{"from": "a.md"}), **{"b.md": "for developers"})
        good["families"] = {"x50": "g0111", "rs30": "g0114"}
        self.assertEqual(notes.problems(good, wave, ["a.md", "b.md"]), [])
        for word, change in (("changes/c.md is in no note", None),
                             ("[families]: g0114 stands 0 times", lambda s: s["families"].update(rs30="g0155")),
                             ("there is no changes/b.md", "gone"),
                             ("is told and left out", lambda s: s["left_out"].update({"a.md": "x"})),
                             ("is no family and no model", lambda s: s["note"][0].update({"for": "x51"})),
                             ("each id once", lambda s: s["note"].append(dict(s["note"][0]))),
                             ("no other key", lambda s: s["note"][0].update(who="x")),
                             ("without a dash", lambda s: s["note"][0].update(en="One \u2014 two.")),
                             ("ends with a full stop", lambda s: s["note"][0].update(ru="Русский")),
                             ("ru is Russian", lambda s: s["note"][0].update(ru="English.")),
                             ("nothing is new since", lambda s: s["note"][0].update(day="2026-12-01")),
                             ("room is for", lambda s: s["note"][0].update(short=["x" * 1400 + ".", "ы."]))):
            with self.subTest(word):
                src, changed = copy.deepcopy(good), ["a.md", "b.md"]
                if change is None:
                    changed.append("c.md")
                elif change == "gone":
                    changed.remove("b.md")
                else:
                    change(src)
                self.assertTrue(any(word in e for e in notes.problems(src, wave, changed)), notes.problems(src, wave, changed))

    def test_the_source_of_this_wave(self):
        src, wave = notes.source(), naming.wave()
        changed = [n for n in os.listdir(os.path.join(notes.G, "changes")) if n.endswith(".md") and n != "README.md"]
        self.assertEqual(notes.problems(src, wave, changed), [])
        with tempfile.TemporaryDirectory() as t:
            for m, r in wave.items():
                self.assertEqual(notes.main(["write", m, os.path.join(t, m)]), 0)
                with open(os.path.join(t, m, "notes.md"), encoding="utf-8") as f:
                    md = f.read()
                self.assertEqual(md.count("\n\n---\n\n"), 1, m)
                self.assertNotRegex(md, r"[\u2013\u2014]|[{}]|None", m)
                self.assertTrue(re.match(r"\*\*Бета \d+ для [A-Z][A-Za-z]+ ", md), m)     # the maker first, as he writes himself: XGIMI, Dangbei
                log = os.path.join(t, m, "changelog.json")
                self.assertEqual(os.path.exists(log), r["way"] == "ota", m)
                if r["way"] == "ota":
                    with open(log, encoding="utf-8") as f:
                        self.assertEqual(sorted(json.load(f)), ["en", "ru"])


if __name__ == "__main__":
    unittest.main()
