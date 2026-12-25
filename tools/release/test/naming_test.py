#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""naming.py (release titles and tags) and models_table.py (the README / install guide tables): python3 naming_test.py"""
import json
import os
import re
import subprocess
import sys
import tempfile
import unittest
from unittest import mock

H = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.dirname(H))
import naming  # noqa: E402
import models_table  # noqa: E402

G = naming.G


def rel(tag, pre=True):
    return {"tag_name": tag, "prerelease": pre, "draft": False}


def model(code, install=False, way="trial"):
    return {"model": code, "stock": [{"version": "v1", "install": install}], "builds": [{"way": way}]}


class Naming(unittest.TestCase):
    def test_titles(self):
        self.assertEqual(naming.title("g0082", "1.1.0-beta4"), "Lumen OS 1.1.0-beta4 \u00b7 Z9X (G0082)")
        # a model code with its own stock edition name keeps it (G0118: the Flagship edition) next to the entry's name
        self.assertEqual(naming.title("g0130", "1.0.10-beta24"),
                         "Lumen OS 1.0.10-beta24 \u00b7 Z9X HB (G0130, G0148), Z9X Flagship (G0118)")
        self.assertEqual(naming.title("g0058", "1.0.10"), "Lumen OS 1.0.10 \u00b7 Play 6 (G0058)")
        # the TITAN have the install and updates since an earlier change: no Live mark any more
        self.assertEqual(naming.title("h0063", "1.0.10-beta16"),
                         "Lumen OS 1.0.10-beta16 \u00b7 TITAN Noir Max (H0063)")
        # the code in the registry name is not repeated; the RS have the install and updates since an earlier change
        self.assertEqual(naming.title("g0114", "1.0.10-beta1"), "Lumen OS 1.0.10-beta1 \u00b7 RS30 Ultra (G0114)")
        self.assertEqual(naming.title("g0070", "1.0.10-beta1"), "Lumen OS 1.0.10-beta1 \u00b7 T10 (G0070)")
        # MIRA and AURA stay Lumen OS Live only
        self.assertEqual(naming.title("g0104", "1.0.10-beta1"),
                         "Lumen OS 1.0.10-beta1 \u00b7 AURA 3 Max (G0104) \u00b7 Live")
        self.assertEqual(naming.channel_title(["g0111", "g0100"]),
                         "Lumen OS updates \u00b7 X50 Ultra (G0111), X50 Ultra Max (G0100)")

    def test_a_beta_of_lumen_os_live_alone(self):
        """wave.tsv decides for one version of a model, the model keeps its updates"""
        with tempfile.TemporaryDirectory() as t, mock.patch.object(naming, "WAVE", os.path.join(t, "wave.tsv")):
            with open(naming.WAVE, "w") as f:
                f.write("# a comment\ng0114\t1.0.10-beta1\t2026-12-01\t1.0.10-beta2\tlive\t1\topen\ng0111\t-\t-\t1.0.10-beta2\tota\t1\topen\n")
            self.assertEqual(naming.title("g0114", "1.0.10-beta2"), "Lumen OS 1.0.10-beta2 \u00b7 RS30 Ultra (G0114) \u00b7 Live")
            self.assertEqual(naming.title("g0114", "1.0.10-beta3"), "Lumen OS 1.0.10-beta3 \u00b7 RS30 Ultra (G0114)")
            self.assertEqual(naming.title("g0111", "1.0.10-beta2"), "Lumen OS 1.0.10-beta2 \u00b7 X50 Ultra (G0111)")
            for bad in ("g0111\t-\t-\t1.0.10-beta2\tota\t1\n", "g0111\t-\t-\t1.0.10-beta2\tboth\t1\topen\n",
                        "g0111\t-\t-\t1.0.10-beta2\tota\t1\topen\n" * 2):
                with open(naming.WAVE, "w") as f:
                    f.write(bad)
                with self.assertRaises(SystemExit):
                    naming.wave()

    def test_tags_are_the_catalog_patterns(self):
        self.assertEqual(naming.tag("g0130", "1.0.10-beta24"), "z9x-hb-1.0.10-beta24")
        self.assertEqual(naming.tag("g0155", "1.0.10-beta20"), "rs30ultramaxflagship-1.0.10-beta20")
        with self.assertRaises(SystemExit):
            naming.tag("g0111", "1.0.10 beta")
        for c in naming.devices.load(G):
            if naming.devices.layered.exists(os.path.join(G, "devices", c, "catalog.conf")):
                self.assertEqual(naming.of_tag(naming.tag(c, "1.0.10-beta3")), (c, "1.0.10-beta3"), c)
        # longest slug wins, channel tags and old v-tags belong to no model
        self.assertEqual(naming.of_tag("rs30ultra-1.0.10-beta4"), ("g0170", "1.0.10-beta4"))
        # a slug that changed: the published tags stay the model's, the new releases take the name's slug
        self.assertEqual(naming.of_tag("g0115-1.0.10-beta5"), ("g0115", "1.0.10-beta5"))
        self.assertEqual(naming.of_tag("rs30ultramax-1.0.10-beta6"), ("g0115", "1.0.10-beta6"))
        self.assertEqual(naming.of_tag("rs30ultra-g0114-1.0.10-beta6"), ("g0114", "1.0.10-beta6"))
        self.assertEqual(naming.of_tag("rs30-1.0.10-beta19"), ("g0155", "1.0.10-beta19"))
        self.assertEqual(naming.line("g0114", ["rs30ultra-1.0.10-beta14", "g0114-1.0.10-beta4", "rs30ultra-g0114-1.0.10-beta6",
                                               "g0114-1.0.10-beta5", "g0114"]),
                         ["rs30ultra-g0114-1.0.10-beta6", "g0114-1.0.10-beta5", "g0114-1.0.10-beta4"])
        self.assertIsNone(naming.of_tag("z9x-hb"))
        self.assertIsNone(naming.of_tag("v1.0.7"))

    def test_new_model_slug(self):
        taken = naming.taken_slugs()
        self.assertEqual(naming.slug("XGIMI MIRA 4K Pro", "G0110", set()), "mira4kpro")
        self.assertEqual(naming.slug("XGIMI RS30 Ultra", "G0114", taken), "rs30ultra-g0114")
        with self.assertRaises(SystemExit):
            naming.slug("XGIMI RS30 Ultra", None, taken)

    def test_model_py_and_publish_use_it(self):
        out = subprocess.run([sys.executable, os.path.join(G, "tools/release/model.py"), "g0111", "1.0.10-beta15"],
                             capture_output=True, text=True, check=True).stdout
        self.assertIn("TAG='x50-1.0.10-beta15'", out)
        self.assertIn("TITLE='Lumen OS 1.0.10-beta15 \u00b7 X50 Ultra (G0111)'", out)
        pub = open(os.path.join(G, "tools/release/publish.sh"), encoding="utf-8").read()
        self.assertIn('name="$TITLE"', pub)
        self.assertNotIn("(beta)", pub)


