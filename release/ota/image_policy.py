#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""image_policy.py: what no image of Lumen OS may be, asked of the bytes of a finished image, erofs or ext4. Read only, no key.

    image_policy.py --model CODENAME IMAGE [--dump DUMP_EROFS]     exit 0 and POLICY_OK, or 1 and every reason

The rules are the tables in image-plan/policy, see the README there. The build asks the same tables of the tree of an image before
it is packed (ImagePolicy.kt). Nothing is shared but the tables and their cases (cases.tsv), so a mistake in one of the two programs
does not let an image through. check_finished.py asks this module for every image that is released.
"""
import argparse
import concurrent.futures as cf
import hashlib
import os
import re
import sys
import zipfile

sys.dont_write_bytecode = True
HERE = os.path.dirname(os.path.abspath(__file__))
G = os.path.dirname(os.path.dirname(HERE))
for _d in (HERE, os.path.join(G, "tools", "lumen"), os.path.join(G, "tools", "devices")):
    sys.path.insert(0, _d)
import apkinfo  # noqa: E402
import image_plan  # noqa: E402
import image_tree  # noqa: E402
import ota_conf  # noqa: E402

FOLDER = "image-plan/policy"
PROPERTY_FILES = tuple(p.lstrip("/") for p in ota_conf.PROP_FILES)   # in the order in which init reads them
PRODUCT = PROPERTY_FILES[-1]
VERSION = "ro.lumen.version"
BLANKS = " \t\n\v\f\r"
TEXT = 1 << 20
SHA = re.compile(r"[0-9a-f]{64}")
ETC = re.compile(r"system/(?:(?:product|system_ext)/)?etc/")
INIT = re.compile(ETC.pattern + "init/")
SCOPE = re.compile(r"\*|(?:recipe|flag):[a-z][a-z0-9_-]*")
# kind: whether it wants a value, whether it can have an exception
KINDS = {"state": (True, True), "value": (True, True), "version": (True, True), "no-key": (False, False), "no-line": (False, False), "no-import": (False, False),
         "no-set": (False, True), "no-name": (False, False), "no-text": (False, False), "no-package": (False, False), "no-file": (False, False)}


class PolicyError(Exception):
    pass


class Row:
    def __init__(self, line, head, cells):
        self.line = line
        self.__dict__.update(zip(head, cells))


def glob(text, flags=0):
    return re.compile(".*".join(re.escape(x) for x in text.split("*")), flags)


def quoted(text):
    return '"%s"' % text[:120]


# ------------------------------------------------------------------ what a file says
def property_lines(data):
    """[(number, text, key, value)] of a property file as init reads it: a value of None is a line without "=", a key of None is an
    import. The text ends at the first NUL, and the line that has it is lost."""
    text, out = data.decode("utf-8", "replace"), []
    if "\0" in text:
        text = text[:text.index("\0")]
        text = text[:text.rfind("\n") + 1]
    for number, raw in enumerate(text.split("\n"), 1):
        line = raw.strip(BLANKS)
        if not line or line[0] == "#":
            continue
        if line.startswith("import "):
            out.append((number, line, None, None))
            continue
        key, equals, value = line.partition("=")
        out.append((number, line, key.rstrip(BLANKS), value.strip(BLANKS) if equals else None))
    return out


def commands(path, data):
    """[(number, text, what it stands under)] of an init file or a script. init reads every file below an init folder."""
    init = path.endswith(".rc") or bool(INIT.match(path))
    if not init and not path.endswith(".sh"):
        return []
    out, under, joined, first = [], "", "", 0
    lines = data.decode("utf-8", "replace").split("\n")
    for number, raw in enumerate(lines, 1):
        line = raw.strip()
        if not joined:
            first = number
            if line.startswith("#"):
                continue
        more = line.endswith("\\") and number < len(lines)
        text = (joined + (line[:-1] if line.endswith("\\") else line)).strip()
        joined = text + " " if more else ""
        if more or not text:
            continue
        opens = init and re.match(r"(?:on|service|import)\s", text)
        if opens:
            under = " ".join(text.split())
        out.append((first, text, "" if opens else under))
    return out


# ------------------------------------------------------------------ the tables
class Policy:
    def __init__(self, root=G):
        self.root = root
        self.rules = self.table("rules.tsv", "image-policy", "rule kind subject want write why")
        self.exceptions = self.table("exceptions.tsv", "image-policy-exceptions", "rule scope path match want reason")
        names = {r.rule: r for r in self.rules}
        if len(names) != len(self.rules):
            raise PolicyError("rules.tsv: a rule is there twice")
        for r in self.rules:
            if r.kind not in KINDS:
                raise PolicyError("rules.tsv line %d: no kind %s" % (r.line, r.kind))
            if (r.want != "-") != KINDS[r.kind][0] or (r.subject == "-") != (r.kind == "no-import") or r.why == "-" or r.write not in ("-", "yes"):
                raise PolicyError("rules.tsv line %d: not the cells of a rule of the kind %s" % (r.line, r.kind))
            if r.kind == "no-set" and any(n not in names or names[n].kind not in ("state", "no-key") for n in r.subject.split(" ")):
                raise PolicyError("rules.tsv line %d: not only rules about properties" % r.line)
        for e in self.exceptions:
            rule = names.get(e.rule)
            if rule is None or not KINDS[rule.kind][1]:
                raise PolicyError("exceptions.tsv line %d: %s has no exceptions" % (e.line, e.rule))
            if not SCOPE.fullmatch(e.scope):
                raise PolicyError("exceptions.tsv line %d: no scope %s" % (e.line, e.scope))
            if any((x == "-") == (rule.kind == "no-set") for x in (e.path, e.match)) or e.want in ("-", rule.want) or e.reason == "-":
                raise PolicyError("exceptions.tsv line %d: not the cells of a rule of the kind %s" % (e.line, rule.kind))
        self.setters = {r.rule: re.compile(r"\b(?:setprop|resetprop)\s+(?:-\S+\s+)*[\"']?(?P<key>%s)[\"']?(?![\w.-])\s*[\"']?(?P<value>[^\s;\"'&|)]*)"
                                           % "|".join(re.escape(names[n].subject) if names[n].kind == "state" else names[n].subject for n in r.subject.split(" ")))
                        for r in self.rules if r.kind == "no-set"}
        self.packages = {r.subject: self.package_names(r.subject) for r in self.rules if r.kind == "no-package"}
        self.device = {r.subject: device_files(self, r.subject) for r in self.rules if r.kind == "no-file"}

    def text(self, path):
        with open(os.path.join(self.root, path), encoding="utf-8") as f:
            return f.read()

    def table(self, name, kind, head):
        path, head = name if "/" in name else FOLDER + "/" + name, head.split(" ")
        rows = [x.split("\t") for x in self.text(path).split("\n")]
        if rows[-1] != [""] or rows[0] != [kind, "1"] or rows[1] != head:
            raise PolicyError("%s is no table of the kind %s 1" % (path, kind))
        for line, cells in enumerate(rows[2:-1], 3):
            if len(cells) != len(head) or not all(c and c == c.strip() for c in cells):
                raise PolicyError("%s line %d: not %d cells" % (path, line, len(head)))
        return [Row(line, head, cells) for line, cells in enumerate(rows[2:-1], 3)]

    def package_names(self, path):
        """the second cell of each row, in a table of the policy as in the one of the Store"""
        rows = [r.package for r in self.table(path, "image-policy-packages", "kind package why")] if path.startswith(FOLDER + "/") else \
            [x.split("\t")[1] for x in self.text(path).splitlines() if x.strip() and not x.startswith("#")]
        if not rows:
            raise PolicyError("%s names no package" % path)
        return [glob(x) for x in rows]

    # -------------------------------------------------------------- the questions
    def holding(self, recipe, flags):
        """the exceptions of an image of this recipe"""
        return [e for e in self.exceptions if e.scope in ("*", "recipe:" + recipe) or e.scope.startswith("flag:") and e.scope[5:] in flags]

    @staticmethod
    def want(rule, holds):
        """what a rule wants, with the exceptions that hold"""
        own = [e.want for e in holds if e.rule == rule.rule]
        if len(own) > 1:
            raise PolicyError("exceptions.tsv: two answers about %s, for %s" % (rule.rule, " and ".join(e.scope for e in holds if e.rule == rule.rule)))
        return (own or [rule.want])[0]

    def ask(self, tree, recipe, flags):
        """-> [(rule, what is wrong)], in the order of the rules"""
        out = []
        holds = self.holding(recipe, flags)
        files = sorted(tree.files)
        props = {n: property_lines(tree.read(n)) for n in files if n.endswith(".prop") or n.rsplit("/", 1)[-1] == "prop.default"}
        force = {}
        for name in PROPERTY_FILES:
            for number, text, key, value in props.get(name, ()):
                if value is not None:
                    force[key] = (name, number, text, value)
        version = force[VERSION][3] if VERSION in force else None

        for rule in self.rules:
            def say(what):
                out.append((rule.rule, "%s: %s (%s/rules.tsv line %d)" % (what, rule.why, FOLDER, rule.line)))
            want = self.want(rule, holds) if KINDS[rule.kind][0] else rule.want

            if rule.kind in ("state", "value", "no-key", "no-line", "no-import"):
                shape = re.compile(rule.subject) if rule.kind in ("no-key", "no-line") else None
                for name, lines in props.items():
                    for number, text, key, value in lines:
                        place = "/%s:%d %s" % (name, number, quoted(text))
                        if rule.kind == "no-import":
                            if key is None:
                                say(place)
                        elif key is None:
                            continue
                        elif shape is not None:
                            if shape.fullmatch(key if rule.kind == "no-key" else "%s=%s" % (key, value) if value is not None else ""):
                                say(place)
                        elif key == rule.subject and value != want:
                            say("%s, wanted %s" % (place, want))
                if rule.kind == "state" and not any(key == rule.subject for _, _, key, _ in props.get(PRODUCT, ())):
                    say("/%s has no %s, wanted %s" % (PRODUCT, rule.subject, want))
            elif rule.kind == "version":
                value = filled(want, version) if version is not None else None
                if value is None:
                    say("%s is %s, which gives no %s" % (VERSION, "missing" if version is None else quoted(version), want))
                elif rule.subject not in force:
                    say("no property file has %s, wanted %s" % (rule.subject, value))
                elif force[rule.subject][3] != value:
                    say("/%s:%d %s, wanted %s" % (force[rule.subject][:2] + (quoted(force[rule.subject][2]), value)))
            elif rule.kind == "no-set":
                allowed = {(e.path, e.match, e.want) for e in holds if e.rule == rule.rule}
                for name in files:
                    for number, text, under in commands(name, tree.read(name)) if name.endswith((".rc", ".sh")) or INIT.match(name) else ():
                        m = self.setters[rule.rule].search(text)
                        if m and (name, under, "%s %s" % (m.group("key"), m.group("value"))) not in allowed:
                            say("/%s:%d %s%s" % (name, number, quoted(text), " under " + quoted(under) if under else ""))
            elif rule.kind == "no-name":
                shapes = [glob(x, re.I) for x in rule.subject.split(" ")]
                for name in sorted(tree.kinds):
                    if any(s.fullmatch(name.rsplit("/", 1)[-1]) for s in shapes):
                        say("/" + name)
            elif rule.kind == "no-text":
                shape = re.compile(rule.subject.encode())
                for name in files:
                    data = tree.read(name) if ETC.match(name) else b""
                    m = shape.search(data) if len(data) <= TEXT else None
                    if m:   # never the text itself
                        say("/%s:%d" % (name, data.count(b"\n", 0, m.start()) + 1))
            elif rule.kind == "no-package":
                for name in files:
                    package = tree.packages.get(name) or ""
                    if "/apex/" not in name and any(s.fullmatch(package) for s in self.packages[rule.subject]):
                        say("/%s is %s" % (name, package))
            elif rule.kind == "no-file":
                digests, places, empty = self.device[rule.subject]
                for name in files:
                    what = digests.get(tree.digests.get(name)) or places.get(name)
                    if what:
                        say("/%s is %s" % (name, what))
                    elif name in empty and tree.digests.get(name) != hashlib.sha256(b"").hexdigest():
                        say("/%s has a content, and an image has an empty file there" % name)
        return out, version


def filled(form, version):
    """what a rule wants for this version, None if the version has no such number"""
    try:
        if "{code}" in form:
            form = form.replace("{code}", str(ota_conf.version_code(version)))
        if "{number}" in form:   # the mark does not count
            code = ota_conf.version_code(version.split("-")[0]) // 100
            form = form.replace("{number}", str(code // 10000 * 10000 + code // 100 % 100 * 100 + code % 100))
    except ota_conf.OtaError:
        return None
    return form.replace("{version}", version)


def version_code(codename, version, root=G):
    """the version code that the policy wants in an image of this model and version, None if the version has no such number"""
    plan, policy = image_plan.plan(codename, root), Policy(root)
    rule, = [r for r in policy.rules if r.kind == "version" and r.subject == "ro.lumen.version_code"]
    return filled(policy.want(rule, policy.holding(plan.words["recipe"], plan.flags)), version)


def device_files(policy, path=FOLDER + "/device_files.tsv"):
    """-> ({sha256: what it is}, {path: what it is}, the paths that have to be empty) of the files of the manufacturers"""
    digests, places, empty = {}, {}, []
    for r in policy.table(path, "image-policy-device-files", "kind what why"):
        if r.kind == "list":
            found = [x for line in policy.text(r.what).splitlines() if not line.startswith("#") for x in SHA.findall(line)]
            if not found:
                raise PolicyError("%s line %d: %s has no digest" % (path, r.line, r.what))
            for x in found:
                digests.setdefault(x, "a file of " + r.what)
        elif r.kind == "sha256" and SHA.fullmatch(r.what):
            digests.setdefault(r.what, r.why)
        elif r.kind == "path":
            places[r.what] = r.why
        elif r.kind == "empty":
            empty.append(r.what)
        else:
            raise PolicyError("%s line %d: no kind %s" % (path, r.line, r.kind))
    return digests, places, empty


# ------------------------------------------------------------------ one image
class Tree:
    """What the rules look at: kinds and read of image_tree.Image, with {path: sha256} and {path: name of the package}."""

    def __init__(self, image, digests, packages):
        self.kinds, self.files, self.read, self.digests, self.packages = image.kinds, image.files, image.read, digests, packages


def problems(root, codename, tree):
    """-> a line for each thing that is wrong, the same that the build says about the tree"""
    plan = image_plan.plan(codename, root)
    found, version = Policy(root).ask(tree, plan.words["recipe"], plan.flags)
    return ["POLICY %s %s %s %s" % (rule, codename, version or "-", what) for rule, what in found]


def look(image):
    """-> the tree of an image. Each file is read once."""
    def one(name):
        data = image.read(name)
        return hashlib.sha256(data).hexdigest(), apkinfo.manifest_bytes(data)["package"] if name.endswith(".apk") else None
    names = sorted(image.files)
    with cf.ThreadPoolExecutor(8) as ex:
        found = dict(zip(names, ex.map(one, names)))
    return Tree(image, {n: f[0] for n, f in found.items()}, {n: f[1] for n, f in found.items() if f[1]})


def main(argv):
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--model", required=True)
    ap.add_argument("image")
    ap.add_argument("--dump", help="dump.erofs (default: $DUMP_EROFS, PATH)")
    a = ap.parse_args(argv)
    try:
        errs = problems(G, ota_conf.devices.layered.resolve(G, a.model), look(image_tree.open_image(a.image, a.dump)))
    except (OSError, RuntimeError, ValueError, KeyError, zipfile.BadZipFile, PolicyError, ota_conf.OtaError) as e:
        errs = ["cannot be read: %s: %s" % (type(e).__name__, e)]
    for e in errs:
        print("RED   " + e)
    print("POLICY_%s %s %s" % ("RED" if errs else "OK", a.model, os.path.basename(a.image)))
    return 1 if errs else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
