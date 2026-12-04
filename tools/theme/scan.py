# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""Raw UI literals of the Lumen apps: colours, alpha, text sizes and weights, radii, strokes, spacing, elevation,
motion and window flags written as numbers in Java or in resource XML instead of a theme token.

One scanner for the inventory (tools/theme/inventory.py) and the build check (tools/theme/check_theme.py), so both
count the same thing. A hit is (category, value, file, line, text). The theme itself (the generated files and the
token source) is not scanned; a line may opt out with a trailing comment `// theme: <reason>` (Java) or an XML comment
`<!-- theme: <reason> -->` on the same line: a value that is data, not look (a stock vendor colour code, a QR card).
"""
import json
import os
import re

# ---------------------------------------------------------------------------------------------------------- scope
ROOTS = ("apps", "vendors", "support/apps", "tools/base_patch")
# never UI: translations, generated string tables, build output, test code, the SDK stubs
SKIP_DIRS = {"test", "tests", "build", "out", "i18n", "sdk", "stubs", ".git", "lib", "jni", "assets"}
SKIP_FILES = {"AndroidManifest.xml"}
# the theme itself: the token source and every file the generator writes
THEME_FILES = {
    "tools/theme/tokens.json",
    "apps/core/lumen-ui/src/org/lumen/ui/theme/Theme.java",
    "apps/core/lumen-ui/src/org/lumen/ui/Palette.java",
    "apps/core/lumen-ui/share/tokens.xml",
}
# the theme API itself (Theme, Ui, Overlays, the annotations): it is where the values live
THEME_DIRS = ("apps/core/lumen-ui/src/org/lumen/ui/theme/",)
# generated icon sets: their colours are the vector's own (tinted at run time), reported apart, never a theme value
GENERATED_ICON_DIRS = ("apps/core/lumen-icons/res/",)
VALUES_LOCALE = re.compile(r"/res/values-[a-z]{2}(-r[A-Z]{2})?(-[a-z]+)?/|/res/values-b\+")

# categories the theme owns (check_theme.py counts them); `size` (geometry through px()/dp()), `icon_color` and
# `icon_motion` (a vector icon's own colours and keyframes) are reported by the inventory only
THEMED = ("color", "alpha", "text_size", "typeface", "radius", "stroke", "spacing", "elevation", "motion", "curve",
          "scale", "window", "dimen")
# `tracking` (letter spacing, an em fraction of one text role) is reported until TextStyle carries it
REPORTED = ("size", "tracking", "icon_color", "icon_motion")
# a parameter annotated with one of these (org.lumen.ui.theme) takes a token: a literal passed there is a raw value
ANNOTATION_CAT = {"ThemeColor": "color", "ThemeDimen": "dimen", "ThemeAlpha": "alpha", "ThemeWeight": "typeface",
                  "ThemeMs": "motion", "ThemeScale": "scale"}


def in_scope(rel):
    parts = rel.split("/")
    if any(p in SKIP_DIRS for p in parts[:-1]):
        return False
    name = parts[-1]
    if name in SKIP_FILES or rel in THEME_FILES or rel.startswith(THEME_DIRS):
        return False
    if name.endswith(".java"):
        return True
    if name.endswith(".xml") and "/res/" in "/" + rel:
        if VALUES_LOCALE.search("/" + rel):
            return False
        if re.search(r"/res/values[^/]*/strings[^/]*\.xml$", "/" + rel):
            return False
        return True
    return False


def generated(root):
    """The resource files tools/theme/gen_theme.py writes (tokens.json xml.outputs): theme outputs, never scanned."""
    try:
        with open(os.path.join(root, "tools/theme/tokens.json"), encoding="utf-8") as f:
            tok = json.load(f)
    except (OSError, ValueError):
        return set()
    return {o["path"] for o in tok.get("xml", {}).get("outputs", [])}


def files(root):
    """Every in-scope file under the repo root, relative paths, sorted."""
    out = []
    gen = generated(root)
    for top in ROOTS:
        base = os.path.join(root, top)
        for d, dirs, fs in os.walk(base):
            dirs[:] = sorted(x for x in dirs if x not in SKIP_DIRS)
            for f in fs:
                rel = os.path.relpath(os.path.join(d, f), root).replace(os.sep, "/")
                if in_scope(rel) and rel not in gen:
                    out.append(rel)
    return sorted(out)


# ---------------------------------------------------------------------------------------------------------- java
def strip_java_comments(src):
    """Comments blanked (newlines kept, so line numbers stay); string and char literals kept."""
    out, i, n = [], 0, len(src)
    while i < n:
        c = src[i]
        if c == "/" and i + 1 < n and src[i + 1] == "/":
            j = src.find("\n", i)
            j = n if j < 0 else j
            # keep a `// theme:` waiver visible to the line test
            seg = src[i:j]
            out.append(seg if seg.lstrip("/ ").startswith("theme:") else " " * (j - i))
            i = j
        elif c == "/" and i + 1 < n and src[i + 1] == "*":
            j = src.find("*/", i + 2)
            j = n if j < 0 else j + 2
            out.append("".join(ch if ch == "\n" else " " for ch in src[i:j]))
            i = j
        elif c == '"' or c == "'":
            if src.startswith('"""', i):
                j = src.find('"""', i + 3)
                j = n if j < 0 else j + 3
            else:
                j = i + 1
                while j < n and src[j] != c and src[j] != "\n":
                    j += 2 if src[j] == "\\" else 1
                j = min(n, j + 1)
            out.append(src[i:j])
            i = j
        else:
            out.append(c)
            i += 1
    return "".join(out)


