#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""withdraw_test.py: withdraw.sh against a GitHub that is a folder (curl and gh are played here), in a scratch tree whose X50 has the
certificate of a key that is made for this test: python3 tools/release/test/withdraw_test.py"""
import json
import os
import shutil
import subprocess
import sys
import tempfile
import unittest

H = os.path.dirname(os.path.abspath(__file__))
R = os.path.dirname(H)
G = os.path.dirname(os.path.dirname(R))
sys.path.insert(0, R)
import model  # noqa: E402

V = "9.0.0-beta3"
F = model.facts("g0111", V)
FILES = [c for c in F["CHANNELS"].split() if c.endswith(".json")]
# both programs see the folder HUB: releases.json, latest.json and assets/<tag>/<file>
CURL = '''#!/usr/bin/env python3
import os, shutil, sys
a, hub = sys.argv[1:], os.environ["HUB"]
url = [x for x in a if x.startswith("https://")][0].split("?")[0]
out = a[a.index("-o") + 1] if "-o" in a else None
src = os.path.join(hub, "latest.json" if url.endswith("/releases/latest") else "releases.json") if "api.github.com" in url \\
    else os.path.join(hub, "assets", *url.split("/releases/download/")[1].split("/"))
if "--fail" in a or "-sfL" in a:
    sys.stdout.write(open(src).read())
elif os.path.exists(src):
    shutil.copyfile(src, out)
    print("200", end="")
else:
    open(out, "w").close()
    print("404", end="")
'''
GH = '''#!/usr/bin/env python3
import json, os, shutil, sys
a, hub = sys.argv[1:], os.environ["HUB"]
open(os.path.join(hub, "gh.log"), "a").write(" ".join(os.path.basename(x) for x in a) + "\\n")
if os.environ.get("GH_RED", "none") in " ".join(a):
    sys.exit(1)
if a[:2] == ["release", "upload"]:
    for f in a[3:a.index("--repo")]:
        shutil.copyfile(f, os.path.join(hub, "assets", a[2], os.path.basename(f)))
elif a[:2] == ["release", "delete-asset"]:
    os.remove(os.path.join(hub, "assets", a[2], a[3]))
elif a[:3] == ["api", "-X", "PATCH"]:
    rs = json.load(open(hub + "/releases.json"))
    r = [x for x in rs if str(x["id"]) == a[3].rsplit("/", 1)[1]][0]
    r["draft"] = True
    json.dump(rs, open(hub + "/releases.json", "w"))
    print(json.dumps(r))
else:
    print(open(os.path.join(hub, "latest.json" if a[1].endswith("/latest") else "releases.json")).read())
'''


def sh(*argv, **kw):
    return subprocess.run(argv, check=True, capture_output=True, **kw)


class Withdraw(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.tmp = tempfile.TemporaryDirectory()
        t = cls.t = cls.tmp.name
        cls.key = t + "/key.pem"
        sh("openssl", "req", "-x509", "-newkey", "rsa:2048", "-nodes", "-keyout", cls.key, "-out", t + "/cert.pem", "-subj", "/CN=a test", "-days", "2")
        # the tree, entry by entry, but for the certificate of the model
        own = os.path.join(t, "tree", os.path.relpath(F["CERT"], G))
        os.makedirs(os.path.dirname(own))
        shutil.copyfile(t + "/cert.pem", own)
        here, there = G, os.path.join(t, "tree")
        for part in os.path.relpath(F["CERT"], G).split("/"):
            for n in os.listdir(here):
                if n != part and not n.startswith("."):
                    os.symlink(os.path.join(here, n), os.path.join(there, n))
            here, there = os.path.join(here, part), os.path.join(there, part)
        os.makedirs(t + "/bin")
        for n, text in (("curl", CURL), ("gh", GH)):
            with open(os.path.join(t, "bin", n), "w") as f:
                f.write(text)
            os.chmod(os.path.join(t, "bin", n), 0o755)

    @classmethod
    def tearDownClass(cls):
        cls.tmp.cleanup()

    def setUp(self):
        self.hub, self.before = tempfile.mkdtemp(dir=self.t), tempfile.mkdtemp(dir=self.t)
        self.old = os.path.join(self.hub, "assets", F["MANIFEST_TAG"])
        os.makedirs(self.old)
        self.release(F["TAG"], 7)
        with open(self.hub + "/latest.json", "w") as f:
            json.dump({"tag_name": "z9x-1.0.10"}, f)
        for f in FILES:
            self.channel(self.before, f, "9.0.0-beta2", 9000002)
            self.channel(self.old, f, V, 9000003)

    def release(self, tag, number, assets=(), **more):
        p = self.hub + "/releases.json"
        rs = json.load(open(p)) if os.path.exists(p) else []
        rs.append(dict({"tag_name": tag, "id": number, "draft": False, "prerelease": True, "assets": [{"name": n} for n in assets]}, **more))
        with open(p, "w") as f:
            json.dump(rs, f)

    def channel(self, folder, name, version, code, device="x50"):
        p = os.path.join(folder, name)
        with open(p, "w") as f:
            json.dump({"device": device, "channel": name[len("update-"):-len(".json")], "version": version, "version_code": code}, f)
        sh("openssl", "dgst", "-sha256", "-sign", self.key, "-out", p + ".sig", p)

    def run_it(self, *more, before=None, codename="g0111", version=V, **env):
        r = subprocess.run(["bash", self.t + "/tree/tools/release/withdraw.sh", codename, version, before or self.before, *more], capture_output=True, text=True,
                           env=dict(os.environ, PATH=self.t + "/bin:" + os.environ["PATH"], HUB=self.hub, WITHDRAW_TRIES="2", WITHDRAW_PAUSE="0", **env))
        return r.returncode, r.stdout + r.stderr

    def really(self, *more, **kw):
        return self.run_it(*more, "--really", F["TAG"], GH_TOKEN="t", **kw)

    def log(self):
        p = self.hub + "/gh.log"
        return [x for x in open(p).read().splitlines() if not x.startswith("api releases") and not x.startswith("api latest")] if os.path.exists(p) else []

    def live(self, f):
        return json.load(open(os.path.join(self.old, f)))["version"] if os.path.exists(os.path.join(self.old, f)) else None

    def draft(self):
        return [r["draft"] for r in json.load(open(self.hub + "/releases.json")) if r["tag_name"] == F["TAG"]][0]

    def test_a_dry_run_changes_nothing(self):
        rc, said = self.run_it()
        self.assertEqual(rc, 0, said)
        for word in ("would put %s of 9.0.0-beta2 back on x50" % FILES[0], "would turn %s into a draft" % F["TAG"], "WITHDRAW_DRY_RUN_OK"):
            self.assertIn(word, said)
        self.assertEqual((self.log(), self.live(FILES[0]), self.draft()), ([], V, False))

    def test_for_real_the_channel_goes_first(self):
        rc, said = self.really()
        self.assertEqual(rc, 0, said)
        self.assertIn("WITHDRAWN " + F["TAG"], said)
        self.assertEqual([self.live(f) for f in FILES], ["9.0.0-beta2"] * len(FILES))
        self.assertTrue(self.draft())
        self.assertTrue(self.log()[-1].startswith("api -X PATCH") and all(x.startswith("release upload x50 update-") for x in self.log()[:-1]))
        count = len(self.log())
        rc, said = self.really()
        self.assertEqual((rc, len(self.log())), (0, count), said)   # a second run finds nothing to do

    def test_a_stopped_run_goes_on(self):
        rc, said = self.really(GH_RED="PATCH")
        self.assertEqual((rc, self.draft()), (1, False), said)
        self.assertIn("still public, run it again", said)
        os.remove(os.path.join(self.old, FILES[0]))   # an upload that broke off between removing and writing
        rc, said = self.really()
        self.assertEqual((rc, self.draft(), self.live(FILES[0])), (0, True, "9.0.0-beta2"), said)

    def test_the_first_beta_with_updates(self):
        rc, said = self.really(before="-")
        self.assertEqual(rc, 1)
        self.assertIn("(--first)", said)
        self.assertIn("so this was not the first", self.really("--first")[1])   # the folder has a file
        rc, said = self.really("--first", before="-")
        self.assertEqual((rc, os.listdir(self.old), self.draft()), (0, [], True), said)
        self.setUp()
        self.release("x50-9.0.0-beta1", 5, ["lumen-os-x50-9.0.0-beta1-nogms-full-ota.zip"])
        self.assertIn("x50-9.0.0-beta1 had updates already", self.really("--first", before="-")[1])

    def test_lumen_os_live_alone_has_no_channel(self):
        self.release("mira4k-" + V, 8)
        rc, said = self.run_it("--really", "mira4k-" + V, codename="g0109", before="-", GH_TOKEN="t")
        self.assertEqual(rc, 0, said)
        self.assertEqual(len(self.log()), 1)

    def test_what_stops_it(self):
        def saved(**kw):
            return lambda: self.channel(self.before, FILES[0], **dict({"version": "9.0.0-beta2", "code": 9000002}, **kw))
        for word, fault in (("somebody has published since", lambda: self.channel(self.old, FILES[0], "9.0.0-beta4", 9000004)),
                            ("not an earlier one", saved(code=9000003)), ("not an earlier one", saved(device="x50max")),
                            ("has no signature of g0111", lambda: shutil.copyfile(self.before + "/" + FILES[1] + ".sig", self.before + "/" + FILES[0] + ".sig")),
                            ("a stable release", lambda: (os.remove(self.hub + "/releases.json"), self.release(F["TAG"], 7, prerelease=False))),
                            ("marked Latest", lambda: open(self.hub + "/latest.json", "w").write(json.dumps({"tag_name": F["TAG"]}))),
                            ("shows no release", lambda: (os.remove(self.hub + "/releases.json"), self.release("x50-9.0.0-beta2", 7)))):
            with self.subTest(word):
                self.setUp()
                fault()
                rc, said = self.really()
                self.assertEqual((rc, self.log()), (1, []), said)
                self.assertIn(word, said)
        self.setUp()
        self.assertIn("GH_TOKEN is not set", self.run_it("--really", F["TAG"], GH_TOKEN="")[1])
        self.assertIn("this is " + F["TAG"], self.run_it("--really", "x50-9.0.0-beta2", GH_TOKEN="t")[1])
        self.assertEqual(self.log(), [])


if __name__ == "__main__":
    unittest.main()
