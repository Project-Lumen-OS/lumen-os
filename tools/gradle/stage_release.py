#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""stage_release.py: the release staging behind ./gradlew stageRelease (stage "stage").
It never publishes: no pre-release, no channel file, no Latest, no catalog row goes live here.

  stage_release.py --model CODENAME --version V --kit KIT [--draft]

  1. the model's facts (tools/release/model.py: tag, title, repository, assets, channel files);
  2. every asset of the kit present; tools/release/verify.sh on the kit (sums, signatures with the sibling refusing,
     trial.sh, both channel manifests): must end VERIFY_OK;
  3. a model with updates: tools/release/channel_guard.py on the kit's channel files against the live ones, the live
     state alone deciding (nothing of the kit is read): only an exact 404 of the URL without a redirect is "not live
     yet"; a live file needs a higher version_code (or the very same file) and its trial_only. The publish workflow
     (the publish workflow) asks the guard the same again and uploads with it (create-only when not live);
  4. KIT/staged.json: tag, title, repository, every asset with size and sha256, the channel files, the source commit;
  5. --draft: a DRAFT GitHub release of the tag (target main, never Latest) holding the assets and notes.md: hidden
     from the public, from the API without a token and from every updater (they read the channel tags only), and no
     git tag exists until it is published. The publish step (maintainer approval) turns that draft into the
     pre-release and uploads the channel files; tools/release/publish.sh stays the way to do it by hand.
"""
import argparse
import hashlib
import json
import os
import shlex
import shutil
import subprocess
import sys
import tempfile
import time

G = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
REL = os.path.join(G, "tools", "release")


def facts(codename, version):
    out = subprocess.run([sys.executable, "-B", os.path.join(REL, "model.py"), codename, version], check=True,
                         capture_output=True, text=True).stdout
    f = {}
    for line in out.splitlines():
        k, _, v = line.partition("=")
        f[k] = " ".join(shlex.split(v)) if v else ""
    return f


def sha256(p):
    h = hashlib.sha256()
    with open(p, "rb") as fh:
        for b in iter(lambda: fh.read(1 << 20), b""):
            h.update(b)
    return h.hexdigest()


def gh(*args, check=True):
    return subprocess.run(["gh"] + list(args), capture_output=True, text=True, check=check)


def main(argv):
    ap = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    ap.add_argument("--model", required=True)
    ap.add_argument("--version", required=True)
    ap.add_argument("--kit", required=True)
    ap.add_argument("--draft", action="store_true")
    a = ap.parse_args(argv)
    kit = os.path.abspath(a.kit)
    f = facts(a.model, a.version)
    tag, repo, kind = f["TAG"], f["REPO"], f["KIND"]
    print("stage: %s (%s), tag %s on %s" % (f["TITLE"], kind, tag, repo))
    assets = f["ASSETS"].split()
    assets += sorted(n for n in os.listdir(kit) if "-nogms-from-" in n)   # the release's deltas (tools/release/delta.py)
    miss = [n for n in assets if not os.path.isfile(os.path.join(kit, n))]
    if miss:
        raise SystemExit("stage: the kit %s lacks %s" % (kit, " ".join(miss)))
    if not os.path.isfile(os.path.join(kit, "notes.md")):
        raise SystemExit("stage: the kit has no notes.md (the release notes, written before staging)")
    v = subprocess.run(["bash", os.path.join(REL, "verify.sh"), a.model, a.version, kit], capture_output=True, text=True)
    sys.stdout.write(v.stdout)
    if v.returncode != 0 or "VERIFY_OK" not in v.stdout:
        raise SystemExit("stage: verify.sh is red on the kit")
    channels = []
    if kind == "ota":
        chdir = os.path.join(kit, "channel")
        channels = [n for n in f["CHANNELS"].split() if not n.endswith(".sig")]
        g = subprocess.run([sys.executable, "-B", os.path.join(REL, "channel_guard.py")]
                           + [os.path.join(chdir, n) for n in channels]
                           + ["--live-base", "https://github.com/%s/releases/download/%s" % (repo, f["MANIFEST_TAG"])],
                           capture_output=True, text=True)
        sys.stdout.write(g.stdout + g.stderr)
        if g.returncode != 0:
            raise SystemExit("stage: channel_guard refuses a channel file of the kit")
    head = subprocess.run(["git", "-C", G, "rev-parse", "HEAD"], capture_output=True, text=True).stdout.strip()
    staged = {
        "model": a.model, "code": f["MODEL"], "version": a.version, "tag": tag, "title": f["TITLE"], "repo": repo,
        "kind": kind, "manifest_tag": f.get("MANIFEST_TAG", ""), "source_commit": head,
        "assets": [{"name": n, "size": os.path.getsize(os.path.join(kit, n)), "sha256": sha256(os.path.join(kit, n))}
                   for n in assets],
        "channels": [{"name": n, "sha256": sha256(os.path.join(kit, "channel", n))}
                     for n in f["CHANNELS"].split()] if kind == "ota" else [],
        "staged_at": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()), "draft": False,
    }
    if a.draft:
        r = gh("api", "repos/%s/releases/tags/%s" % (repo, tag), check=False)
        if r.returncode == 0:
            rel = json.loads(r.stdout)
            if not rel.get("draft"):
                raise SystemExit("stage: %s is already published on %s: a respin takes the next version" % (tag, repo))
        else:
            # drafts are not found by tag: look the tag up among the drafts
            rels = json.loads(gh("api", "repos/%s/releases?per_page=100" % repo).stdout)
            rel = next((x for x in rels if x.get("draft") and x.get("tag_name") == tag), None)
        if rel is None:
            gh("release", "create", tag, "--repo", repo, "--draft", "--prerelease", "--latest=false",
               "--target", "main", "--title", f["TITLE"], "--notes-file", os.path.join(kit, "notes.md"))
            print("stage: draft %s created on %s" % (tag, repo))
        else:
            gh("release", "edit", tag, "--repo", repo, "--notes-file", os.path.join(kit, "notes.md"))
            print("stage: draft %s exists, notes refreshed, assets replaced" % tag)
        gh("release", "upload", tag, "--repo", repo, "--clobber", *[os.path.join(kit, n) for n in assets])
        if kind == "ota":
            # the signed channel files ride along as draft assets channel--<file>: the publish job (maintainer approval)
            # moves them to the channel release after channel_guard.py, then deletes these copies
            tmp = tempfile.mkdtemp(prefix="stage_channel.", dir=os.environ.get("TMPDIR"))
            try:
                names = []
                for n in f["CHANNELS"].split():
                    shutil.copy(os.path.join(kit, "channel", n), os.path.join(tmp, "channel--" + n))
                    names.append(os.path.join(tmp, "channel--" + n))
                gh("release", "upload", tag, "--repo", repo, "--clobber", *names)
            finally:
                shutil.rmtree(tmp, ignore_errors=True)
        staged["draft"] = True
    with open(os.path.join(kit, "staged.json"), "w", encoding="utf-8") as fh:
        json.dump(staged, fh, indent=1)
        fh.write("\n")
    print("STAGED %s %s (%d assets%s) -> %s" % (a.model, tag, len(assets), ", draft on " + repo if a.draft else "",
                                                 os.path.join(kit, "staged.json")))
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
