#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""stage_test.py: how far each stage of a release lets the queue go, what it says about that, and what it answers to the workflow. The queue and the lists have
tests of their own and are played here: python3 tools/release/test/stage_test.py"""
import contextlib
import io
import os
import sys
import tempfile
import unittest
from unittest import mock

H = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.dirname(H))
import signature  # noqa: E402
import stage  # noqa: E402
import wave  # noqa: E402

COMMIT = "0" * 40
ROWS = {m: {"model": m, "next": v, "decision": "yes"} for m, v in (("g0111", "1.0.10-beta5"), ("g0109", "1.0.10-beta2"))}


class Stage(unittest.TestCase):
    def setUp(self):
        t = tempfile.TemporaryDirectory()
        self.addCleanup(t.cleanup)
        self.t, self.calls, self.why = t.name, [], {}
        os.makedirs(t.name + "/word/images")
        self.models("g0111\t1.0.10-beta5\ng0109\t1.0.10-beta2\n")

        def walk(rows, models, work, images=None, handover=None, publish=False, until=None, free=0):
            self.calls.append((models, os.path.relpath(work, self.t), os.path.relpath(images, self.t), handover, publish, until))
            return {m: self.why.get(m, (None, None)) for m in models}
        for p in (mock.patch.object(stage.wave, "walk", walk), mock.patch.object(stage.wave, "go", lambda rows, work, *word: self.calls.append(word)),
                  mock.patch.object(stage.naming, "wave", lambda: ROWS), mock.patch.dict(os.environ, {"GH_TOKEN": "t"})):
            p.start()
            self.addCleanup(p.stop)

    def models(self, text):
        with open(self.t + "/word/models.tsv", "w") as f:
            f.write(text)

    def run_it(self, name):
        self.calls.clear()
        out = io.StringIO()
        with contextlib.redirect_stdout(out):
            code = stage.main([name, self.t, "word", "handover", COMMIT, self.t + "/report"])
        with open(self.t + "/report") as f:
            return code, f.read().splitlines(), out.getvalue()

    def test_how_far_each_one_goes(self):
        both = ["g0111", "g0109"]
        self.assertEqual(self.run_it("take")[:2], (0, ["* g0111 1.0.10-beta5: done", "* g0109 1.0.10-beta2: done"]))
        self.assertEqual(self.calls, [(both, "word/work", "word/images", "handover", False, "dry")])     # nothing goes out
        self.assertEqual(self.run_it("release")[0], 0)
        self.assertEqual(self.calls, [("g0111", "x50-1.0.10-beta5", COMMIT), ("g0109", stage.naming.tag("g0109", "1.0.10-beta2"), COMMIT), (both, "word/work", "word/images", "handover", True, "release")])
        self.assertTrue(os.path.isdir(self.t + "/word/images"))
        self.assertEqual(self.run_it("ota")[0], 0)
        self.assertEqual(self.calls, [(both, "word/work", "word/images", "handover", True, "clean")])
        self.assertFalse(os.path.exists(self.t + "/word/images"))

    def test_a_signature_that_is_missing_and_a_real_stop(self):
        self.why = {"g0111": ("digests", wave.Unsigned("the signature: /srv/neutral/handover/x"))}
        code, report, said = self.run_it("take")
        self.assertEqual((code, report), (3, ["* g0111 1.0.10-beta5: waits for the signature (digests)", "* g0109 1.0.10-beta2: done"]))
        self.assertIn("/srv/neutral/handover/x", said)     # in the log alone
        for other in (wave.Stop("all is lost in /srv/neutral"), wave.Wait("room on the disk"), OSError("x")):
            self.why["g0109"] = ("kit", other)
            self.assertEqual(self.run_it("take")[:2], (1, ["* g0111 1.0.10-beta5: waits for the signature (digests)", "* g0109 1.0.10-beta2: stopped at kit, the reason is in the log"]))
        self.run_it("ota")
        self.assertTrue(os.path.isdir(self.t + "/word/images"))

    def test_an_image_that_the_table_does_not_give_out(self):
        for text, reason in (("g0111\t1.0.10-beta4\n", "is 1.0.10-beta4, and wave.tsv gives out 1.0.10-beta5"), ("g0100\t1.0.10-beta5\n", "gives out nothing")):
            self.models(text)
            code, report, said = self.run_it("release")
            self.assertEqual((code, report, self.calls), (1, ["* release stopped, the reason is in the log"], []))
            self.assertIn(reason, said)

    def test_nothing_goes_out_without_the_token(self):
        with mock.patch.dict(os.environ, {"GH_TOKEN": ""}):
            for name in ("release", "ota", "live-catalogue"):
                code, _, said = self.run_it(name)
                self.assertEqual((code, self.calls, "GH_TOKEN is not set" in said), (1, [], True))
            self.assertEqual(self.run_it("take")[0], 0)

    def test_the_lists(self):
        asked = []

        def lists(answer):
            def run(folder, handover, cache, hub, really):
                asked.append((os.path.relpath(folder, self.t), handover, hub.repo, really))
                if isinstance(answer, Exception):
                    raise answer
                return answer
            return mock.patch.object(stage.catalogue, "run", run)
        for answer, code, line in ((True, 0, "are out"), (False, 0, "are right already"), (signature.Waits("/srv/neutral/x"), 3, "wait for their signature")):
            with lists(answer):
                got = self.run_it("live-catalogue")
                self.assertEqual((got[0], got[1]), (code, ["* the lists of Lumen OS Live " + line]))
        with lists(signature.Refused("somebody has changed catalog.json")):
            self.assertEqual(self.run_it("live-catalogue")[0], 1)
        self.assertEqual(set(asked), {("catalogue", "handover", "Project-Lumen-OS/lumen-installer", True)})

    def test_no_such_stage(self):
        with contextlib.redirect_stderr(io.StringIO()):
            self.assertEqual(stage.main(["sign", self.t, "word", "handover", COMMIT, self.t + "/report"]), 2)


if __name__ == "__main__":
    unittest.main()
