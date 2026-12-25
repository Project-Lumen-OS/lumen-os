#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""signature_test.py: a signature from the question to the answer, with throwaway keys: signature.py asks, tools/sign/sign_job.py signs, signature.py takes it. What
each side refuses is asked too. sign_order.py, which signs packages, has tests of its own and is played here: python3 tools/release/test/signature_test.py"""
import contextlib
import hashlib
import io
import json
import os
import shutil
import subprocess
import sys
import tempfile
import types
import unittest
from unittest import mock

H = os.path.dirname(os.path.abspath(__file__))
R = os.path.dirname(H)
sys.path.insert(0, R)
import signature  # noqa: E402  (brings tools/sign too)
import handover  # noqa: E402
import sign_job  # noqa: E402
from key_files import Refused  # noqa: E402

V = "1.0.10-beta5"


def write(path, data=b""):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "wb") as f:
        f.write(data if isinstance(data, bytes) else data.encode())
    return path


def pair(folder, name):
    os.makedirs(folder, exist_ok=True)
    os.chmod(folder, 0o700)
    base = os.path.join(folder, name)
    subprocess.run(["openssl", "req", "-x509", "-newkey", "rsa:4096", "-nodes", "-keyout", base + ".tmp", "-out", base + ".x509.pem", "-days", "2", "-subj", "/CN=throwaway"], check=True, capture_output=True)
    subprocess.run(["openssl", "pkcs8", "-topk8", "-nocrypt", "-in", base + ".tmp", "-outform", "DER", "-out", base + ".pk8"], check=True)
    os.remove(base + ".tmp")
    os.chmod(base + ".pk8", 0o600)
    return base + ".x509.pem"


class Signatures(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.tmp = tempfile.TemporaryDirectory()
        cls.keys = os.path.join(cls.tmp.name, "keys")
        os.mkdir(cls.keys, 0o700)
        # as the folders of the keys are: one model with a folder ota, one whose key lies in the folder of all, the lists of Live, and a key for packages
        cls.one, cls.two = pair(cls.keys + "/one/ota", "ota"), pair(cls.keys, "ota")
        cls.list, cls.packages = pair(cls.keys + "/installer-index", "index"), pair(cls.keys + "/one", "platform")

    @classmethod
    def tearDownClass(cls):
        cls.tmp.cleanup()

    def setUp(self):
        t = tempfile.TemporaryDirectory()
        self.addCleanup(t.cleanup)
        self.t, self.place, self.kit = t.name, os.path.join(t.name, "handover"), os.path.join(t.name, "kit")
        os.mkdir(self.place)
        self.facts = {"CODENAME": "g0111", "CERT": self.one, "CHANNEL_LIST": "x50-beta:installer x50-test:updater", "WIRE": "x50", "VCODE": "1001005"}
        write(self.kit + "/SHA256SUMS", "a kit\n")
        for c in ("x50-beta", "x50-test"):
            self.channel(c)
        p = mock.patch.object(signature, "others", lambda cert: [c for c in (self.one, self.two) if c != cert])
        p.start()
        self.addCleanup(p.stop)

    def channel(self, name, **other):
        write(self.kit + "/channel/update-%s.json" % name, json.dumps(dict({"device": "x50", "channel": name, "version": V, "version_code": 1001005}, **other)))

    def signer(self, *more):
        out = io.StringIO()
        with contextlib.redirect_stdout(out):
            rc = sign_job.main([self.place, "--keys", self.keys, *more])
        return rc, out.getvalue()

    def waits(self, call, *args):
        with self.assertRaises(signature.Waits) as e:
            call(*args)
        return str(e.exception)

    def test_the_small_files_of_a_kit(self):
        asked = (signature.sums, self.facts, V, self.kit, self.place)
        folder = self.waits(*asked)
        self.assertEqual(self.waits(*asked), folder)     # asked once
        self.assertEqual(os.listdir(self.place), [os.path.basename(folder)])
        self.assertRegex(os.path.basename(folder), "^sums-g0111-[0-9a-f]{16}$")
        rc, said = self.signer("--check")
        self.assertEqual((rc, "SIGN_JOBS_OK checked=1 refused=0" in said, handover.answered(folder)), (0, True, False))
        self.assertEqual(self.signer()[0], 0)
        signature.sums(*asked[1:])
        for n in ("SHA256SUMS", "channel/update-x50-beta.json", "channel/update-x50-test.json"):
            self.assertTrue(signature.verifies(os.path.join(self.kit, n), os.path.join(self.kit, n + ".sig"), self.one), n)
            self.assertFalse(signature.verifies(os.path.join(self.kit, n), os.path.join(self.kit, n + ".sig"), self.two), n)
        self.assertEqual(sorted(os.listdir(self.kit)), ["SHA256SUMS", "SHA256SUMS.sig", "channel"])
        self.assertIn("signed=0", self.signer()[1])     # an answer is not made twice
        write(self.kit + "/SHA256SUMS", "another kit\n")     # another question
        self.assertNotEqual(self.waits(*asked), folder)

    def test_old_questions_go(self):
        old, new = [self.ask("sums", self.one, {"SHA256SUMS": n}) for n in ("old", "new")]
        kept = write(self.place + "/notes/job.tsv", "of somebody else")
        for path in (old + "/job.tsv", kept):
            os.utime(path, (1, 1))
        self.assertEqual(self.ask("sums", self.one, {"SHA256SUMS": "new"}), new)     # nothing new, nothing goes
        self.assertTrue(os.path.isdir(old))
        self.ask("sums", self.one, {"SHA256SUMS": "newest"})
        self.assertEqual((os.path.isdir(old), os.path.isdir(new), os.path.isfile(kept)), (False, True, True))

    def test_digests_and_a_key_that_lies_elsewhere(self):
        for n in ("payload.hash", "metadata.hash"):
            write(self.t + "/out/" + n, hashlib.sha256(n.encode()).digest())
        facts = dict(self.facts, CERT=self.two)
        self.waits(signature.digests, facts, V, self.t + "/out", self.place)
        self.assertEqual(self.signer()[0], 0)
        signature.digests(facts, V, self.t + "/out", self.place)
        for n in ("payload", "metadata"):
            self.assertEqual(os.path.getsize(self.t + "/out/%s.sig" % n), 512)
            self.assertTrue(signature.verifies(self.t + "/out/%s.hash" % n, self.t + "/out/%s.sig" % n, self.two, digest=True))

    def test_what_is_not_asked_for(self):
        for other in ({"device": "x50max"}, {"version": "1.0.10-beta4"}, {"version_code": 1001004}, {"channel": "x50-nogms"}):
            with self.subTest(other):
                self.channel("x50-test", **other)
                with self.assertRaisesRegex(Refused, "is not of this release"):
                    signature.sums(self.facts, V, self.kit, self.place)
        self.assertEqual(os.listdir(self.place), [])

    def ask(self, kind, cert, files, version=V, model="g0111"):
        source = tempfile.mkdtemp(dir=self.t)
        for n, data in files.items():
            write(os.path.join(source, n), data)
        return handover.ask(self.place, kind, model, version, signature.certificate(cert) if cert else "-", source, list(files))[1]

    def test_what_the_signing_computer_refuses(self):
        good = self.ask("catalogue", self.list, {n: json.dumps({"serial": 7}) for n in ("catalog.json", "catalog-v3.json")}, "7", "live")
        wrong = [("a key for packages", self.ask("sums", self.packages, {"SHA256SUMS": "x"}), "has the certificate"),
                 ("the key of the lists for an update", self.ask("sums", self.list, {"SHA256SUMS": "x"}), "has the certificate"),
                 ("the key of an update for the lists", self.ask("catalogue", self.one, {"catalog.json": '{"serial": 7}'}, "7"), "has the certificate"),
                 ("another file", self.ask("sums", self.one, {"SHA256SUMS": "x", "notes.md": "x"}), "notes.md does not belong"),
                 ("a stable with more than its file", self.ask("stable", self.one, {"SHA256SUMS": "x"}), "SHA256SUMS does not belong"),
                 ("no digest", self.ask("digests", self.one, {"payload.hash": "x" * 32, "metadata.hash": "x"}), "not two of 32 bytes"),
                 ("one digest", self.ask("digests", self.one, {"payload.hash": "x" * 32}), "not two of 32 bytes"),
                 ("another version", self.ask("stable", self.one, {"channel/update-x50-nogms.json": '{"version": "1.0.10-beta4"}'}), "is of the version 1.0.10-beta4"),
                 ("no version", self.ask("stable", self.one, {"channel/update-x50-nogms.json": "[]"}), "says no version")]
        changed = self.ask("sums", self.one, {"SHA256SUMS": "changed"})
        write(changed + "/ask/SHA256SUMS", "CHANGED")
        more = self.ask("sums", self.one, {"SHA256SUMS": "more"})
        write(more + "/ask/more", "x")
        cut = self.ask("sums", self.one, {"SHA256SUMS": "cut"})
        with open(cut + "/job.tsv") as f:
            write(cut + "/job.tsv", f.read()[:-3])
        named = self.ask("sums", self.one, {"SHA256SUMS": "named"})
        os.rename(named, os.path.join(self.place, "sums-g0100-" + named[-16:]))
        wrong += [("a file that changed", changed, "is not the file of its table"), ("a file too many", more, "has other files than its table"),
                  ("a table that was cut", cut, "cut off"), ("another name", os.path.join(self.place, "sums-g0100-" + named[-16:]), "another name than its question")]
        rc, said = self.signer()
        for what, folder, reason in wrong:
            with self.subTest(what):
                line, = [x for x in said.splitlines() if x.startswith("REFUSED") and os.path.basename(folder) in x]
                self.assertIn(reason, line)
                self.assertFalse(handover.answered(folder) or os.path.exists(folder + "/answer"))
        self.assertEqual((rc, "signed=1 refused=%d" % len(wrong) in said, handover.answered(good)), (1, True, True))

    def test_what_is_not_taken(self):
        def answers(change):
            shutil.rmtree(self.place)
            os.mkdir(self.place)
            folder = self.waits(signature.sums, self.facts, V, self.kit, self.place)
            self.signer()
            change(folder)
            with self.assertRaises(Refused) as e:
                signature.sums(self.facts, V, self.kit, self.place)
            self.assertFalse([n for n in os.listdir(self.kit) if n.endswith(".sig")])
            return str(e.exception)

        def by(key):
            def change(folder):
                job = handover.Job.read(folder)
                for n in job.files:
                    subprocess.run(["openssl", "dgst", "-sha256", "-sign", key[:-len(".x509.pem")] + ".pk8", "-keyform", "DER", "-out", folder + "/answer/" + n, folder + "/ask/" + n], check=True)
                handover.answer(folder, job)
            return change
        self.assertIn("does not verify", answers(by(self.two)))
        self.assertIn("is not the file of its table", answers(lambda folder: write(folder + "/answer/SHA256SUMS", "x" * 512)))
        self.assertIn("answers another question", answers(lambda folder: write(folder + "/answer.tsv", handover.text([["lumen-sign-answer", "1"], ["job", "0" * 64]] + handover.rows(handover.Job.read(folder).files)))))
        with mock.patch.object(signature, "others", lambda cert: [self.one]):
            self.assertIn("also verifies with", answers(lambda folder: None))

    def test_the_files_of_an_image(self):
        order = os.path.join(self.t, "order")
        objects = {hashlib.sha256(x).hexdigest(): x for x in (b"one", b"two")}
        for sha, data in objects.items():
            write(order + "/objects/" + sha, data)
        write(order + "/g0111/order.tsv", "lumen-sign-order\t1\n")

        def main(words):
            asked, result, _, keys, _, name = words[:6]
            self.assertEqual((keys, name, sorted(os.listdir(asked))), (self.keys, "g0111", ["g0111", "objects"]))
            rows = ["lumen-signed\t1", "order\tx", "path\tunsigned\tsigned\tsize"]
            for i, (sha, data) in enumerate(sorted(objects.items())):
                after = hashlib.sha256(b"signed " + data).hexdigest()
                write(result + "/objects/" + after, b"signed " + data)
                rows += ["system/%d.apk\t%s\t%s\t%d" % (i * 2 + k, sha, after, len(data) + 7) for k in range(2)]     # each file has two places in the image
            write(result + "/g0111/signed.tsv", "\n".join(rows) + "\n")
            return 0
        to = os.path.join(self.t, "signed")
        self.waits(signature.files, "g0111", V, order, self.place, to)
        with mock.patch.dict(sys.modules, {"sign_order": types.SimpleNamespace(main=main)}):
            self.assertEqual(self.signer()[0], 0)
        signature.files("g0111", V, order, self.place, to)
        self.assertEqual(sorted(os.listdir(to + "/objects")), sorted(hashlib.sha256(b"signed " + x).hexdigest() for x in objects.values()))
        with open(to + "/g0111/signed.tsv") as f:
            self.assertEqual(len(f.read().splitlines()), 7)
        with self.assertRaisesRegex(Refused, "is there already"):
            signature.files("g0111", V, order, self.place, to)
        write(order + "/g0100/order.tsv", "x")
        with self.assertRaisesRegex(Refused, "is not the order of g0111 alone"):
            signature.files("g0111", V, order, self.place, to + "2")
        # an order that sign_order.py refuses has no answer
        shutil.rmtree(self.place + "/" + os.listdir(self.place)[0])
        shutil.rmtree(order + "/g0100")
        folder = self.waits(signature.files, "g0111", V, order, self.place, to + "2")
        with mock.patch.dict(sys.modules, {"sign_order": types.SimpleNamespace(main=lambda words: 1)}):
            self.assertIn("sign_order.py has refused the order", self.signer()[1])
        self.assertFalse(handover.answered(folder))

    def test_the_program(self):
        def call(*words):
            r = subprocess.run([sys.executable, "-B", os.path.join(R, "signature.py"), *words], capture_output=True, text=True)
            return r.returncode, r.stdout
        self.assertEqual(call("sums", "g0111", V)[0], 2)
        self.assertEqual(call("files", "g0111", V, self.t, self.place)[0], 2)
        rc, said = call("digests", "g0111", V, self.t, self.place)
        self.assertEqual((rc, said.startswith("SIGNATURE_RED: ")), (1, True))
        for n in ("payload.hash", "metadata.hash"):
            write(os.path.join(self.t, n), b"x" * 32)
        rc, said = call("digests", "g0111", V, self.t, self.place)
        self.assertEqual((rc, said.startswith("SIGNATURE_WAITS " + self.place + "/digests-g0111-")), (3, True))


if __name__ == "__main__":
    unittest.main()
