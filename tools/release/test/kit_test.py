#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""kit_test.py: BUILD_INFO.txt (build_info.py) and the kit of a release of Lumen OS Live alone or for the computer (ota.sh kit), with the real programs
on a small image that is made here (release/ota/test/finished_fixture.py): python3 tools/release/test/kit_test.py"""
import hashlib
import os
import subprocess
import sys
import tempfile
import unittest

H = os.path.dirname(os.path.abspath(__file__))
R = os.path.dirname(H)
G = os.path.dirname(os.path.dirname(R))
sys.path[:0] = [R, os.path.join(G, "release", "ota", "test")]
import finished_fixture as fx  # noqa: E402
import naming  # noqa: E402

# a release of Lumen OS Live alone: one of a model with updates, as long as this wave has any
LIVE = sorted((m for m, r in naming.wave().items() if r["way"] == "live"), key=lambda m: naming.devices.get(G, m)["ota_engine"] != "update_engine")[0]
V = naming.wave()[LIVE]["next"]


def sh(env, *argv):
    r = subprocess.run(argv, capture_output=True, text=True, cwd=G, env=dict(os.environ, **env))
    return r.returncode, r.stdout + r.stderr


def info(text):
    return dict(x.split("=", 1) for x in text.strip().splitlines())


class Kit(unittest.TestCase):
    def setUp(self):
        t = tempfile.TemporaryDirectory()
        self.addCleanup(t.cleanup)
        self.t = t.name

    def build_info(self, f, codename, version):
        env = f.write()
        return sh(env, sys.executable, "-B", os.path.join(R, "build_info.py"), codename, version, f.image)

    def test_build_info(self):
        rc, said = self.build_info(fx.Fixture(self.t, "g0111", "1.0.10-beta49"), "g0111", "1.0.10-beta49")
        self.assertEqual(rc, 0, said)
        with open(os.path.join(self.t, "system.img"), "rb") as i:
            data = i.read()
        got = info(said)
        want = {"tag": "x50-1.0.10-beta49", "bid": "202612250000", "build_id": "lumen-test-1.0.10-beta49-202612250000", "version": "1.0.10-beta49",
                "version_code": "1001049", "codename": "g0111", "model": "G0111", "source_commit": fx.COMMIT, "base_sha256": "b" * 64,
                "base_build_id": "lineage-21-test", "image": "lumen-os-x50-1.0.10-beta49-nogms-system.img", "size": str(len(data)),
                "sha256": hashlib.sha256(data).hexdigest(), "source_date_epoch": "1230768000", "uuid": "8b0c3a52-5d0e-4c5e-9a3a-000000000001"}
        self.assertEqual(got, want)
        with open(os.path.join(R, "source_gate.sh"), encoding="utf-8") as g:   # each line is one that the gate lets out
            public = g.read().split('PUBLIC_KEYS="')[1].split('"')[0].split()
        self.assertLessEqual(set(got), set(public))

    def test_build_info_of_something_else(self):
        for word, fault in (("the version is", lambda f: f.props.update({"ro.lumen.version": "1.0.10-beta48"})),
                            ("the version code is 0", lambda f: f.props.update({"ro.lumen.version_code": "0"})),
                            ("the commit is", lambda f: f.props.update({"ro.lumen.source_commit": "f" * 40})),
                            ("the model is", lambda f: (f.without.add("model"), f.extra.append(["model", "g0100"]))),
                            ("that of a checking build", lambda f: f.without.add("release-candidate")),
                            ("the receipt has no uuid", lambda f: f.without.add("uuid")),
                            ("the sha256 of the image is", lambda f: (f.without.add("image"), f.extra.append(["image", "0" * 64, str(1 << 20)])))):
            with self.subTest(word):
                f = fx.Fixture(self.t, "g0111", "1.0.10-beta49")
                fault(f)
                rc, said = self.build_info(f, "g0111", "1.0.10-beta49")
                self.assertEqual(rc, 1, said)
                self.assertIn(word.replace("the version is", "ro.lumen.version of the image is"), said)

    def test_the_kit_of_lumen_os_live(self):
        """a model whose beta is one of Lumen OS Live alone in wave.tsv"""
        f = fx.Fixture(self.t, LIVE, V)
        env = f.write()
        kit, notes = os.path.join(self.t, "kit"), os.path.join(self.t, "notes.md")
        with open(notes, "w") as n:
            n.write("Lumen OS\n")
        argv = ["bash", os.path.join(R, "ota.sh"), "kit", LIVE, V, f.image, os.path.join(self.t, "out"), kit, notes]
        rc, said = sh(env, *argv)
        self.assertEqual(rc, 0, said)
        self.assertIn("KIT_OK %s %s" % (LIVE, naming.tag(LIVE, V)), said)
        self.assertEqual(sorted(os.listdir(kit)), ["BUILD_INFO.txt", "SHA256SUMS", "notes.md", "system_dsu.img", "trial.sh"])
        with open(os.path.join(kit, "system_dsu.img"), "rb") as d, open(f.image, "rb") as i:
            dsu, image = d.read(), i.read()
        self.assertEqual(dsu[:len(image)], image)
        self.assertEqual(len(dsu), len(image) + (len(image) // 40 // 4096 + 64) * 4096)
        self.assertEqual(dsu[-64:-60], b"AVBf")
        rc, said = sh({}, sys.executable, "-B", "tools/sign/third_party/avbtool.py", "info_image", "--image", os.path.join(kit, "system_dsu.img"))
        for line in ("Original image size:      %d bytes" % len(image), "Algorithm:                SHA256_RSA4096", "      Partition Name:        system",
                     "      Hash Algorithm:        sha256", "      FEC num roots:         0"):   # as in the released images
            self.assertIn(line, said.splitlines())
        with open(os.path.join(kit, "SHA256SUMS")) as s, open(os.path.join(kit, "trial.sh")) as x:
            sums, trial = dict(reversed(r.split()) for r in s), x.read()
        self.assertEqual(sums, {"system_dsu.img": hashlib.sha256(dsu).hexdigest(), "trial.sh": hashlib.sha256(trial.encode()).hexdigest()})
        code = naming.devices.get(G, LIVE)["models"][0]
        for line in ("SIZE=%d" % len(dsu), "SIZE_KIB=%d" % ((len(dsu) + 1023) // 1024), "SUM=" + sums["system_dsu.img"], "MODEL=" + code):
            self.assertIn(line, trial.splitlines())
        self.assertNotIn("@", trial)
        with open(os.path.join(kit, "BUILD_INFO.txt")) as b:
            self.assertEqual(info(b.read())["sha256"], hashlib.sha256(image).hexdigest())
        for step in ("unsigned", "finish"):
            self.assertIn("no update_engine updates", sh(env, *argv[:2], step, *argv[3:])[1])

    def test_no_kit_of_a_faulty_image(self):
        f = fx.Fixture(self.t, LIVE, V)
        f.props["ro.lumen.version_code"] = "0"
        env = f.write()
        with open(os.path.join(self.t, "notes.md"), "w") as n:
            n.write("Lumen OS\n")
        rc, said = sh(env, "bash", os.path.join(R, "ota.sh"), "kit", LIVE, V, f.image, os.path.join(self.t, "out"), os.path.join(self.t, "kit"), os.path.join(self.t, "notes.md"))
        self.assertEqual(rc, 1, said)
        self.assertIn("KIT_RED: check_finished", said)
        self.assertFalse(os.path.exists(os.path.join(self.t, "kit", "system_dsu.img")))

    def test_the_kit_for_the_computer(self):
        """the Play 6: the image itself, its SHA256SUMS and the notes. The steps of an update refuse it, and the installer waits for the signature"""
        v, name = "1.0.10-beta5", "lumen-os-play6-1.0.10-beta5-nogms-system.img"
        ota = os.path.join(R, "ota.sh")
        notes, out, kit = (os.path.join(self.t, x) for x in ("notes.md", "out", "kit"))
        with open(notes, "w") as n:
            n.write("Lumen OS 1.0.10-beta5 for the Play 6\n")
        f = fx.Fixture(self.t, "g0058", v, "system_play6.img")
        env = f.write()
        rc, said = sh(env, "bash", ota, "kit", "g0058", v, f.image, out, kit, notes)
        self.assertEqual(rc, 0, said)
        self.assertIn("FINISHED_OK g0058", said)
        self.assertIn("KIT_OK g0058 play6-" + v, said)
        self.assertEqual(sorted(os.listdir(kit)), ["BUILD_INFO.txt", "SHA256SUMS", name, "notes.md"])
        with open(os.path.join(kit, "SHA256SUMS")) as s:
            self.assertEqual(s.read().split()[1], name)
        with open(os.path.join(kit, "BUILD_INFO.txt")) as b:   # its numbers do not know the mark behind a version
            self.assertLessEqual({"tag": "play6-" + v, "version_code": "10010", "codename": "g0058", "image": name}.items(), info(b.read()).items())
        self.assertEqual(os.stat(os.path.join(kit, name)).st_ino, os.stat(f.image).st_ino)
        for step in ("unsigned", "finish"):
            rc, said = sh(env, "bash", ota, step, "g0058", v, f.image, out)
            self.assertNotEqual(rc, 0, step)
            self.assertIn("no update_engine updates", said, step)
        rc, said = sh(env, "bash", ota, "installer", "g0058", v, f.image, out, kit)
        self.assertNotEqual(rc, 0)
        self.assertIn("kit first, then signature.py sums", said)
        # an image with an open door goes into no kit
        f.files["system/system_ext/etc/build.prop"] = b"ro.adb.secure=0\n"
        other = os.path.join(self.t, "other")
        rc, said = sh(f.write(), "bash", ota, "kit", "g0058", v, f.image, out, other, notes)
        self.assertNotEqual(rc, 0)
        self.assertIn('RED   POLICY adb-key g0058 1.0.10-beta5 /system/system_ext/etc/build.prop:1 "ro.adb.secure=0"', said)
        self.assertIn("KIT_RED: check_finished", said)
        self.assertEqual(os.listdir(other), [])
        # and neither does one that nobody has signed by the order of the build
        os.remove(os.path.join(self.t, "summary.tsv"))
        rc, said = sh(env, "bash", ota, "kit", "g0058", v, f.image, out, other, notes)
        self.assertNotEqual(rc, 0)
        self.assertIn("receipt: no summary.tsv beside the image", said)


class Keep(unittest.TestCase):
    """The step keep of vendors/xgimi/trial.sh.in on a made-up projector: another image into the installed Live, whose apps and settings stay."""
    TOOLS = {"id": "echo 0", "getprop": """case $1 in ro.boot.xgimi.modelname) echo G0111 ;; ro.boot.verifiedbootstate) echo orange ;; esac""",
             "gsi_tool": """echo "$*" >> "$T/calls"
