#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""image_policy_test.py: what no image of Lumen OS may be (release/ota/image_policy.py). Every case of image-plan/policy/cases.tsv for every
kind of image that there is, as ImagePolicyTest.kt asks it of the build, then the readers of the two file systems on small images of the real
programs: python3 release/ota/test/image_policy_test.py"""
import hashlib
import os
import re
import shutil
import subprocess
import sys
import tempfile
import unittest

H = os.path.dirname(os.path.abspath(__file__))
sys.path[:0] = [H, os.path.dirname(H)]
import finished_fixture as fx  # noqa: E402
import image_policy as ip  # noqa: E402
import image_tree  # noqa: E402

SIGNS = {"n": "\n", "r": "\r", "t": "\t", "_": " ", "0": "\0", "e": "", "\\": "\\"}
EACH = ip.PROPERTY_FILES


def table(name):
    with open(os.path.join(fx.G, ip.FOLDER, name), encoding="utf-8") as f:
        return [x.split("\t") for x in f.read().split("\n")[1:-1]]


HEAD, STEPS = table("cases.tsv")[0], table("cases.tsv")[1:]
CASES = list(dict.fromkeys(s[0] for s in STEPS))
REASONS = {r[0]: "%s (%s/rules.tsv line %d)" % (r[-1], ip.FOLDER, line) for line, r in enumerate(table("rules.tsv")[1:], 3)}
KINDS = sorted({(p.words["recipe"], tuple(sorted(p.flags))) for p in map(ip.image_plan.plan, ip.image_plan.models())})


class Tree:
    """a tree that is made up: the content of a file, the name of a package, or a digest alone"""

    def __init__(self):
        self.texts, self.packages, self.others, self.known = {}, {}, {}, {}

    files = property(lambda s: list(s.texts) + list(s.packages) + list(s.known))
    kinds = property(lambda s: dict(dict.fromkeys(s.files, "file"), **s.others))
    digests = property(lambda s: dict({n: hashlib.sha256(d).hexdigest() for n, d in s.texts.items()}, **s.known))

    def read(self, name):
        return self.texts.get(name, b"")


def holds(scope, recipe):
    return scope == "*" or (scope.lstrip("!") == "recipe:" + recipe) != scope.startswith("!")


def trees(case, recipe):
    own = [s for s in STEPS if s[0] == case and holds(s[1], recipe)]
    if not own:
        return
    for each in EACH if any(s[3] == "each" for s in own) else [None]:
        tree = Tree()
        for _, _, do, path, text, _, _ in [s for s in STEPS if s[0] == "sound" and holds(s[1], recipe)] + (own if case != "sound" else []):
            path = each if path == "each" else path
            text = re.sub(r"\\(.)", lambda m: SIGNS[m.group(1)], "" if text == "-" else text)
            data = tree.texts.get(path, b"").decode()
            if do == "is":
                data = text
            elif do == "copy":
                data = fx.tree(text).decode()
            elif do == "add":
                data += text + "\n"
            elif do == "top":
                data = text + "\n" + data
            elif do == "without":
                data = "\n".join(x for x in data.split("\n") if not x.startswith(text))
            elif do == "gone":
                del tree.texts[path]
                continue
            else:
                {"package": tree.packages, "sha256": tree.known, "link": tree.others, "dir": tree.others}[do][path] = do if do in ("link", "dir") else text
                continue
            tree.texts[path] = data.encode()
        yield tree


class Rules(unittest.TestCase):
    def test_every_case_for_every_kind_of_image(self):
        self.assertEqual(HEAD, "case scope do path text want says".split())
        self.assertGreater(len(KINDS), 6)
        policy, asked = ip.Policy(), 0
        for recipe, flags in KINDS:
            for case in CASES:
                own = [s for s in STEPS if s[0] == case and holds(s[1], recipe)]
                want = {x for s in own if s[5] != "-" for x in s[5].split(" ")}
                says = [s[6] for s in own if s[6] != "-"]
                for tree in trees(case, recipe):
                    asked += 1
                    found, _ = policy.ask(tree, recipe, set(flags))
                    self.assertEqual({r for r, _ in found}, want, (case, recipe, found))
                    for rule, what in found:
                        self.assertTrue(what.endswith(": " + REASONS[rule]), what)
                    if says:
                        self.assertEqual(len(found), 1, (case, found))
                        self.assertTrue(found[0][1].startswith(says[0] + ": "), (case, found))
        self.assertGreater(asked, 1000)

    def test_every_list_of_files_of_a_device_is_known(self):
        """a new model brings a list of its own, and its files may be in no image either"""
        known = {r[1] for r in table("device_files.tsv")[1:] if r[0] == "list"}
        found = {os.path.relpath(os.path.join(d, n), fx.G) for top in ("devices", "vendors", "release") for d, _, names in os.walk(os.path.join(fx.G, top)) for n in names if n.endswith("blobs_allow.txt")}
        self.assertEqual(known, found)

    def test_faults_of_the_tables(self):
        for name, old, new in (("rules.tsv", "image-policy\t1", "image-policy\t2"), ("rules.tsv", "\tstate\t", "\tstatus\t"), ("rules.tsv", "secure\t1\tyes", "secure\t-\tyes"), ("rules.tsv", "adb-key adb-off", "adb-door adb-off"),
                               ("rules.tsv", "adb-off\tstate", "adb-key\tstate"), ("exceptions.tsv", "adb-off\t", "adb-keys\t"), ("exceptions.tsv", "recipe:rs30", "model:g0155"), ("exceptions.tsv", "\tmtp\t", "\tnone\t"),
                               ("exceptions.tsv", "recipe:rs30\t-", "recipe:rs30\tbuild.prop"), ("device_files.tsv", "list\t", "lists\t"), ("device_files.tsv", "release/ota/image/blobs_allow.txt", "devices/_image/bare_apps.tsv"), ("packages.tsv", "\tpackage\t", "\tname\t")):
            with self.subTest(name=name, new=new), tempfile.TemporaryDirectory() as t:
                for folder in (ip.FOLDER, "devices/_image"):
                    shutil.copytree(os.path.join(fx.G, folder), os.path.join(t, folder))
                for path in [r[1] for r in table("device_files.tsv")[1:] if r[0] == "list"]:
                    os.makedirs(os.path.dirname(os.path.join(t, path)), exist_ok=True)
                    shutil.copy(os.path.join(fx.G, path), os.path.join(t, path))
                ip.Policy(t)
                p = os.path.join(t, ip.FOLDER, name)
                with open(p, encoding="utf-8") as f:
                    text = f.read()
                self.assertIn(old, text)
                with open(p, "w", encoding="utf-8") as f:
                    f.write(text.replace(old, new, 1))
                self.assertRaises(ip.PolicyError, ip.Policy, t)


class Images(unittest.TestCase):
    """real images of the programs that pack those of a release"""

    def image(self, folder, fs):
        root, img = os.path.join(folder, "root"), os.path.join(folder, fs + ".img")
        for name, data in {"system/build.prop": b"a=1\n", "system/etc/init/test.rc": b"on boot\n", "system/etc/empty": b"", "system/lib/big": os.urandom(3 << 20), "init.rc": b"x" * 5000}.items():
            os.makedirs(os.path.dirname(os.path.join(root, name)), exist_ok=True)
            with open(os.path.join(root, name), "wb") as f:
                f.write(data)
        for n in range(300):   # a folder of more than one block
            open(os.path.join(root, "system/etc/init/file_with_a_long_name_%03d" % n), "w").close()
        os.makedirs(os.path.join(root, "system/etc/security/none"))
        os.symlink("/data/keys", os.path.join(root, "system/etc/security/adb_keys"))
        try:
            tool = ip.ota_conf.tool("mkfs.erofs" if fs == "erofs" else "mke2fs")
            ip.ota_conf.tool("dump.erofs" if fs == "erofs" else "debugfs")
        except ip.ota_conf.OtaError as e:
            self.skipTest(str(e))
        if fs == "erofs":
            argv = [tool, "-zlz4hc", img, root]
        else:
            open(img, "wb").close()
            os.truncate(img, 32 << 20)
            argv = [tool, "-q", "-F", "-t", "ext4", "-b", "4096", "-d", root, img]
        r = subprocess.run(argv, capture_output=True, text=True)
        self.assertEqual(r.returncode, 0, r.stderr)
        return root, img

    def test_the_readers(self):
        for fs in ("erofs", "ext4"):
            with self.subTest(fs), tempfile.TemporaryDirectory() as t:
                root, img = self.image(t, fs)
                image = image_tree.open_image(img)
                want = {os.path.relpath(os.path.join(d, n), root): "link" if os.path.islink(os.path.join(d, n)) else kind for d, ds, names in os.walk(root) for kind, all_ in (("dir", ds), ("file", names)) for n in all_}
                self.assertEqual({n: k for n, k in image.kinds.items() if n != "lost+found"}, want)
                for name in ("system/build.prop", "system/etc/empty", "system/lib/big", "init.rc"):
                    with open(os.path.join(root, name), "rb") as f:
                        self.assertEqual(image.read(name), f.read(), name)
                self.assertEqual(image.text("system/none"), None)
                self.assertEqual(len(image.under("etc/init")), 301)

    def test_a_file_that_is_no_image(self):
        with tempfile.TemporaryDirectory() as t:
            p = os.path.join(t, "system.img")
            with open(p, "wb") as f:
                f.write(b"x" * 4096)
            self.assertRaises(RuntimeError, image_tree.open_image, p)

    def test_the_program(self):
        """for a model of each file system, by a program that answers like the real one"""
        for codename, version in (("g0111", "1.0.10-beta36"), ("g0058", "1.0.10-beta5"), ("g0155", "1.0.10-beta23")):
            for files, want in (({}, []), ({"system/etc/security/adb_keys": b"x", "system/default.prop": b"persist.adb.tcp.port=5555\n"}, [
                    'RED   POLICY adb-port %s %s /system/default.prop:1 "persist.adb.tcp.port=5555": %s' % (codename, version, REASONS["adb-port"]),
                    "RED   POLICY adb-keys %s %s /system/etc/security/adb_keys: %s" % (codename, version, REASONS["adb-keys"])])):
                with self.subTest(codename, faults=len(want)), tempfile.TemporaryDirectory() as t:
                    f = fx.Fixture(t, codename, version)
                    f.files.update(files)
                    env = f.write()
                    r = subprocess.run([sys.executable, "-B", os.path.join(os.path.dirname(H), "image_policy.py"), "--model", codename, f.image], capture_output=True, text=True, env=dict(os.environ, **env))
                    self.assertEqual(r.stdout.splitlines(), want + ["POLICY_%s %s system.img" % ("RED" if want else "OK", codename)], r.stderr)
                    self.assertEqual(r.returncode, 1 if want else 0)


if __name__ == "__main__":
    unittest.main()