NUM = r"-?(?:\d+\.\d*|\.\d+|\d+)(?:[eE][-+]?\d+)?[fFdDlL]?"
HEX8 = re.compile(r"\b0[xX]([0-9A-Fa-f]{8})\b")
HEX6 = re.compile(r"\b0[xX]([0-9A-Fa-f]{6})\b")
STR_COLOR = re.compile(r'"(#[0-9A-Fa-f]{6}(?:[0-9A-Fa-f]{2})?)"')
COLOR_CALL = re.compile(r"(?<![\w.])Color\.(rgb|argb|parseColor|valueOf)\s*\(")
COLOR_CONST = re.compile(r"(?<![\w.])(?:android\.graphics\.)?Color\."
                         r"(WHITE|BLACK|GRAY|DKGRAY|LTGRAY|RED|GREEN|BLUE|YELLOW|CYAN|MAGENTA)\b")
# an 8 digit hex that is a flag, mask, id or HAL code, not a colour
NOT_COLOR_LINE = re.compile(
    r"FLAG|[Ff]lags?\b|MASK|[Mm]ask|privateFlags|SYSTEM_UI|addFlags|setFlags|Intent|[&^~]\s*0[xX]|0[xX][0-9A-Fa-f]+\s*[&^]"
    r"|<<|>>|\bR\.|0[xX]7[fF][0-9A-Fa-f]{6}|hash|Hash|crc|CRC|magic|MAGIC|seed|SEED|\bcode\b|CODE|TRANSACTION|Binder"
    r"|Parcel|byte|Byte|\bkey\b|KEY|usage|Usage|vid|pid|VID|PID|scan|offset|OFFSET|Integer\.MAX|Long\.|serial|nonce")
COLOR_HINT = re.compile(r"[Cc]olou?r|COLOU?R|Paint|paint|\bink\b|INK|Tint|tint|BG|[Bb]ackground|FILL|[Ff]ill|TEXT|[Tt]ext"
                        r"|SCRIM|[Ss]crim|ACCENT|[Aa]ccent|RING|[Rr]ing|SHADOW|[Ss]hadow|PANEL|[Pp]anel|TILE|[Tt]ile"
                        r"|STROKE|[Ss]troke|TRACK|[Tt]rack|DIM|GLOW|LINE|SURFACE|int\[\]")

