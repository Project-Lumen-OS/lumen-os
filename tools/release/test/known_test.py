#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""known_test.py: which versions known.py finds in the releases and tags of a GitHub that is played here: python3 tools/release/test/known_test.py"""
import os
import sys
import unittest
import urllib.error
from unittest import mock

H = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.dirname(H))
import github  # noqa: E402
import known  # noqa: E402


class Known(unittest.TestCase):
    def test_what_is_out_and_what_is_gone(self):
        class Hub:
            def all(self, path):
                return {"releases": [{"tag_name": t, "draft": d} for t, d in (("x50-1.0.10-beta5", False), ("x50-1.0.10-beta4", True), ("x50", False), ("z9x-1.0.10", False))],
                        "tags": [{"name": t} for t in ("x50-1.0.10-beta5", "x50-1.0.10-beta4", "x50-1.0.10-beta3", "x50", "z9x-1.0.10", "gradle-final", "v1.0.3")]}[path]
        self.assertEqual(known.known(Hub()), [("x50-1.0.10-beta3", "g0111", "1.0.10-beta3", "gone"), ("x50-1.0.10-beta4", "g0111", "1.0.10-beta4", "gone"),
                                              ("x50-1.0.10-beta5", "g0111", "1.0.10-beta5", "out"), ("z9x-1.0.10", "g0082", "1.0.10", "out")])

    def test_every_page_or_none(self):
        asked = []

        def get(self, path):
            asked.append(path)
            return [0] * (100 if len(asked) < 3 else 7)
        with mock.patch.object(github.GitHub, "get", get):
            self.assertEqual(len(github.GitHub("a/b").all("tags")), 207)
        self.assertEqual(asked[-1], "tags?per_page=100&page=3")
        with mock.patch.object(github.GitHub, "get", lambda self, path: None):     # an answer that is no list is no empty list
            with self.assertRaises(github.Failed):
                github.GitHub("a/b").all("tags")

    def test_an_error_is_no_answer(self):
        def says(code):
            def urlopen(request, timeout):
                raise urllib.error.HTTPError(request.full_url, code, "x", {}, None)
            return mock.patch.object(github.urllib.request, "urlopen", urlopen)
        with mock.patch.object(github.time, "sleep"):
            with says(404):
                self.assertIsNone(github.GitHub("a/b").get("releases/tags/x"))
            with says(403), self.assertRaises(github.Failed):
                github.GitHub("a/b").get("releases/tags/x")


if __name__ == "__main__":
    unittest.main()
