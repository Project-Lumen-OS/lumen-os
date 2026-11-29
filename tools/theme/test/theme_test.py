#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""Tests of the theme tools: the generator (tokens.json -> Theme.java, Curves.java, Palette.java, tokens.xml), the
scanner that finds raw UI values, and the ratchet check (check_theme.py). Run: python3 -B tools/theme/test/theme_test.py
(tools/arch/run_full.sh runs it; tools/theme/test/mutate.py proves every test can fail). THEME_DIR=<dir> runs the same
tests against a copy of the tools (the mutants)."""
import copy
import io
import json
import os
import shutil
import sys
import tempfile
import unittest
from contextlib import redirect_stdout, redirect_stderr

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.abspath(os.path.join(HERE, "..", "..", ".."))
TOOLS = os.environ.get("THEME_DIR") or os.path.dirname(HERE)
sys.path.insert(0, TOOLS)
import check_theme  # noqa: E402
import gen_theme  # noqa: E402
import scan  # noqa: E402


def tokens():
    with open(os.path.join(ROOT, gen_theme.TOKENS), encoding="utf-8") as f:
        return json.load(f)


def quiet(fn, *a):
    out, err = io.StringIO(), io.StringIO()
    with redirect_stdout(out), redirect_stderr(err):
        rc = fn(*a)
    return rc, out.getvalue() + err.getvalue()


def java_hits(src, rel="apps/x/src/org/x/A.java", params=None):
    return [(h[0], h[1]) for h in scan.scan_java(rel, src, params)]


UI = "import android.view.View;\n"


class GeneratorTest(unittest.TestCase):
    def test_outputs_are_what_the_tokens_give(self):
        rc, out = quiet(gen_theme.main, ["--check", "--root", ROOT])
        self.assertEqual(rc, 0, out)

    def test_same_tokens_same_outputs(self):
        self.assertEqual(gen_theme.outputs(ROOT), gen_theme.outputs(ROOT))

    def test_theme_is_plain_java_the_curves_apart(self):
        t = gen_theme.gen_theme(tokens())
        self.assertNotIn("import android", t)
        self.assertIn("public static final class Color", t)
        c = gen_theme.gen_curves(tokens())
        self.assertIn("public static final Interpolator EMPHASIZED = new PathInterpolator(0.2f, 0f, 0f, 1f);", c)

    def test_roles_name_their_step(self):
        t = gen_theme.gen_theme(tokens())
        self.assertIn("@ThemeDimen public static final int CAPTION = 20;", t)
        self.assertIn("(= T20)", t)

    def test_alpha_rounds_as_the_app(self):
        self.assertEqual(gen_theme.java_round_alpha(0.1), 26)       # Math.round(25.5f)
        self.assertEqual(gen_theme.java_round_alpha(0.5), 128)
        self.assertEqual(gen_theme.java_round_alpha(0.95), 242)
        self.assertEqual(gen_theme.java_round_alpha(1.0), 255)

    def test_palette_refs_resolve_with_their_alpha(self):
        tok = tokens()
        pal = gen_theme.resolve_palette(tok)
        ink = pal["light"]["ptext1"]           # the light menu is made from the Sand set, the dark one is literal
        self.assertEqual(pal["light"]["menuMute"], (gen_theme.java_round_alpha(0.68) << 24) | (ink & 0xFFFFFF))
        self.assertEqual(pal["dark"]["menuPanel"] & 0xFFFFFFFF, 0xF016171A)
        self.assertEqual(pal["light"]["menuValueFocused"] & 0xFFFFFFFF, 0xE0FFFFFF)

    def test_xml_has_every_palette_colour(self):
        tok = tokens()
        out = next(o for o in tok["xml"]["outputs"] if o.get("palette"))
        xml = gen_theme.gen_xml(tok, out)
        self.assertIn('<color name="lumen_dark_surface">', xml)
        self.assertNotIn("lumen_dark_menu_panel", xml)        # the quick menu group is Java only (xml: false)

    def _bad(self, edit, what):
        tok = tokens()
        edit(tok)
        with self.assertRaises(gen_theme.TokenError, msg=what):
            gen_theme.gen_theme(tok)

    def test_refuses_a_text_role_with_an_unnamed_weight(self):
        self._bad(lambda t: t["type"]["roles"][0].__setitem__(2, 455), "weight 455")

    def test_refuses_a_text_size_off_the_scale(self):
        self._bad(lambda t: t["type"]["roles"][0].__setitem__(1, 73), "size 73")

    def test_refuses_a_duration_off_the_scale(self):
        self._bad(lambda t: t["motion"]["roles"][0].__setitem__(1, 161), "161 ms")

    def test_refuses_a_falling_scale(self):
        self._bad(lambda t: t["radius"]["scale"].reverse(), "falling radius scale")

    def test_refuses_an_alpha_with_three_decimals(self):
        self._bad(lambda t: t["alpha"]["scale"].append(0.995), "alpha 0.995")

    def test_refuses_a_role_that_names_code(self):
        self._bad(lambda t: t["space"]["roles"][1].__setitem__(1, {"expr": "System.exit(1)"}), "expr")

    def test_refuses_a_curve_without_four_points(self):
        tok = tokens()
        tok["motion"]["curves"][0][1] = [0.2, 0, 1]
        with self.assertRaises(gen_theme.TokenError):
            gen_theme.gen_curves(tok)

    def test_check_names_an_edited_output(self):
        tmp = tempfile.mkdtemp()
        try:
            for rel, text in gen_theme.outputs(ROOT).items():
                os.makedirs(os.path.dirname(os.path.join(tmp, rel)), exist_ok=True)
                with open(os.path.join(tmp, rel), "w", encoding="utf-8") as f:
                    f.write(text.replace("= 0xFF3B78E7;", "= 0xFF2F6BFF;"))
            os.makedirs(os.path.join(tmp, "tools", "theme"), exist_ok=True)
            shutil.copy(os.path.join(ROOT, gen_theme.TOKENS), os.path.join(tmp, gen_theme.TOKENS))
            rc, out = quiet(gen_theme.main, ["--check", "--root", tmp])
            self.assertEqual(rc, 1)
            self.assertIn("Theme.java is not what tokens.json gives", out)
        finally:
            shutil.rmtree(tmp)


class ScanTest(unittest.TestCase):
    def test_finds_each_kind_of_raw_value(self):
        src = UI + """class A {
    void f(TextView t, GradientDrawable g, View v) {
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX, 22);
        g.setCornerRadius(px(24));
        g.setColor(0xFF112233);
        v.animate().setDuration(300).setInterpolator(new PathInterpolator(0.2f, 0f, 0f, 1f));
        v.setAlpha(0.5f);
        int f = WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
    }
}"""
        hits = java_hits(src)
        for want in (("text_size", "22"), ("radius", "24"), ("color", "#FF112233"), ("motion", "300"),
                     ("curve", "Path(0.2,0,0,1)"), ("alpha", "0.5"), ("window", "FLAG_NOT_TOUCHABLE")):
            self.assertIn(want, hits)

    def test_tokens_zero_one_and_halving_are_no_values(self):
        src = UI + """class A {
    void f(View v, GradientDrawable g) {
        v.setAlpha(1f);
        v.setPadding(0, px(Theme.Space.S24), 0, 0);
        g.setCornerRadius(px(Theme.Radius.CARD) / 2f);
    }
}"""
        self.assertEqual(java_hits(src), [])

    def test_a_waiver_keeps_data_out(self):
        src = UI + "class A { int qr = 0xFFFFFFFF; // theme: the QR code needs white\n}"
        self.assertEqual(java_hits(src), [])
        src = UI + "class A { void f(View v) { v.animate().setDuration(1234); // theme: the vendor's timing\n} }"
        self.assertEqual(java_hits(src), [])
        self.assertEqual(java_hits(UI + "class A { int qr = 0xFFFFFFFF;\n}"), [("color", "#FFFFFFFF")])

    def test_named_style_constants(self):
        src = UI + "final class FooStyle { static final int TITLE_SIZE = 30, PAD = 12, CORNER_RADIUS = 20; }"
        hits = java_hits(src, "apps/x/src/org/x/FooStyle.java")
        self.assertEqual(sorted(hits), [("radius", "20"), ("spacing", "12"), ("text_size", "30")])

    def test_a_literal_at_an_annotated_parameter(self):
        api = "class Paint2 { static void fill(@ThemeColor int c, @ThemeDimen float r) {} }"
        params = scan.theme_params([api])
        self.assertEqual(params, {"Paint2.fill": {0: "color", 1: "dimen"}})
        hits = java_hits(UI + "class A { void f() { Paint2.fill(0xFF000000, 12); } }", params=params)
        self.assertEqual(sorted(hits), [("color", "#FF000000"), ("dimen", "12")])

    def test_xml_values_and_waivers(self):
        xml = """<shape xmlns:android="http://schemas.android.com/apk/res/android">
    <corners android:radius="12dp" />
    <solid android:color="#FF202020" />
    <stroke android:width="2dp" android:color="@color/lumen_dark_panel" />
    <solid android:color="#FFFFFFFF" /> <!-- theme: a QR card -->
