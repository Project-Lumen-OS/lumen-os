#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""Host test of tools/release/channel_guard.py: a channel never goes back to a lower version_code.
python3 tools/release/test/channel_guard_test.py (loopback only, a temp dir).

The live state alone decides, whatever made the kit file: only an exact 404 of the exact URL (no redirect) is a file
that is not there; every other answer, a redirect that ends in a 404 included, stops the publish. A file that is not
there is uploaded create-only (it must not replace a file that appeared since the check), a live one must go up in
version_code and keep its trial_only."""
import http.server
import json
import os
import subprocess
import sys
import shutil
import tempfile
import threading

HERE = os.path.dirname(os.path.abspath(__file__))
GUARD = os.path.join(HERE, "..", "channel_guard.py")
REL = os.path.join(HERE, "..")
MTAG = "chan-tag"   # the channel release of the CI cases: a neutral name, the guard and the fake gh read no model from it
G = os.path.abspath(os.path.join(HERE, "..", "..", ".."))
passed = failed = 0
os.environ["LUMEN_GUARD_RETRY_SLEEP"] = "0"   # the guard's retry pauses (3 s steps) are not what a test waits for


def eq(what, want, got):
    global passed, failed
    if want == got:
        passed += 1
    else:
        failed += 1
        print("FAIL %s: want %r, got %r" % (what, want, got))


def manifest(d, name, vc):
    p = os.path.join(d, name)
    with open(p, "w") as f:
        json.dump({"schema": 1, "version": "x", "version_code": vc}, f)
    return p


def guard(*args, env=None):
    r = subprocess.run([sys.executable, "-B", GUARD] + list(args), capture_output=True, text=True, env=env)
    return r.returncode, r.stdout + r.stderr


def main():
    t = tempfile.mkdtemp(prefix="channel_guard.")
    new, live = os.path.join(t, "new"), os.path.join(t, "live")
    os.makedirs(new)
    os.makedirs(live)
    b = manifest(new, "update-public-beta.json", 1010003)
    s = manifest(new, "update-public-beta.json.sig", 0)
    manifest(live, "update-public-beta.json", 1010002)
    rc, out = guard(b, s, "--live-dir", live)
    eq("newer passes", 0, rc)
    eq("newer says ok", True, "CHANNEL_GUARD_OK" in out and "1010003 > live 1010002" in out)
    manifest(live, "update-public-beta.json", 1010003)
    eq("equal passes (signed again)", 0, guard(b, "--live-dir", live)[0])
    manifest(live, "update-public-beta.json", 1010004)
    rc, out = guard(b, "--live-dir", live)
    eq("lower refused", 1, rc)
    eq("lower names both codes", True, "REFUSED" in out and "1010003 is below the live 1010004" in out)
    t2 = manifest(new, "update-x50-test.json", 1001013)
    rc, out = guard(t2, b, "--live-dir", live)
    eq("one lower file of two refuses the publish", 1, rc)
    eq("first publish passes", 0, guard(t2, "--live-dir", os.path.join(t, "none"))[0])
    with open(os.path.join(live, "update-x50-test.json"), "w") as f:
        f.write("<html>rate limited</html>")
    rc, out = guard(t2, "--live-dir", live)
    eq("unreadable live copy fails closed", 1, rc)
    bad = os.path.join(new, "update-bad.json")
    with open(bad, "w") as f:
        json.dump({"version_code": "1010003"}, f)
    eq("new version_code not a number", 1, guard(bad, "--live-dir", live)[0])
    eq("no source given", 1, guard(b)[0])
    eq("two sources given", 1, guard(b, "--live-dir", live, "--live-base", "http://127.0.0.1:9")[0])

    # --live-base: the live copies over HTTP, fetched with a fresh query, 404 = first publish
    seen = []

    class H(http.server.BaseHTTPRequestHandler):
        def do_GET(self):
            seen.append((self.path, self.headers.get("Cache-Control")))
            name = self.path.split("?")[0].lstrip("/")
            p = os.path.join(live, name)
            if not os.path.isfile(p):
                self.send_response(404)
                self.end_headers()
                return
            data = open(p, "rb").read()
            self.send_response(200)
            self.send_header("Content-Length", str(len(data)))
            self.end_headers()
            self.wfile.write(data)

        def log_message(self, format, *args):
            pass

    srv = http.server.ThreadingHTTPServer(("127.0.0.1", 0), H)
    threading.Thread(target=srv.serve_forever, daemon=True).start()
    base = "http://127.0.0.1:%d" % srv.server_address[1]
    manifest(live, "update-public-beta.json", 1010004)
    eq("live-base lower refused", 1, guard(b, "--live-base", base)[0])
    manifest(live, "update-public-beta.json", 1010002)
    eq("live-base newer passes", 0, guard(b, "--live-base", base)[0])
    eq("live-base 404 is a first publish", 0, guard(manifest(new, "update-new-beta.json", 5), "--live-base", base)[0])
    eq("live-base asks fresh", True, all("?guard=" in p and c == "no-cache" for p, c in seen))
    srv.shutdown()
    absent_rule()
    version_rule()
    trial_only_rule()
    put_rule()
    retry_rule()
    read_first_rule()
    boolean_rule()
    sticky_rule()
    sig_needs_json_rule()
    pairs_rule()
    scripts_rule()
    print("channel_guard passed=%d failed=%d" % (passed, failed))
    return 1 if failed else 0


def put(d, name, vc, **more):
    p = os.path.join(d, name)
    with open(p, "w") as f:
        json.dump(dict({"schema": 1, "version": "x", "version_code": vc}, **more), f)
    return p


def serve(live, redirects=None, errors=None):
    """the live copies of a dir over HTTP (404 for a missing one); redirects = {name: Location}, errors = {name: code}"""
    redirects = redirects or {}
    errors = errors or {}

    class H(http.server.BaseHTTPRequestHandler):
        def do_GET(self):
            name = self.path.split("?")[0].lstrip("/")
            p = os.path.join(live, name)
            if name in errors:
                self.send_response(errors[name])
                self.send_header("Content-Length", "0")
                self.end_headers()
            elif name in redirects:
                self.send_response(302)
                self.send_header("Location", redirects[name])
                self.send_header("Content-Length", "0")
                self.end_headers()
            elif not os.path.isfile(p):
                self.send_response(404)
                self.send_header("Content-Length", "0")
                self.end_headers()
            else:
                data = open(p, "rb").read()
                self.send_response(200)
                self.send_header("Content-Length", str(len(data)))
                self.end_headers()
                self.wfile.write(data)

        def log_message(self, format, *args):
            pass

    srv = http.server.ThreadingHTTPServer(("127.0.0.1", 0), H)
    threading.Thread(target=srv.serve_forever, daemon=True).start()
    return srv, "http://127.0.0.1:%d" % srv.server_address[1]


def absent_rule():
    """Only an exact 404 of the exact URL, no redirect, is a file that is not there (a first publish). A redirect that
    ends in a 404 (or a live file), a 5xx and an unreachable server stop the publish, with and without any marker of
    the kit: the guard in every mode, the preflight's save of the live files (--save-live) included."""
    t = tempfile.mkdtemp(prefix="channel_guard.absent.")
    kit, live, saved = os.path.join(t, "kit"), os.path.join(t, "live"), os.path.join(t, "saved")
    for d in (kit, live):
        os.makedirs(d)
    files = {n: put(kit, "update-%s.json" % n, 1001016, trial_only=False) for n in ("plain", "redir404", "redir200", "err500")}
    put(live, "update-other.json", 1001099, trial_only=True)
    srv, base = serve(live, {"update-redir404.json": "/gone.json", "update-redir200.json": "/update-other.json"},
                      {"update-err500.json": 500})
    try:
        rc, out = guard(files["plain"], "--live-base", base)
        eq("exact 404: a first publish", 0, rc)
        eq("exact 404 says absent", True, "not there" in out)
        rc, out = guard(files["redir404"], "--live-base", base)
        eq("a redirect that ends in 404 is not absent: refused", 1, rc)
        eq("the redirect refusal says so", True, "redirect" in out and "CHANNEL_GUARD_OK" not in out)
        rc, out = guard(files["redir200"], "--live-base", base)
        eq("a redirect to a live file, higher live code: refused", 1, rc)
        eq("the live file is judged (version)", True, "below the live 1001099" in out)
        rc, out = guard(files["err500"], "--live-base", base)
        eq("a 5xx: refused", 1, rc)
        srv2, dead = serve(live)
        srv2.shutdown()
        srv2.server_close()
        eq("no answer: refused", 1, guard(files["plain"], "--live-base", dead)[0])
        # the preflight's save of the live files: the same judgement, nothing is saved for a refused answer
        rc, out = guard(files["redir404"], "--live-base", base, "--save-live", saved)
        eq("save-live: redirect then 404 refused", 1, rc)
        eq("save-live: the refusal says redirect", True, "redirect" in out)
        rc, out = guard(files["plain"], "--live-base", base, "--save-live", saved)
        eq("save-live: exact 404 passes", 0, rc)
        eq("save-live: nothing saved for an absent file", False, os.path.exists(os.path.join(saved, "update-plain.json")))
        rc, out = guard(put(kit, "update-other.json", 1001100, trial_only=True), "--live-base", base, "--save-live", saved)
        eq("save-live: a live file passes", 0, rc)
        eq("save-live: the live bytes are saved for the rollback", open(os.path.join(live, "update-other.json"), "rb").read(),
           open(os.path.join(saved, "update-other.json"), "rb").read() if os.path.exists(os.path.join(saved, "update-other.json")) else None)
    finally:
        srv.shutdown()


