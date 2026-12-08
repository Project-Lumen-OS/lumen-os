#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""prune.py: the retention rule of the GitHub releases (image releases and the installer app), dry run by default.

    prune.py [plan] [--refs DIR|FILE ...] [--exclude GLOB ...] [--json OUT]   what would be kept and deleted, and why
    prune.py apply --archive INDEX.tsv [--refs ...] [--exclude ...]         deletes the DELETE set with the tags
    prune.py check                                       every URL of the live catalogs and channel files answers 200

KEEP (everything else is deleted, drafts included):
  - the Latest release of each repository and every release whose tag is not a version (the update channels, the
    Installer's index): units and every Installer version read those by fixed URLs;
  - every release a live file names: the signed Installer catalogs and every update-*.json of every channel release
    (full and delta packages; a {version} template is resolved through the channel file it names), and every release
    a release URL in a --refs tree names (the site's sources, a checkout of the public README and docs);
  - per release line (the tag without its version: one model, or the installer's own versions): the newest stables
    (STABLES of the repository), the current beta (the newest pre-release newer than that stable) and the one before
    it (the build the current delta starts from, the fallback for units one step behind); a hollow release (no files
    left) never counts as one.
Nothing in here names a model: a line is the tag's prefix, a channel is a non-version tag with update-*.json files. A
lumen-os tag of a registry model is that model's line under every slug it had (naming.of_tag: a model whose slug
changed keeps its old tags as one line with the new ones).

apply deletes only what is proven archived: INDEX.tsv (columns repo, tag, asset, size, sha256) must hold the saved
release.json of every release and every one of its files with GitHub's size and sha256 digest. The plan is computed
again from the live state at the start of apply, so a release that became current or referenced in the meantime is
kept. Each delete is `gh release delete TAG --cleanup-tag`, then the tag ref must be gone (a draft's tag is removed by
the API). The API is read with gh, public files with curl; stdlib only otherwise.
"""
import argparse
import concurrent.futures as cf
import fnmatch
import json
import os
import re
import subprocess
import sys

OWNER = "Project-Lumen-OS"
# repository -> how many stables and betas a line keeps
REPOS = {"lumen-os": {"stables": 1, "betas": 2}, "lumen-installer": {"stables": 2, "betas": 2}}
VERSION = re.compile(r"^(?:(?P<line>[a-z0-9-]+?)-)?v?(?P<v>\d+\.\d+(?:\.\d+)?)(?:-(?P<pre>[a-z]+)(?P<n>\d+))?$")
URL = re.compile(r"(?:Project-Lumen-OS|kmuradoff)/([A-Za-z0-9._-]+)/releases/(?:download|tag)/([A-Za-z0-9._{}-]+)")
TEXT = (".md", ".json", ".html", ".txt", ".py", ".sh", ".xml", ".yml", ".yaml", ".toml", ".conf", ".js", ".kt", ".java")


def parse(tag):
    """(line, version key) of a version tag, None for any other tag. A stable x.y.z sorts after its pre-releases."""
    m = VERSION.match(tag)
    if not m:
        return None
    v = [int(x) for x in m.group("v").split(".")] + [0]
    return m.group("line") or "", tuple(v[:3]) + (0 if m.group("pre") else 1, int(m.group("n") or 0))


def channel(rel):
    return parse(rel["tag_name"]) is None and any(a["name"].startswith("update-") and a["name"].endswith(".json")
                                                  for a in rel.get("assets") or [])


def refs_in_text(text, where, out):
    for m in URL.finditer(text):
        out.setdefault((m.group(1), m.group(2).rstrip(".")), set()).add(where)


def resolve_templates(doc, manifests, where, out):
    """{version} release URLs of a catalog (an object with "manifest" and "release"): the version of that manifest"""
    if isinstance(doc, dict):
        rel, man = doc.get("release"), doc.get("manifest")
        if isinstance(rel, str) and "{version}" in rel and isinstance(man, str):
            m = manifests.get(man.split("?")[0])
            if m is None or "version" not in m:
                raise SystemExit("prune: %s names %s, which is not a live channel file: stopped" % (where, man))
            refs_in_text(rel.replace("{version}", m["version"]), where + " (" + m["version"] + ")", out)
        for v in doc.values():
            resolve_templates(v, manifests, where, out)
    elif isinstance(doc, list):
        for v in doc:
            resolve_templates(v, manifests, where, out)


def registry_line(repo, tag, prefix):
    """the line of a version tag: in lumen-os the model it belongs to (tools/release/naming.py, old slugs included),
    else its prefix"""
    if repo == "lumen-os":
        if not hasattr(registry_line, "naming"):
            sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
            import naming
            registry_line.naming = naming
        o = registry_line.naming.of_tag(tag)
        if o:
            return "model " + o[0]
    return prefix


def decide(releases, latest, refs, line_of=registry_line):
    """releases: repo -> [API release], latest: repo -> Latest tag, refs: (repo, tag) -> {where}, line_of(repo, tag,
    prefix) the line of a version tag. Returns [(repo, tag, keep, why, release)] for every release."""
    out = []
    for repo, rels in sorted(releases.items()):
        conf = REPOS.get(repo, {"stables": 1, "betas": 2})
        keep = {}
        lines = {}
        for r in rels:
            t = r["tag_name"]
            if t == latest.get(repo):
                keep.setdefault(t, []).append("Latest")
            p = parse(t)
            if p is None:
                if not r["draft"]:
                    keep.setdefault(t, []).append("update channel" if channel(r) else "not a version tag")
                continue
            lines.setdefault(line_of(repo, t, p[0]), []).append((p[1], r))
        for line, vs in sorted(lines.items()):
            vs.sort(key=lambda x: x[0])
            stable = [(k, r) for k, r in vs if not r["draft"] and not r["prerelease"]]
            top = stable[-1][0] if stable else ()
            for k, r in stable[::-1][:conf["stables"]]:
                keep.setdefault(r["tag_name"], []).append("newest stable" if k == top else "stable before the newest")
            betas = [r for k, r in vs if not r["draft"] and r["prerelease"] and r.get("assets") and k > top]
            for r, why in zip(betas[::-1][:conf["betas"]], ("current beta", "beta before the current")):
                keep.setdefault(r["tag_name"], []).append(why)
        for (rp, t), where in refs.items():
            if rp == repo:
                keep.setdefault(t, []).append("named by " + ", ".join(sorted(where))[:200])
        for r in rels:
            t = r["tag_name"]
            if t in keep:
                out.append((repo, t, True, "; ".join(keep[t]), r))
            else:
                why = "draft" if r["draft"] else "no files left" if not r.get("assets") else "older than the kept builds"
                out.append((repo, t, False, why, r))
    return out


def archived(index_rows, repo, rel):
    """'' when INDEX.tsv proves the release saved (release.json + every file, GitHub size and sha256), else why not"""
    have = {(r["asset"], int(r["size"]), r["sha256"]) for r in index_rows if r["repo"] == repo and r["tag"] == rel["tag_name"]}
    if not any(a == "release.json" for a, _, _ in have):
        return "release.json not archived"
    for a in rel.get("assets") or []:
        dig = (a.get("digest") or "").replace("sha256:", "")
        if not dig:
            return "%s: GitHub gives no sha256 digest" % a["name"]
        if (a["name"], a["size"], dig) not in have:
            return "%s not archived with size %d and sha256 %s" % (a["name"], a["size"], dig[:12])
    return ""


# ---------- the live state (only these functions touch the network)
def gh_json(path):
    r = subprocess.run(["gh", "api", "--paginate", path], capture_output=True, text=True)
    if r.returncode != 0:
        raise SystemExit("prune: gh api %s: %s" % (path, r.stderr.strip()[:300]))
    return json.loads(re.sub(r"\]\s*\[", ",", r.stdout.strip()) or "[]")


def fetch(url):
    r = subprocess.run(["curl", "-sSfL", "--retry", "4", "--connect-timeout", "20", "-m", "120", url], capture_output=True)
    if r.returncode != 0:
        raise SystemExit("prune: %s unreadable (curl %d): stopped, the plan needs every live file" % (url, r.returncode))
    return r.stdout.decode("utf-8")


def ref_files(tops, exclude=()):
    """the text files of the --refs trees (or files), minus the --exclude globs (derived copies: a site's copy of
    the GitHub release list names every release and must not keep them)"""
    out = []
    for top in tops:
        walk = [(os.path.dirname(top), [], [os.path.basename(top)])] if os.path.isfile(top) else os.walk(top)
        for root, dirs, files in walk:
            dirs[:] = [d for d in dirs if d not in (".git", "node_modules", "__pycache__")]
            for f in files:
                p = os.path.join(root, f)
                if f.endswith(TEXT) and not any(fnmatch.fnmatch(p, g) for g in exclude):
                    out.append(p)
    return sorted(out)


def live_state(ref_dirs, exclude=()):
    releases = {repo: gh_json("repos/%s/%s/releases?per_page=100" % (OWNER, repo)) for repo in REPOS}
    latest = {repo: gh_json("repos/%s/%s/releases/latest" % (OWNER, repo))["tag_name"] for repo in REPOS}
    refs, docs, manifests = {}, {}, {}
    for repo, rels in releases.items():
        for r in rels:
            if r["draft"] or parse(r["tag_name"]) is not None:
                continue
            for a in r.get("assets") or []:
                if a["name"].endswith(".json"):
                    docs[a["browser_download_url"]] = json.loads(fetch(a["browser_download_url"]))
    for u, d in docs.items():
        if "version_code" in d:
            manifests[u] = d
        refs_in_text(json.dumps(d), "live " + u.split("/releases/download/")[-1], refs)
    for u, d in docs.items():
        resolve_templates(d, manifests, "live " + u.split("/releases/download/")[-1], refs)
    for p in ref_files(ref_dirs, exclude):
        with open(p, encoding="utf-8", errors="replace") as fh:
            refs_in_text(fh.read(), p, refs)
    refs = {(rp, t): w for (rp, t), w in refs.items() if "{" not in t}
    return releases, latest, refs, docs


def report(plan, out_json=None):
    for repo in sorted({p[0] for p in plan}):
        rows = [p for p in plan if p[0] == repo]
        for _, t, k, why, r in sorted(rows, key=lambda p: (not p[2], p[1])):
            kind = "draft" if r["draft"] else "beta" if r["prerelease"] else "stable"
            print("%-6s %-16s %-44s %-6s %3d files %7.2f GB  %s" % ("KEEP" if k else "DELETE", repo, t, kind,
                  len(r.get("assets") or []), sum(a["size"] for a in r.get("assets") or []) / 1e9, why))
        nd = [p for p in rows if not p[2]]
        print("%s: %d releases, keep %d, delete %d (drafts %d, %.1f GB)" % (
            repo, len(rows), len(rows) - len(nd), len(nd), sum(1 for p in nd if p[4]["draft"]),
            sum(a["size"] for p in nd for a in p[4].get("assets") or []) / 1e9))
    if out_json:
        with open(out_json, "w") as f:
            json.dump([{"repo": p[0], "tag": p[1], "keep": p[2], "why": p[3]} for p in plan], f, indent=1)


def run(cmd, dry, quiet=False):
    if dry:
        print("DRY", " ".join(cmd))
        return 0
    return subprocess.run(cmd, capture_output=quiet).returncode


def apply(plan, index_rows, dry=False):
    """deletes the DELETE set; refuses the whole run when one release of it is not proven archived"""
    todo = [p for p in plan if not p[2]]
    missing = [(p[0], p[1], archived(index_rows, p[0], p[4])) for p in todo]
    missing = [m for m in missing if m[2]]
    if missing:
        for rp, t, why in missing:
            print("NOT_ARCHIVED %s %s: %s" % (rp, t, why))
        raise SystemExit("prune: %d release(s) of the DELETE set are not proven archived: nothing deleted" % len(missing))
    bad = 0
    for repo, t, _, _, r in todo:
        full = "%s/%s" % (OWNER, repo)
        if run(["gh", "release", "delete", t, "--repo", full, "--cleanup-tag", "--yes"], dry) != 0:
            print("DELETE_FAILED %s %s" % (repo, t))
            bad += 1
            continue
        # the exact ref (git/ref/...): git/refs/tags/<t> lists every tag that starts with t (v1.0 finds v1.0.14)
        if not dry and run(["gh", "api", "repos/%s/git/ref/tags/%s" % (full, t)], dry, quiet=True) == 0:
            if run(["gh", "api", "-X", "DELETE", "repos/%s/git/refs/tags/%s" % (full, t)], dry) != 0:
                print("TAG_LEFT %s %s" % (repo, t))
                bad += 1
                continue
        print("DELETED %s %s" % (repo, t), flush=True)
    return bad


def head(url):
    for args in (["-I"], ["-r", "0-0"]):
        r = subprocess.run(["curl", "-s", "-L", "-m", "60", "-o", "/dev/null", "-w", "%{http_code}", *args, url],
                           capture_output=True, text=True)
        if r.stdout.strip() in ("200", "206"):
            return "200"
    return r.stdout.strip() or "000"


def check(docs):
    urls = set()
    for d in docs.values():
        urls |= {u.rstrip(".,") for u in re.findall(r"https://github\.com/[^\s\"'<>]+", json.dumps(d)) if "{" not in u}
    with cf.ThreadPoolExecutor(12) as ex:
        res = dict(zip(sorted(urls), ex.map(head, sorted(urls))))
    bad = {u: c for u, c in res.items() if c != "200"}
    for u, c in sorted(bad.items()):
        print("BAD %s %s" % (c, u))
    print("live files %d, urls %d, 200: %d, bad: %d" % (len(docs), len(urls), len(urls) - len(bad), len(bad)))
    return len(bad)


def main(argv=None):
    ap = argparse.ArgumentParser(description="the retention rule of the GitHub releases (dry run by default)")
    ap.add_argument("mode", nargs="?", default="plan", choices=("plan", "apply", "check"))
    ap.add_argument("--refs", nargs="*", default=[], help="trees or files whose release URLs keep their releases")
    ap.add_argument("--exclude", nargs="*", default=[], help="globs of derived files under --refs to skip")
    ap.add_argument("--archive", help="INDEX.tsv of the archive (apply)")
    ap.add_argument("--json", help="write the plan as JSON")
    ap.add_argument("--dry-run", action="store_true", help="apply: print the gh calls only")
    a = ap.parse_args(argv)
    releases, latest, refs, docs = live_state(a.refs, a.exclude)
    if a.mode == "check":
        return 1 if check(docs) else 0
    plan = decide(releases, latest, refs)
    report(plan, a.json)
    if a.mode == "plan":
        print("dry run: nothing deleted (prune.py apply --archive INDEX.tsv deletes)")
        return 0
    if not a.archive:
        raise SystemExit("prune: apply needs --archive INDEX.tsv (every release saved first)")
    with open(a.archive, encoding="utf-8") as f:
        head_row = f.readline().rstrip("\n").split("\t")
        rows = [dict(zip(head_row, line.rstrip("\n").split("\t"))) for line in f if line.strip()]
    bad = apply(plan, rows, a.dry_run)
    if not a.dry_run and check(live_state([])[3]):
        bad += 1
    return 1 if bad else 0


if __name__ == "__main__":
    sys.exit(main())
