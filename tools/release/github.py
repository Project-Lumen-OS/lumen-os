#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""github.py: what stable.py, catalogue.py and known.py ask of the releases on GitHub, and the few things that the first two change there.

Everybody may read. GH_TOKEN, if it is set, is sent with it, because GitHub answers more questions to somebody it knows and shows drafts to whoever may write.
Every write goes through `gh`, which reads GH_TOKEN itself, so it is in no command line."""
import json
import os
import subprocess
import sys
import time
import urllib.error
import urllib.request

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import channel_guard  # noqa: E402

API = "https://api.github.com/repos/"


class Failed(Exception):
    pass


class GitHub:
    def __init__(self, repo):
        self.repo, self.base = repo, "https://github.com/%s/releases/download/" % repo

    def get(self, path, tries=4):
        """the JSON of repos/<repo>/<path>, None for a 404"""
        head = {"Accept": "application/vnd.github+json"}
        if os.environ.get("GH_TOKEN"):
            head["Authorization"] = "Bearer " + os.environ["GH_TOKEN"]
        last = None
        for i in range(tries):
            try:
                with urllib.request.urlopen(urllib.request.Request(API + self.repo + "/" + path, headers=head), timeout=60) as r:
                    return json.load(r)
            except urllib.error.HTTPError as e:
                if e.code == 404:
                    return None
                last = e
            except (OSError, ValueError) as e:
                last = e
            time.sleep(3 * i)
        raise Failed("GitHub does not answer about %s (%s)" % (path, last))

    def all(self, path):
        """every page of a list"""
        out, page = [], 1
        while True:
            part = self.get("%s?per_page=100&page=%d" % (path, page))
            if not isinstance(part, list):
                raise Failed("GitHub gave no list for %s" % path)
            out += part
            if len(part) < 100:
                return out
            page += 1

    def release(self, tag):
        return self.get("releases/tags/" + tag)

    def latest(self):
        return self.get("releases/latest")

    def file(self, tag, name):
        """the bytes of a file of a release as everybody gets them, None for an exact 404"""
        try:
            return channel_guard.live_url(self.base + tag, name)
        except SystemExit as e:
            raise Failed(str(e))

    # ---- the writes
    def make_normal(self, release):
        """a pre-release becomes a normal release, and never the one marked Latest"""
        r = subprocess.run(["gh", "api", "-X", "PATCH", "repos/%s/releases/%d" % (self.repo, release["id"]), "-F", "prerelease=false", "-f", "make_latest=false"], capture_output=True, text=True)
        if r.returncode:
            raise Failed("gh: %s" % (r.stderr or r.stdout).strip()[-300:])

    def put(self, tag, file, new=False):
        """uploads one file. A file that is not there yet is only created, another one is replaced"""
        ok, said = channel_guard.gh_upload(self.repo, tag, file, new)
        if not ok:
            raise Failed("the upload of %s/%s failed: %s" % (tag, os.path.basename(file), said))

    def comes_back(self, tag, name, data, tries=40, pause=10):
        """waits until everybody gets these bytes: GitHub shows an old copy for a while"""
        for i in range(tries):
            if self.file(tag, name) == data:
                return
            time.sleep(pause)
        raise Failed("the public %s/%s is not the new file" % (tag, name))