def version_rule():
    """A live file (any way it was made, no marker anywhere): the new version_code is higher, or the very same file
    again (a rerun of a publish that went up already); the same code with other bytes, a lower code and a redirect to
    a live copy follow the same rule."""
    t = tempfile.mkdtemp(prefix="channel_guard.version.")
    kit, live = os.path.join(t, "kit"), os.path.join(t, "live")
    for d in (kit, live):
        os.makedirs(d)
    srv, base = serve(live, {"update-hop.json": "/update-hop-real.json"})
    try:
        for name, new, old, want in (("higher", 1001016, 1001015, 0), ("lower", 1001014, 1001015, 1)):
            f = put(kit, "update-%s.json" % name, new, trial_only=True)
            put(live, "update-%s.json" % name, old, trial_only=True)
            eq("version %s (URL)" % name, want, guard(f, "--live-base", base)[0])
            eq("version %s (dir)" % name, want, guard(f, "--live-dir", live)[0])
        f = put(kit, "update-same.json", 1001016, trial_only=True)
        shutil.copy(f, os.path.join(live, "update-same.json"))
        eq("the same file again passes (URL)", 0, guard(f, "--live-base", base)[0])
        eq("the same file again passes (dir)", 0, guard(f, "--live-dir", live)[0])
        put(live, "update-same.json", 1001016, trial_only=True, version="another build")
        rc, out = guard(f, "--live-base", base)
        eq("the same code with other bytes is refused (URL)", 1, rc)
        eq("the same code refusal says why", True, "same version_code" in out)
        eq("the same code with other bytes is refused (dir)", 1, guard(f, "--live-dir", live)[0])
        f = put(kit, "update-hop.json", 1001014, trial_only=True)
        put(live, "update-hop-real.json", 1001015, trial_only=True)
        eq("a redirect to a live copy is judged by it", 1, guard(f, "--live-base", base)[0])
    finally:
        srv.shutdown()


