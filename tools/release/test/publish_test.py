#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""publish_test.py: publish.sh against a GitHub that is a folder, with its neighbours played: what goes up in which half and in which order, and what a second run leaves
alone. The neighbours have tests of their own: python3 tools/release/test/publish_test.py"""
import json
import os
import shutil
import subprocess
import tempfile
import unittest

H = os.path.dirname(os.path.abspath(__file__))
SHA = "0123456789abcdef0123456789abcdef01234567"
FACTS = {"KIND": "ota", "REPO": "a/b", "TAG": "one-1", "TITLE": "One", "ASSETS": "SHA256SUMS image", "MANIFEST_TAG": "one", "CHANNELS": "update-one-test.json update-one-test.json.sig", "STABLE_CHANNEL": "one-nogms"}
# every program writes a line into $HUB/log
PLAYED = {
    "model.py": "import os\nfor k, v in %r.items(): print('%%s=\"%%s\"' %% (k, os.environ.get('F_' + k, v)))\n" % FACTS,
    "store_gate.py": "import os, sys\nsys.exit('red') if os.environ.get('F_GATE') == 'store' else print('STORE_GATE_OK')\n",
    "source_gate.sh": '[ "${F_GATE:-}" != source ] || exit 1; cp "$1/BUILD_INFO.txt" "$1/BUILD_INFO.public.txt"; echo "SOURCE_GATE_OK %s"\n' % SHA,
    "verify.sh": 'case $3 in */kit) ;; *) echo "verify $(ls "$3" | tr "\\n" " ")with $(basename "$(dirname "${4:-$3/channel}")")/channel" >> "$HUB/log" ;; esac; [ ! -e "$HUB/red" ] && echo VERIFY_OK\n',
    "channel_guard.py": '''import os, shutil, sys
a, hub = sys.argv[1:], os.environ["HUB"]
if os.environ.get("F_GATE") == "channel": sys.exit("red")
files, live = [x for x in a if "/channel/" in x], os.path.join(hub, "assets", "one")
if "--save-live" in a:
    d = a[a.index("--save-live") + 1]; os.makedirs(d)
    for f in files:
        p = os.path.join(live, os.path.basename(f))
        if os.path.exists(p): shutil.copyfile(p, os.path.join(d, os.path.basename(f)))
if "--put" in a:
    os.makedirs(live, exist_ok=True)
    for f in files: shutil.copyfile(f, os.path.join(live, os.path.basename(f)))
    open(hub + "/log", "a").write("channel\\n")
'''}
GH = '''#!/usr/bin/env python3
import json, os, shutil, sys
a, hub = sys.argv[1:], os.environ["HUB"]
def log(x): open(hub + "/log", "a").write(x + "\\n")
if a[0] == "release":
    d = os.path.join(hub, "assets", a[2]); os.makedirs(d, exist_ok=True); shutil.copyfile(a[3], os.path.join(d, os.path.basename(a[3]))); log("upload " + os.path.basename(a[3]))
elif "-X" in a:
    want = [x for x in a if "=" in x and not x.startswith("body=")]
    log("create " + " ".join(sorted(want))); open(hub + "/release", "w").write("x"); print("{}")
else:
    p = a[1].split("repos/a/b/")[1]
    if p == "releases/latest": print(json.dumps({"tag_name": "z"}))
    elif p.startswith("git/ref/tags/"): print(json.dumps({"object": {"sha": open(hub + "/sha").read()}}))
    elif not os.path.exists(hub + "/release"): sys.exit(1)
    else:
        d = os.path.join(hub, "assets", "one-1")
        print(json.dumps({"prerelease": True, "draft": False, "assets": [{"name": n, "state": "uploaded", "size": os.path.getsize(os.path.join(d, n))} for n in (os.listdir(d) if os.path.isdir(d) else [])]}))
'''
CURL = '''#!/usr/bin/env python3
import os, shutil, sys
a, hub = sys.argv[1:], os.environ["HUB"]
url = [x for x in a if x.startswith("https://")][0].split("?")[0]
if url.endswith("releases/latest"): print('{"tag_name": "z"}'); sys.exit()
if "api.github.com" in url: sys.exit(22)
p = os.path.join(hub, "assets", *url.split("/releases/download/")[1].split("/"))
if not os.path.exists(p): sys.exit(22)
shutil.copyfile(p, a[a.index("-o") + 1])
'''


def write(path, data):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w") as f:
        f.write(data)
    return path


class Publish(unittest.TestCase):
    def setUp(self):
        t = tempfile.TemporaryDirectory()
        self.addCleanup(t.cleanup)
        self.t, self.hub, self.kit = t.name, os.path.join(t.name, "hub"), os.path.join(t.name, "kit")
        shutil.copyfile(os.path.join(os.path.dirname(H), "publish.sh"), write(self.t + "/tools/publish.sh", ""))
        for n, text in PLAYED.items():
            write(self.t + "/tools/" + n, text)
        for n, text in (("gh", GH), ("curl", CURL), ("sleep", "#!/bin/sh\n")):
            os.chmod(write(self.t + "/bin/" + n, text), 0o755)
        write(self.hub + "/sha", SHA)
        write(self.hub + "/assets/one/update-one-test.json", "before")
        for n in ("SHA256SUMS", "image", "notes.md", "BUILD_INFO.txt", "channel/update-one-test.json", "channel/update-one-test.json.sig"):
            write(os.path.join(self.kit, n), "new " + n)

    def publish(self, *words, token="t", **facts):
        open(self.hub + "/log", "w").close()
        env = dict(os.environ, HUB=self.hub, GH_TOKEN=token, PATH=self.t + "/bin:" + os.environ["PATH"], **{"F_" + k: v for k, v in facts.items()})
        r = subprocess.run(["bash", self.t + "/tools/publish.sh", "one", "1", self.kit, *words], capture_output=True, text=True, env=env)
        with open(self.hub + "/log") as f:
            return r.returncode, r.stdout + r.stderr, f.read().splitlines()

    CREATE = "create draft=false make_latest=false name=One prerelease=true tag_name=one-1 target_commitish=" + SHA
    UP = ["upload BUILD_INFO.txt", "upload SHA256SUMS", "upload image"]

    def before(self):
        with open(self.kit + "/live_before/update-one-test.json") as f:
            return f.read()

    def test_the_whole(self):
        rc, said, log = self.publish()
        self.assertEqual((rc, log), (0, [self.CREATE] + self.UP + ["channel", "verify SHA256SUMS channel image with dl_real/channel"]), said)
        self.assertTrue(said.rstrip().endswith("VERIFY_GREEN"))
        self.assertEqual(self.before(), "before")

    def test_one_half_after_the_other(self):
        rc, said, log = self.publish("--only", "channel")
        self.assertEqual((rc, log), (1, []))
        self.assertIn("one-1 is not out yet", said)
        rc, said, log = self.publish("--only", "release")
        self.assertEqual((rc, log), (0, [self.CREATE] + self.UP + ["verify SHA256SUMS channel image with kit/channel"]), said)
        self.assertIn("VERIFY_GREEN", said)
        with open(self.hub + "/assets/one/update-one-test.json") as f:
            self.assertEqual(f.read(), "before")
        rc, said, log = self.publish("--only", "channel")
        self.assertEqual((rc, log), (0, ["channel", "verify SHA256SUMS channel image with dl_real/channel"]), said)
        # a run after that one finds its own file there, and the one of before stays what withdraw.sh gets
        self.publish("--only", "channel")
        self.assertEqual(self.before(), "before")
        self.assertFalse(os.path.exists(self.kit + "/live_now"))

    def test_no_channel_before_every_file_came_back(self):
        self.publish("--only", "release")
        write(self.hub + "/assets/one-1/image", "damaged on the way")
        rc, said, log = self.publish("--only", "channel")
        self.assertEqual((rc, log), (1, []))
        self.assertIn("download back image differs", said)
        os.remove(self.hub + "/assets/one-1/image")
        self.assertIn("download one-1/image", self.publish("--only", "channel")[1])

    def test_what_stops_it(self):
        self.assertIn("GH_TOKEN is not set", self.publish("--only", "release", token="")[1])
        self.assertEqual(self.publish("--only", "everything")[0], 2)
        self.assertIn("no update channel in this release", self.publish("--only", "channel", KIND="trial")[1])
        self.assertIn("hold the stable channel", self.publish("--only", "release", STABLE_CHANNEL="one-test")[1])
        for gate, reason in (("source", "source gate"), ("store", "store_gate: Lumen Store does not serve"), ("channel", "channel_guard refuses")):
            rc, said, log = self.publish(GATE=gate)
            self.assertEqual((rc, log), (1, []), gate)     # each of them before anything goes up
            self.assertIn(reason, said)
        write(self.hub + "/red", "")
        self.assertIn("verify.sh on the kit", self.publish("--dry-run")[1])
        os.remove(self.hub + "/red")
        write(self.hub + "/sha", "f" * 40)
        self.assertIn("not on the source commit", self.publish("--only", "release")[1])
        self.assertFalse(os.path.exists(self.hub + "/assets/one-1"))

    def test_a_release_of_live_alone(self):
        rc, said, log = self.publish("--only", "release", KIND="trial")
        self.assertEqual((rc, log[-1]), (0, "verify SHA256SUMS channel image with dl_real/channel"), said)
        self.assertNotIn("the channel follows", said)

    def test_a_dry_run(self):
        rc, said, log = self.publish("--dry-run", token="")
        self.assertEqual((rc, log), (0, []), said)
        self.assertIn("PUBLISH_DRY_RUN_OK one-1", said)


if __name__ == "__main__":
    unittest.main()