# call -> category: every numeric literal among its arguments is a raw value of that category
CALLS = [
    (r"setTextSize", "text_size"),
    (r"setLetterSpacing", "tracking"),
    (r"setCornerRadius|setCornerRadii|drawRoundRect|setRoundRect|addRoundRect|RoundRectShape", "radius"),
    (r"setStroke|setStrokeWidth", "stroke"),
    (r"setPadding|setPaddingRelative|setMargins|setMarginStart|setMarginEnd|setMinimumHeight|setMinimumWidth"
     r"|setMinHeight|setMinWidth|setCompoundDrawablePadding|setLineSpacing", "spacing"),
    (r"setElevation|setTranslationZ|translationZ|setShadowLayer|BlurMaskFilter", "elevation"),
    (r"setDuration|setStartDelay", "motion"),
    (r"PathInterpolator|DecelerateInterpolator|AccelerateInterpolator|OvershootInterpolator|AnticipateInterpolator",
     "curve"),
    (r"scaleX|scaleY|setScaleX|setScaleY|scaleXBy|scaleYBy", "scale"),
    (r"setAlpha|alpha|withAlpha|setDimAmount", "alpha"),
]
CALL_RE = re.compile(r"(?<![\w.])(?:new\s+)?(?:[\w.]*\.)?(" + "|".join(p for p, _ in CALLS) + r")\s*\(")
CALL_CAT = [(re.compile(r"^(?:" + p + r")$"), c) for p, c in CALLS]
# text helpers of the apps (QpdStyle.text(c, 22, 600, INK), Theme.font(600, 22), inter(c, 600)): a number of 100 or
# more is a weight, a smaller one a text size
TEXT_HELPER = re.compile(r"(?<![\w])(?:[\w]+\.)?(text|textPaint|font|inter|label|caption|title)\s*\(")
# design sizes through a scale helper (px(24), dp(12), pxf(c, 30)) that no call above claimed: geometry, reported in
# the inventory as `size`, not a theme value by itself
SIZE_HELPER = re.compile(r"(?<![\w.])(?:[\w]+\.)?(px|dp|pxf|dip|d|u)\s*\(")
SIZE_ONLY = "size"
MARGIN_FIELD = re.compile(r"\.(leftMargin|rightMargin|topMargin|bottomMargin)\s*=\s*([^;]+);")
# an overlay window built by hand (Overlays builds every one that never takes keys: full colour, trusted when allowed)
WINDOW = re.compile(r"\b(?:WindowManager\.)?LayoutParams\."
                    r"(TYPE_APPLICATION_OVERLAY|TYPE_SYSTEM_OVERLAY|FLAG_NOT_TOUCHABLE"
                    r"|FLAG_DIM_BEHIND)\b|\b(dimAmount)\s*=|\b(setDimAmount)\s*\(|\b(setTrustedOverlay)\s*\(")
TYPEFACE = re.compile(r"\bTypeface\.(create|DEFAULT_BOLD|BOLD|ITALIC|BOLD_ITALIC|MONOSPACE|SERIF|SANS_SERIF)\b"
                      r"|\bsetFakeBoldText\s*\(\s*true|'wght'\s*\"?\s*\+?\s*(\d+)|\bsetTypeface\s*\(")
# design constants declared by name: static final int|float NAME = <literal>
STATIC_FINAL = re.compile(r"\bstatic\s+final\s+(?:int|float|long|double)\s+[A-Z]")
DECLARATOR = re.compile(r"\b([A-Z][A-Z0-9_]*)\s*=\s*(" + NUM + r")\s*(?=[;,])")
# classes that hold measures by name (QpdStyle, SignalLook, PaneStyle, SignalPlace, Theme copies)
STYLE_FILE = re.compile(r"(Style|Look|Theme|Tokens|Place|Sizes|Metrics|Dims)\.java$")
CONST_CAT = [
    (re.compile(r"(^|_)(TEXT_SIZE|TITLE_SIZE|SIZE_TEXT|FONT)$|(TITLE|TEXT|LABEL|VALUE|BODY|CAPTION|HEADER|DESC)_SIZE$"
                r"|^(HINT|TITLE|LABEL|VALUE|SMALL|SECTION|BODY|CAPTION|NOTE|SUBTITLE)$"), "text_size"),
    (re.compile(r"(^|_)(RADIUS|R|CORNER|RAD)(_|$)|^R_\w+|RADIUS"), "radius"),
    (re.compile(r"STROKE|_LINE_W|^RING_W|BORDER"), "stroke"),
    (re.compile(r"^(?!.*_MS$)(.*_)?(PAD|PADDING|MARGIN|GAP|INSET|SPACING|SPACE)(_|$)"), "spacing"),  # *_MS is a time
    (re.compile(r"ELEVATION|SHADOW_Y|SHADOW_BLUR|SHADOW_R"), "elevation"),
    (re.compile(r"^(?!.*(POLL|TIMEOUT|DELAY|HOLD|RETRY|REPEAT|WAIT|PERIOD|INTERVAL|TICK|DEBOUNCE|IDLE|LONG|PRESS|AUTO))"
                r"(?!(.*_)?(GUARD|COMMIT|LOST|GAP|KEY|AUDIO|SOUND)(_|$))"   # key guards, focus grace, sound: not motion
                r"(?=.*(FADE|ANIM|ENTER|EXIT|SLIDE|FOCUS|SCROLL|THEME|PANEL|DURATION|MOVE|PULSE|STAGGER|SWAP|SHOW|HIDE"
                r"|_IN_|_OUT_|_IN$|_OUT$))(?=.*(_MS$|^MS_|DURATION))"), "motion"),
    (re.compile(r"SCALE"), "scale"),
    (re.compile(r"ALPHA|OPACITY"), "alpha"),
]
ZERO_ONE = {"0", "0f", "0.0f", "0.0", "1", "1f", "1.0f", "1.0", "-1", "0L", "0d"}