def trial_only_rule():
    """A channel file uploaded over a live one keeps the live trial_only (the install policy of the model): equal
    passes, any difference, or the key on one side only, is refused; files without the key (the updater files) are
    not touched by the rule."""
    t = tempfile.mkdtemp(prefix="channel_guard.trial.")
    kit, live = os.path.join(t, "kit"), os.path.join(t, "live")
    os.makedirs(kit)
    os.makedirs(live)
    srv, base = serve(live)
    try:
        for name, new, old, want in (("same-true", dict(trial_only=True), dict(trial_only=True), 0),
                                     ("same-false", dict(trial_only=False), dict(trial_only=False), 0),
                                     ("true-to-false", dict(trial_only=False), dict(trial_only=True), 1),
                                     ("false-to-true", dict(trial_only=True), dict(trial_only=False), 1),
                                     ("key-dropped", dict(), dict(trial_only=True), 1),
                                     ("key-added", dict(trial_only=False), dict(), 1),
                                     ("no-key-both", dict(), dict(), 0)):
            n = "update-%s.json" % name
            f = put(kit, n, 1001016, **new)
            put(live, n, 1001015, **old)
            rc, out = guard(f, "--live-dir", live)
            eq("trial_only %s (dir)" % name, want, rc)
            eq("trial_only %s (URL)" % name, want, guard(f, "--live-base", base)[0])
            if want:
                eq("trial_only %s says why" % name, True, "trial_only" in out and "REFUSED" in out)
    finally:
        srv.shutdown()


