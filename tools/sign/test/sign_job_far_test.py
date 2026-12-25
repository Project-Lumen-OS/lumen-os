#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""sign_job_far_test.py: sign_job.py with a hand-over folder of another computer, over the real rsync and a stand-in for ssh: what comes over the line, what does
not come twice, and that the answer is whole before anybody sees it: python3 tools/sign/test/sign_job_far_test.py"""
import contextlib
import hashlib
import io
import os
import sys
import tempfile
import unittest
from unittest import mock

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.dirname(HERE))
import handover  # noqa: E402
import sign_job  # noqa: E402

SSH = '#!/bin/sh\n[ "$1" = far ] || exit 9\nshift\nexec "$@"\n'


def write(path, data):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "wb") as f:
        f.write(data)
    return path


class Far(unittest.TestCase):
    def setUp(self):
        t = tempfile.TemporaryDirectory()
        self.addCleanup(t.cleanup)
        self.t, self.place, self.work, self.keys = [os.path.join(t.name, n) for n in ("", "handover", "work", "keys")]
        os.mkdir(self.place)
        os.mkdir(self.keys, 0o700)
        os.chmod(write(self.t + "ssh", SSH.encode()), 0o755)
        self.asked, self.lines, real = [], [], sign_job.rsync

        def rsync(*words, given=None):
            self.lines.append((words, given))
            return real(*words, given=given)

        def signs(folder, job, a, to, work):
            """in the place of sign_order.py: a few bytes behind each file"""
            self.asked.append(job.name)
            for n in job.files:
                with open(os.path.join(folder, "ask", n), "rb") as f:
                    write(os.path.join(to, n), f.read() + b" signed")
        for p in (mock.patch.object(sign_job, "rsync", rsync), mock.patch.object(sign_job, "sign_files", signs), mock.patch.dict(os.environ, {"RSYNC_RSH": self.t + "ssh"})):
            p.start()
            self.addCleanup(p.stop)

    def ask(self, model, *files):
        source = tempfile.mkdtemp(dir=self.t)
        names = [os.path.relpath(write(os.path.join(source, "objects", hashlib.sha256(x).hexdigest()), x), source) for x in files]
        write(os.path.join(source, model, "order.tsv"), model.encode())
        return handover.ask(self.place, "files", model, "1.0.10-beta5", "-", source, names + [model + "/order.tsv"])

    def run_it(self, *more):
        out = io.StringIO()
        self.lines.clear()
        with contextlib.redirect_stdout(out):
            rc = sign_job.main(["far:" + self.place, "--work", self.work, "--keys", self.keys, *more])
        return rc, out.getvalue()

    def fetched(self):
        return sorted(p.split("/", 2)[2] for words, given in self.lines if given for p in given.splitlines())

    def test_two_models_with_a_file_in_common(self):
        big = os.urandom(1 << 20)
        one, two = self.ask("g0111", big, b"one"), self.ask("g0063", big, b"two")
        os.mkdir(self.place + "/.ask-half")
        rc, said = self.run_it()
        self.assertEqual((rc, sorted(self.asked)), (0, sorted([one[0].name, two[0].name])), said)
        self.assertEqual(len([p for p in self.fetched() if hashlib.sha256(big).hexdigest() in p]), 1)
        for job, folder in (one, two):
            handover.take(folder, job, self.t + job.model)
            for n in job.files:
                with open(os.path.join(folder, "ask", n), "rb") as a, open(os.path.join(self.t + job.model, n), "rb") as b:
                    self.assertEqual(a.read() + b" signed", b.read())
        # nothing is taken or signed again, and a new question brings only what was never here
        self.run_it()
        self.assertEqual((self.fetched(), len(self.asked)), ([], 2))
        self.ask("g0100", big, b"three")
        self.run_it()
        self.assertEqual((len(self.fetched()), len(self.asked)), (2, 3))

    def test_only_the_named_ones_and_only_a_look(self):
        one, two = self.ask("g0111", b"one"), self.ask("g0063", b"two")
        rc, said = self.run_it(one[0].name, "--check")
        self.assertEqual((rc, handover.answered(one[1]), "CHECKED  " + one[0].name in said, two[0].name in said), (0, False, True, False))
        self.assertEqual(self.run_it(one[0].name)[0], 0)
        self.assertEqual((handover.answered(one[1]), handover.answered(two[1])), (True, False))
        with contextlib.redirect_stderr(io.StringIO()) as err:
            self.assertEqual(self.run_it("files-g0111-nothing")[0], 1)
        self.assertIn("there is no question files-g0111-nothing", err.getvalue())

    def test_an_answer_counts_when_it_is_whole(self):
        job, folder = self.ask("g0111", b"one")
        real = sign_job.rsync

        def breaks(*words, given=None):
            if words[0] == "-t":
                raise sign_job.Refused("the line is gone")
            return real(*words, given=given)
        with mock.patch.object(sign_job, "rsync", breaks):
            rc, said = self.run_it()
        self.assertEqual((rc, handover.answered(folder)), (1, False), said)
        self.assertEqual((self.run_it()[0], handover.answered(folder)), (0, True))

    def test_a_file_that_is_not_the_one_of_its_table(self):
        job, folder = self.ask("g0111", b"one")
        write(folder + "/ask/objects/" + hashlib.sha256(b"one").hexdigest(), b"two")
        with contextlib.redirect_stderr(io.StringIO()) as err:
            self.assertEqual(self.run_it()[0], 1)
        self.assertIn("is not the file of its table", err.getvalue())
        self.assertEqual(self.asked, [])


if __name__ == "__main__":
    unittest.main()
