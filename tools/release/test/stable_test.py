#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""stable_test.py: stable.py against a GitHub that is a dictionary, and a signature that is a word: what it asks before a release becomes a stable, in which
order it changes what, and that a stopped run goes on: python3 tools/release/test/stable_test.py"""
import contextlib
import io
import json
import os
import sys
import tempfile
import unittest
from unittest import mock

H = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.dirname(H))
import github  # noqa: E402
import model  # noqa: E402
import signature  # noqa: E402
import stable  # noqa: E402

V = "1.0.10-beta5"


class Hub:
    """files is {(tag, name): bytes}. Every change is written down in order"""
    repo, base = model.REPO, "https://github.com/x/"

    def __init__(self, files, releases, latest):
        self.files, self.releases, self.marked, self.done, self.red = files, releases, latest, [], None

    def release(self, tag):
        r = self.releases.get(tag)
        return r and dict(r)

    def latest(self):
        return {"tag_name": self.marked, "assets": [{"name": n} for t, n in self.files if t == self.marked]}

    def file(self, tag, name):
        return self.files.get((tag, name))

    def make_normal(self, release):
        self.done.append("normal " + release["tag_name"])
        self.releases[release["tag_name"]]["prerelease"] = False

    def put(self, tag, file, new=False):
        self.done.append("%s/%s" % (tag, os.path.basename(file)))
        if self.red == self.done[-1]:
            raise github.Failed("the line is gone")
        with open(file, "rb") as f:
            self.files[tag, os.path.basename(file)] = f.read()

    def comes_back(self, tag, name, data):
        assert self.files[tag, name] == data


def manifest(facts, channel, version=V, **more):
    return json.dumps(dict({"schema": 1, "device": facts["WIRE"], "channel": channel, "version": version, "version_code": stable.ota_conf.version_code(version),
                            "packages": [{"type": "full"}], "changelog": {"ru": "Новое"}}, **more), indent=2, ensure_ascii=False).encode() + b"\n"


class Stable(unittest.TestCase):
    def setUp(self):
        t = tempfile.TemporaryDirectory()
        self.addCleanup(t.cleanup)
        self.t, self.answered = t.name, True

        def put_all(base, repo, tag, files, initial):
            for f in files:
                name = os.path.basename(f)
                with open(f, "rb") as x:
                    if initial[name] != x.read():
                        self.hub.put(tag, f)

        def sign(kind, name, version, cert, source, names, place, refuse=None):
            self.assertEqual((kind, version, cert), ("stable", self.version, self.facts["CERT"]))
            if not self.answered:
                raise signature.Waits(place)
            for n in names:
                with open(os.path.join(source, n + ".sig"), "wb") as f:
                    f.write(b"right")

        def verifies(file, sig, cert, digest=False):
            with open(sig, "rb") as f:
                return f.read() == b"right" and cert == self.facts["CERT"]
        for p in (mock.patch.object(signature, "sign", sign), mock.patch.object(signature, "verifies", verifies), mock.patch.object(stable.channel_guard, "put_all", put_all),
                  mock.patch.object(stable, "is_open", lambda facts: None)):
            p.start()
            self.addCleanup(p.stop)
        self.model("g0111")

    def model(self, code, version=V, latest="z9x-1.0.10"):
        self.version, self.facts = version, model.facts(code, version)
        self.tag, self.channel = self.facts["TAG"], self.facts.get("MANIFEST_TAG")
        files = {}
        if self.channel:
            self.beta = "update-%s.json" % [c.split(":")[0] for c in self.facts["CHANNEL_LIST"].split() if c.endswith(":updater")][0]
            self.stable = "update-%s.json" % self.facts["STABLE_CHANNEL"]
            files = {(self.channel, self.beta): manifest(self.facts, self.beta[7:-5], version), (self.channel, self.beta + ".sig"): b"right",
                     (self.channel, self.stable): manifest(self.facts, self.stable[7:-5], "1.0.9"), (self.channel, self.stable + ".sig"): b"old"}
        self.hub = Hub(files, {self.tag: {"id": 7, "tag_name": self.tag, "draft": False, "prerelease": True}}, latest)

    def run_it(self, really=True):
        said = []
        stable.run(self.facts, self.version, self.t, "handover", self.hub, really, said.append)
        return said

    def stopped(self, reason, really=True):
        with self.assertRaisesRegex((signature.Refused, github.Failed), reason):
            self.run_it(really)
        self.assertEqual(self.hub.done, [])

    def test_a_dry_run_changes_nothing(self):
        said = self.run_it(really=False)
        self.assertEqual(self.hub.done, [])
        self.assertIn("would make x50-1.0.10-beta5 a normal release", said)
        self.assertIn("would put update-x50-nogms.json on x50", said)

    def test_the_way_of_a_stable(self):
        beta = json.loads(self.hub.files["x50", self.beta])
        before = self.hub.files["x50", self.stable]
        self.run_it()
        self.assertEqual(self.hub.done, ["normal x50-1.0.10-beta5", "x50/update-x50-nogms.json", "x50/update-x50-nogms.json.sig"])
        self.assertEqual(json.loads(self.hub.files["x50", self.stable]), dict(beta, channel="x50-nogms"))
        with open(os.path.join(self.t, "live_before", self.stable), "rb") as f:
            self.assertEqual(f.read(), before)
        # once more: nothing is left to do, and the file of before is still the one of before
        self.hub.done.clear()
        self.run_it()
        self.assertEqual(self.hub.done, [])
        with open(os.path.join(self.t, "live_before", self.stable), "rb") as f:
            self.assertEqual(f.read(), before)

    def test_it_goes_on_where_it_stopped(self):
        self.hub.red = "x50/update-x50-nogms.json.sig"
        with self.assertRaises(github.Failed):
            self.run_it()
        self.hub.red = None
        self.hub.done.clear()
        self.run_it()
        self.assertEqual(self.hub.done, ["x50/update-x50-nogms.json.sig"])

    def test_without_the_signature_nothing_changes(self):
        self.answered = False
        with self.assertRaises(signature.Waits):
            self.run_it()
        self.assertEqual(self.hub.done, [])

    def test_the_old_images_that_read_the_latest(self):
        """a release marked Latest with a file of this name gets the same bytes. One without is left alone, whatever model it is of"""
        self.model("g0082", latest="z9x-1.0.10")
        for n in (self.stable, self.stable + ".sig"):
            self.hub.files["z9x-1.0.10", n] = b"old"
        self.run_it()
        self.assertEqual(self.hub.done[-2:], ["z9x-1.0.10/update-public-nogms.json", "z9x-1.0.10/update-public-nogms.json.sig"])
        self.assertEqual(self.hub.files["z9x-1.0.10", self.stable], self.hub.files["z9x", self.stable])

    def test_the_first_stable_of_a_model(self):
        for n in (self.stable, self.stable + ".sig"):
            del self.hub.files["x50", n]
        self.run_it()
        self.assertEqual(len(self.hub.done), 3)
        self.assertFalse(os.path.exists(os.path.join(self.t, "live_before")))

    def test_a_model_without_updates(self):
        self.model("g0109", latest="z9x-1.0.10")
        self.run_it()
        self.assertEqual(self.hub.done, ["normal " + self.tag])

    def test_what_stops_it(self):
        def beta(**more):
            return lambda: self.hub.files.update({("x50", self.beta): manifest(self.facts, self.beta[7:-5], **more)})
        for reason, damage in (("is not out", lambda: self.hub.releases.clear()),
                               ("is not out", lambda: self.hub.releases[self.tag].update(draft=True)),
                               ("is not out with its signature", lambda: self.hub.files.pop(("x50", self.beta + ".sig"))),
                               ("has no signature of g0111", lambda: self.hub.files.update({("x50", self.beta + ".sig"): b"wrong"})),
                               ("the beta channel offers 1.0.10-beta6, not", beta(version="1.0.10-beta6")),
                               ("is one of x50max", beta(device="x50max")),
                               ("version_code 1001005 is below the live 1001006", lambda: self.hub.files.update({("x50", self.stable): manifest(self.facts, "x50-nogms", "1.0.10-beta6")})),
                               ("differs from the live", lambda: self.hub.files.update({("x50", self.stable): manifest(self.facts, "x50-nogms", "1.0.9", trial_only=True)}))):
            with self.subTest(reason):
                self.model("g0111")
                damage()
                self.stopped(reason)

    def test_a_closed_channel(self):
        mock.patch.stopall()
        with mock.patch.object(stable.ota_conf, "results", lambda dev: {}):
            with self.assertRaisesRegex(signature.Refused, "it stays closed"):
                stable.is_open(self.facts)

    def test_the_program(self):
        for words, code, reason in ((["g0111", V, self.t, self.t, "--really", "x50-1.0.10-beta6"], 1, "--really x50-1.0.10-beta6, this is x50-1.0.10-beta5"),
                                    (["g0111", V, self.t, self.t, "--really", "x50-1.0.10-beta5"], 1, "GH_TOKEN is not set")):
            out = io.StringIO()
            with contextlib.redirect_stdout(out), mock.patch.dict(os.environ, {"GH_TOKEN": ""}):
                self.assertEqual(stable.main(words), code)
            self.assertIn("STABLE_STOPPED: " + reason, out.getvalue())
        with contextlib.redirect_stdout(io.StringIO()) as out, mock.patch.object(github, "GitHub", lambda repo: self.hub):
            self.assertEqual(stable.main(["g0111", V, self.t, self.t]), 0)
            self.answered = False
            self.assertEqual(stable.main(["g0111", V, self.t, self.t]), 3)
        self.assertIn("STABLE_DRY_RUN_OK x50-1.0.10-beta5", out.getvalue())


if __name__ == "__main__":
    unittest.main()