class Registry(unittest.TestCase):
    """The one registry of what users see (2026-12-08): every model has a name
    (the maker first, no CJK, no code) and a slug for its release tags (never a bare model code); a value two kinds of a
    model.toml use is one [facts] key; every consumer shows the name with the code, never the code alone."""
    CJK = re.compile("[\u2e80-\u9fff\uac00-\ud7af\uf900-\ufaff\uff00-\uffef]")

    def models(self):
        return [c for c in sorted(naming.devices.load(G))
                if naming.devices.layered.exists(os.path.join(G, "devices", c, "catalog.conf"))]

    def test_every_model_has_a_name_and_a_slug(self):
        seen = {}
        for c in self.models():
            d = naming.devices.get(G, c)
            codes = [m.lower() for m in d["models"]]
            self.assertTrue(re.fullmatch(r"(XGIMI|JMGO|Dangbei) [A-Za-z0-9 ]+", d["name"]), (c, d["name"]))
            self.assertIsNone(self.CJK.search(d["name"]), c)
            self.assertFalse(any(m in d["name"].lower().split() for m in codes), (c, "a code is no name"))
            slug = naming.slug_of(c)
            self.assertTrue(re.fullmatch(r"[a-z0-9]+(-[a-z0-9]+)*", slug), (c, slug))
            self.assertNotIn(slug, codes + [c], (c, "the slug of new releases is the name's, never the bare code"))
            for t in naming.tag_patterns(c):
                s = t.split("-{version}")[0]
                self.assertTrue(t.endswith("-{version}"), (c, t))
                self.assertNotIn(s, seen, (c, s, "a slug once published is never another model's"))
                seen[s] = c

    def test_a_value_two_kinds_use_is_one_fact(self):
        import tomllib
        for c in self.models():
            t = tomllib.load(open(os.path.join(G, "devices", c, "model.toml"), "rb"))
            b, cat, dev, facts = t.get("build", {}), t.get("catalog", {}), t.get("device", {}), t.get("facts", {})
            d = naming.devices.get(G, c)
            if "var.NAME" in b:
                self.assertEqual((b["var.NAME"], dev.get("name")), ({"fact": "name"}, {"fact": "name"}), c)
            if "var.TAGP" in b:
                self.assertEqual(b["var.TAGP"], {"fact": "slug"}, c)
                self.assertEqual(cat.get("tag"), {"fact": "slug", "suffix": "-{version}"}, c)
                self.assertEqual(facts["slug"], naming.slug_of(c), c)
            if "name" in facts:
                self.assertEqual(facts["name"], d["name"], c)
            bpath = os.path.join(G, "devices", c, "build.conf")
            # image = 'none': no image recipe yet, so no image name or tag to hold to the registry
            bconf = naming.devices.layered.effective(bpath) if naming.devices.layered.exists(bpath) else {}
            if "var.NAME" in bconf:
                self.assertEqual(bconf["var.NAME"], d["name"], (c, "the image's name is the registry's"))
            if "var.TAGP" in bconf:
                self.assertEqual(bconf["var.TAGP"], naming.slug_of(c), (c, "the image's tag prefix is the slug"))

    def test_consumers_show_the_name_with_the_code(self):
        sys.path.insert(0, os.path.join(G, "tools", "stats"))
        import gen_models
        sys.path.insert(0, os.path.join(G, "tools", "devices"))
        import installer_catalog as ic
        for c in self.models():
            d = naming.devices.get(G, c)
            t = naming.title(c, "1.0.10-beta3")
            for n, ms in naming.groups(d):
                self.assertIn("%s (%s)" % (n, ", ".join(ms)), t, c)
            self.assertTrue(naming.brand_label(d).startswith(d["name"].split()[0] + " "), c)
            conf = ic.read_conf(os.path.join(G, "devices", c, "catalog.conf"))
            rx = ic.tag_re(conf)
            for p in naming.tag_patterns(c):
                self.assertEqual(rx.match(p.replace("{version}", "1.0.10-beta3")).group(1), "1.0.10-beta3", (c, p))
        labels = json.loads(gen_models.server_block().split("LABELS = ", 1)[1])
        for c in self.models():
            d = naming.devices.get(G, c)
            for k in [naming.devices.layered.old_name(G, c)] + [m.lower() for m in d["models"]]:
                self.assertIn(k, labels, c)
                self.assertRegex(labels[k], r"^(XGIMI|JMGO|Dangbei) .+ \([A-Z0-9, ]+\)$", k)
        # the stats server and the download counter carry the generated blocks of this registry
        for path, block in ((gen_models.SERVER, gen_models.server_block()), (gen_models.DOWNLOADS, gen_models.downloads_block())):
            with open(path, encoding="utf-8") as f:
                self.assertEqual(f.read(), gen_models.spliced(path, block), path)