FAKE_GH = r"""#!/usr/bin/env python3
# a gh that keeps release assets in $FAKE_GH_STATE/<tag>/<name> and logs every call to $FAKE_GH_LOG; an upload without
# --clobber to a name that exists fails as gh does; FAKE_GH_APPEAR=<tag>/<name>: that asset is created by someone else
# at the moment of the upload call (the file that appears between the check and the upload); FAKE_GH_FAIL_ONCE=1: the first
# upload fails (FAKE_GH_CHANGE=<tag>/<name>=<file>: and that live copy changes then, no file: it is removed);
# FAKE_GH_SCRIPT=<entry>;<entry>...: the first upload calls fail, each applying its entry; FAKE_GH_POST=<entry>: applied
# right after a .json was uploaded
import fnmatch, json, os, shutil, sys
a = sys.argv[1:]
with open(os.environ["FAKE_GH_LOG"], "a") as f:
    f.write(" ".join(a) + "\n")
st = os.environ["FAKE_GH_STATE"]
def change(entry):   # <tag>/<name>=<file>: the live copy becomes that file now; no file: it is gone (as after a failed --clobber)
    rel, _, src = entry.partition("=")
    if rel and src:
        shutil.copy(src, os.path.join(st, rel))
    elif rel and os.path.exists(os.path.join(st, rel)):
        os.remove(os.path.join(st, rel))
def opt(n):
    return a[a.index(n) + 1] if n in a else None
if a[:2] == ["release", "upload"]:
    tag = a[2]
    d = os.path.join(st, tag)
    os.makedirs(d, exist_ok=True)
    sc = os.environ.get("FAKE_GH_SCRIPT", "").split(";") if os.environ.get("FAKE_GH_SCRIPT") else []
    cf = os.path.join(st, ".calls")
    k = int(open(cf).read()) if os.path.exists(cf) else 0
    if k < len(sc):    # the k-th upload call fails and applies the k-th entry
        open(cf, "w").write(str(k + 1))
        change(sc[k])
        sys.stderr.write("HTTP 502\n")
        sys.exit(1)
    if os.environ.get("FAKE_GH_FAIL_ONCE") and not os.path.exists(os.path.join(st, ".failed")):
        open(os.path.join(st, ".failed"), "w").close()
        change(os.environ.get("FAKE_GH_CHANGE", ""))
        sys.stderr.write("HTTP 502\n")
        sys.exit(1)
    ap = os.environ.get("FAKE_GH_APPEAR", "")
    if ap.startswith(tag + "/") and not os.path.exists(os.path.join(st, ap)):
        open(os.path.join(st, ap), "wb").write(b"someone else")
    skip, files = {"--repo"}, []
    i = 3
    while i < len(a):
        if a[i] == "--repo":
            i += 2
        elif a[i].startswith("-"):
            i += 1
        else:
            files.append(a[i])
            i += 1
    for p in files:
        dst = os.path.join(d, os.path.basename(p))
        if os.path.exists(dst) and "--clobber" not in a:
            sys.stderr.write("failed to upload %s: a release asset with the same name already exists\n" % p)
            sys.exit(1)
        shutil.copy(p, dst)
        if os.environ.get("FAKE_GH_POST") and dst.endswith(".json"):   # right after a .json went up, the live copy changes
            change(os.environ["FAKE_GH_POST"])
elif a[:2] == ["release", "download"]:
    d = os.path.join(st, a[2])
    for n in sorted(os.listdir(d)):
        if fnmatch.fnmatch(n, opt("--pattern")):
            shutil.copy(os.path.join(d, n), os.path.join(opt("--dir"), n))
elif a[:2] == ["release", "delete-asset"]:
    os.remove(os.path.join(st, a[2], a[3]))
elif a[:2] == ["release", "view"]:
    print(json.dumps({"isDraft": True, "assets": [{"name": n} for n in os.listdir(os.path.join(st, a[2]))]}))
"""


def fake_gh(t):
    """(bin dir, state dir, log file, env) of a gh that works on a directory instead of GitHub"""
    b, st, log = os.path.join(t, "bin"), os.path.join(t, "state"), os.path.join(t, "gh.log")
    os.makedirs(b)
    os.makedirs(st)
    with open(os.path.join(b, "gh"), "w") as f:
        f.write(FAKE_GH)
    os.chmod(os.path.join(b, "gh"), 0o755)
    open(log, "w").close()
    env = dict(os.environ, PATH=b + os.pathsep + os.environ["PATH"], FAKE_GH_STATE=st, FAKE_GH_LOG=log,
               https_proxy="http://127.0.0.1:9", HTTPS_PROXY="http://127.0.0.1:9", GH_TOKEN="x")
    env.pop("FAKE_GH_APPEAR", None)
    return b, st, log, env


def rd(path):
    return open(path, "rb").read() if os.path.exists(path) else None


def uploads(log):
    return [l for l in open(log).read().splitlines() if l.startswith("release upload")]


