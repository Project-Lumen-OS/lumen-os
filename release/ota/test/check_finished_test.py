#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""check_finished_test.py: the check of a finished image (release/ota/check_finished.py) on small images that are made here
(finished_fixture.py). A sound one of each kind passes, and each planted fault is named: python3 release/ota/test/check_finished_test.py"""
import contextlib
import hashlib
import io
import os
import re
import subprocess
import sys
import tempfile
import unittest
from unittest import mock

H = os.path.dirname(os.path.abspath(__file__))
sys.path[:0] = [H, os.path.dirname(H)]
import check_finished  # noqa: E402
import finished_fixture as fx  # noqa: E402

TOOL = os.path.join(os.path.dirname(H), "check_finished.py")
AOSP = fx.der("tools/sign/testcerts/platform.x509.pem")
with open(os.path.join(fx.G, "devices", "_image", "bare_apps.tsv"), encoding="utf-8") as _f:
    STORE_APP = [x.split("\t")[1] for x in _f if not x.startswith("#")][-1]
MANIFEST = "system/priv-app/LumenHome/LumenHome.apk"


def text(f, name, old, new):
    assert old in f.files[name], (name, old)
    f.files[name] = f.files[name].replace(old, new)


def put(f, name, data):
    f.files[name] = data


def drop(f, name):
    del f.files[name]


# (the point that has to say no, a word of its answer, the fault)
FAULTS = [
    ("receipt", "checking build", lambda f: f.without.add("release-candidate")),
    ("receipt", "not about g0111", lambda f: (f.without.add("model"), f.extra.append(["model", "g0100"]))),
    ("signed", "says unsigned", lambda f: f.extra.append(["unsigned", "The files of the base are not signed."])),
    ("signed", "no signed table", lambda f: f.without.add("signed")),
    ("signed", "the platform certificate of the receipt", lambda f: (f.without.add("signed-by"), f.extra.append(["signed-by", "platform", "c" * 64]))),
    ("signed", "names no signed file", lambda f: f.without.add("signed-file")),
    ("signed", "is not the file that was signed", lambda f: f.extra.append(["signed-file", "app/Viewer/Viewer.apk", "a" * 64, "e" * 64])),
    ("signed", "is not the file that was signed", lambda f: f.extra.append(["signed-file", "system/app/Viewer/Viewer.apk", hashlib.sha256(f.files["system/app/Viewer/Viewer.apk"]).hexdigest(), "e" * 64])),
    ("signed", "is not in the image", lambda f: f.extra.append(["signed-file", "app/Gone/Gone.apk", "a" * 64, "e" * 64])),
    ("signers", "has no signature", lambda f: put(f, "system/app/Raw/Raw.apk", fx.apk("org.example.raw"))),
    ("signers", "certificate of the AOSP tests", lambda f: put(f, "system/app/Viewer/Viewer.apk", fx.apk("com.android.htmlviewer", AOSP))),
    ("signers", "has the certificate platform of devices/g0100", lambda f: put(f, "system/app/Viewer/Viewer.apk", fx.apk("com.android.htmlviewer", fx.der("devices/g0100/certs/platform.x509.pem")))),
    ("signers", "not signed with the platform key", lambda f: put(f, "system/app/LumenFiles/LumenFiles.apk", fx.apk("org.lumen.files", f.foreign))),
    ("signers", "does not name the platform certificate", lambda f: put(f, "system/etc/selinux/plat_mac_permissions.xml", b"<policy/>")),
    ("signers", "names the platform certificate of the AOSP tests", lambda f: put(f, "system/etc/selinux/plat_mac_permissions.xml", (f.platform.hex() + AOSP.hex().upper()).encode())),
    # one of each kind of rule. image_policy_test.py has the others
    ("POLICY adb-key", '/system/system_ext/etc/build.prop:1 "ro.adb.secure=0", wanted 1', lambda f: text(f, "system/system_ext/etc/build.prop", b"ro.adb.secure=1", b"ro.adb.secure=0")),
    ("POLICY adb-port", "service.adb.tcp.port=5555", lambda f: f.props.update({"service.adb.tcp.port": "5555"})),
    ("POLICY adb-set", 'under "on boot"', lambda f: put(f, "system/etc/init/lumen_test.rc", b"on boot\n    setprop service.adb.tcp.port 5555\n")),
    ("POLICY adb-keys", "/system/product/etc/security/adb_keys", lambda f: put(f, "system/product/etc/security/adb_keys", b"key")),
    ("POLICY version-code", "wanted 1001036", lambda f: f.props.update({"ro.lumen.version_code": "0"})),
    ("POLICY device-file", "the place of the Codec2 store", lambda f: put(f, "system/system_ext/lib/libcodec2store.so", b"")),
    ("POLICY device-file", "has a content", lambda f: put(f, "system/lib/libcodec2_soft_common.so", b"code")),
    ("POLICY store-app", "is " + STORE_APP, lambda f: put(f, "system/app/Play/Play.apk", fx.apk(STORE_APP, f.foreign))),
    ("version", "the receipt 1.0.10-beta36", lambda f: f.props.update({"ro.lumen.version": "1.0.10-beta35", "ro.lumen.version_code": "1001035", "ro.lineage.display.version": "1.0.10-beta35 (kmuradoff)"})),
    ("version", "ro.lumen.source_commit=None", lambda f: f.props.pop("ro.lumen.source_commit")),
    ("version", "ro.lumen.models=G0100", lambda f: f.props.update({"ro.lumen.models": "G0100"})),
    ("film key", "shows no posters", lambda f: put(f, MANIFEST, fx.apk("org.lumen.home", f.platform))),
    ("film key", "belongs to Lumen Home alone", lambda f: put(f, "system/app/Viewer/Viewer.apk", fx.apk("com.android.htmlviewer", f.foreign, files=["assets/tmdb_key"]))),
    ("empty_dir", "the image has no such folder", lambda f: f.folders.clear()),
    ("gate", "ro.lumen.ota.gate=0", lambda f: f.props.update({"ro.lumen.ota.gate": "0"})),
    ("gate", "no /system/etc/init/lumen_ota.rc", lambda f: drop(f, "system/etc/init/lumen_ota.rc")),
    ("gate", "no service lumen_ota_health", lambda f: text(f, "system/etc/init/lumen_ota.rc", b"service lumen_ota_health ", b"service lumen_ota_wealth ")),
    ("gate", "does not wait for the end of the start", lambda f: text(f, "system/etc/init/lumen_ota.rc", b"on property:sys.boot_completed=1 &&", b"on property:sys.boot_completed=2 &&")),
    ("gate", "no /system/etc/lumen/lumen_ota.sh", lambda f: drop(f, "system/etc/lumen/lumen_ota.sh")),
    ("gate", "does not go back from a bad one", lambda f: text(f, "system/etc/lumen/lumen_ota.sh", b"reboot,lumen-ota-rollback", b"reboot")),
    ("gate", "ota_gate.conf", lambda f: drop(f, "system/etc/lumen/ota_gate.conf")),
    ("gate", "does not say what ends a start", lambda f: text(f, "system/etc/lumen/ota_gate.conf", b"last=restart", b"last=recovery")),
    ("gate", "nobody watches a start that never completes", lambda f: drop(f, "system/etc/init/lumen_escape.rc")),
    ("gate", "nobody watches a start that never completes", lambda f: drop(f, "system/etc/lumen/lumen_escape.sh")),
    ("gate", "nobody watches a start that never completes", lambda f: text(f, "system/etc/init/lumen_escape.rc", b"on post-fs-data", b"on property:sys.lumen.never=1")),
    ("privileged", "has no word about " + fx.PRIVILEGED, lambda f: put(f, "system/etc/permissions/privapp-lumen.xml", f.words("org.lumen.home", "android.permission.INTERNET"))),
    # Android reads the list of another partition for nobody
    ("privileged", "com.android.tv.settings", lambda f: (drop(f, "system/system_ext/etc/permissions/privapp-ext.xml"),
                                                          put(f, "system/etc/permissions/other.xml", f.words("com.android.tv.settings", fx.PRIVILEGED)))),
    ("certificates", "no /system/etc/security/otacerts.zip", lambda f: drop(f, "system/etc/security/otacerts.zip")),
    ("certificates", "not exactly the two", lambda f: put(f, "system/etc/security/otacerts.zip", fx.Fixture(f.dir, "g0100", f.version).files["system/etc/security/otacerts.zip"])),
]


class Folder(check_finished.image_tree.Image):
    """the folder itself in the place of dump.erofs, whose hundred starts for each image would take minutes here"""

    def __init__(self, path, dump):
        self.root = os.path.join(os.path.dirname(path), "root")
        super().__init__(path, [(os.path.relpath(os.path.join(d, n), self.root), kind, 1) for d, ds, fs in os.walk(self.root) for kind, names in (("dir", ds), ("file", fs)) for n in names])

    def _content(self, name):
        with open(os.path.join(self.root, name), "rb") as f:
            return f.read()


class Finished(unittest.TestCase):
    def ask(self, codename, version, fault=lambda f: None, after=lambda f: None, program=False):
        """program: the check as the other tools start it, with a program that answers like dump.erofs"""
        with tempfile.TemporaryDirectory() as t:
            f = fx.Fixture(t, codename, version)
            fault(f)
            env = f.write()
            after(f)
            if program:
                r = subprocess.run([sys.executable, "-B", TOOL, "--model", codename, f.image], capture_output=True, text=True, env=dict(os.environ, **env))
                return r.returncode, r.stdout + r.stderr
            said = io.StringIO()
            with mock.patch.object(check_finished.image_tree, "open_image", Folder), contextlib.redirect_stdout(said):
                rc = check_finished.main(["--model", codename, f.image])
            return rc, said.getvalue()

    def test_a_sound_image_of_each_kind(self):
        for codename, version in (("g0111", "1.0.10-beta36"), ("g0109", "1.0.10-beta16"), ("g0082", "1.1.0-beta20"), ("g0130", "1.0.10-beta41"), ("g0058", "1.0.10-beta5")):
            rc, said = self.ask(codename, version, program=codename in ("g0111", "g0058"))
            self.assertEqual((rc, said.strip().splitlines()[-1]), (0, "FINISHED_OK %s system.img" % codename), said)
        # the Play 6 has a certificate of its own, and neither a gate nor a file with update certificates is asked for
        rc, said = self.ask("g0058", "1.0.10-beta5", lambda f: put(f, MANIFEST, fx.apk("org.lumen.home", fx.der("keys/public/platform.x509.pem"), files=["assets/tmdb_key"])))
        self.assertEqual(rc, 1, said)
        self.assertIn("LumenHome.apk has the certificate platform of keys/public", said)
        self.assertNotIn("health services", self.ask("g0109", "1.0.10-beta16")[1])
        health = re.search(rb"^health=(.*)$", fx.tree("vendors/xgimi/platforms/mt9681/image/ota_gate.conf"), re.M).group(1).decode()
        self.assertIn("health services of the vendor, which no image shows: " + health, self.ask("g0111", "1.0.10-beta36")[1])

    def test_each_fault_is_named_and_nothing_beside_it(self):
        for point, word, fault in FAULTS:
            with self.subTest(point=point, word=word):
                rc, said = self.ask("g0111", "1.0.10-beta36", fault)
                red = [x for x in said.splitlines() if x.startswith("RED ")]
                self.assertEqual(rc, 1, said)
                self.assertTrue(red and all(re.match(r"RED   %s[: ]" % re.escape(point), x) for x in red), said)
                self.assertTrue(any(word in x for x in red), said)

    def test_the_other_words_for_the_signature(self):
        rc, said = self.ask("g0111", "1.0.10-beta36", lambda f: (f.without.update(("signed", "signed-by")), f.extra.extend(
            [["signed-order", "d" * 64], ["certificate", "platform", hashlib.sha256(f.platform).hexdigest()]])))
        self.assertEqual(rc, 0, said)

    def test_only_with_its_receipt(self):
        rc, said = self.ask("g0111", "1.0.10-beta36", after=lambda f: os.remove(os.path.join(f.dir, "summary.tsv")))
        self.assertEqual(rc, 1)
        self.assertIn("no summary.tsv beside the image", said)

        def other(f):
            with open(f.image, "r+b") as i:
                first = i.read(1)[0]
                i.seek(0)
                i.write(bytes([first ^ 1]))
        rc, said = self.ask("g0111", "1.0.10-beta36", after=other)
        self.assertEqual(rc, 1)
        self.assertIn("the image is not the one that it was written for", said)

    def test_lumen_os_live_alone(self):
        """a model with updates in the registry whose version goes out as Lumen OS Live alone. Whether the wave of today has one does not matter here"""
        code, row = "g0155", {"next": "1.0.10-beta48", "way": "live"}
        wave = mock.patch.object(check_finished.naming, "wave", lambda: {code: row})
        wave.start()
        self.addCleanup(wave.stop)
        app = "system/priv-app/LumenDsuInstall/LumenDsuInstall.apk"

        def installer(value):
            def change(f):
                put(f, app, fx.apk("org.lumen.dsuinstall", f.platform))
                f.props.update({"ro.lumen.dsu_install": value} if value else {})
            return change

        def bare(f):   # built without updates: no gate, no certificates of the model
            for n in ("system/etc/init/lumen_ota.rc", "system/etc/lumen/lumen_ota.sh", "system/etc/lumen/ota_gate.conf", "system/etc/init/lumen_escape.rc",
                      "system/etc/lumen/lumen_escape.sh", "system/etc/security/otacerts.zip"):
                drop(f, n)
            f.props.pop("ro.lumen.ota.gate")
        for change, want in ((lambda f: None, 0), (bare, 0), (installer("0"), 0), (installer("1"), 1), (installer(None), 1)):
            rc, said = self.ask(code, row["next"], change)
            self.assertEqual(rc, want, said)
            self.assertEqual("offers the install for good" in said, bool(want), said)
        self.assertEqual(self.ask(code, "9.0.0-beta1", installer("1"))[0], 0)   # another version of the same model
        self.assertEqual(self.ask(code, "9.0.0-beta1", bare)[0], 1)

    def test_a_model_that_signs_everything_keeps_no_test_key(self):
        rc, said = self.ask("g0082", "1.1.0-beta20", lambda f: put(f, "system/app/Viewer/Viewer.apk", fx.apk("com.android.htmlviewer", fx.der("tools/sign/testcerts/testkey.x509.pem"))))
        self.assertEqual(rc, 1, said)
        self.assertIn("certificate of the AOSP tests", said)

    def test_every_ota_table_names_it(self):
        reg = fx.ota_conf.devices.load(fx.G)
        named = [c for c, d in reg.items() if fx.ota_conf.devices.ota_conf(d)]
        self.assertGreaterEqual(len(named), 25)
        for c in named:
            self.assertEqual(fx.ota_conf.device(fx.G, c)["ota"].get("scanner"), "release/ota/check_finished.py", c)


if __name__ == "__main__":
    unittest.main()
