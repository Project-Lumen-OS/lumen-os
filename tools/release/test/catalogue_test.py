#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""catalogue_test.py: catalogue.py against a release `index` that is a dictionary: when a new list is made, that a signature stays good while the releases say the same,
and how the files go up. The rules of the lists themselves are in tools/devices/test/installer_catalog_test.py: python3 tools/release/test/catalogue_test.py"""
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
import catalogue  # noqa: E402
import github  # noqa: E402
import signature  # noqa: E402

NAMES = ["catalog-v3.json", "catalog-v2.json", "catalog.json"]


class Hub:
    def __init__(self, files):
        self.files, self.done, self.red = files, [], None

    def file(self, tag, name):
        assert tag == "index"
        return self.files.get(name)

    def put(self, tag, file, new=False):
        name = os.path.basename(file)
        if self.red == name:
            raise github.Failed("the line is gone")
        self.done.append(name)
        with open(file, "rb") as f:
            self.files[name] = f.read()

    def comes_back(self, tag, name, data):
        assert self.files[name] == data


class Catalogue(unittest.TestCase):
    def setUp(self):
        t = tempfile.TemporaryDirectory()
        self.addCleanup(t.cleanup)
        self.t, self.answered, self.asked, self.out = t.name, True, [], ["a"]
        self.hub = Hub({})
        for n in NAMES:
            data = catalogue.lists.dump({"serial": 100, "models": [{"model": "a"}]})
            self.hub.files.update({n: data, n + ".sig": b"signed " + data})

        def sign(kind, name, version, cert, source, names, place, refuse=None):
            self.assertEqual((kind, name, cert, names), ("catalogue", "live", signature.LIST_CERT, NAMES))
            self.asked.append(version)
            if not self.answered:
                raise signature.Waits(place)
            for n in names:
                with open(os.path.join(source, n), "rb") as f, open(os.path.join(source, n + ".sig"), "wb") as s:
                    s.write(b"signed " + f.read())

        def verifies(file, sig, cert, digest=False):
            with open(file, "rb") as f, open(sig, "rb") as s:
                return s.read() == b"signed " + f.read()
        for p in (mock.patch.object(signature, "sign", sign), mock.patch.object(signature, "verifies", verifies), mock.patch.object(catalogue.lists, "strict", lambda *a, **k: None),
                  mock.patch.object(catalogue.lists, "build", lambda serial, net, published: {"serial": serial, "models": [{"model": m} for m in self.out]}),
                  mock.patch.object(catalogue.lists, "for_file", lambda c, v: c)):
            p.start()
            self.addCleanup(p.stop)

    def run_it(self, now=1000, really=True):
        with contextlib.redirect_stdout(io.StringIO()):
            return catalogue.run(self.t, "handover", os.path.join(self.t, "cache"), self.hub, really, now)

    def serials(self):
        return [json.loads(self.hub.files[n])["serial"] for n in NAMES]

    def test_nothing_new(self):
        self.assertEqual((self.run_it(), self.asked, self.hub.done), (False, [], []))

    def test_a_new_list(self):
        self.out = ["a", "b"]
        self.assertTrue(self.run_it(really=False))
        self.assertEqual(self.hub.done, [])
        self.assertTrue(self.run_it())
        self.assertEqual(self.hub.done, [x for n in NAMES for x in (n + ".sig", n)])
        self.assertEqual(self.serials(), [1000] * 3)
        self.assertFalse(self.run_it(now=2000))

    def test_the_serial_never_goes_back(self):
        self.out = ["a", "b"]
        self.run_it(now=5)
        self.assertEqual(self.serials(), [101] * 3)

    def test_the_signature_is_asked_for_once(self):
        self.out, self.answered = ["a", "b"], False
        for now in (1000, 2000):
            with self.assertRaises(signature.Waits):
                self.run_it(now)
        self.assertEqual(self.asked, ["1000", "1000"])
        self.out = ["a", "b", "c"]     # somebody has published since: the old list says too little
        with self.assertRaises(signature.Waits):
            self.run_it(3000)
        self.answered = True
        self.run_it(4000)
        self.assertEqual((self.asked, self.serials()), (["1000", "1000", "3000", "3000"], [3000] * 3))

    def test_it_goes_on_where_it_stopped(self):
        for red in ("catalog-v2.json.sig", "catalog-v2.json"):
            with self.subTest(red):
                self.setUp()
                self.out, self.hub.red = ["a", "b"], red
                with self.assertRaises(github.Failed):
                    self.run_it()
                self.hub.red = None
                self.hub.done.clear()
                self.run_it(now=2000)
                self.assertEqual((self.serials(), self.hub.done), ([1000] * 3, ["catalog-v2.json.sig", "catalog-v2.json", "catalog.json.sig", "catalog.json"]))

    def test_what_stops_it(self):
        self.hub.files["catalog-v2.json.sig"] = b"of somebody else"
        with self.assertRaisesRegex(signature.Refused, "the live catalog-v2.json has no right signature"):
            self.run_it()
        del self.hub.files["catalog-v2.json.sig"]
        with self.assertRaisesRegex(signature.Refused, "index/catalog-v2.json.sig is not out"):
            self.run_it()
        self.setUp()
        self.out = ["a", "b"]
        old = self.hub.file
        with mock.patch.object(self.hub, "file", lambda tag, name: old(tag, name) if not self.asked else b"another"):
            with self.assertRaisesRegex(signature.Refused, "somebody has changed catalog-v3.json"):
                self.run_it()
        self.assertEqual(self.hub.done, [])

    def test_the_program(self):
        def call(*words):
            out = io.StringIO()
            with contextlib.redirect_stdout(out), mock.patch.object(github, "GitHub", lambda repo: self.hub), mock.patch.dict(os.environ, {"GH_TOKEN": ""}):
                return catalogue.main([self.t, self.t, *words]), out.getvalue().splitlines()[-1]
        self.assertEqual(call(), (0, "CATALOGUE_SAME"))
        self.assertEqual(call("--really"), (1, "CATALOGUE_STOPPED: GH_TOKEN is not set"))
        self.out = ["a", "b"]
        self.assertEqual(call(), (0, "CATALOGUE_DRY_RUN_OK"))
        self.answered = False
        self.assertEqual(call(), (3, "SIGNATURE_WAITS " + self.t))


if __name__ == "__main__":
    unittest.main()
