#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""Host test of tools/release/prune.py: the retention rule and the archive proof apply needs.
python3 tools/release/test/prune_test.py (no network: the live state is built here; gh is never called)."""
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(HERE, ".."))
import prune  # noqa: E402

passed = failed = 0


def eq(what, want, got):
    global passed, failed
    if want == got:
        passed += 1
    else:
        failed += 1
        print("FAIL %s: want %r, got %r" % (what, want, got))


def rel(tag, pre=True, draft=False, files=2, names=None):
    names = names or ["f%d.img" % i for i in range(files)]
    return {"tag_name": tag, "prerelease": pre, "draft": draft,
            "assets": [{"name": n, "size": 10 + i, "digest": "sha256:%064x" % (hash((tag, n)) & (2**256 - 1)),
                        "browser_download_url": "https://github.com/Project-Lumen-OS/x/releases/download/%s/%s" % (tag, n)}
                       for i, n in enumerate(names)]}


def kept(plan):
    return {(p[0], p[1]) for p in plan if p[2]}


def why(plan, tag):
    return [p[3] for p in plan if p[1] == tag][0]


def main():
    # parse: lines and version order (a stable after its own pre-releases, beta10 after beta9)
    eq("line of a beta", "alpha-hb", prune.parse("alpha-hb-1.0.10-beta36")[0])
    eq("line of the app's own versions", "", prune.parse("v1.0.14")[0])
    eq("two-part version", "", prune.parse("v1.0")[0])
    eq("channel tag is no version", None, prune.parse("alpha"))
    eq("index is no version", None, prune.parse("index"))
    eq("beta10 after beta9", True, prune.parse("a-1.0.10-beta10")[1] > prune.parse("a-1.0.10-beta9")[1])
    eq("stable after its betas", True, prune.parse("a-1.0.10")[1] > prune.parse("a-1.0.10-beta99")[1])
    eq("next minor after a stable", True, prune.parse("a-1.1.0-beta1")[1] > prune.parse("a-1.0.10")[1])

    rels = [
        rel("alpha", files=0, names=["update-alpha-beta.json", "update-alpha-beta.json.sig"]),  # channel
        rel("alpha-1.0.9", pre=False), rel("alpha-1.0.10", pre=False),
        rel("alpha-1.1.0-beta1"), rel("alpha-1.1.0-beta2"), rel("alpha-1.1.0-beta3"),
        rel("alpha-1.1.0-beta4", draft=True),  # a withdrawn wave: never current
        rel("beta-1.0.10-beta7"), rel("beta-1.0.10-beta8", files=0), rel("beta-1.0.10-beta9"),  # beta8 hollow
        rel("gamma-1.0.10-beta3"), rel("gamma-1.0.10", pre=False),  # the beta is older than the stable
        rel("delta-1.0.10-beta2"), rel("delta-1.0.10-beta1"),
        rel("odd-shape", draft=True),  # a draft with a non-version tag
    ]
    app = [rel("index", pre=False, names=["catalog-v2.json"]), rel("v1.0", pre=False), rel("v1.0.13", pre=False),
           rel("v1.0.14", pre=False), rel("v1.0.12", pre=False)]
    plan = prune.decide({"lumen-os": rels, "lumen-installer": app},
                        {"lumen-os": "alpha-1.0.10", "lumen-installer": "v1.0.14"},
                        {("lumen-os", "alpha-1.0.9"): {"live catalog"}})
    k = kept(plan)
    want = {("lumen-os", t) for t in ("alpha", "alpha-1.0.10", "alpha-1.0.9", "alpha-1.1.0-beta3", "alpha-1.1.0-beta2",
                                      "beta-1.0.10-beta9", "beta-1.0.10-beta7", "gamma-1.0.10",
                                      "delta-1.0.10-beta2", "delta-1.0.10-beta1")}
    want |= {("lumen-installer", t) for t in ("index", "v1.0.14", "v1.0.13")}
    eq("keep set", sorted(want), sorted(k))
    eq("deleted: older beta, draft, hollow, superseded beta, old installers", sorted(
        [("lumen-os", "alpha-1.1.0-beta1"), ("lumen-os", "alpha-1.1.0-beta4"), ("lumen-os", "beta-1.0.10-beta8"),
         ("lumen-os", "gamma-1.0.10-beta3"), ("lumen-os", "odd-shape"), ("lumen-installer", "v1.0"),
         ("lumen-installer", "v1.0.12")]), sorted((p[0], p[1]) for p in plan if not p[2]))
    eq("channel reason", "update channel", why(plan, "alpha"))
    eq("Latest reason", "Latest; newest stable", why(plan, "alpha-1.0.10"))
    eq("referenced reason", "named by live catalog", why(plan, "alpha-1.0.9"))
    eq("draft reason", "draft", why(plan, "alpha-1.1.0-beta4"))
    eq("hollow reason", "no files left", why(plan, "beta-1.0.10-beta8"))
    eq("a referenced draft... is kept", True, ("lumen-os", "alpha-1.1.0-beta4") in kept(prune.decide(
        {"lumen-os": rels}, {"lumen-os": "alpha-1.0.10"}, {("lumen-os", "alpha-1.1.0-beta4"): {"site"}})))
    eq("an unknown public tag shape is kept", True, ("lumen-os", "play-beta1") in kept(prune.decide(
        {"lumen-os": [rel("play-beta1")]}, {"lumen-os": ""}, {})))
    p2 = prune.decide({"lumen-os": rels + [rel("gamma-1.0.11", pre=False, draft=True)]}, {"lumen-os": ""},
                      {("lumen-installer", "alpha-1.1.0-beta1"): {"another repository"}})
    eq("a draft stable is no newest stable", (True, False), (("lumen-os", "gamma-1.0.10") in kept(p2),
                                                             ("lumen-os", "gamma-1.0.11") in kept(p2)))
    eq("a reference keeps only its own repository's tag", False, ("lumen-os", "alpha-1.1.0-beta1") in kept(p2))

    # a model whose slug changed: its old and new tags are one line (the registry's line_of), so the build before the
    # current one is kept under the old slug and nothing older stays behind as a line of its own
    slugs = [rel("oldname-1.0.10-beta3"), rel("oldname-1.0.10-beta4"), rel("newname-1.0.10-beta5")]
    p3 = prune.decide({"lumen-os": slugs}, {"lumen-os": ""}, {},
                      line_of=lambda repo, t, pre: "m" if pre in ("oldname", "newname") else pre)
    eq("one line under two slugs", [("lumen-os", "newname-1.0.10-beta5"), ("lumen-os", "oldname-1.0.10-beta4")],
       sorted(kept(p3)))
    eq("the registry's line: an old tag and a new tag of one model", True,
       prune.registry_line("lumen-os", "g0114-1.0.10-beta5", "g0114")
       == prune.registry_line("lumen-os", "rs30ultra-g0114-1.0.10-beta6", "rs30ultra-g0114") == "model g0114")
    eq("the registry's line: rs30ultra is the G0170's old slug", "model g0170",
       prune.registry_line("lumen-os", "rs30ultra-1.0.10-beta14", "rs30ultra"))

    # refs: release URLs in text, {version} templates through their channel file
    import tempfile
    t = tempfile.mkdtemp(prefix="prune_test.")
    os.makedirs(os.path.join(t, "content"))
    for f in ("content/releases.json", "content/pages.json", "a.md", "b.bin"):
        open(os.path.join(t, f), "w").close()
    eq("ref files minus the derived copies", ["a.md", "content/pages.json"],
       [os.path.relpath(p, t) for p in prune.ref_files([t], ["*/content/releases.json"])])
    eq("a single ref file", ["a.md"], [os.path.relpath(p, t) for p in prune.ref_files([os.path.join(t, "a.md")])])
    refs = {}
    prune.refs_in_text("see https://github.com/Project-Lumen-OS/lumen-os/releases/download/alpha-1.1.0-beta3/a.img. "
                       "and kmuradoff/lumen-os/releases/tag/alpha-1.0.9", "doc", refs)
    eq("text refs", [("lumen-os", "alpha-1.0.9"), ("lumen-os", "alpha-1.1.0-beta3")], sorted(refs))
    man = "https://github.com/Project-Lumen-OS/lumen-os/releases/download/alpha/update-alpha-beta.json"
    cat = {"models": [{"channels": {"beta": {"manifest": man, "release":
                       "https://github.com/Project-Lumen-OS/lumen-os/releases/download/alpha-{version}/"}}}]}
    refs = {}
    prune.resolve_templates(cat, {man: {"version": "1.1.0-beta3", "version_code": 3}}, "devices.json", refs)
    eq("template resolved", [("lumen-os", "alpha-1.1.0-beta3")], sorted(refs))
    try:
        prune.resolve_templates(cat, {}, "devices.json", {})
        eq("template without its channel file stops", "SystemExit", "no stop")
    except SystemExit:
        eq("template without its channel file stops", 1, 1)

    # apply: nothing is deleted unless every release of the DELETE set is proven archived
    r = rel("alpha-1.1.0-beta1")
    rows = [{"repo": "lumen-os", "tag": r["tag_name"], "asset": a["name"], "size": str(a["size"]),
             "sha256": a["digest"][7:]} for a in r["assets"]]
    eq("no release.json", "release.json not archived", prune.archived(rows, "lumen-os", r))
    rows.append({"repo": "lumen-os", "tag": r["tag_name"], "asset": "release.json", "size": "5", "sha256": "0" * 64})
    eq("proven", "", prune.archived(rows, "lumen-os", r))
    eq("other repo does not count", "release.json not archived", prune.archived(rows, "lumen-installer", r))
    bad = [dict(x) for x in rows]
    bad[0]["sha256"] = "1" * 64
    eq("wrong sha256 refused", True, "not archived" in prune.archived(bad, "lumen-os", r))
    bad = [dict(x) for x in rows]
    bad[1]["size"] = "999"
    eq("wrong size refused", True, "not archived" in prune.archived(bad, "lumen-os", r))
    eq("a missing file refused", True, "not archived" in prune.archived(rows[1:], "lumen-os", r))
    nod = rel("alpha-1.1.0-beta1")
    nod["assets"][0]["digest"] = None
    eq("no digest refused", True, "no sha256" in prune.archived(rows, "lumen-os", nod))
    eq("a hollow release needs only its release.json", "", prune.archived(
        [{"repo": "lumen-os", "tag": "h-1.0.1-beta1", "asset": "release.json", "size": "5", "sha256": "0" * 64}],
        "lumen-os", rel("h-1.0.1-beta1", files=0)))

    calls = []
    real_run = prune.run
    prune.run = lambda cmd, dry, quiet=False: calls.append(cmd) or 0
    try:
        p = [("lumen-os", r["tag_name"], False, "older", r), ("lumen-os", "alpha", True, "update channel", rels[0])]
        try:
            prune.apply(p, rows[:1], dry=True)
            eq("apply refuses an unarchived release", "SystemExit", "ran")
        except SystemExit:
            eq("apply refuses an unarchived release, before any call", [], calls)
        eq("apply deletes only the DELETE set", 0, prune.apply(p, rows, dry=True))
        eq("one gh call with --cleanup-tag", [["gh", "release", "delete", "alpha-1.1.0-beta1", "--repo",
                                              "Project-Lumen-OS/lumen-os", "--cleanup-tag", "--yes"]], calls)
        # a real run: the tag check asks for the exact ref; a tag gh left behind is deleted by the API
        calls.clear()
        left = {"alpha-1.1.0-beta1"}
        prune.run = lambda cmd, dry, quiet=False: calls.append(cmd) or (
            0 if cmd[:2] != ["gh", "api"] or cmd[2] == "-X" or cmd[2].rsplit("/", 1)[1] in left else 1)
        eq("real apply", 0, prune.apply(p, rows, dry=False))
        eq("exact ref check, then the API delete", [
            ["gh", "release", "delete", "alpha-1.1.0-beta1", "--repo", "Project-Lumen-OS/lumen-os", "--cleanup-tag", "--yes"],
            ["gh", "api", "repos/Project-Lumen-OS/lumen-os/git/ref/tags/alpha-1.1.0-beta1"],
            ["gh", "api", "-X", "DELETE", "repos/Project-Lumen-OS/lumen-os/git/refs/tags/alpha-1.1.0-beta1"]], calls)
        calls.clear()
        left.clear()
        eq("no API delete when the tag is gone", 0, prune.apply(p, rows, dry=False))
        eq("two calls only", 2, len(calls))
        prune.run = lambda cmd, dry, quiet=False: 1 if cmd[:3] == ["gh", "api", "-X"] else 0
        eq("a tag that cannot be deleted is red", 1, prune.apply(p, rows, dry=False))
    finally:
        prune.run = real_run
    print("prune_test: %d passed, %d failed" % (passed, failed))
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
