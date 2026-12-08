#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""gate_test.py: the one gate (tools/release/gate.py) names every change in every model it reaches, the same way for
each model. A scratch tree of hard links (a mutated file is replaced, never written through the link) gets one change
per mutant; gate.py check must name exactly the expected models:

  a core file of the one projector app   -> the models whose projector app takes it (Z9X, HB), no X50 model
  an X50 projector file                  -> the MT9681 models (X50, TITAN, RS30), no core-based model
  one model's menu layer                 -> that model only
  a shared build tool                    -> every model
  a released pin's PINS.sha256 row       -> the Z9X only
  a base APK fix of tools/base_patch     -> every model, named as that fix (its source, then its result pin)
  the services.jar fix of one base       -> the models of that base (build.conf framework=), named per base
and a recorded, unchanged tree is green for every model (records are made in the scratch tree: ignored inputs
differ between checkouts).
"""
import os
import re
import shutil
import subprocess
import sys
import tempfile

G = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", "..", ".."))
bad = []


def gate(root, cmd):
    return subprocess.run([sys.executable, "-B", os.path.join(root, "tools/release/gate.py"), "--root", root, cmd],
                          cwd=root, capture_output=True, text=True)


def check(root):
    r = gate(root, "check")
    changed = set(re.findall(r"^gate: (\S+) changed", r.stdout, re.M))
    return r.returncode, changed, r.stdout


def ok(cond, what, out=""):
    print(("ok   " if cond else "FAIL ") + what)
    if not cond:
        bad.append(what)
        print(out[-2500:])


def tree(dst):
    def link(src, d):
        try:
            os.link(src, d)
        except OSError:
            shutil.copy2(src, d)
    for e in ("apps", "devices", "vendors", "tools", "platform"):
        shutil.copytree(os.path.join(G, e), os.path.join(dst, e), symlinks=True, copy_function=link,
                        ignore=lambda d, names: [n for n in names if n == "__pycache__" or
                                                 (n == "build" and os.path.relpath(d, G).startswith("apps"))])
    for e in os.listdir(G):
        if not os.path.exists(os.path.join(dst, e)) and e not in (".git",):
            os.symlink(os.path.join(G, e), os.path.join(dst, e))
    rec = os.path.join(dst, "devices/_baseline/gate")   # gate.py record writes here: own files, never links
    for f in os.listdir(rec):
        p = os.path.join(rec, f)
        data = open(p, "rb").read()
        os.remove(p)
        open(p, "wb").write(data)
    subprocess.run(["git", "init", "-q", dst])


def replace(root, rel, fn):
    p = os.path.join(root, rel)
    s = open(p, encoding="utf-8").read()
    os.remove(p)                      # a new file: the hard link to the real tree is never written
    with open(p, "w", encoding="utf-8") as f:
        f.write(fn(s))


def members(*fams):
    out = set()
    for f in fams:
        r = subprocess.run([sys.executable, "-B", os.path.join(G, "tools/devices/layered.py"), "--members", G, f],
                           capture_output=True, text=True)
        out |= set(r.stdout.split())
    return out


def framework_of(root, models):
    """{model: the base of its services.jar fix (build.conf framework=)}"""
    sys.path.insert(0, os.path.join(G, "tools", "devices"))
    import layered  # noqa: E402
    return {c: layered.effective(os.path.join(root, "devices", c, "build.conf")).get("framework") for c in models}


def libs_cases():
    """put_libs: the native libs of a pinned app put into the tree of a commit, main's (the commit's pin record names
    them, taken by sha256 from the pin, the checkout or a sibling worktree) or the pin's own; a real git repo, no build"""
    import hashlib
    import zipfile
    sys.path.insert(0, os.path.join(G, "tools", "release"))
    import gate as g
    with tempfile.TemporaryDirectory(prefix="gate_libs_") as t:
        repo, d = os.path.join(t, "repo"), os.path.join(t, "at")
        lib = "apps/air/lib/arm64-v8a/liba.so"
        h = lambda b: hashlib.sha256(b).hexdigest()
        subprocess.run(["git", "init", "-q", repo], check=True)
        os.makedirs(os.path.join(repo, "devices/_baseline/arch"))
        os.makedirs(os.path.join(repo, "devices/m1/pins"))
        with zipfile.ZipFile(os.path.join(repo, "devices/m1/pins/Air.apk"), "w") as z:
            z.writestr("classes.dex", b"dex")
            z.writestr("lib/arm64-v8a/liba.so", b"pinlib")

        def commit(rows):
            open(os.path.join(repo, "devices/_baseline/arch/m1.ok"), "w").write(
                "# gate.py pins --record\n" + "".join("%s  %s\n" % r for r in rows))
            os.makedirs(os.path.join(repo, "apps/air/src"), exist_ok=True)
            open(os.path.join(repo, "apps/air/src/A.java"), "w").write("class A {}\n")
            subprocess.run(["git", "-C", repo, "add", "devices", "apps/air/src"], check=True)
            subprocess.run(["git", "-C", repo, "-c", "user.name=t", "-c", "user.email=t@t", "commit", "-q", "-m", "r"],
                           check=True)
            return subprocess.run(["git", "-C", repo, "rev-parse", "HEAD"], capture_output=True, text=True).stdout.strip()
        c_main = commit([(h(b"mainlib"), lib), (h(b"src"), "apps/air/src/A.java")])
        c_pin = commit([(h(b"pinlib"), lib)])
        c_none = commit([(h(b"src"), "apps/air/src/A.java")])
        p = g.PinRun.__new__(g.PinRun)
        p.root, p.folder, p.record, p.red = repo, "devices/m1/pins", "devices/_baseline/arch/m1.ok", 0
        p.log = open(os.path.join(t, "log"), "w")
        top = os.path.join(d, "apps/air/lib")
        os.makedirs(os.path.join(top, "x86"))
        open(os.path.join(top, "x86/stale.so"), "w").write("stale")
        got = lambda: {os.path.relpath(os.path.join(r, f), top): open(os.path.join(r, f), "rb").read()
                       for r, _, fs in os.walk(top) for f in fs}
        ok(not p.put_libs(d, "apps/air", "Air", c_main, True) and p.red == 1,
           "put_libs: red when main's library is neither in the pin nor in a checkout")
        os.makedirs(os.path.dirname(os.path.join(repo, lib)))
        open(os.path.join(repo, lib), "wb").write(b"oldlib")   # another build of the library at that path
        p.red = 0
        ok(not p.put_libs(d, "apps/air", "Air", c_main, True) and p.red == 1,
           "put_libs: red when the file at that path is another library (sha256 differs)")
        open(os.path.join(repo, lib), "wb").write(b"mainlib")   # untracked, as kt inputs fill leaves it
        os.chmod(os.path.join(repo, lib), 0o755)
        mode = lambda: os.stat(os.path.join(d, lib)).st_mode & 0o777
        p.red = 0
        ok(p.put_libs(d, "apps/air", "Air", c_main, True) and p.red == 0 and got() == {"arm64-v8a/liba.so": b"mainlib"}
           and mode() == 0o755, "put_libs: main's library by its sha256 from the checkout with its mode, the tree's old "
           "lib/ gone", str(got()))
        ok(p.put_libs(d, "apps/air", "Air", c_main, False) and got() == {"arm64-v8a/liba.so": b"pinlib"},
           "put_libs: the pin's own lib/ when the pin is rebuilt", str(got()))
        ok(p.put_libs(d, "apps/air", "Air", c_pin, True) and got() == {"arm64-v8a/liba.so": b"pinlib"} and
           mode() == 0o600, "put_libs: main's library from the pin when the sha256 matches, with the entry's mode",
           str(got()))
        os.remove(os.path.join(repo, lib))
        sib = os.path.join(t, "sib")
        subprocess.run(["git", "-C", repo, "worktree", "add", "-q", "--detach", sib, c_main], check=True)
        os.makedirs(os.path.dirname(os.path.join(sib, lib)))
        open(os.path.join(sib, lib), "wb").write(b"mainlib")
        ok(p.put_libs(d, "apps/air", "Air", c_main, True) and p.red == 0 and got() == {"arm64-v8a/liba.so": b"mainlib"},
           "put_libs: main's library from a sibling worktree", str(got()))
        ok(not p.put_libs(d, "apps/air", "Air", c_none, True) and p.red == 1,
           "put_libs: red when the commit's pin record names no library of the app")
        # at_commit wires it: before the build the commit's tree takes main's libs (MAIN) or the pin's
        os.makedirs(os.path.join(repo, "tools/devices"))
        open(os.path.join(repo, "tools/devices/assemble_app.py"), "w").write('print("apps/air")\n')
        p.w, p.spec, p.red, seen = os.path.join(t, "w"), {"native": ["Air"]}, 0, []
        os.makedirs(p.w)
        p.src_of = lambda tree, n, out: os.path.join(tree, "apps/air")

        def build(tree, src, out, vc, vn, key, bdir):
            seen.append(open(os.path.join(tree, lib), "rb").read())
            open(out, "wb").write(seen[-1])
            return True
        p.build = build
        a, b = p.at_commit("Air", c_main, "1", "1.0", "", main=True), p.at_commit("Air", c_main, "1", "1.0", "")
        ok(seen == [b"mainlib", b"pinlib"] and (a, b) == (h(b"mainlib"), h(b"pinlib")) and p.red == 0,
           "at_commit: the tree of a commit builds with main's libs or the pin's", str(seen))