def _args(text, start):
    """The argument text of the call whose '(' is at text[start], up to the matching ')'."""
    depth, i = 0, start
    while i < len(text):
        ch = text[i]
        if ch == "(":
            depth += 1
        elif ch == ")":
            depth -= 1
            if depth == 0:
                return text[start + 1:i], i
        i += 1
    return text[start + 1:], len(text)


def _numbers(s):
    """Numeric literals of an argument text, outside nested identifiers (R.dimen.x, Theme.Shape.M are tokens)."""
    s = re.sub(r'"[^"]*"', "", s)
    out = []
    for m in re.finditer(r"(?<![\w.])(" + NUM + r")(?![\w.])", s):
        v = m.group(1)
        if v in ZERO_ONE:
            continue
        before = s[:m.start()].rstrip()
        after = s[m.end():].lstrip()
        if before.endswith("/") or (norm_num(v) == "2" and (before.endswith("*") or after.startswith("*"))):
            continue                                # halving / doubling a token is arithmetic, not a value
        out.append(v)
    return out


def norm_num(v):
    v = v.rstrip("fFdDlL")
    try:
        f = float(v)
    except ValueError:
        return v
    return str(int(f)) if f == int(f) else ("%g" % f)


def norm_color(h):
    h = h.upper().lstrip("#")
    if len(h) == 6:
        h = "FF" + h
    if len(h) == 3:
        h = "FF" + "".join(ch * 2 for ch in h)
    if len(h) == 4:
        h = "".join(ch * 2 for ch in h)
    return "#" + h


METHOD_DECL = re.compile(r"(?:public|static|private|protected|final|\s)+[\w<>\[\].]+\s+(\w+)\s*\(([^)]*)\)"
                         r"\s*(?:throws[^{;]*)?[{;]")


def theme_params(sources):
    """{'Class.method': {param index: category}} of every method with a parameter annotated @Theme* in `sources`: a
    call written `Class.method(...)` that passes a literal there is a raw value."""
    out = {}
    for src in sources:
        if "@Theme" not in src:
            continue
        text = strip_java_comments(src)
        cls = re.search(r"\b(?:class|interface)\s+(\w+)", text)
        if not cls:
            continue
        for m in METHOD_DECL.finditer(text):
            params = [p.strip() for p in _split_args(m.group(2))]
            for i, p in enumerate(params):
                a = re.match(r"@(Theme\w+)\b", p)
                if a and a.group(1) in ANNOTATION_CAT:
                    out.setdefault(cls.group(1) + "." + m.group(1), {})[i] = ANNOTATION_CAT[a.group(1)]
    return out


def _split_args(s):
    out, depth, cur = [], 0, ""
    for ch in s:
        if ch in "(<[{":
            depth += 1
        elif ch in ")>]}":
            depth -= 1
        if ch == "," and depth == 0:
            out.append(cur)
            cur = ""
        else:
            cur += ch
    if cur.strip():
        out.append(cur)
    return out