def put_rule():
    """The upload of a channel file whose live URL answered an exact 404 is create-only (no --clobber): an asset that
    appears between the check and the upload makes the upload fail, it is not replaced. A live file is replaced (its
    version and trial_only were checked) and a file that fails the check is not uploaded at all."""
    t = tempfile.mkdtemp(prefix="channel_guard.put.")
    kit = os.path.join(t, "kit")
    os.makedirs(kit)
    _, st, log, env = fake_gh(t)
    tag = os.path.join(st, "z9x-test")
    os.makedirs(tag)
    srv, base = serve(tag)
    names = ["update-rs20-beta.json", "update-rs20-beta.json.sig"]
    j, sg = put(kit, names[0], 1001016, trial_only=False), os.path.join(kit, names[1])
    open(sg, "wb").write(b"sig-new")
    args = [j, sg, "--live-base", base, "--put", "o/r", "z9x-test"]
    try:
        rc, out = guard(*args, env=env)
        eq("absent: uploaded", 0, rc)
        eq("absent: both files are there", [True, True], [os.path.isfile(os.path.join(tag, n)) for n in names])
        eq("absent: create-only, no --clobber", ([], 2), ([l for l in uploads(log) if "--clobber" in l], len(uploads(log))))
        for n in names:
            if os.path.exists(os.path.join(tag, n)):
                os.remove(os.path.join(tag, n))
        open(log, "w").close()
        env2 = dict(env, FAKE_GH_APPEAR="z9x-test/" + names[0])
        rc, out = guard(*args, env=env2)
        eq("an asset appeared after the check: the upload fails", 1, rc)
        eq("the asset that appeared is not replaced", b"someone else", rd(os.path.join(tag, names[0])))
        eq("the refusal says it appeared", True, "appeared" in out)
        eq("the upload that raced had no --clobber", ([], True), ([l for l in uploads(log) if "--clobber" in l], len(uploads(log)) >= 1))
        eq("nothing else went up after it", False, os.path.exists(os.path.join(tag, names[1])))
        # live file: higher version, same trial_only: replaced, with --clobber
        put(tag, names[0], 1001015, trial_only=False)
        open(os.path.join(tag, names[1]), "wb").write(b"sig-old")
        open(log, "w").close()
        rc, out = guard(*args, env=env)
        eq("live and higher: uploaded", 0, rc)
        eq("live: replaced", [1001016, b"sig-new"],
           [json.loads(rd(os.path.join(tag, names[0])))["version_code"], rd(os.path.join(tag, names[1]))])
        eq("live: --clobber", len(uploads(log)), len([l for l in uploads(log) if "--clobber" in l]))
        # a rerun after the .json went up and the .sig did not: the .json is the very same file (nothing uploaded for
        # it), the .sig is created (no --clobber)
        os.remove(os.path.join(tag, names[1]))
        open(log, "w").close()
        rc, out = guard(*args, env=env)
        eq("rerun with the sig missing: uploaded", 0, rc)
        eq("rerun: only the .sig goes up, create-only", [False], [("--clobber" in l) for l in uploads(log)])
        eq("rerun: it is the .sig", True, len(uploads(log)) == 1 and uploads(log)[0].split()[3].endswith(names[1]))
        # live file: trial_only differs: nothing goes up
        put(tag, names[0], 1001000, trial_only=True)
        open(log, "w").close()
        rc, out = guard(*args, env=env)
        eq("live with another trial_only: refused", 1, rc)
        eq("refused: no upload call", [], uploads(log))
        # a .sig without its judged channel file is not uploaded
        eq("a sig alone is refused", 1, guard(sg, "--live-base", base, "--put", "o/r", "z9x-test", env=env)[0])
    finally:
        srv.shutdown()