def pending_cases():
    """the pending pin rows (gate.py pending, the records round's drain): the guard, a moved next.tsv row with its
    proof, a new row, the red cases, and the order of the rows' commits; in process, builds stubbed (no SDK, fast)"""
    import zipfile
    sys.path.insert(0, os.path.join(G, "tools", "release"))
    import gate as g
    with tempfile.TemporaryDirectory(prefix="gate_pending_") as t:
        # the guard: a scratch registry with the pins.tsv row of a made-up model
        os.makedirs(os.path.join(t, "devices/_baseline/gate"))
        os.makedirs(os.path.join(t, "devices/m1/pins"))
        os.makedirs(os.path.join(t, "tools/devices"))
        shutil.copy(os.path.join(G, "tools/devices/layered.py"), os.path.join(t, "tools/devices/layered.py"))
        open(os.path.join(t, "devices/_baseline/gate/pins.tsv"), "w").write(
            "# pins\nm1\tdevices/m1/pins\tdevices/_baseline/arch/m1.ok\tdevices/m1/pin_inputs.tsv\n")
        pend = os.path.join(t, "devices/m1/pins/pending.tsv")
        open(pend, "w").write("# app, branch, base, what\n\n")
        guard = lambda m: subprocess.run([sys.executable, "-B", os.path.join(G, "tools/release/gate.py"), "--root", t,
                                          "pending", "--model", m], capture_output=True, text=True)
        r = guard("m1")
        ok(r.returncode == 0 and "no pending pin rows" in r.stdout, "pending: comment rows only = no pending row", r.stdout)
        open(pend, "a").write("Z9xHome\tone\tabc\tapp: apps/home/src/A.java\n")
        r = guard("m1")
        ok(r.returncode == 1 and "PENDING m1 Z9xHome one abc" in r.stdout, "pending: a row refuses the release", r.stdout)
        r = guard("m2")
        ok(r.returncode == 0, "pending: a model without pins is never refused", r.stdout + r.stderr)
        ok(g.pending_rows(t, "devices/m1/pins") == [["Z9xHome", "one", "abc", "app: apps/home/src/A.java"]],
           "pending_rows: the rows without comments and blank lines")

        # the drain: a stubbed records round of two pinned apps
        def apk(name, **entries):
            p = os.path.join(t, name)
            with zipfile.ZipFile(p, "w") as z:
                for k, v in entries.items():
                    z.writestr(k.replace("_", "."), v)
            return p
        folder = "devices/m1/pins"
        pin_home = apk(folder + "/Z9xHome.apk", classes_dex="pin", resources_arsc="r")
        pin_setup = apk(folder + "/Z9xSetup.apk", classes_dex="setup", resources_arsc="s")
        base_home = apk("base_home.apk", classes_dex="base", resources_arsc="r")
        head_home = apk("head_home.apk", classes_dex="head", resources_arsc="r")
        head_setup = apk("head_setup.apk", classes_dex="setup2", resources_arsc="s2", new_xml="n")
        sha = g.sha_file
        open(os.path.join(t, folder, "PINS.sha256"), "w").write("%s  Z9xHome.apk\n%s  Z9xSetup.apk\n" % (
            sha(pin_home), sha(pin_setup)))
        nx = os.path.join(t, folder, "next.tsv")
        open(nx, "w").write("# next\nZ9xHome\tPINC\t%s\tolder reasons\n" % sha(base_home))
        w = os.path.join(t, "w")
        os.makedirs(w)
        calls = []   # (app, commit, key) of every stubbed build at a commit
        libs = []    # (app, commit, main): whose native libs each stubbed build took (main's at that commit, the pin's)

        def run(builds):
            p = g.PinRun.__new__(g.PinRun)
            p.root, p.c, p.folder, p.w, p.red, p.moves = t, "m1", folder, w, 0, {}
            p.spec = {"native": ["Z9xAirPlay"]}
            p.pend = [["Z9xHome", "one", "B0"], ["*", "two", "B1"]]
            p.log = open(os.path.join(w, "log"), "w")
            del calls[:]
            del libs[:]

            def at_commit(n, cm, vc, vn, key, main=False):
                calls.append((n, cm, key))
                libs.append((n, cm, main))
                src = builds.get((n, cm, main), builds.get((n, cm)))
                if not src:
                    return ""
                shutil.copy(src, os.path.join(w, n + ".at.apk"))
                return sha(src)
            p.at_commit = at_commit
            return p
        p = run({("Z9xHome", "B0"): base_home, ("Z9xHome", "PINC"): pin_home, ("Z9xSetup", "B0"): pin_setup})
        p.move("Z9xHome", "9", "1.0", "", "", head_home, "B0")
        p.move("Z9xSetup", "9", "1.0", "", "", head_setup, "B0")
        ok(p.red == 0 and set(p.moves) == {"Z9xHome", "Z9xSetup"}, "drain: both moved builds proven", open(
            os.path.join(w, "log")).read())
        ok(p.moves["Z9xHome"][:2] == ("PINC", sha(head_home)) and "one, two (pending rows, landed on main after B0)"
           in p.moves["Z9xHome"][2] and "differ from the B0 build: classes.dex" in p.moves["Z9xHome"][2],
           "drain: an existing row keeps its pin commit, names the branches and the zip entries", str(p.moves))
        ok(p.moves["Z9xSetup"][:2] == ("B0", sha(head_setup)) and p.moves["Z9xSetup"][2].startswith("two (") and
           "classes.dex, resources.arsc, new.xml" in p.moves["Z9xSetup"][2], "drain: a new row's pin commit is the base, "
           "only the * row's branch", str(p.moves))
        ok(("Z9xSetup", "B0", "") in calls and len([c for c in calls if c[0] == "Z9xSetup"]) == 1,
           "drain: the base build of a new row with the same key proves the pin once", str(calls))
        p.write_next(nx)
        rows = [ln.split("\t") for ln in open(nx).read().splitlines()]
        ok(rows[0] == ["# next"] and rows[1][:3] == ["Z9xHome", "PINC", sha(head_home)] and
           rows[1][3].startswith("older reasons; one, two") and rows[2][:3] == ["Z9xSetup", "B0", sha(head_setup)],
           "write_next: the row moved in place, the new row last", open(nx).read())
        open(nx, "w").write("# next\nZ9xHome\tPINC\t%s\tolder reasons\n" % sha(base_home))
        # red: the base does not build the accepted next-release APK; the pin does not rebuild from its commit
        p = run({("Z9xHome", "B0"): head_setup, ("Z9xHome", "PINC"): pin_home})
        p.move("Z9xHome", "9", "1.0", "", "", head_home, "B0")
        ok(p.red == 1 and not p.moves, "drain: red when main's base builds another APK than the accepted one")
        p = run({("Z9xHome", "B0"): base_home, ("Z9xHome", "PINC"): head_setup})
        p.move("Z9xHome", "9", "1.0", "", "", head_home, "B0")
        ok(p.red == 1 and not p.moves and ("Z9xHome", "PINC", "") in calls,
           "drain: red when the pin does not rebuild from its pin commit")
        p = run({("Z9xSetup", "B0"): base_home})
        p.move("Z9xSetup", "9", "1.0", "", "", head_setup, "B0")
        ok(p.red == 1 and not p.moves, "drain: red for a new row when the base does not rebuild the pin")
        # a native app (input spec 'native'): main's base builds with the libs main recorded there, the pin with its
        # own lib/ (the library moved on main after the release: the pin's lib/ is not main's)
        pin_air = apk(folder + "/Z9xAirPlay.apk", classes_dex="air", lib_so="pinlib")
        base_air = apk("base_air.apk", classes_dex="air2", lib_so="mainlib")
        wrong_air = apk("wrong_air.apk", classes_dex="air2", lib_so="pinlib")
        head_air = apk("head_air.apk", classes_dex="air3", lib_so="newlib")
        open(os.path.join(t, folder, "PINS.sha256"), "a").write("%s  Z9xAirPlay.apk\n" % sha(pin_air))
        open(nx, "a").write("Z9xAirPlay\tPINA\t%s\tolder reasons\n" % sha(base_air))
        built = {("Z9xAirPlay", "B0", True): base_air, ("Z9xAirPlay", "B0", False): wrong_air,
                 ("Z9xAirPlay", "PINA", False): pin_air, ("Z9xAirPlay", "PINA", True): wrong_air}
        p = run(built)
        p.move("Z9xAirPlay", "8", "1.0", "", "", head_air, "B0")
        ok(p.red == 0 and p.moves.get("Z9xAirPlay", ())[:2] == ("PINA", sha(head_air)) and
           "differ from the B0 build: classes.dex, lib.so" in p.moves["Z9xAirPlay"][2] and
           libs == [("Z9xAirPlay", "B0", True), ("Z9xAirPlay", "PINA", False)],
           "drain: a native app's base builds with main's libs, its pin with the pin's", open(
               os.path.join(w, "log")).read() + str(libs))
        open(nx, "w").write("# next\nZ9xHome\tPINC\t%s\tolder reasons\n" % sha(base_home))
        p = run({("Z9xAirPlay", "B0", True): pin_air, ("Z9xAirPlay", "B0", False): pin_air})
        p.move("Z9xAirPlay", "8", "1.0", "", "", head_air, "B0")
        ok(p.red == 0 and p.moves.get("Z9xAirPlay", ())[:2] == ("B0", sha(head_air)) and
           libs == [("Z9xAirPlay", "B0", True), ("Z9xAirPlay", "B0", False)],
           "drain: a new row of a native app rebuilds its pin at the base with the pin's libs", str(libs))
        p = run({("Z9xAirPlay", "B0", True): pin_air, ("Z9xAirPlay", "B0", False): wrong_air})
        p.move("Z9xAirPlay", "8", "1.0", "", "", head_air, "B0")
        ok(p.red == 1 and not p.moves, "drain: red for a native app's new row when the pin does not rebuild there")
        os.remove(os.path.join(t, folder, "Z9xAirPlay.apk"))
        open(os.path.join(t, folder, "PINS.sha256"), "w").write("%s  Z9xHome.apk\n%s  Z9xSetup.apk\n" % (
            sha(pin_home), sha(pin_setup)))
        libs_cases()
        # the oldest commit of the rows: the one every other one descends from
        repo = os.path.join(t, "repo")
        subprocess.run(["git", "init", "-q", repo])
        cm = []
        for i in range(3):
            subprocess.run(["git", "-C", repo, "-c", "user.name=t", "-c", "user.email=t@t", "commit", "-q",
                            "--allow-empty", "-m", str(i)])
            cm.append(subprocess.run(["git", "-C", repo, "rev-parse", "HEAD"], capture_output=True,
                                     text=True).stdout.strip())
        p.root = repo
        ok(p.oldest([cm[2], cm[0][:9], cm[1]]) == cm[0] and p.oldest([cm[1]]) == cm[1] and p.oldest(["nosuch"]) == "",
           "oldest: the full sha of the first commit of main among the rows")
        # the start of a pin run: a check is red while rows wait, the re-record takes them from the oldest row's commit
        p.red, p.rerecord = 0, False
        ok(p.take_pending([]) == ("", set()) and p.red == 0, "take_pending: no rows, nothing to do")
        ok(p.take_pending([["Z9xHome", "one", cm[1]]]) == ("", set()) and p.red == 1,
           "take_pending: a check is red while pin inputs wait for their record")
        p.red, p.rerecord, p.moves = 0, True, {"old": ()}
        got = p.take_pending([["Z9xHome", "one", cm[2], "app: x"], ["*", "two", cm[1], "build: y"]])
        ok(got == (cm[1], {"Z9xHome", "*"}) and p.red == 0 and p.moves == {} and [w[1] for w in p.pend] == [
            "one", "two"], "take_pending: the re-record takes every row from the oldest row's commit", str(got))
        # a green re-record: next.tsv rows written into the record, pending.tsv keeps its comments only
        p.root, p.moves = t, {"Z9xHome": ("PINC", sha(head_home), "one (pending rows)")}
        now = {}
        p.record_pending([["Z9xHome", "one", "B0"]], now)
        ok(open(pend).read() == "# app, branch, base, what\n", "record_pending: pending.tsv emptied, its comment kept",
           open(pend).read())
        ok(now == {folder + "/next.tsv": sha(nx)} and open(nx).read().splitlines()[1].split("\t")[:3] == [
            "Z9xHome", "PINC", sha(head_home)], "record_pending: the moved row written and in the record", str(now))
        ok(g.zip_diff(base_home, base_home) == [] and g.zip_diff(head_setup, pin_setup) == ["classes.dex",
                                                                                              "resources.arsc", "new.xml"],
           "zip_diff: equal APKs differ in nothing, a removed entry is named")