class Table(unittest.TestCase):
    CAT = {"models": [model("G0082", install=True), model("G0058", way="computer"), model("H0063"),
                      model("G0130", install=True), model("G0148", install=True), model("G9999")]}
    REL = [rel("z9x-1.0.10", False), rel("z9x-1.1.0-beta4"), rel("z9x-1.1.0-beta3"), rel("z9x"),
           rel("play6-1.0.10", False), rel("play6-1.0.10-beta4"), rel("titanmax-1.0.10-beta7"),
           rel("titanmax-1.0.10-beta6"), rel("v1.0.7", False)]

    def test_rows(self):
        rs = {r["c"]: r for r in models_table.rows(self.CAT, self.REL)}
        self.assertEqual(sorted(rs), ["g0058", "g0082", "h0063"])  # HB: no release in this list
        self.assertEqual((rs["g0082"]["stable"], rs["g0082"]["beta"]), ("1.0.10", "1.1.0-beta4"))
        self.assertEqual((rs["g0058"]["stable"], rs["g0058"]["beta"]), ("1.0.10", None))
        self.assertEqual([rs[c]["what"] for c in ("g0082", "g0058", "h0063")],
                         ["install", "computer", "live"])
        self.assertEqual(rs["h0063"]["guide"], "mt9681-aidl")
        self.assertEqual(rs["g0082"]["guide"], "hidl")
        self.assertEqual(rs["g0058"]["guide"], "computer-install")

    def test_own_names_and_codes_in_the_catalog(self):
        rels = self.REL + [rel("z9x-hb-1.0.10-beta40")]
        # before the first image for the G0118 the catalog has no G0118 row: the HB row names the other two codes only
        rs = [r for r in models_table.rows(self.CAT, rels) if r["c"] == "g0130"]
        self.assertEqual([(r["name"], r["codes"]) for r in rs], [("XGIMI Z9X HB", "G0130, G0148")])
        # with its row: its own line under its stock edition name
        cat = {"models": self.CAT["models"] + [model("G0118", install=True)]}
        rs = [r for r in models_table.rows(cat, rels) if r["c"] == "g0130"]
        self.assertEqual([(r["name"], r["codes"], r["what"]) for r in rs],
                         [("XGIMI Z9X Flagship", "G0118", "install"), ("XGIMI Z9X HB", "G0130, G0148", "install")])

    def test_published_flagship_uses_the_shared_guide_in_all_tables(self):
        cat = {"models": [model("G0169"), model("G0100", install=True)]}
        versions = [rel(naming.tag(c, "1.0.10-beta2")) for c in ("g0169", "g0100")]
        rs = models_table.rows(cat, versions)
        self.assertEqual({r["guide"] for r in rs}, {"mt9681-aidl"})
        for f in models_table.FILES:
            _, rendered = models_table.render(os.path.join(G, f), rs)
            row, = [line for line in rendered.splitlines() if "| G0169 |" in line]
            self.assertIn("RS30 Ultra Flagship", row)
            if not f.startswith("apps/installer/"):
                lang = "ru" if f.endswith("ru.md") else "en"
                self.assertIn(f"mt9681-aidl/{lang}.md", row)

    def test_tables_follow_the_wording_rules(self):
        rs = models_table.rows(self.CAT, self.REL)
        for kind in ("install", "installer"):
            for lang in ("en", "ru"):
                t = models_table.table(kind, lang, rs, "docs/install/")
                for bad in (";", "\u2014", "\u2013", " - "):
                    self.assertNotIn(bad, t, (kind, lang))
        en = models_table.table("install", "en", rs, "docs/install/")
        self.assertIn("Install Lumen OS permanently", en)
        self.assertIn("| XGIMI TITAN Noir Max | H0063 | Lumen OS Live only, beta | [guide](docs/install/mt9681-aidl/en.md) |", en)
        self.assertIn("\u0423\u0441\u0442\u0430\u043d\u043e\u0432\u0438\u0442\u044c Lumen OS "
                      "\u043d\u0430\u0441\u043e\u0432\u0441\u0435\u043c", models_table.table("install", "ru", rs, ""))

    def test_every_default_file_has_its_block(self):
        rs = models_table.rows(self.CAT, self.REL)
        for f in models_table.FILES:
            old, new = models_table.render(os.path.join(G, f), rs)
            self.assertIn("<!-- models:end -->", new, f)


if __name__ == "__main__":
    unittest.main()