def retry_rule():
    """Every upload attempt, a retry too, runs the whole live check again first. A first attempt that fails and a live
    state that changed since stops the publish: a live file that went higher or got another trial_only is not replaced,
    an absent file that appeared is not replaced; an unchanged state retries (create-only when it was absent); a
    --clobber that failed after gh deleted the asset (absent now) goes on, create-only."""
    t = tempfile.mkdtemp(prefix="channel_guard.retry.")
    kit = os.path.join(t, "kit")
    os.makedirs(kit)
    _, st, log, env0 = fake_gh(t)
    tag = os.path.join(st, "z9x-test")
    os.makedirs(tag)
    srv, base = serve(tag)
    name = "update-rs20-beta.json"
    j = put(kit, name, 1001016, trial_only=False)
    other = os.path.join(t, "changed")
    args = [j, "--live-base", base, "--put", "o/r", "z9x-test"]

    def case(live_vc, change=None, **changed):
        for n in os.listdir(tag):
            os.remove(os.path.join(tag, n))
        if os.path.exists(os.path.join(st, ".failed")):
            os.remove(os.path.join(st, ".failed"))
        if live_vc:
            put(tag, name, live_vc, trial_only=False)
        env = dict(env0, FAKE_GH_FAIL_ONCE="1")
        if change == "file":
            put(t, "changed", **changed)
            env["FAKE_GH_CHANGE"] = "z9x-test/%s=%s" % (name, other)
        elif change == "gone":
            env["FAKE_GH_CHANGE"] = "z9x-test/" + name
        open(log, "w").close()
        rc, out = guard(*args, env=env)
        return rc, out, rd(os.path.join(tag, name)), uploads(log)
    try:
        rc, out, live, ups = case(1001015)
        eq("retry, live unchanged: goes on", (0, 2, 1001016), (rc, len(ups), json.loads(live)["version_code"] if live else None))
        rc, out, live, ups = case(1001015, "file", vc=1001099, trial_only=False)
        eq("retry, the live file went higher: stopped", (1, 1), (rc, len(ups)))
        eq("the higher live file is kept", 1001099, json.loads(live)["version_code"] if live else None)
        rc, out, live, ups = case(1001015, "file", vc=1001015, trial_only=True)
        eq("retry, the live trial_only changed: stopped", (1, 1), (rc, len(ups)))
        eq("the changed live file is kept", True, bool(live) and json.loads(live)["trial_only"] is True)
        rc, out, live, ups = case(None)
        eq("retry of a create-only upload: goes on, still no --clobber", (0, 2, []), (rc, len(ups), [l for l in ups if "--clobber" in l]))
        rc, out, live, ups = case(None, "file", vc=1001001, trial_only=False)
        eq("retry, the absent file appeared: stopped, not replaced", (1, 1), (rc, len(ups)))
        eq("the appeared file is kept", 1001001, json.loads(live)["version_code"] if live else None)
        rc, out, live, ups = case(1001015, "gone")
        eq("a failed --clobber that left it absent: create-only", (0, 2, 1001016), (rc, len(ups), json.loads(live)["version_code"] if live else None))
        eq("the second attempt has no --clobber", [True, False], ["--clobber" in l for l in ups])
    finally:
        srv.shutdown()


def read_first_rule():
    """The live state of the .json AND its .sig is read, and every check done, before the first write: an unreadable
    answer for the .sig, or for the .json, stops with nothing uploaded (no replacement .json without its .sig read)."""
    t = tempfile.mkdtemp(prefix="channel_guard.first.")
    kit = os.path.join(t, "kit")
    os.makedirs(kit)
    _, st, log, env = fake_gh(t)
    tag = os.path.join(st, "z9x-test")
    os.makedirs(tag)
    names = ["update-rs20-beta.json", "update-rs20-beta.json.sig"]
    j, sg = put(kit, names[0], 1001016, trial_only=False), os.path.join(kit, names[1])
    open(sg, "wb").write(b"sig-new")
    args = [j, sg, "--put", "o/r", "z9x-test"]
    for what, live_json, errors in (("sig 500, json absent", None, {names[1]: 500}),
                                    ("sig 500, json live", 1001015, {names[1]: 500}),
                                    ("sig redirected to a 404, json absent", None, {}),
                                    ("json 500", 1001015, {names[0]: 500})):
        for n in os.listdir(tag):
            os.remove(os.path.join(tag, n))
        if live_json:
            put(tag, names[0], live_json, trial_only=False)
        srv, base = serve(tag, {names[1]: "/gone"} if "redirected" in what else None, errors)
        open(log, "w").close()
        try:
            rc, out = guard(*args[:2], "--live-base", base, *args[2:], env=env)
        finally:
            srv.shutdown()
        eq("%s: stopped" % what, 1, rc)
        eq("%s: nothing uploaded" % what, [], uploads(log))
        eq("%s: the live .json is untouched" % what, live_json, json.loads(rd(os.path.join(tag, names[0])))["version_code"] if rd(os.path.join(tag, names[0])) else None)


