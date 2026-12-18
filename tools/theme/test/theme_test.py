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
import re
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
        self.assertIn("@ThemeDimen public static final int CARD = 20;", t)
        self.assertIn("(= R20)", t)

    def test_text_roles_are_text_styles_of_steps(self):
        t = gen_theme.gen_theme(tokens())
        self.assertIn("public static final TextStyle CAPTION = new TextStyle(Type.T", t)
        self.assertNotIn("public static final int CAPTION", t.split("class Weight")[1].split("class Radius")[0])
        self.assertRegex(t, r"public static final TextStyle MENU_LABEL_\w+ = new TextStyle\(Type\.T\d+, Weight\.\w+")

    def test_unify_gives_every_variant_its_role(self):
        tok = tokens()
        tok["_unify"] = True
        st = {n: s for n, _, s, _ in gen_theme.text_styles(tok, True)}
        exact = tuple(tok["text"]["exact"])
        for v in tok["text"]["variants"]:
            if v[1].startswith(exact):
                self.assertNotEqual(st[v[0]].key(), st[v[1]].key(), "a stock parity variant stays exact: " + v[0])
            else:
                self.assertEqual(st[v[0]].key(), st[v[1]].key(), v[0])

    def test_refuses_a_variant_equal_to_its_role(self):
        def same(t):
            r = t["text"]["roles"][0]
            t["text"]["variants"].append([r[0] + "_COPY", r[0], r[1], r[2], "a copy"] + r[4:])
        self._bad(same, "a variant equal to its role")

    def test_refuses_a_variant_named_off_its_role(self):
        def off(t):
            r = t["text"]["roles"][0]
            t["text"]["variants"].append(["OTHER_NAME", r[0], r[1] + 2 if r[1] + 2 in t["type"]["scale"] else 12, r[2], "x"])
        self._bad(off, "a variant whose name is not its role's")

    def test_refuses_a_line_height_off_its_steps(self):
        def line(t):
            v = t["text"]["variants"][0]
            del v[5:]
            v.append({"line": 1.77})
        self._bad(line, "line 1.77")

    def test_dimension_variants_keep_their_value_and_type(self):
        t = gen_theme.gen_theme(tokens())
        space = t.split("class Space {")[1].split("class Elevation {")[0]
        self.assertRegex(space, r"Variant of [A-Z_]+: [^\n]+\n\s+@ThemeDimen public static final (int|float) [A-Z_]+")
        tok = tokens()
        for key, cls, _ in gen_theme.DIM_KINDS:
            roles = {r[0]: r[1] for r in tok[key]["roles"]}
            for v in tok[key].get("variants", []):
                self.assertTrue(v[0].startswith(v[1] + "_"), v[0])
                self.assertIn(v[1], roles, v[0])

    def test_unify_gives_dimension_variants_their_role_and_keeps_exact_places(self):
        tok = tokens()
        tok["_unify"] = ["space", "radius", "alpha", "size"]
        for key, cls, _ in gen_theme.DIM_KINDS:
            roles = {r[0]: r[1] for r in tok[key]["roles"]}
            raw = {v[0]: v[2] for v in tok[key].get("variants", [])}
            for name, role, val, _, _, ex in gen_theme.dim_variants(tok, key, cls):
                self.assertEqual(float(val), float(raw[name] if ex else roles[role]), name)
        st = {n: s for n, _, s, _ in gen_theme.text_styles(tok, tok["_unify"])}
        for v in tok["text"]["variants"]:                    # unifying spacing leaves the text as it is
            self.assertNotEqual(st[v[0]].key(), st[v[1]].key(), v[0])
        r = next(r for r in tok["space"]["roles"] if not isinstance(r[1], dict) and float(r[1]) == int(r[1]))
        tok["space"]["variants"].append([r[0] + "_HALF", r[0], r[1] + 0.5, "a half step"])
        t = gen_theme.gen_theme(tok)                           # unified onto an int role, the float stays a float
        self.assertIn("public static final float %s_HALF = %s;" % (r[0], gen_theme.jnum(r[1], "float")), t)

    def test_refuses_a_dimension_variant_equal_to_its_role_or_named_off_it(self):
        def same(t):
            r = next(r for r in t["space"]["roles"] if not isinstance(r[1], dict))
            t["space"]["variants"].append([r[0] + "_COPY", r[0], r[1], "a copy"])
        self._bad(same, "a variant equal to its role")

        def off(t):
            r = next(r for r in t["radius"]["roles"] if not isinstance(r[1], dict))
            t["radius"]["variants"].append(["OTHER_NAME", r[0], r[1] + 1, "x"])
        self._bad(off, "a variant whose name is not its role's")

        def nobody(t):
            t["alpha"]["variants"].append(["NO_ROLE_X", "NO_ROLE", 0.5, "x"])
        self._bad(nobody, "a variant of no role")

    def test_an_exact_place_may_equal_its_role(self):
        tok = tokens()
        r = next(r for r in tok["space"]["roles"] if not isinstance(r[1], dict) and not r[0].startswith("XGIMI"))
        tok["space"]["variants"].append([r[0] + "_" + tok["space"]["exact"][0], r[0], r[1], "a stock copy"])
        self.assertIn(r[0] + "_" + tok["space"]["exact"][0], gen_theme.gen_theme(tok))

    def test_named_ladders_follow_their_alpha(self):
        tok = tokens()
        t = gen_theme.gen_theme(tok)
        named = gen_theme.ladder_names(tok)
        self.assertTrue(named)
        for base, name, a in named:
            rgb = 0xFFFFFF if base == "WHITE" else 0
            self.assertIn("public static final int %s_%s = %s;" % (base, name, gen_theme.hexc(
                (gen_theme.java_round_alpha(a) << 24) | rgb)), t)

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

    def test_tokens_xml_holds_what_xml_reads(self):
        out = next(o for o in tokens()["xml"]["outputs"] if o["path"] == "apps/core/lumen-ui/share/tokens.xml")
        written, reads = {v[1] for v in out["values"]}, set()
        for top in ("apps", "devices", "vendors", "tools"):
            for d, dirs, fs in os.walk(os.path.join(ROOT, top)):
                dirs[:] = [x for x in dirs if x not in ("build", ".git", "out")]
                for f in fs:
                    p = os.path.join(d, f)
                    if f.endswith((".xml", ".java")) and not p.endswith("apps/core/lumen-ui/share/tokens.xml"):
                        with open(p, encoding="utf-8", errors="replace") as fh:
                            reads |= set(re.findall(r"(?:@color/|R\.color\.)((?:lumen_(?:light|dark)_|z9x_)\w+)",
                                                    fh.read()))
        self.assertEqual(sorted(written - reads), [])        # no colour nobody reads
        self.assertEqual(sorted(reads - written), [])        # every colour XML reads is a token

    def test_app_values_are_tokens_in_resource_units(self):
        out = {"path": "apps/x/res/values/lumen_theme.xml", "about": "X.", "values": [
            ["dimen", "gap", "Space.S24", "a gap"], ["dimen", "label", "Type.T36", "a label"],
            ["dimen", "hair", "Space.S2", "a hairline"], ["color", "ink", "Color.WHITE_A70", "ink"],
            ["color", "field", "dark.bg", "the field"]]}
        xml = gen_theme.gen_xml(tokens(), out)
        self.assertIn('<dimen name="gap">12dp</dimen>', xml)        # design px / 2 = dp, so XML equals Ui.px
        self.assertIn('<dimen name="label">18sp</dimen>', xml)      # a text size stays sp
        self.assertIn('<dimen name="hair">1dp</dimen>', xml)
        self.assertIn('<color name="ink">#B3FFFFFF</color>', xml)
        self.assertIn('<color name="field">#FF0E1014</color>', xml)
        self.assertIn("GENERATED by tools/theme/gen_theme.py", xml)

    def test_refuses_an_app_value_that_is_no_token(self):
        for v in (["dimen", "gap", "Space.S25", "no step"], ["color", "ink", "Space.S24", "a size as colour"],
                  ["dimen", "gap", "Color.WHITE", "a colour as size"], ["integer", "n", "Space.S24", "kind"]):
            with self.assertRaises(gen_theme.TokenError, msg=v):
                gen_theme.gen_xml(tokens(), {"path": "p", "about": "X.", "values": [v]})

    def _bad(self, edit, what):
        tok = tokens()
        edit(tok)
        with self.assertRaises(gen_theme.TokenError, msg=what):
            gen_theme.gen_theme(tok)

    def test_refuses_a_text_role_with_an_unnamed_weight(self):
        self._bad(lambda t: t["text"]["roles"][0].__setitem__(2, 455), "weight 455")

    def test_refuses_a_text_size_off_the_scale(self):
        self._bad(lambda t: t["text"]["roles"][0].__setitem__(1, 73), "size 73")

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

    def test_the_theme_package_annotations_count(self):
        params = scan.theme_api(ROOT)
        self.assertEqual(params.get("Ui.text", {}).get(2), "color")
        self.assertNotIn("Ui.px", params)                       # px() takes the geometry of a drawing too
        src = UI + "class A { void f(TextView t) { Ui.text(t, KEY_STYLE, 0xFF112233); } }"
        self.assertEqual(java_hits(src), [])                    # a line about a key: the colour pass skips it
        self.assertEqual(java_hits(src, params=params), [("color", "#FF112233")])

    def test_times_are_not_spacing_or_motion(self):
        src = UI + """class A {
    static final long MIN_STEP_GAP_MS = 150, SLIDER_GUARD_MS = 800, FOCUS_LOST_MS = 300, AUDIO_FADE_MS = 900;
    static final long PANEL_FADE_MS = 280;
    static final int ROW_GAP = 12;
}"""
        self.assertEqual(sorted(java_hits(src)), [("motion", "280"), ("spacing", "12")])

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
        self.assertTrue(scan.in_scope("apps/home/src/org/lumen/home/ui/RowView.java"))
        self.assertFalse(scan.in_scope("apps/core/lumen-ui/src/org/lumen/ui/theme/Ui.java"))     # the theme
        self.assertFalse(scan.in_scope("apps/core/lumen-ui/src/org/lumen/ui/Palette.java"))      # generated
        self.assertFalse(scan.in_scope("apps/home/test/home2/HeroMotionTest.java"))
        self.assertFalse(scan.in_scope("apps/home/res/values-ru/strings.xml"))

    def test_generated_resource_files_are_not_scanned(self):
        root = tempfile.mkdtemp()
        try:
            tok = tokens()
            tok["xml"]["outputs"].append({"path": "apps/x/res/values/lumen_theme.xml", "about": "X.", "values": []})
            os.makedirs(os.path.join(root, "tools", "theme"))
            with open(os.path.join(root, "tools", "theme", "tokens.json"), "w", encoding="utf-8") as f:
                json.dump(tok, f)
            res = os.path.join(root, "apps", "x", "res", "values")
            os.makedirs(res)
            for n in ("lumen_theme.xml", "dimens.xml"):
                with open(os.path.join(res, n), "w", encoding="utf-8") as f:
                    f.write('<resources><dimen name="gap">12dp</dimen></resources>\n')
            self.assertEqual(scan.files(root), ["apps/x/res/values/dimens.xml"])
            self.assertEqual([h[2] for h in scan.scan(root, ["apps/x/res/values/lumen_theme.xml",
                                                             "apps/x/res/values/dimens.xml"])],
                             ["apps/x/res/values/dimens.xml"])
        finally:
            shutil.rmtree(root)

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

    def test_a_step_outside_the_theme_is_red(self):
        self.write("g.setColor(Theme.Color.WHITE);")
        self.run_check("--update")
        for body in ("t.setTextSize(Theme.Type.T22);", "p.setTypeface(Inter.of(c, Theme.Weight.MEDIUM, 22));",
                     "t.setLineSpacing(0, Type.L1_45);", "Weight.BOLD + 0;", "v.setPadding(Ui.px(c, Theme.Space.S24), 0, 0, 0);",
                     "int g = Space.S1_5 + 0;", "g.setCornerRadius(Theme.Radius.R20);", "float r = Radius.R1_5;",
                     "v.setAlpha(Theme.Alpha.A50);", "p.setColor(Theme.Color.WHITE_A20);", "int k = Color.BLACK_A00;",
                     "int s = org.lumen.ui.theme.Theme.Space.S24;"):
            self.write(body)
            rc, out = self.run_check()
            self.assertEqual(rc, 1, body)
            self.assertIn("category step", out)
            rc, out = self.run_check("--strict")
            self.assertEqual(rc, 1, body)
        self.write("Ui.text(t, Theme.Text.CAPTION, c); int s = Theme.Text.CAPTION.size; // Type.T22 in a comment\n"
                   "v.setPadding(Ui.px(c, Theme.Space.ROW_PAD_H), 0, 0, 0); g.setCornerRadius(Theme.Radius.CARD);\n"
                   "v.setAlpha(Theme.Alpha.MUTED); p.setColor(Theme.Color.WHITE_TRANSPARENT); // Space.S24")
        rc, out = self.run_check()
        self.assertEqual(rc, 0, out)
        self.write("t.setTypeface(Inter.face(Type.SYSTEM, Theme.Weight.MEDIUM)); // theme: the 1.x button face")
        rc, out = self.run_check()
        self.assertEqual(rc, 0, out)

    def test_strict_needs_zero(self):
        rc, out = self.run_check("--strict")
        self.assertEqual(rc, 1)
        self.write("g.setColor(Theme.Color.WHITE);")
        rc, out = self.run_check("--strict")
        self.assertEqual(rc, 0, out)

    def test_strict_leaves_out_only_the_exempt_app(self):
        inst = os.path.join(self.root, "apps", "installer", "src", "org", "x", "B.java")
        os.makedirs(os.path.dirname(inst))
        with open(inst, "w", encoding="utf-8") as f:
            f.write(UI + "class B { void f() { g.setColor(0xFF112233); } }\n")
        self.write("g.setColor(Theme.Color.WHITE);")
        rc, out = self.run_check("--strict")
        self.assertEqual(rc, 0, out)
        self.assertIn("apps/installer/src/org/x/B.java: 1 raw values, not counted: Lumen OS Live", out)
        self.assertIn("GREEN, 0 raw values outside the theme (1 more in STRICT_EXEMPT paths)", out)
        self.run_check("--update")
        with open(inst, "w", encoding="utf-8") as f:
            f.write(UI + "class B { void f() { g.setColor(0xFF112233); v.setDuration(300); } }\n")
        rc, out = self.run_check()
        self.assertEqual(rc, 1, out)
        self.assertIn("apps/installer/src/org/x/B.java: 2 raw values, the baseline allows 1", out)
        self.assertEqual(sorted(check_theme.STRICT_EXEMPT), ["apps/installer/"])

    def test_file_mode_names_the_token(self):
        rc, out = self.run_check("--file", "apps/x/src/org/x/A.java")
        self.assertEqual(rc, 0)
        self.assertIn("-> Theme.Type.T22", out)
        self.assertIn("2 raw values", out)

    def test_suggestions(self):
        idx = check_theme.token_index(ROOT)
        self.assertEqual(check_theme.suggest(idx, "curve", "Path(0.2,0,0,1)"), "Curves.EMPHASIZED")
        self.assertIn("a Theme.Space role or variant of 24: Theme.Space.", check_theme.suggest(idx, "spacing", "24"))
        self.assertNotIn("Theme.Space.S24", check_theme.suggest(idx, "spacing", "24"))
        self.assertIn("Theme.Radius.CARD", check_theme.suggest(idx, "radius", "20"))
        self.assertIn("fold 25 -> 24", check_theme.suggest(idx, "radius", "25"))
        self.assertIn("(12dp = 24 design px)", check_theme.suggest(idx, "spacing", "12dp"))