case "$*" in
  status) echo normal; [ ! -e "$T/dsu/userdata_gsi.img" ] || echo installed ;;
  create-partition) echo "Partition size must be greater than zero" >&2; exit 1 ;;
  create-partition*) cat > "$T/dsu/system_gsi"; [ ! -e "$T/hurts" ] || echo more >> "$T/dsu/userdata_gsi.0001" ;;
  enable*) : > "$T/armed/one_shot_boot" ;;
esac"""}

    def setUp(self):
        t = tempfile.TemporaryDirectory()
        self.addCleanup(t.cleanup)
        self.t = t.name
        for d in ("bin", "dsu", "armed"):
            os.mkdir(os.path.join(self.t, d))
        for name, text in self.TOOLS.items():
            self.put("bin/" + name, "#!/bin/sh\n" + text + "\n")
            os.chmod(os.path.join(self.t, "bin", name), 0o755)
        image = b"another system" * 1000
        with open(os.path.join(self.t, "system_dsu.img"), "wb") as f:
            f.write(image)
        with open(os.path.join(G, "vendors/xgimi/trial.sh.in")) as f:
            script = f.read()
        for word, value in {"SIZE": len(image), "SIZE_KIB": 14, "SHA256": hashlib.sha256(image).hexdigest(), "MODEL": "G0111"}.items():
            script = script.replace("@%s@" % word, str(value))
        self.put("trial.sh", script.replace("/data/gsi/dsu", self.t + "/dsu").replace("/metadata/gsi/dsu", self.t + "/armed"))
        self.image = image

    def put(self, name, text):
        with open(os.path.join(self.t, name), "w") as f:
            f.write(text)

    def installed(self):
        self.put("dsu/userdata_gsi.img", "userdata_gsi.0000\nuserdata_gsi.0001\n")
        self.put("dsu/userdata_gsi.0000", "apps")
        self.put("dsu/userdata_gsi.0001", "settings")

    def keep(self):
        """(the last line of the log, what gsi_tool was told to do)"""
        rc, _ = sh({"PATH": os.path.join(self.t, "bin") + os.pathsep + os.environ["PATH"], "T": self.t, "TRIAL_DIR": self.t}, "sh", os.path.join(self.t, "trial.sh"), "root-keep")
        with open(os.path.join(self.t, "trial.log")) as f:
            last = f.read().splitlines()[-1]
        self.assertEqual(rc == 0, last == "DONE", last)
        with open(os.path.join(self.t, "calls")) as f:
            return last, [c for c in f.read().splitlines() if c not in ("status", "create-partition")]

    def test_the_system_is_another_one_and_the_rest_stays(self):
        self.installed()
        self.assertEqual(self.keep(), ("DONE", ["create-partition --partition-name system --size %d" % len(self.image), "enable --single-boot"]))
        with open(os.path.join(self.t, "dsu/system_gsi"), "rb") as f:
            self.assertEqual(f.read(), self.image)

    def test_without_an_installed_live_nothing_is_done(self):
        self.assertEqual(self.keep(), ("FAIL: no trial to replace", []))

    def test_a_live_whose_data_has_changed_is_not_started(self):
        self.installed()
        self.put("hurts", "")
        last, calls = self.keep()
        self.assertEqual(last, "FAIL: the userdata is another one now")
        self.assertEqual(len(calls), 1, calls)

    def test_a_damaged_image_is_not_written(self):
        self.installed()
        self.put("system_dsu.img", "x" * len(self.image))
        last, calls = self.keep()
        self.assertIn("sha256 is", last)
        self.assertEqual(calls, [])


if __name__ == "__main__":
    unittest.main()