def boolean_rule():
    """trial_only is a JSON boolean where a file has it, compared by type and value: 1 is not true, 0 is not false,
    a string or null is refused, on either side and for a first publish too. A live file that is the very same bytes
    is a no-op: nothing is uploaded for it (and a .sig that is the same too)."""
    t = tempfile.mkdtemp(prefix="channel_guard.bool.")
    kit, live = os.path.join(t, "kit"), os.path.join(t, "live")
    os.makedirs(kit)
    os.makedirs(live)
    srv, base = serve(live)
    try:
        for i, (new, old, want) in enumerate(((True, True, 0), (False, False, 0), (1, True, 1), (True, 1, 1), (0, False, 1),
                                              (False, 0, 1), (1, 1, 1), ("true", True, 1), (None, None, 1), (1.0, True, 1))):
            n = "update-bool%d.json" % i
            f = put(kit, n, 1001016, trial_only=new)
            put(live, n, 1001015, trial_only=old)
            rc, out = guard(f, "--live-dir", live)
            eq("trial_only %r over %r (dir)" % (new, old), want, rc)
            eq("trial_only %r over %r (URL)" % (new, old), want, guard(f, "--live-base", base)[0])
            if want:
                eq("trial_only %r over %r says why" % (new, old), True, "trial_only" in out)
        f = put(kit, "update-first.json", 1001016, trial_only=1)
        eq("a first file with trial_only 1 is refused", 1, guard(f, "--live-base", base)[0])
    finally:
        srv.shutdown()
    # the very same file: no upload at all
    _, st, log, env = fake_gh(t + "/gh")
    tag = os.path.join(st, "z9x-test")
    os.makedirs(tag)
    srv, base = serve(tag)
    try:
        names = ["update-rs20-beta.json", "update-rs20-beta.json.sig"]
        j, sg = put(kit, names[0], 1001016, trial_only=False), os.path.join(kit, names[1])
        open(sg, "wb").write(b"sig-new")
        for n, src in zip(names, (j, sg)):
            shutil.copy(src, os.path.join(tag, n))
        rc, out = guard(j, sg, "--live-base", base, "--put", "o/r", "z9x-test", env=env)
        eq("the very same file again: passes", 0, rc)
        eq("the very same file again: nothing uploaded", [], uploads(log))
        eq("the very same file again: reported", True, "nothing uploaded" in out and "unchanged" in out)
    finally:
        srv.shutdown()


def sticky_rule():
    """Absence is sticky for the whole run. A .sig that was absent at the first read and appears (another's bytes)
    while the .json goes up is not replaced; a live .json whose --clobber failed and left it absent is then created
    only, never --clobber again: when it appears (another's) before the next attempt the run stops."""
    t = tempfile.mkdtemp(prefix="channel_guard.sticky.")
    kit = os.path.join(t, "kit")
    os.makedirs(kit)
    _, st, log, env0 = fake_gh(t)
    tag = os.path.join(st, "z9x-test")
    os.makedirs(tag)
    srv, base = serve(tag)
    names = ["update-rs20-beta.json", "update-rs20-beta.json.sig"]
    j, sg = put(kit, names[0], 1001016, trial_only=False), os.path.join(kit, names[1])
    open(sg, "wb").write(b"sig-new")
    args = [j, sg, "--live-base", base, "--put", "o/r", "z9x-test"]
    try:
        rc, out = guard(*args, env=dict(env0, FAKE_GH_APPEAR="z9x-test/" + names[1]))
        eq("the .sig appeared while the .json went up: stopped", 1, rc)
        eq("the .sig that appeared is not replaced", b"someone else", rd(os.path.join(tag, names[1])))
        eq("nothing was uploaded with --clobber, no .sig call", ([], 1), ([l for l in uploads(log) if "--clobber" in l], len(uploads(log))))
        for n in os.listdir(tag):
            os.remove(os.path.join(tag, n))
        open(log, "w").close()
        put(tag, names[0], 1001015, trial_only=False)
        put(t, "other", 1001001, trial_only=False)
        script = "z9x-test/%s;z9x-test/%s=%s" % (names[0], names[0], os.path.join(t, "other"))
        rc, out = guard(*args, env=dict(env0, FAKE_GH_SCRIPT=script))
        eq("failed --clobber, then the file appeared: stopped", 1, rc)
        eq("the first attempt replaces, the second is create-only, no third",
           [True, False], ["--clobber" in l for l in uploads(log)])
        eq("the file that appeared is kept", 1001001, json.loads(rd(os.path.join(tag, names[0])))["version_code"])
        eq("no .sig was written", None, rd(os.path.join(tag, names[1])))
    finally:
        srv.shutdown()