def main():
    if "--pending" in sys.argv[1:]:   # the pending pin rows only (the CI suite release_gate): fast, no records round
        pending_cases()
        print("gate_test: %s" % ("RED (%d)" % len(bad) if bad else "GREEN"))
        return 1 if bad else 0
    # the records of this host (ignored inputs such as pins and the boot animation differ between checkouts): every
    # case records its scratch tree first, then changes one file
    with tempfile.TemporaryDirectory(prefix="gate_test_") as t:
        tree(t)
        gate(t, "record")
        rc, ch, out = check(t)
        ok(rc == 0 and not ch, "a recorded tree is green for every model", out)
    all_models = set(re.findall(r"^gate: (\S+) GREEN", out, re.M))
    x50 = members("mt9681") & all_models
    rs30 = {c for c, b in framework_of(G, all_models).items() if b == "rs30"}
    core_models = {"g0082", "g0130"}   # Play 6 takes only listed core files (not AfAfter) yet
    cases = [
        ("a core file", "apps/LumenProjector/core/src/org/lumen/projector/AfAfter.java", lambda s: s + "\n",
         lambda c: core_models <= c and not (c & x50)),
        ("an X50 projector file", "vendors/xgimi/hal/mt9681-aidl/src/org/lumen/x50/projector/X50Features.java", lambda s: s + "\n",
         lambda c: c == x50),
        ("one model's menu layer", "devices/h0062/menu.json", lambda s: s.replace('"note": "', '"note": "x', 1),
         lambda c: c == {"h0062"}),
        ("a shared build tool", "apps/build_apk.sh", lambda s: s + "\n", lambda c: c == all_models),
        ("a pin row", "devices/g0082/pins/PINS.sha256",
         lambda s: re.sub(r"^[0-9a-f]{64}(  Z9xHome\.apk)$", "0" * 64 + r"\1", s, count=1, flags=re.M),
         lambda c: c == {"g0082"}),
        ("a base APK fix", "tools/base_patch/tvsettings_focus/SettingsPreferenceFragment.java", lambda s: s + "\n",
         lambda c: c == all_models, r"base_patch tvsettings_focus: rule \w+ -> \w+, same result pin"),
        ("a base APK fix's result pin", "tools/base_patch/patches.tsv",
         lambda s: s.replace("\t23cea268", "\t03cea268"), lambda c: c == all_models,
         r"base_patch tvsettings_focus: result 23cea268eea6 -> 03cea268eea6"),
        ("the services.jar fix of the rs30 base", "tools/base_patch/framework.tsv",
         lambda s: s.replace("\t54f5b825", "\t04f5b825"), lambda c: c == rs30,
         r"base_patch services_hdmi:rs30: result \w+ -> \w+"),
    ]
    for name, rel, fn, want, *msg in cases:
        with tempfile.TemporaryDirectory(prefix="gate_test_") as t:
            tree(t)
            gate(t, "record")
            replace(t, rel, fn)
            rc, ch, out = check(t)
            ok(rc == 1 and want(ch) and all(re.search(m, out) for m in msg),
               "%s names %s%s" % (name, " ".join(sorted(ch)) or "nothing", "".join(" (%s)" % m for m in msg)), out)
    print("gate_test: %s" % ("RED (%d)" % len(bad) if bad else "GREEN"))
    return 1 if bad else 0


if __name__ == "__main__":
    sys.exit(main())