def scan_java(rel, src, params=None):
    text = strip_java_comments(src)
    lines = text.split("\n")
    hits = []

    def hit(cat, value, lineno):
        line = lines[lineno - 1] if 0 < lineno <= len(lines) else ""
        if "// theme:" in line:
            return
        hits.append((cat, value, rel, lineno, line.strip()[:160]))

    starts = [0]
    for ln in lines:
        starts.append(starts[-1] + len(ln) + 1)

    def lineno_at(pos):
        lo, hi = 0, len(starts) - 1
        while lo < hi:
            mid = (lo + hi + 1) // 2
            if starts[mid] <= pos:
                lo = mid
            else:
                hi = mid - 1
        return lo + 1

    ui_file = bool(re.search(r"^import\s+android\.(graphics|view|widget|animation|text)\b", src, re.M))
    style_file = bool(STYLE_FILE.search(rel))
    ui_file = ui_file or style_file
    for i, line in enumerate(lines, 1):
        if not ui_file:
            break
        # colours
        if not NOT_COLOR_LINE.search(line):
            for m in HEX8.finditer(line):
                hit("color", norm_color(m.group(1)), i)
            if COLOR_HINT.search(line):
                for m in HEX6.finditer(line):
                    hit("color", norm_color(m.group(1)), i)
        for m in STR_COLOR.finditer(line):
            hit("color", norm_color(m.group(1)), i)
        for m in COLOR_CONST.finditer(line):
            hit("color", "Color." + m.group(1), i)
        for m in COLOR_CALL.finditer(line):
            a, _ = _args(line, m.end() - 1)
            hit("color", "Color.%s(%s)" % (m.group(1), re.sub(r"\s+", "", a)[:40]), i)
        for m in WINDOW.finditer(line):
            v = m.group(1) or m.group(2) or m.group(3) or m.group(4)
            hit("window", v.strip(), i)
        for m in TYPEFACE.finditer(line):
            if m.group(2):
                hit("typeface", "wght " + m.group(2), i)
            elif m.group(1):
                hit("typeface", "Typeface." + m.group(1), i)
            elif "setFakeBoldText" in m.group(0):
                hit("typeface", "fakeBold", i)
        for m in MARGIN_FIELD.finditer(line):
            for v in _numbers(m.group(2)):
                hit("spacing", norm_num(v), i)
        if STATIC_FINAL.search(line) or (i > 1 and STATIC_FINAL.search(lines[i - 2]) and lines[i - 2].rstrip().endswith(",")):
            for m in DECLARATOR.finditer(line):
                name, v = m.group(1), m.group(2)
                if v in ZERO_ONE:
                    continue
                cat = next((c for rx, c in CONST_CAT if rx.search(name)), None)
                if cat is None and style_file:
                    cat = SIZE_ONLY                 # a measure of a style class whose name says no more
                if cat:
                    hit(cat, norm_num(v), i)
    if ui_file:
        claimed = []
        for m in CALL_RE.finditer(text):
            name = m.group(1)
            cat = next(c for rx, c in CALL_CAT if rx.match(name))
            args, end = _args(text, m.end() - 1)
            claimed.append((m.end(), end))
            ln = lineno_at(m.start())
            if cat == "curve":                          # one value per curve: its control points, 0 and 1 too
                pts = [norm_num(a.strip()) for a in _split_args(args)]
                if pts and all(re.match(r"^-?[\d.]+$", x) for x in pts):
                    hit(cat, "%s(%s)" % (name.replace("Interpolator", ""), ",".join(pts)), ln)
                continue
            for v in _numbers(args):
                if cat == "alpha" and "." not in v and not v.endswith(("f", "F")) and name == "setAlpha":
                    if norm_num(v) != "255":                # Paint.setAlpha(0..255); 255 is opaque, no value
                        hit(cat, "a" + norm_num(v), ln)
                    continue
                hit(cat, norm_num(v), ln)
        for m in TEXT_HELPER.finditer(text):
            args, end = _args(text, m.end() - 1)
            if any(a <= m.start() < b for a, b in claimed):
                continue
            claimed.append((m.end(), end))
            ln = lineno_at(m.start())
            for v in _numbers(args):
                n = norm_num(v)
                try:
                    f = float(n)
                except ValueError:
                    continue
                if f >= 100 and f <= 1000 and f == int(f):
                    hit("typeface", "wght " + n, ln)
                elif 6 <= f < 100:
                    hit("text_size", n, ln)
        if params:
            for m in re.finditer(r"(?<![\w.])(" + "|".join(map(re.escape, sorted(params))) + r")\s*\(", text):
                args, end = _args(text, m.end() - 1)
                ln = lineno_at(m.start())
                parts = _split_args(args)
                for i, cat in params[m.group(1)].items():
                    if i < len(parts) and any(a <= m.start() < b for a, b in claimed):
                        continue
                    if i < len(parts):
                        arg = parts[i]
                        if cat == "color":
                            seen = {(x[0], x[1], x[3]) for x in hits}     # the colour pass may have it already
                            for h in HEX8.finditer(arg):
                                if ("color", norm_color(h.group(1)), ln) not in seen:
                                    hit("color", norm_color(h.group(1)), ln)
                        else:
                            for v in _numbers(arg):
                                hit(cat, norm_num(v), ln)
                claimed.append((m.end(), end))
        for m in SIZE_HELPER.finditer(text):
            if any(a <= m.start() < b for a, b in claimed):
                continue
            args, _ = _args(text, m.end() - 1)
            ln = lineno_at(m.start())
            for v in _numbers(args):
                hit(SIZE_ONLY, norm_num(v), ln)
    return hits