</shape>"""
        hits = [(h[0], h[1]) for h in scan.scan_xml("apps/x/res/drawable/lumen_x.xml", xml)]
        self.assertEqual(sorted(hits), [("color", "#FF202020"), ("radius", "12dp"), ("stroke", "2dp")])

    def test_scope(self):
        self.assertTrue(scan.in_scope("apps/LumenHome/src/org/lumen/home/ui/RowView.java"))
        self.assertFalse(scan.in_scope("apps/core/lumen-ui/src/org/lumen/ui/theme/Ui.java"))     # the theme
        self.assertFalse(scan.in_scope("apps/core/lumen-ui/src/org/lumen/ui/Palette.java"))      # generated
        self.assertFalse(scan.in_scope("apps/LumenHome/test/home2/HeroMotionTest.java"))
        self.assertFalse(scan.in_scope("apps/LumenHome/res/values-ru/strings.xml"))

    def test_only_ui_files(self):
        self.assertEqual(java_hits("class Hal { static final int CODE_PAD = 0x7F; int x = 300; }"), [])


class CheckTest(unittest.TestCase):
    def setUp(self):
        self.root = tempfile.mkdtemp()
        os.makedirs(os.path.join(self.root, "tools", "theme"))
        shutil.copy(os.path.join(ROOT, check_theme.TOKENS), os.path.join(self.root, check_theme.TOKENS))
        self.a = os.path.join(self.root, "apps", "x", "src", "org", "x", "A.java")
        os.makedirs(os.path.dirname(self.a))
        self.write("g.setColor(0xFF112233); t.setTextSize(TypedValue.COMPLEX_UNIT_PX, 22);")

    def tearDown(self):
        shutil.rmtree(self.root)

    def write(self, body):
        with open(self.a, "w", encoding="utf-8") as f:
            f.write(UI + "class A { void f() { %s } }\n" % body)

    def run_check(self, *flags):
        return quiet(check_theme.main, ["--root", self.root] + list(flags))

    def test_ratchet(self):
        rc, out = self.run_check("--update")
        self.assertEqual(rc, 0, out)
        rc, out = self.run_check()
        self.assertEqual(rc, 0, out)
        self.assertIn("GREEN, 2 raw values", out)
        self.write("g.setColor(0xFF112233); t.setTextSize(TypedValue.COMPLEX_UNIT_PX, 22); v.setDuration(300);")
        rc, out = self.run_check()
        self.assertEqual(rc, 1)
        self.assertIn("apps/x/src/org/x/A.java: 3 raw values, the baseline allows 2", out)
        self.write("g.setColor(Theme.Color.WHITE);")
        rc, out = self.run_check()
        self.assertEqual(rc, 1)
        self.assertIn("run --update to lock the progress in", out)
        self.run_check("--update")
        rc, out = self.run_check()
        self.assertEqual(rc, 0, out)

    def test_strict_needs_zero(self):
        rc, out = self.run_check("--strict")
        self.assertEqual(rc, 1)
        self.write("g.setColor(Theme.Color.WHITE);")
        rc, out = self.run_check("--strict")
        self.assertEqual(rc, 0, out)

    def test_file_mode_names_the_token(self):
        rc, out = self.run_check("--file", "apps/x/src/org/x/A.java")
        self.assertEqual(rc, 0)
        self.assertIn("-> Theme.Type.T22", out)
        self.assertIn("2 raw values", out)

    def test_suggestions(self):
        idx = check_theme.token_index(ROOT)
        self.assertEqual(check_theme.suggest(idx, "curve", "Path(0.2,0,0,1)"), "Curves.EMPHASIZED")
        self.assertIn("Theme.Space.S24", check_theme.suggest(idx, "spacing", "24"))
        self.assertIn("fold 25 -> 24", check_theme.suggest(idx, "radius", "25"))
        self.assertIn("(12dp = 24 design px)", check_theme.suggest(idx, "spacing", "12dp"))


class DesignDocTest(unittest.TestCase):
    """the design notes: its token table names every role of tokens.json and no role that is gone."""

    def roles(self):
        t = tokens()
        names = {"Color." + v[0] for v in t["color"]["values"]}
        names |= {"Palette." + f[0] for g in t["palette"]["groups"] for f in g["fields"]}
        for key, cls in (("alpha", "Alpha"), ("type", "Type"), ("radius", "Radius"), ("stroke", "Stroke"),
                         ("space", "Space"), ("elevation", "Elevation"), ("size", "Size"), ("motion", "Motion")):
            names |= {cls + "." + r[0] for r in t[key]["roles"]}
        names |= {"Curves." + r[0] for r in t["motion"]["curves"]}
        names |= {"Focus." + r[0] for r in t["motion"]["scales"]}
        return names

    def documented(self, text):
        out, cls = set(), None
        for line in text.split("## Tokens", 1)[1].split("\n"):
            if line.startswith("### "):
                head = line[4:].split(" (")[0]
                cls = {"Theme.Type, Theme.Weight, Theme.Text": "Type", "Palette": "Palette",
                       "Curves": "Curves"}.get(head, head.replace("Theme.", ""))
            elif line.startswith("| `") and cls:
                out.add(cls + "." + line.split("`")[1])
        return out

    def test_every_role_is_in_the_table(self):
        with open(os.path.join(ROOT, "tools/theme/DESIGN.md"), encoding="utf-8") as f:
            doc = self.documented(f.read())
        want = self.roles()
        self.assertEqual(sorted(want - doc), [], "roles missing from DESIGN.md")
        self.assertEqual(sorted(doc - want), [], "DESIGN.md names roles tokens.json does not have")

    def test_the_table_is_a_generated_output(self):
        res = gen_theme.outputs(ROOT)
        self.assertIn(gen_theme.DESIGN_MD, res)
        self.assertIn("| `CARD_OVER_VIDEO` | 0.95 |", res[gen_theme.DESIGN_MD])
        with self.assertRaises(gen_theme.TokenError):
            gen_theme.gen_design(tokens(), "# a DESIGN.md without the mark\n")

    def test_the_table_reader_sees_a_missing_row(self):
        with open(os.path.join(ROOT, "tools/theme/DESIGN.md"), encoding="utf-8") as f:
            text = f.read()
        self.assertNotIn("Radius.CARD", self.documented(text.replace("| `CARD` | 20 |", "| CARD | 20 |")))


if __name__ == "__main__":
    r = unittest.main(exit=False, verbosity=1).result
    n = r.testsRun
    bad = len(r.failures) + len(r.errors)
    print("%s theme_test: %d tests, %d failed" % ("ok  " if not bad else "FAIL", n, bad))
    sys.exit(1 if bad else 0)