def sig_needs_json_rule():
    """A .sig is written only while the live .json is the candidate .json (the one just uploaded, or the identical one
    that was there): removed, changed or restored to anything else, the .sig is not written and the run fails."""
    t = tempfile.mkdtemp(prefix="channel_guard.sigjson.")
    kit = os.path.join(t, "kit")
    os.makedirs(kit)
    _, st, log, env0 = fake_gh(t)
    tag = os.path.join(st, "z9x-test")
    os.makedirs(tag)
    srv, base = serve(tag)
    names = ["update-rs20-beta.json", "update-rs20-beta.json.sig"]
    j, sg = put(kit, names[0], 1001016, trial_only=False), os.path.join(kit, names[1])
    open(sg, "wb").write(b"sig-new")
    put(t, "older", 1001015, trial_only=False)
    put(t, "higher", 1001099, trial_only=False)
    args = [j, sg, "--live-base", base, "--put", "o/r", "z9x-test"]
    try:
        for live, post, what in ((False, "", "removed"), (False, "=" + os.path.join(t, "older"), "restored to an older one"),
                                 (False, "=" + os.path.join(t, "higher"), "changed to a higher one"),
                                 (True, "", "removed (live before)"), (True, "=" + os.path.join(t, "older"), "restored (live before)")):
            for n in os.listdir(tag):
                os.remove(os.path.join(tag, n))
            if live:
                put(tag, names[0], 1001015, trial_only=False)
            open(log, "w").close()
            rc, out = guard(*args, env=dict(env0, FAKE_GH_POST="z9x-test/" + names[0] + post))
            eq("json %s before the .sig: fails" % what, True, rc != 0 and "CHANNEL_GUARD_OK" not in out)
            eq("json %s before the .sig: no .sig written" % what, (None, 1), (rd(os.path.join(tag, names[1])), len(uploads(log))))
    finally:
        srv.shutdown()


def pairs_rule():
    """An empty set, or a set with an orphan .sig (no .json of its own beside it), checks no manifest and is refused
    in every mode; with --pairs (the publish workflow, the kit) every .json also needs its .sig and nothing else may
    be in the set. A draft with a .sig and no .json, or a .json and no .sig, fails the workflow's preflight, which
    runs before the draft is published."""
    t = tempfile.mkdtemp(prefix="channel_guard.pairs.")
    kit, live = os.path.join(t, "kit"), os.path.join(t, "live")
    os.makedirs(kit)
    os.makedirs(live)
    j, s = put(kit, "update-x50-beta.json", 1001016, trial_only=False), os.path.join(kit, "update-x50-beta.json.sig")
    other = os.path.join(kit, "update-x50-test.json.sig")
    notes = os.path.join(kit, "notes.txt")
    for p in (s, other, notes):
        open(p, "wb").write(b"x")
    for what, args, want, why in (("a sig alone", [s], 1, "orphan"), ("no .json at all", [notes], 1, "no channel .json"),
                                  ("a sig of another .json beside a .json", [j, other], 1, "orphan"),
                                  ("a .json alone, no --pairs (the staging check)", [j], 0, ""),
                                  ("a pair, no --pairs", [j, s], 0, ""),
                                  ("--pairs, a .json alone", [j, "--pairs"], 1, "no update-x50-beta.json.sig"),
                                  ("--pairs, a sig alone", [s, "--pairs"], 1, "orphan"),
                                  ("--pairs, a stray file", [j, s, notes, "--pairs"], 1, "notes.txt"),
                                  ("--pairs, a pair", [j, s, "--pairs"], 0, "")):
        rc, out = guard(*args, "--live-dir", live)
        eq("pairs: %s" % what, (want, True), (rc, why in out and (rc != 0 or "CHANNEL_GUARD_OK" in out)))


def scripts_rule():
    """No marker and no probe of its own in the scripts: publish.sh and stage_release.py leave the judgement to the
    guard (live state, every mode), and nothing uploads a channel file with --clobber that the guard did not judge."""
    pub = open(os.path.join(REL, "publish.sh"), encoding="utf-8").read()
    eq("publish.sh: no curl probe of the channel files", False, "c1$c2" in pub or "curl -sL -m 60 -o /dev/null" in pub)
    eq("publish.sh: the guard saves the live files and puts the new ones",
       True, "--save-live" in pub and "--put" in pub)
    eq("publish.sh: no --clobber upload of a channel file",
       [], [l for l in pub.splitlines() if "--clobber" in l and "die " not in l and ("MANIFEST_TAG" in l or "channel/" in l)])
    stage = open(os.path.join(G, "tools", "gradle", "stage_release.py"), encoding="utf-8").read()
    eq("stage_release.py asks the guard with the live URL", True, "channel_guard.py" in stage and "--live-base" in stage)
    for n, text in (("publish.sh", pub), ("stage_release.py", stage), ("channel_guard.py", open(GUARD, encoding="utf-8").read()),
                    ("ota.sh", open(os.path.join(REL, "ota.sh"), encoding="utf-8").read())):
        eq("%s: no first-file marker" % n, False, "first_channel_files" in text)


if __name__ == "__main__":
    sys.exit(main())