# ---------------------------------------------------------------------------------------------------------- xml
XML_COLOR = re.compile(r"#[0-9A-Fa-f]{8}\b|#[0-9A-Fa-f]{6}\b|#[0-9A-Fa-f]{3,4}\b")
XML_DIM = re.compile(r"(-?\d+(?:\.\d+)?)(dp|dip|sp|px|pt|mm|in)\b")
XML_ATTR = re.compile(r'([\w:]+)\s*=\s*"([^"]*)"')
ATTR_CAT = [
    (re.compile(r"textSize$"), "text_size"),
    (re.compile(r"(textStyle|fontFamily|textFontWeight|letterSpacing|fontWeight|typeface)$"), "typeface"),
    (re.compile(r"([Rr]adius|cornerRadius)$"), "radius"),
    (re.compile(r"(padding\w*|layout_margin\w*|drawablePadding|lineSpacingExtra|minHeight|minWidth|"
                r"paddingStart|paddingEnd|horizontalSpacing|verticalSpacing)$"), "spacing"),
    (re.compile(r"(elevation|translationZ|shadowRadius|shadowDx|shadowDy)$"), "elevation"),
    (re.compile(r"(duration|startOffset|interpolator|controlX1|controlX2|controlY1|controlY2)$"), "motion"),
    (re.compile(r"(alpha|fromAlpha|toAlpha|backgroundDimAmount|disabledAlpha)$"), "alpha"),
    (re.compile(r"(scaleX|scaleY|fromXScale|toXScale|fromYScale|toYScale)$"), "scale"),
]
VALUE_TAG = re.compile(r"<(dimen|integer|fraction|item)\s+name=\"([^\"]+)\"[^>]*>([^<]*)<")


def scan_xml(rel, src):
    hits = []
    vector = "<vector" in src or "<animated-vector" in src or "<objectAnimator" in src
    icon = rel.startswith(GENERATED_ICON_DIRS)
    lines = src.split("\n")
    in_comment = False
    for i, line in enumerate(lines, 1):
        raw = line
        if in_comment:
            if "-->" in line:
                line = line.split("-->", 1)[1]
                in_comment = False
            else:
                continue
        waiver = "<!-- theme:" in raw
        line = re.sub(r"<!--.*?-->", "", line)
        if "<!--" in line:
            line = line.split("<!--", 1)[0]
            in_comment = True
        if waiver:
            continue
        text = raw.strip()[:160]
        for m in XML_ATTR.finditer(line):
            attr, val = m.group(1), m.group(2)
            if val.startswith(("@", "?")):
                continue
            for c in XML_COLOR.findall(val):
                cat = "icon_color" if (vector or icon) else "color"
                hits.append((cat, norm_color(c), rel, i, text))
            name = attr.split(":")[-1]
            if name in ("strokeWidth",) and not vector:
                for v, u in XML_DIM.findall(val):
                    hits.append(("stroke", norm_num(v) + u, rel, i, text))
                continue
            if name == "width" and "<stroke" in line:
                for v, u in XML_DIM.findall(val):
                    hits.append(("stroke", norm_num(v) + u, rel, i, text))
                continue
            for rx, cat in ATTR_CAT:
                if rx.search(name):
                    if vector and cat in ("motion", "alpha", "scale"):
                        cat = "icon_motion"         # the icon's own keyframes (tools/qpd_icons.py), reported only
                    dims = XML_DIM.findall(val)
                    if dims:
                        for v, u in dims:
                            if v not in ("0",):
                                hits.append((cat, norm_num(v) + u, rel, i, text))
                    elif cat in ("typeface", "motion", "alpha", "scale", "icon_motion") and val and not val.startswith("@"):
                        if val not in ("0", "1", "1.0", "0.0"):
                            hits.append((cat, val, rel, i, text))
                    break
        # element text: <color>#..</color>, <dimen>12dp</dimen>, <item name="x">..</item>
        for m in re.finditer(r">\s*(#[0-9A-Fa-f]{3,8})\s*<", line):
            cat = "icon_color" if (vector or icon) else "color"
            hits.append((cat, norm_color(m.group(1)), rel, i, text))
        for m in VALUE_TAG.finditer(line):
            tag, name, val = m.group(1), m.group(2), m.group(3).strip()
            for v, u in XML_DIM.findall(val):
                cat = "text_size" if u == "sp" or "text" in name.lower() else (
                    "radius" if "radius" in name.lower() or "corner" in name.lower() else "spacing")
                hits.append((cat, norm_num(v) + u, rel, i, text))
    return hits


