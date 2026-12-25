#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""wave_test.py: the table of the next betas (wave.tsv) and the queue that makes them (wave.py). The programs behind the steps are
played here, so the test asks the queue alone: the order, the markers, who is waited for, and that nothing is published without
the go of exactly this build: python3 tools/release/test/wave_test.py"""
import contextlib
import hashlib
import io
import os
import sys
import tempfile
import unittest
from unittest import mock

H = os.path.dirname(os.path.abspath(__file__))
R = os.path.dirname(H)
sys.path.insert(0, R)
import naming  # noqa: E402
import signature  # noqa: E402
import wave  # noqa: E402

COMMIT = "0123456789abcdef0123456789abcdef01234567"
TABLE = "g0111\t1.0.10-beta4\t2026-12-19\t1.0.10-beta5\tota\t2\tyes\ng0114\t1.0.10-beta1\t2026-12-13\t1.0.10-beta2\tlive\t1\topen\n"
OTA, LIVE = "g0111", "g0114"


def write(path, data=""):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w") as f:
        f.write(data)


class Table(unittest.TestCase):
    def test_the_table_of_this_wave(self):
        rows = naming.wave()
        self.assertEqual(wave.table_problems(rows), [])
        # the Play 6 is installed by a computer, and the other two are on hold or no model of ours
        self.assertFalse({"g0058", "g0092", "g0147"} & set(rows))

    def test_what_the_check_finds(self):
        good = {"model": "g0111", "last": "1.0.10-beta4", "day": "2026-12-19", "next": "1.0.10-beta5", "way": "ota", "group": "1", "decision": "open"}
        self.assertEqual(wave.table_problems({"g0111": good}, ["x50-1.0.10-beta4", "x50-1.0.10-beta3", "x50max-1.0.10-beta9", "x50"]), [])
        for word, change in (("does not follow", {"next": "1.0.10-beta6"}), ("does not follow", {"next": "1.0.11-beta5"}), ("does not follow", {"next": "1.0.9-beta1"}), ("no beta from 1 to 49", {"next": "1.0.10-rc1"}),
                             ("no beta from 1 to 49", {"next": "1.0.10-beta99"}), ("does not follow", {"next": "1.0.11"}), ("does not follow", {"last": "1.0.10", "next": "1.0.10-beta5"}), ("does not follow", {"last": "1.0.10", "next": "1.0.10"}),
                             ("no beta from 1 to 49", {"last": "1.0.10-beta49", "next": "1.0.10-beta50"}), ("belong together", {"day": "-"}),
                             ("does not follow", {"last": "-", "day": "-"}), ("no number", {"group": "x"}), ("the newest release is", {"last": "1.0.10-beta5", "next": "1.0.10-beta6"})):
            with self.subTest(word=word, change=change):
                self.assertTrue(any(word in e for e in wave.table_problems({"g0111": dict(good, **change)}, ["x50-1.0.10-beta4"])))
        self.assertIn("takes no updates", wave.table_problems({"g0109": dict(good, model="g0109")})[0])
        self.assertIn("no model of the registry", wave.table_problems({"g9999": good})[0])

    def test_what_follows(self):
        for last, new in (("1.0.10-beta4", "1.0.10-beta5"), ("1.0.10-beta4", "1.0.10"), ("1.0.10-beta49", "1.0.11-beta1"), ("1.0.10", "1.0.11-beta1"), ("1.0.10", "1.1.0-beta1"), ("-", "1.0.10-beta1")):
            self.assertTrue(wave.follows(last, new), "%s %s" % (last, new))

    def test_candidates(self):
        rows = {"g0070": {"next": "1.0.10-beta2", "decision": "a decision"}}
        self.assertEqual(wave.candidates(rows, ["g0070"]), ["# devices/g0070/model.toml", "candidates = [", "    'v1.6.3 1.0.10-beta2 a decision',", "]"])


class Queue(unittest.TestCase):
    def setUp(self):
        t = tempfile.TemporaryDirectory()
        self.addCleanup(t.cleanup)
        self.t, self.work, self.images = t.name, os.path.join(t.name, "work"), os.path.join(t.name, "images")
        write(os.path.join(self.t, "wave.tsv"), TABLE)
        self.calls, self.red = [], None
        for m, stock in ((OTA, "v1.3.38"), (LIVE, "v1.2.27")):
            self.image(m, stock, m)
        self.answered, self.stable = False, []
        for p in (mock.patch.object(naming, "WAVE", os.path.join(self.t, "wave.tsv")), mock.patch.object(wave, "tool", self.tool), mock.patch.dict(os.environ, {"LUMEN_HANDOVER": ""}),
                  mock.patch.object(signature, "digests", lambda facts, version, folder, place: self.sign(folder, place, "payload.hash", "metadata.hash")),
                  mock.patch.object(signature, "sums", lambda facts, version, folder, place: self.sign(folder, place, "SHA256SUMS")),
                  mock.patch.object(wave.stable, "run", self.make_stable)):
            p.start()
            self.addCleanup(p.stop)

    def image(self, m, stock, data):
        write(os.path.join(self.images, m + "-" + stock, "system.img"), data)
        write(os.path.join(self.images, m + "-" + stock, "summary.tsv"), "image\t%s\t%d\n" % (hashlib.sha256(data.encode()).hexdigest(), len(data)))

    def sign(self, folder, place, *names):
        """the computer with the keys, which gives nothing before somebody has started it"""
        if not self.answered:
            raise signature.Waits(os.path.join(place, "a question"))
        for n in names:
            write(os.path.join(folder, signature.signature(n)), "signed " + n)

    def make_stable(self, facts, version, folder, place, hub, really, say):
        self.stable.append((facts["TAG"], version, folder, hub.repo, really))
        self.sign(folder, place)

    def tool(self, argv, log, env=None):
        """what each program leaves behind, and its last word"""
        name = os.path.basename(argv[2] if argv[1] == "-B" else argv[1])
        step = argv[2] if name == "ota.sh" else name
        code = argv[argv.index("--model") + 1] if "--model" in argv else argv[3 if step != "verify.sh" and step != "publish.sh" else 2]
        if name == "notes.py":
            code = argv[4]
            write(os.path.join(argv[5], "notes.md"))
        if step == "publish.sh":
            step = "dry" if "--dry-run" in argv else argv[argv.index("--only") + 1]
        self.calls.append("%s %s" % (code, step))
        if self.red == self.calls[-1]:
            return 1, "all is lost\n%s_RED: the reason\n" % step.upper()
        if step == "unsigned":
            for n in ("payload.unsigned.bin", "payload.hash", "metadata.hash"):
                write(os.path.join(argv[6], n), code + n)
        if step == "finish":
            self.assertTrue(os.path.isfile(os.path.join(argv[6], "payload.sig")))
            write(os.path.join(argv[6], "payload.bin"))
        if step == "kit":
            kit = argv[7]
            write(os.path.join(kit, "SHA256SUMS"), code)
            write(os.path.join(kit, "BUILD_INFO.txt"), "source_commit=%s\n" % COMMIT)
            write(os.path.join(kit, "big.zip"), "x" * (1 << 20))
            if code == OTA:
                for n in ("x50-beta", "x50-test"):
                    write(os.path.join(kit, "channel", "update-%s.json" % n), n)
        if step in ("verify.sh", "dry", "release", "channel"):
            self.assertTrue(os.path.isfile(os.path.join(argv[4], "SHA256SUMS.sig")))
        word = {"check_finished.py": "FINISHED_OK x", "notes.py": "NOTES_OK x", "verify.sh": "VERIFY_OK x", "dry": "12:00:00 PUBLISH_DRY_RUN_OK x",
                "release": "12:00:00 VERIFY_GREEN", "channel": "12:00:00 VERIFY_GREEN"}.get(step, step.upper() + "_OK x")
        return 0, word + "\n"

    def wave(self, *argv, env=None):
        out = io.StringIO()
        with contextlib.redirect_stdout(out), mock.patch.dict(os.environ, env or {}):
            try:
                rc = wave.main([argv[0], "--work", self.work, *argv[1:]])
            except SystemExit as e:
                return 9, str(e)
        return rc, out.getvalue()

    def run_all(self, *more, env=None):
        self.calls.clear()
        return self.wave("run", "--images", self.images, "--free-gib", "0", *more, env=env)

    def to_the_go(self):
        self.answered = True
        self.assertIn("at go for the go: wave.py go", self.run_all()[1])
        self.answered = False

    def test_the_way_of_both_kinds(self):
        rc, said = self.run_all()
        self.assertEqual(self.calls, ["g0114 check_finished.py", "g0114 notes.py", "g0114 kit", "g0111 check_finished.py", "g0111 notes.py", "g0111 unsigned"])
        self.assertIn("WAITS    g0114 at sums for the signature: %s/handover/a question" % self.work, said)
        self.assertIn("WAITS    g0111 at digests for the signature: ", said)
        self.assertEqual(rc, 0)
        self.assertEqual(self.run_all()[1].count("WAITS"), 2)
        self.assertEqual(self.calls, [])   # nothing is made twice
        self.answered = True
        self.run_all()
        self.assertEqual(self.calls, ["g0114 verify.sh", "g0114 dry", "g0111 finish", "g0111 kit", "g0111 verify.sh", "g0111 dry"])
        self.assertFalse(os.path.exists(os.path.join(self.work, OTA, "out", "payload.bin")))

    def test_no_further_than_asked(self):
        self.answered = True
        self.assertIn("WAVE_OK done=2 waits=0 stopped=0", self.run_all("--until", "digests")[1])     # a release of Live alone has no such step, and ends before it
        self.assertEqual(self.calls[-3:], ["g0111 check_finished.py", "g0111 notes.py", "g0111 unsigned"])
        self.assertNotIn("g0114 kit", self.calls)
        self.assertIn("WAVE_OK done=2", self.run_all("--until", "dry")[1])
        self.wave("go", OTA, "x50-1.0.10-beta5", COMMIT)
        self.run_all("--publish", "--until", "release", OTA, env={"GH_TOKEN": "t"})
        self.assertEqual(self.calls, ["g0111 release"])
        self.run_all("--publish", "--until", "channel", OTA, env={"GH_TOKEN": "t"})
        self.assertEqual(self.calls, ["g0111 channel"])

    def test_a_stable(self):
        write(os.path.join(self.t, "wave.tsv"), TABLE.replace("1.0.10-beta5", "1.0.10"))
        self.answered = True
        self.run_all(OTA)
        self.wave("go", OTA, "x50-1.0.10", COMMIT)
        self.answered = False
        said = self.run_all("--publish", OTA, env={"GH_TOKEN": "t"})[1]
        self.assertEqual(self.calls, ["g0111 release", "g0111 channel"])     # everybody who follows the beta gets it first
        self.assertIn("WAITS    g0111 at stable for the signature", said)
        self.answered = True
        self.assertIn("WAVE_OK done=1", self.run_all("--publish", OTA, env={"GH_TOKEN": "t"})[1])
        self.assertEqual(self.stable, [("x50-1.0.10", "1.0.10", os.path.join(self.work, OTA, "stable"), "Project-Lumen-OS/lumen-os", True)] * 2)

    def test_nothing_goes_out_without_the_go_of_this_build(self):
        token = {"GH_TOKEN": "t"}
        self.to_the_go()
        rc, said = self.run_all("--publish", env=token)
        self.assertEqual((self.calls, said.count("the go: wave.py go")), ([], 2))
        self.assertIn("the decision about g0114 is open", self.wave("go", LIVE, "rs30ultra-g0114-1.0.10-beta2", COMMIT)[1])
        self.assertIn("this is x50-1.0.10-beta5 of the commit", self.wave("go", OTA, "x50-1.0.10-beta6", COMMIT)[1])
        self.assertIn("this is x50-1.0.10-beta5 of the commit", self.wave("go", OTA, "x50-1.0.10-beta5", "f" * 40)[1])
        self.assertEqual(self.wave("go", OTA, "x50-1.0.10-beta5", COMMIT)[0], 0)
        self.assertIn("run --publish with GH_TOKEN", self.run_all()[1])
        self.assertIn("GH_TOKEN is not set", self.run_all("--publish", OTA, env={"GH_TOKEN": ""})[1])
        self.assertEqual(self.calls, [])
        write(os.path.join(self.work, OTA, "kit", "live_before", "update-x50-beta.json"), "before")
        rc, said = self.run_all("--publish", env=token)
        self.assertEqual(self.calls, ["g0111 release", "g0111 channel"])
        self.assertIn("WAVE_OK done=1 waits=1 stopped=0", said)
        kit = os.path.join(self.work, OTA, "kit")
        self.assertFalse(os.path.exists(os.path.join(kit, "big.zip")) or os.path.exists(os.path.join(self.work, OTA, "image")))
        self.assertTrue(os.path.isfile(os.path.join(kit, "live_before", "update-x50-beta.json")))
        self.run_all("--publish", env=token)
        self.assertEqual(self.calls, [])
        self.assertIn("is out, take", self.wave("again", OTA, "kit")[1])

    def test_a_go_for_another_build(self):
        self.to_the_go()
        self.wave("go", OTA, "x50-1.0.10-beta5", COMMIT)
        write(os.path.join(self.work, OTA, "GO"), "x50-1.0.10-beta5 %s %s\n" % (COMMIT, "0" * 64))
        rc, said = self.run_all("--publish", env={"GH_TOKEN": "t"})
        self.assertEqual((rc, self.calls), (1, []))
        self.assertIn("is about another build", said)

    def test_one_that_stops_does_not_stop_the_others(self):
        self.red = "g0114 kit"
        rc, said = self.run_all()
        self.assertEqual(rc, 1)
        self.assertIn("STOPPED  g0114 at kit: kit: KIT_RED: the reason", said)
        self.assertIn("g0111 unsigned", self.calls)
        self.red = None
        self.run_all()
        self.assertEqual(self.calls, ["g0114 kit"])   # it goes on where it stopped

    def test_another_image_begins_again(self):
        self.run_all()
        self.image(LIVE, "v1.2.27", "another image")
        with open(os.path.join(self.work, LIVE, "image", "system.img")) as f:
            self.assertEqual(f.read(), "another image")   # the same file as long as nobody replaces it, so the queue has to look
        rc, said = self.run_all(LIVE)
        self.assertEqual((rc, self.calls), (1, []))
        self.assertIn("is no longer the image of the steps before", said)
        self.assertEqual(self.wave("again", LIVE, "image")[1].split("\n")[:3], ["forgot g0114 image", "forgot g0114 notes", "forgot g0114 kit"])
        self.assertEqual(self.run_all(LIVE)[0], 0)
        self.assertEqual(self.calls, ["g0114 check_finished.py", "g0114 notes.py", "g0114 kit"])

    def test_room_and_missing_images(self):
        self.assertIn("for room on the disk", self.wave("run", "--images", self.images, "--free-gib", "100000000", LIVE)[1])
        self.assertIn("its signed image in", self.wave("run", "--images", self.t, LIVE)[1])
        rc, said = self.wave("run", "--images", self.t)
        self.assertIn("ABSENT   no image here of g0114 g0111\nWAVE_OK done=0 waits=2 stopped=0", said)
        self.image(LIVE, "v1.1.47", "two")
        self.assertIn("which one is it", self.run_all(LIVE)[1])
        self.assertIn("no row in wave.tsv for g0100", self.run_all("g0100")[1])

    def test_one_queue_in_a_folder(self):
        held = wave.lock(self.work)
        self.assertIn("another queue works", self.run_all()[1])
        held.close()

    def test_status(self):
        self.run_all()
        self.assertEqual([x.split()[0:1] + x.split()[-1:] for x in self.wave("status")[1].splitlines()], [["g0114", "sums"], ["g0111", "digests"]])


if __name__ == "__main__":
    unittest.main()
