#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""ota_tools_test.py: where the tools of release/ota get delta_generator and ota_extractor from (ota_conf.tool, ota_tools.py), and that no package is finished
or accepted without them. The programs are stand-ins that say their name: python3 release/ota/test/ota_tools_test.py"""
import hashlib
import io
import os
import subprocess
import sys
import tarfile
import tempfile
import unittest
from unittest import mock

H = os.path.dirname(os.path.abspath(__file__))
G = os.path.abspath(os.path.join(H, "..", "..", ".."))
sys.path[:0] = [os.path.join(G, "release", "ota"), os.path.join(G, "tools", "release")]
import model  # noqa: E402
import naming  # noqa: E402
import ota_conf  # noqa: E402
import ota_tools  # noqa: E402

DG = "delta_generator"


def script(path, says):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w") as f:
        f.write("#!/bin/sh\necho %s\n" % says)
    os.chmod(path, 0o755)
    return path


class Tools(unittest.TestCase):
    def setUp(self):
        t = tempfile.TemporaryDirectory()
        self.addCleanup(t.cleanup)
        self.t = os.path.realpath(t.name)
        self.cache = os.path.join(self.t, "cache")
        os.makedirs(os.path.join(self.t, "bin"))
        # no program of this computer, and one in every folder of a home where a build could have left it
        self.env = {"LUMEN_CACHE": self.cache, "PATH": os.path.join(self.t, "bin"), "HOME": os.path.join(self.t, "home")}
        for d in ("otatools/bin", "lumen-builder-backup/otatools/bin", "lineage/out/host/linux-x86/bin"):
            script(os.path.join(self.env["HOME"], d, DG), "of a home")
        for p in (mock.patch.dict(os.environ, self.env), mock.patch.object(ota_conf, "ROOT", self.t)):
            p.start()
            self.addCleanup(p.stop)
        os.environ.pop("DELTA_GENERATOR", None)
        tar = io.BytesIO()
        with tarfile.open(fileobj=tar, mode="w") as f:
            for name in ota_tools.PROGRAMS:
                data = b"#!/bin/sh\necho the input\n"
                one = tarfile.TarInfo("bin/" + name)
                one.size, one.mode = len(data), 0o755
                f.addfile(one, io.BytesIO(data))
        self.tar = tar.getvalue()
        self.sha = hashlib.sha256(self.tar).hexdigest()
        with open(os.path.join(self.t, "inputs.lock"), "w") as f:
            f.write("# a remark\nname\tfile\tcontent-sha256\nbase\tx\t%s\nota-tools\ty\t%s\n" % ("0" * 64, self.sha))

    def store(self, data):
        path = os.path.join(self.cache, "inputs", self.sha)
        os.makedirs(os.path.dirname(path), exist_ok=True)
        with open(path, "wb") as f:
            f.write(data)

    def says(self, name=DG):
        return subprocess.run([ota_conf.tool(name)], capture_output=True, text=True).stdout.strip()

    def refused(self, *words, name=DG):
        with self.assertRaises(ota_conf.OtaError) as e:
            ota_conf.tool(name)
        for w in words:
            self.assertIn(w, str(e.exception))

    def test_order(self):
        self.refused("$DELTA_GENERATOR", "fetchInputs -Pinputs=ota-tools")
        self.store(self.tar)
        self.assertEqual(self.says(), "the input")
        self.assertEqual(self.says("ota_extractor"), "the input")
        script(os.path.join(self.t, "bin", DG), "PATH")
        self.assertEqual(self.says(), "PATH")
        with mock.patch.dict(os.environ, {"DELTA_GENERATOR": script(os.path.join(self.t, "given"), "given")}):
            self.assertEqual(self.says(), "given")
        self.refused("dump.of.nobody not found ($DUMP_OF_NOBODY, PATH)", name="dump.of.nobody")

    def test_only_the_input_is_unpacked(self):
        self.store(self.tar + b"\0")
        self.refused("is not the input ota-tools of inputs.lock")
        self.assertFalse(os.path.exists(os.path.join(self.cache, "ota-tools")))
        self.store(self.tar)
        first = ota_conf.tool(DG)
        os.remove(os.path.join(self.cache, "inputs", self.sha))   # it is unpacked once
        self.assertEqual(ota_conf.tool(DG), first)
        os.remove(first)
        self.refused("Delete this directory")

    def test_two_at_once(self):
        self.store(self.tar)
        code = "import sys; sys.path.insert(0, sys.argv[1]); import ota_tools; print(ota_tools.program(sys.argv[2], 'delta_generator'))"
        all_ = [subprocess.Popen([sys.executable, "-B", "-c", code, os.path.join(G, "release", "ota"), self.t], stdout=subprocess.PIPE, text=True) for _ in range(6)]
        self.assertEqual(len({p.communicate()[0] for p in all_}), 1)
        self.assertEqual([p.returncode for p in all_], [0] * 6)
        self.assertEqual(os.listdir(os.path.join(self.cache, "ota-tools")), [self.sha])

    def test_no_release_without_them(self):
        code = next(m for m, r in naming.wave().items() if r["way"] == "ota")
        version = naming.wave()[code]["next"]
        facts = model.facts(code, version)
        out = os.path.join(self.t, "out")
        os.makedirs(out)
        for n in ("payload.sig", "metadata.sig", "ota.json", "image", "changelog.json", facts["FULL"]):
            with open(os.path.join(out, n), "w") as f:
                f.write("x")
        env = dict(self.env, PATH="/usr/bin:/bin:" + os.path.dirname(sys.executable))
        release = os.path.join(G, "tools", "release")
        r = subprocess.run(["bash", os.path.join(release, "ota.sh"), "finish", code, version, os.path.join(out, "image"), out, os.path.join(out, "changelog.json")],
                           capture_output=True, text=True, env=env)
        self.assertEqual((r.returncode, r.stdout.strip()), (1, "FINISH_RED: the programs that prove the package"), r.stderr)
        self.assertIn("fetchInputs -Pinputs=ota-tools", r.stderr)
        self.assertFalse(os.path.exists(os.path.join(out, "finish.log")))
        r = subprocess.run(["bash", os.path.join(release, "verify.sh"), code, version, out], capture_output=True, text=True, env=env)
        self.assertEqual(r.returncode, 1)
        self.assertIn("FAIL payload signature: nothing here can read it", r.stdout)


if __name__ == "__main__":
    unittest.main()