def read(root, rel):
    with open(os.path.join(root, rel), encoding="utf-8", errors="replace") as f:
        return f.read()


def scan_file(root, rel, params=None):
    src = read(root, rel)
    if rel.endswith(".java"):
        return scan_java(rel, src, params)
    return scan_xml(rel, src)


def api_files(root):
    """The theme package (org.lumen.ui.theme: Ui, TextStyle, Overlays) and every in-scope Java file: where a parameter
    annotated @Theme* may live. The theme package is out of the count, not out of its own API."""
    out = []
    for top in THEME_DIRS:
        base = os.path.join(root, top)
        if os.path.isdir(base):
            out += sorted(top + f for f in os.listdir(base) if f.endswith(".java"))
    return out + [r for r in files(root) if r.endswith(".java")]


def theme_api(root):
    """The annotated parameters of the theme package and of every in-scope Java file."""
    return theme_params(read(root, r) for r in api_files(root))


# ---------------------------------------------------------------------------------------------------------- steps
# A numbered scale step names a value, not a use: code outside the theme takes a role (Theme.Text.X, Theme.Space.ROW_GAP,
# Theme.Radius.CARD, Theme.Alpha.SCRIM) or a variant of one, never a step. One pattern per migrated kind; a kind
# joins once its call sites take roles (the design notes rule 1). The white / black alpha ladder steps count as alpha.
_Q = r"(?<![\w.])(?:org\.lumen\.ui\.theme\.)?(?:Theme\.)?"
STEP_KINDS = (
    ("text", re.compile(r"(?<![\w.])(?:Theme\.)?(?:Type\.(?:T|L|TRACK)\d[\d_]*|Weight\.[A-Z][A-Z0-9_]*)\b")),
    ("space", re.compile(_Q + r"Space\.S\d[\d_]*\b")),
    ("radius", re.compile(_Q + r"Radius\.R\d[\d_]*\b")),
    ("alpha", re.compile(_Q + r"(?:Alpha\.A\d\d|Color\.(?:WHITE|BLACK)_A\d\d)\b")),
)


def steps(root, only=None):
    """[(kind, step, rel, line, text)]: every scale step of a migrated kind written in Java outside the theme
    package; a `// theme: <reason>` waiver keeps its line out."""
    out = []
    for rel in (only if only is not None else files(root)):
        if not rel.endswith(".java"):
            continue
        src = read(root, rel)
        for i, line in enumerate(strip_java_comments(src).split("\n"), 1):
            if "// theme:" in line:
                continue
            for kind, rx in STEP_KINDS:
                for m in rx.finditer(line):
                    out.append((kind, m.group(0), rel, i, src.split("\n")[i - 1].strip()))
    return out


def scan(root, only=None):
    """Every hit of every in-scope file (or of the files in `only`)."""
    params = theme_api(root)
    gen = generated(root)
    out = []
    for rel in (only if only is not None else files(root)):
        if rel not in gen:
            out.extend(scan_file(root, rel, params))
    return out