class DesignDocTest(unittest.TestCase):
    """tools/theme/DESIGN.md: its token table names every role of tokens.json and no role that is gone."""

    def roles(self):
        t = tokens()
        names = {"Color." + v[0] for v in t["color"]["values"]}
        names |= {"Palette." + f[0] for g in t["palette"]["groups"] for f in g["fields"]}
        names |= {"Text." + r[0] for r in t["text"]["roles"] + t["text"]["variants"]}
        for key, cls in (("alpha", "Alpha"), ("radius", "Radius"), ("stroke", "Stroke"),
                         ("space", "Space"), ("elevation", "Elevation"), ("size", "Size"), ("motion", "Motion")):
            names |= {cls + "." + r[0] for r in t[key]["roles"] + t[key].get("variants", [])}
        names |= {"Curves." + r[0] for r in t["motion"]["curves"]}
        names |= {"Focus." + r[0] for r in t["motion"]["scales"]}
        return names

    def documented(self, text):
        out, cls = set(), None
        for line in text.split("## Tokens", 1)[1].split("\n"):
            if line.startswith("### "):
                head = line[4:].split(" (")[0]
                cls = {"Theme.Text": "Text", "Palette": "Palette",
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
        self.assertIn("| `CARD_OVER_VIDEO` |  | 0.95 |", res[gen_theme.DESIGN_MD])
        with self.assertRaises(gen_theme.TokenError):
            gen_theme.gen_design(tokens(), "# a DESIGN.md without the mark\n")

    def test_the_table_reader_sees_a_missing_row(self):
        with open(os.path.join(ROOT, "tools/theme/DESIGN.md"), encoding="utf-8") as f:
            text = f.read()
        self.assertNotIn("Radius.CARD", self.documented(text.replace("| `CARD` |  | 20 |", "| CARD |  | 20 |")))


class AppValueKindsTest(unittest.TestCase):
    """The other resource kinds of an app output (G5): px, weights, floats, faces, a colour at an alpha, and copies."""

    def test_every_kind_is_a_token_in_its_resource_form(self):
        out = {"path": "apps/x/res/values/lumen_theme.xml", "about": "X.", "values": [
            ["px", "mark", "Type.T84", "a px text size"], ["integer", "w", "Weight.THIN", "a weight"],
            ["float", "a", "Alpha.A70", "an alpha"], ["float", "k", "Type.TRACK0_42", "a letter spacing"],
            ["float", "l", "Type.L1_18", "a line height"], ["wght", "v", "Weight.W620", "a variation"],
            ["string", "f", "Type.MONO", "a face"], ["color", "s", "light.bg@Alpha.A98", "a colour at an alpha"]]}
        xml = gen_theme.gen_xml(tokens(), out)
        self.assertIn('<dimen name="mark">84px</dimen>', xml)              # 1 design px = 1 px
        self.assertIn('<integer name="w">200</integer>', xml)
        self.assertIn('<item name="a" format="float" type="dimen">0.7</item>', xml)
        self.assertIn('<item name="k" format="float" type="dimen">0.42</item>', xml)
        self.assertIn('<item name="l" format="float" type="dimen">1.18</item>', xml)
        self.assertIn('<string name="v" translatable="false">"\'wght\' 620"</string>', xml)
        self.assertIn('<string name="f" translatable="false">monospace</string>', xml)
        self.assertIn('<color name="s">#FACFC4B0</color>', xml)            # the light field at .98

    def test_refuses_a_value_of_the_wrong_kind(self):
        for v in (["px", "x", "Color.WHITE", "a colour as px"], ["integer", "x", "Space.S24", "a size as weight"],
                  ["float", "x", "Weight.BOLD", "a weight as float"], ["string", "x", "Space.S24", "a size as face"],
                  ["wght", "x", "Alpha.A70", "an alpha as weight"], ["color", "x", "light.bg@Space.S2", "a size as alpha"],
                  ["color", "x", "light.bg@Alpha.A33", "no such alpha"], ["dimen", "x", "Type.MONO", "a face as size"],
                  ["bool", "x", "Weight.BOLD", "no such kind"]):
            with self.assertRaises(gen_theme.TokenError, msg=v):
                gen_theme.gen_xml(tokens(), {"path": "p", "about": "X.", "values": [v]})

    def test_faces_are_java_strings(self):
        java = gen_theme.gen_theme(tokens())
        self.assertIn('public static final String SYSTEM = "sans-serif";', java)
        self.assertIn('public static final String MONO = "monospace";', java)
        tok = tokens()
        tok["type"]["faces"].append(["bad name", "serif", "x"])
        with self.assertRaises(gen_theme.TokenError):
            gen_theme.gen_theme(tok)

    def test_copies_are_written_and_never_scanned(self):
        tok = tokens()
        out = next(o for o in tok["xml"]["outputs"] if o.get("copies"))
        res = gen_theme.outputs(ROOT)
        for c in out["copies"]:
            self.assertEqual(res[c], res[out["path"]], c)
        self.assertTrue(set(out["copies"]) <= scan.generated(ROOT))


class PublicModuleTest(unittest.TestCase):
    """lumen-qr and lumen-icons build without lumen-ui (the public Lumen OS Live export takes them): their waived look
    values are copies of the theme, held equal to tokens.json here."""

    def test_waived_copies_equal_the_tokens(self):
        tok = tokens()
        colors = {n: v for n, v, _ in tok["color"]["values"]}
        qr = open(os.path.join(ROOT, "apps/core/lumen-qr/src/org/lumen/qr/QrView.java"), encoding="utf-8").read()
        self.assertIn("CARD = 0x%s, DARK = 0x%s;" % (colors["QR_CARD"][1:], colors["BLACK"][1:]), qr)
        r = float(qr.split("CARD_RADIUS_DP = ", 1)[1].split(";", 1)[0])
        self.assertIn(r * 2, tok["radius"]["scale"])                        # dp = design px / 2
        self.assertIn("R%g" % (r * 2), qr)
        ic = open(os.path.join(ROOT, "apps/core/lumen-icons/src/org/lumen/icons/Icons.java"), encoding="utf-8").read()
        ms = int(ic.split("a.setDuration(", 1)[1].split(")", 1)[0])
        self.assertIn(ms, tok["motion"]["ms"])
        self.assertIn("Motion.MS%d" % ms, ic)


if __name__ == "__main__":
    r = unittest.main(exit=False, verbosity=1).result
    n = r.testsRun
    bad = len(r.failures) + len(r.errors)
    print("%s theme_test: %d tests, %d failed" % ("ok  " if not bad else "FAIL", n, bad))
    sys.exit(1 if bad else 0)
