#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""store_gate_test.py: tools/release/store_gate.py, the Store side of a release of a bare image. Catalogs signed with a
throwaway key (openssl), files and a local web server: every app of the table in store/v3 as a preinstalled app where
v3 names the model and in store/v4 as an app the Store installs, at least its min_version_code; a bad signature, a
missing entry, an old build, the wrong kind or format is red; publish.sh runs the gate before anything goes out."""
import functools
import http.server
import json
import os
import subprocess
import sys
import tempfile
import threading

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(os.path.dirname(os.path.dirname(HERE)))
GATE = os.path.join(ROOT, "tools", "release", "store_gate.py")
sys.path.insert(0, os.path.join(ROOT, "tools", "release"))
import store_gate  # noqa: E402

FAILED = []


def ok(cond, what):
    print(("ok " if cond else "FAIL ") + what)
    if not cond:
        FAILED.append(what)


def build(vc, models):
    return {"version_code": vc, "version_name": "1.%d" % vc, "url": "https://example.org/a-%d.apk" % vc,
            "sha256": "0" * 64, "size": 10, "signer": "1" * 64, "models": models, "min_os": "1.0.10-beta40",
            "min_os_code": 1001040}


def entry(id_, pkg, pre, builds, kind="app"):
    return {"id": id_, "package": pkg, "kind": kind, "level": "optional", "preinstalled": pre,
            "name": {"en": id_}, "builds": builds}


def v3(a=5, b=2, models=("m1",)):
    return {"format": 3, "serial": 9, "modules": [
        entry("alpha", "org.example.alpha", True, [build(a, list(models))]),
        entry("beta", "org.example.beta", True, [build(b, ["*"])]),
        entry("other", "org.example.other", False, [build(1, ["m1"])], kind="module")]}


def v4(a=5, b=2, models=("m1",), pre_b=False):
    return {"format": 4, "serial": 10, "modules": [
        entry("alpha", "org.example.alpha", False, [build(a, list(models))]),
        entry("beta", "org.example.beta", pre_b, [build(b, ["*"])])]}


def main():
    t = tempfile.mkdtemp(prefix="store_gate_test.")
    key, cert = os.path.join(t, "k.pem"), os.path.join(t, "c.pem")
    subprocess.run(["openssl", "req", "-x509", "-newkey", "rsa:2048", "-nodes", "-keyout", key, "-out", cert,
                    "-days", "2", "-subj", "/CN=store gate test"], check=True, capture_output=True)
    table = os.path.join(t, "bare.tsv")
    open(table, "w").write("# id\tpackage\tmin_version_code\twhat\nalpha\torg.example.alpha\t5\tA\n"
                           "beta\torg.example.beta\t2\tB\n")

    def put(name, cat, sign=True, tamper=False):
        p = os.path.join(t, name)
        os.makedirs(os.path.dirname(p), exist_ok=True)
        open(p, "w").write(json.dumps(cat, indent=1))
        if sign:
            subprocess.run(["openssl", "dgst", "-sha256", "-sign", key, "-out", p + ".sig", p], check=True)
        if tamper:
            open(p, "a").write(" ")
        return p

    def run(code, a3, a4, *extra):
        r = subprocess.run([sys.executable, "-B", GATE, code, "--v3", a3, "--v4", a4, "--cert", cert, "--table", table]
                           + list(extra), capture_output=True, text=True)
        return r.returncode, r.stdout + r.stderr

    good3, good4 = put("good/v3.json", v3()), put("good/v4.json", v4())
    rc, out = run("m1", good3, good4)
    ok(rc == 0 and "STORE_GATE_OK m1" in out, "every app in v3 (preinstalled) and v4 (installable): the release may go")

    rc, out = run("m1", put("old/v3.json", v3(a=4)), good4)
    ok(rc == 1 and "store/v3: alpha for m1 is 4, needs 5 or newer" in out,
       "v3 offers no update above the image's copy: red (no unit would take a Store copy)")
    rc, out = run("m1", good3, put("nob/v4.json", {"format": 4, "serial": 10, "modules": v4()["modules"][:1]}))
    ok(rc == 1 and "store/v4: beta (org.example.beta) is not an app the Store installs" in out,
       "an app missing in v4: red (the bare image's Store could not install it)")
    rc, out = run("m1", good3, put("pre/v4.json", v4(pre_b=True)))
    ok(rc == 1 and "store/v4: beta (org.example.beta) is not an app the Store installs" in out,
       "v4 lists the app as preinstalled: red (a bare image does not carry it)")
    rc, out = run("m1", put("inst/v3.json", {"format": 3, "serial": 9, "modules": [
        entry("alpha", "org.example.alpha", False, [build(5, ["m1"])]), v3()["modules"][1]]}), good4)
    ok(rc == 1 and "store/v3: alpha (org.example.alpha) is not a preinstalled app" in out,
       "v3 lists the app as one to install: red (format 3 Stores refuse it)")
    rc, out = run("m2", good3, good4)
    ok(rc == 1 and "store/v4: alpha has no build for m2" in out and "store/v3" not in out,
       "a model v3 never names needs no v3 entry, but v4 must have its build")
    rc, out = run("m2", good3, put("m2/v4.json", v4(models=("m1", "m2"))))
    ok(rc == 0, "a model only v4 names: green once v4 has its builds")
    rc, out = run("m1", put("bad/v3.json", v3(), tamper=True), good4)
    ok(rc == 1 and "store/v3: no catalog signed by the module key" in out, "a catalog its signature does not cover: red")
    rc, out = run("m1", put("nosig/v3.json", v3(), sign=False), good4)
    ok(rc == 1 and "store/v3: no catalog signed by the module key" in out, "a catalog without its .sig: red")
    rc, out = run("m1", good3, os.path.join(t, "absent.json"))
    ok(rc == 1 and "store/v4: no catalog signed by the module key" in out, "no v4 catalog yet: red")
    rc, out = run("m1", good3, put("f3/v4.json", dict(v4(), format=3)))
    ok(rc == 1 and "store/v4: format 3, not 4" in out, "v4 holds a format 3 catalog: red")

    # the live path: URL/v3/catalog.json and URL/v4/catalog.json with their signatures, from a web server
    web = os.path.join(t, "web")
    put("web/v3/catalog.json", v3())
    put("web/v4/catalog.json", v4())
    class Quiet(http.server.SimpleHTTPRequestHandler):
        tired = 0   # so many requests get no answer but 503

        def do_GET(self):
            if Quiet.tired:
                Quiet.tired -= 1
                self.send_error(503)
            else:
                super().do_GET()

        def log_message(self, *a):
            pass

    srv = http.server.ThreadingHTTPServer(("127.0.0.1", 0), functools.partial(Quiet, directory=web))
    threading.Thread(target=srv.serve_forever, daemon=True).start()
    base = "http://127.0.0.1:%d" % srv.server_address[1]
    r = subprocess.run([sys.executable, "-B", GATE, "m1", "--live-base", base, "--cert", cert, "--table", table],
                       capture_output=True, text=True)
    ok(r.returncode == 0 and "STORE_GATE_OK m1" in r.stdout, "the live catalogs read from the server: green")
    Quiet.tired = 2
    r = subprocess.run([sys.executable, "-B", GATE, "m1", "--live-base", base, "--cert", cert, "--table", table],
                       capture_output=True, text=True, env=dict(os.environ, STORE_GATE_PAUSE="0"))
    ok(r.returncode == 0 and Quiet.tired == 0, "a server that is busy twice is asked again: green")
    Quiet.tired = 99
    r = subprocess.run([sys.executable, "-B", GATE, "m1", "--live-base", base, "--cert", cert, "--table", table],
                       capture_output=True, text=True, env=dict(os.environ, STORE_GATE_PAUSE="0"))
    ok(r.returncode == 1 and "cannot be read, so nothing is known about the Store: HTTP Error 503" in r.stderr and "no catalog signed" not in r.stdout + r.stderr,
       "a server that stays busy: red, and the answer names the network and not the catalog")
    Quiet.tired = 0
    os.remove(os.path.join(web, "v4", "catalog.json.sig"))
    r = subprocess.run([sys.executable, "-B", GATE, "m1", "--live-base", base, "--cert", cert, "--table", table],
                       capture_output=True, text=True)
    ok(r.returncode == 1 and "store/v4: no catalog signed by the module key" in r.stdout,
       "the live v4 catalog without its signature: red")
    srv.shutdown()

    # the tree's table and wiring
    rows = store_gate.table(store_gate.TABLE)
    ok([r[0] for r in rows] == ["airplay", "netapi", "lumen-play"] and all(r[2] > 1 for r in rows),
       "the tree's table names the three apps that left the images, each above its image copy")
    pub = open(os.path.join(ROOT, "tools", "release", "publish.sh")).read()
    pre = pub[pub.index("== preflight"):pub.index("if [ $MODE = real ]; then")]
    ok("store_gate.py" in pre and "die \"store_gate" in pre,
       "publish.sh runs the store gate in its preflight, before anything is uploaded")
    ok(os.path.isfile(store_gate.CERT), "the default certificate is the tree's module certificate")
    subprocess.run(["rm", "-rf", t])
    print("store_gate_test: %s" % ("OK" if not FAILED else "%d failed" % len(FAILED)))
    return 1 if FAILED else 0


if __name__ == "__main__":
    sys.exit(main())
