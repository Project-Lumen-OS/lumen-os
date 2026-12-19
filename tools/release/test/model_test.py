#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""model.py (the release facts of a model) and the scripts that read them: python3 model_test.py
The facts of the models whose releases ran outside this kit until 2026-12 (the Z9X without an ota table, the HB with
one shared Installer and updater channel) are pinned to what their units read (the published channel files, the
live signatures of test/sign_proof.sh); the X50 line keeps its two channels. Mutants: test/model_mutate.sh."""
import os
import sys
import unittest

H = os.path.dirname(os.path.abspath(__file__))
R = os.path.dirname(H)
sys.path.insert(0, R)
import model  # noqa: E402
import delta  # noqa: E402

G = model.G
devices = model.devices
# The export installs the public workflow instead of the private suite runner. Missing inputs
# must never switch a source checkout to the export contract.
PUBLIC = (os.path.isfile(os.path.join(G, ".github", "workflows", "host-tests.yml")) and
          not os.path.isfile(os.path.join(G, "tools", "arch", "suites.sh")))
SOURCE_CERT = os.path.join(G, "tools", "sign", "release_certs", "ota.x509.pem")
RELEASE_CERT = os.path.join(G, "keys", "public", "ota.x509.pem") if PUBLIC else SOURCE_CERT
WIRE = model.facts("g0087", "1.0.10-beta16")["WIRE"]   # the published id of G0087, from its registry row


def text(name):
    return open(os.path.join(R, name), encoding="utf-8").read()


FAKE_DUMP = """#!/usr/bin/env python3
import os, sys
a = sys.argv[1:]
if a == ["--version"]:
    print("dump.erofs (erofs-utils) 1.9")
    sys.exit(0)
p = [x[7:] for x in a if x.startswith("--path=")][0]
open(os.environ["FAKE_ERO_LOG"], "a").write(p + "\\n")
f = os.environ["FAKE_ERO"] + p
if "--cat" in a:
    if os.path.islink(f):
        sys.stdout.buffer.write(os.readlink(f).encode())
    elif os.path.isfile(f):
        sys.stdout.buffer.write(open(f, "rb").read())
elif not os.path.lexists(f):
    print("<E> erofs: read inode failed @ " + p)
else:
    print("Path : " + p)
    print("Size: 1  On-disk size: 1  " + ("symlink file" if os.path.islink(f) else "directory" if os.path.isdir(f) else "regular file"))
    print("NID: 7   Links: 1   Layout: 0   Compression ratio: 100.00%")
    print("Inode size: 32   Xattr size: 16")
    print("Uid: 0   Gid: 0  Access: 0644/rw-r--r--")
    print("Timestamp: 2026-12-18 23:38:00.000000000")
"""

_NAMED = []


def named_device():
    """The device of the tree whose recipe installs a blobs.conf that names an allow list of its own (not
    blobs_allow.txt) with that list: (codename, name of the list, repo path of blobs.conf, of the list, of the
    reader), found through the registry and make_manifest.recipe_blobs, never by a model name."""
    if not _NAMED:
        sys.path.insert(0, os.path.join(G, "release", "ota"))
        import make_manifest
        for c in sorted(devices.load(G)):
            try:
                conf, allow, reader = make_manifest.recipe_blobs(c, G)
            except Exception:
                continue
            names = [x[len("allow="):] for x in open(os.path.join(G, conf), encoding="utf-8").read().split("\n")
                     if x.startswith("allow=")]
            if len(names) == 1 and names[0] != "blobs_allow.txt" and conf in make_manifest.checked_in_confs(G) \
                    and reader == make_manifest.READER:
                _NAMED.append((c, names[0], conf, allow, reader))
                break
    return _NAMED[0] if _NAMED else None


def fake_image(case, t, how):
    """A folder that dump.erofs (a stand-in script: DUMP_EROFS) serves as an image, and the environment for it: the
    three files the recipe of named_device() installs under /system/etc/lumen (blobs.conf, the allow list at the name
    it gives, lumen_blobs.sh), no blobs_allow.txt. how: "file" the repo's bytes; "conf1", "allow1", "script1" that
    file with one byte more; "link" the allow list a symlink to a copy; "dir" a directory; "noallow", "noscript",
    "noconf" that file missing. FAKE_ERO_LOG lists the paths asked for."""
    import tempfile
    dev = named_device()
    case.assertIsNotNone(dev, "no device of the tree installs a blobs.conf with an allow list of its own")
    _, name, conf, allow, reader = dev
    script = os.path.join(t, "dump.erofs")
    if not os.path.exists(script):
        with open(script, "w") as f:
            f.write(FAKE_DUMP)
        os.chmod(script, 0o755)
    root = tempfile.mkdtemp(dir=t)
    lumen = os.path.join(root, "system", "etc", "lumen")
    os.makedirs(lumen)
    files = {}
    for dest, src in (("blobs.conf", conf), (name, allow), ("lumen_blobs.sh", reader)):
        with open(os.path.join(G, src), "rb") as f:
            files[dest] = f.read()
    extra = {"conf1": "blobs.conf", "allow1": name, "script1": "lumen_blobs.sh"}
    if how in extra:
        files[extra[how]] += b"#"
    gone = {"noallow": name, "noscript": "lumen_blobs.sh", "noconf": "blobs.conf", "dir": name, "link": name}
    for dest, data in files.items():
        if gone.get(how) != dest:
            with open(os.path.join(lumen, dest), "wb") as f:
                f.write(data)
    if how == "link":
        with open(os.path.join(lumen, "real_copy"), "wb") as f:
            f.write(files[name])
        os.symlink("real_copy", os.path.join(lumen, name))
    elif how == "dir":
        os.mkdir(os.path.join(lumen, name))
    log = os.path.join(root, "asked.log")
    open(log, "w").close()
    return "fakeimage", {"DUMP_EROFS": script, "FAKE_ERO": root, "FAKE_ERO_LOG": log}


def beta_json_rig(case, routes):
    """beta_json of ota.sh (the real function: its heredoc python) against a local server whose routes are
    {path: (status, headers, body)} (any other path 404). Returns (base URL, tmp dir, run) with
    run(live, given, name) = (the process, the file it was to write); given is the GIVEN argument ota.sh passes
    when LIVE_BETA is set."""
    import http.server
    import json
    import subprocess
    import tempfile
    import threading

    class Server(http.server.BaseHTTPRequestHandler):
        def do_GET(self):
            code, head, body = routes.get(self.path, (404, {}, b""))
            self.send_response(code)
            for k, v in head.items():
                self.send_header(k, v)
            self.send_header("Content-Length", str(len(body)))
            self.end_headers()
            self.wfile.write(body)

        def log_message(self, *a):
            pass

    srv = http.server.HTTPServer(("127.0.0.1", 0), Server)
    threading.Thread(target=srv.serve_forever, daemon=True).start()
    case.addCleanup(srv.server_close)
    case.addCleanup(srv.shutdown)
    fn = subprocess.run(["sed", "-n", "/^beta_json() {/,/^}$/p", os.path.join(R, "ota.sh")], capture_output=True,
                        text=True, check=True).stdout
    case.assertIn("<<'PY'", fn)
    tmp = tempfile.TemporaryDirectory()
    case.addCleanup(tmp.cleanup)
    t = tmp.name
    ota, cl = os.path.join(t, "ota.json"), os.path.join(t, "changelog.json")
    json.dump({"timestamp": 1797198180, "build_id": "lumen-rs20-1.0.10-beta16-1"}, open(ota, "w"))
    json.dump({"en": "a", "ru": "b"}, open(cl, "w"))

    def run(live, given, name, bs="z9x-v61558-b", img="", env=None, cn=""):
        out = os.path.join(t, name)
        os.makedirs(os.path.dirname(out), exist_ok=True)
        r = subprocess.run(["bash", "-c", fn + '\nbeta_json "$@"', "x", out, ota, cl, live, WIRE, WIRE + "-beta",
                            "1.0.10-beta16", "1001016", "G0087", "img", "a" * 64, "4096", "https://x/img", "v1.6.52",
                            bs, given, img, cn], cwd=G, capture_output=True, text=True, env={**os.environ, **(env or {})})
        return r, out
    return "http://127.0.0.1:%d" % srv.server_address[1], t, run


LIVE = {"device": WIRE, "channel": WIRE + "-beta", "model": "G0087", "version_code": 1001015, "trial_only": True,
        "requires": {"blobs_set": ["x"]}}


class Facts(unittest.TestCase):
    def test_every_model_resolves(self):
        n = 0
        for c, d in sorted(devices.load(G).items()):
            if d.get("ota_engine", "none") not in model.KINDS:
                continue
            if not devices.layered.exists(os.path.join(G, "devices", c, "catalog.conf")):
                continue   # no catalog, no release (naming.py): Lumen OS Live test images only (devices/kd11cn)
            if d.get("image") == "none":
                continue   # no image recipe yet (no build.conf): nothing to release
            f = model.facts(c, "1.0.10-beta3")
            self.assertEqual(f["KIND"], {"update_engine": "ota", "none": "trial", "recovery-block": "computer"}[d["ota_engine"]], c)
            self.assertTrue(os.path.isfile(f["CERT"]), c)
            self.assertTrue(f["ASSETS"].split()[-1] == f["IMAGE"], c)
            if f["KIND"] == "ota":
                n += 1
                names = [x.split(":")[0] for x in f["CHANNEL_LIST"].split()]
                self.assertEqual(f["CHANNELS"].split(), [("update-%s.json%s" % (ch, s)) for ch in names for s in ("", ".sig")], c)
                self.assertTrue(all(x.split(":")[1] in ("installer", "updater") for x in f["CHANNEL_LIST"].split()), c)
                self.assertEqual(sum(x.endswith(":updater") for x in f["CHANNEL_LIST"].split()), 1, c)
                self.assertTrue(f["IMAGE"].endswith("-1.0.10-beta3-nogms-system.img"), c)
        self.assertGreaterEqual(n, 7)

    def test_computer_release(self):
        """The Play 6 (ota_engine recovery-block): the image, SHA256SUMS signed with its Play 6 key and the computer
        installer zip, named as play6-1.0.10 (from beta4) was published; no channel file, no version code."""
        f = model.facts("g0058", "1.0.10-beta5")
        img = "lumen-os-play6-1.0.10-beta5-nogms-system.img"
        want = {"KIND": "computer", "TAG": "play6-1.0.10-beta5", "PREFIX": "play6", "IMAGE": img,
                "INSTALLER": "lumen-os-play6-1.0.10-beta5-installer.zip",
                "ASSETS": "SHA256SUMS SHA256SUMS.sig lumen-os-play6-1.0.10-beta5-installer.zip " + img}
        self.assertEqual({k: f.get(k) for k in want}, want)
        for k in ("CHANNELS", "CHANNEL_LIST", "VCODE", "MANIFEST_TAG"):
            self.assertNotIn(k, f)
        self.assertTrue(f["OTA_KEY"].endswith("/.lumen-keys/play6/ota/ota.pk8"), f["OTA_KEY"])
        self.assertEqual(open(f["CERT"], "rb").read(),
                         open(os.path.join(G, "installer", "certs", "play6", "ota.x509.pem"), "rb").read())
        self.assertTrue(f["SIBLING_CERT"] and open(f["SIBLING_CERT"], "rb").read() != open(f["CERT"], "rb").read())
        self.assertEqual(model.facts("g0058", "1.0.10")["ASSETS"].split(), [
            "SHA256SUMS", "SHA256SUMS.sig", "lumen-os-play6-1.0.10-installer.zip", "lumen-os-play6-1.0.10-nogms-system.img"])

    def test_ota_sh_computer(self):
        """ota.sh kit of a computer release: the image link, SHA256SUMS of the image, notes; the OTA steps refuse it,
        the installer step waits for the signature."""
        import subprocess
        import tempfile
        ota = os.path.join(R, "ota.sh")
        with tempfile.TemporaryDirectory() as t:
            img = os.path.join(t, "system_play6_1.0.10-beta5.img")   # the compose output (build table var.img)
            name = "lumen-os-play6-1.0.10-beta5-nogms-system.img"
            open(img, "wb").write(b"x" * 4096)
            notes = os.path.join(t, "notes.md")
            open(notes, "w").write("Lumen OS 1.0.10-beta5 for the Play 6\n")
            r = subprocess.run(["bash", ota, "kit", "g0058", "1.0.10-beta5", img, t + "/out", t + "/kit", notes],
                               capture_output=True, text=True)
            self.assertIn("KIT_OK g0058 play6-1.0.10-beta5", r.stdout, r.stdout + r.stderr)
            self.assertEqual(sorted(os.listdir(t + "/kit")), ["SHA256SUMS", name, "notes.md"])
            self.assertEqual(open(t + "/kit/SHA256SUMS").read().split()[1], name)
            self.assertEqual(os.stat(t + "/kit/" + name).st_ino, os.stat(img).st_ino)
            for cmd in ("unsigned", "finish"):
                r = subprocess.run(["bash", ota, cmd, "g0058", "1.0.10-beta5", img, t + "/out"], capture_output=True, text=True)
                self.assertNotEqual(r.returncode, 0, cmd)
                self.assertIn("no update_engine updates", r.stdout, cmd)
            r = subprocess.run(["bash", ota, "installer", "g0058", "1.0.10-beta5", img, t + "/out", t + "/kit"],
                               capture_output=True, text=True)
            self.assertNotEqual(r.returncode, 0)
            self.assertIn("kit first, then sign.sh on the Mac", r.stdout)
            r = subprocess.run(["bash", ota, "kit", "g0111", "1.0.10-beta5", img, t + "/out", t + "/kit2", notes],
                               capture_output=True, text=True)
            self.assertNotIn("KIT_OK", r.stdout)

    def test_verify_sh_computer(self):
        """verify.sh: a computer release's SHA256SUMS lists the image only, and its installer zip must pair."""
        v = text("verify.sh")
        self.assertIn('if [ "$KIND" = trial ]; then want="system_dsu.img trial.sh"; else want="$IMAGE"; fi', v)
        self.assertIn('pack_installer.sh" --check "$DIR/$INSTALLER" "$DIR/$IMAGE"', v)

    def test_no_ota_table(self):
        f = model.facts("g0082", "1.1.0-beta17")
        want = {"KIND": "ota", "OTA_CONF": "no", "WIRE": "z9x", "MANIFEST_TAG": "z9x", "TAG": "z9x-1.1.0-beta17",
                "CHANNEL_LIST": "public-beta:updater", "CHANNELS": "update-public-beta.json update-public-beta.json.sig",
                "IMAGE": "lumen-os-1.1.0-beta17-nogms-system.img", "VCODE": "1010017",
                "SUPER_GROUP": "group_oem=4613734400"}
        self.assertEqual({k: f.get(k) for k in want}, want)
        self.assertEqual(f["ASSETS"].split()[2:4], ["lumen-os-1.1.0-beta17-nogms-full-payload_metadata.bin",
                                                     "lumen-os-1.1.0-beta17-nogms-full-ota.zip"])
        self.assertTrue(f["OTA_KEY"].endswith("/.lumen-keys/ota.pk8"), f["OTA_KEY"])
        self.assertEqual(open(f["CERT"], "rb").read(),
                         open(RELEASE_CERT, "rb").read())

    def test_one_shared_channel(self):
        f = model.facts("g0130", "1.0.10-beta36")
        want = {"KIND": "ota", "OTA_CONF": "yes", "WIRE": "hb", "MANIFEST_TAG": "z9x-hb", "TAG": "z9x-hb-1.0.10-beta36",
                "CHANNEL_LIST": "hb-test:updater", "CHANNELS": "update-hb-test.json update-hb-test.json.sig",
                "IMAGE": "lumen-os-hb-1.0.10-beta36-nogms-system.img", "VCODE": "1001036"}
        self.assertEqual({k: f.get(k) for k in want}, want)
        self.assertNotIn("SUPER_GROUP", f)
        self.assertTrue(f["OTA_KEY"].endswith("/goat_elegant/ota/ota.pk8"), f["OTA_KEY"])
        self.assertEqual(os.path.relpath(f["CERT"], G), "devices/g0130/certs/ota.x509.pem")

    def test_two_channels(self):
        for c, w in (("g0111", "x50"), ("h0063", "titanmax")):
            f = model.facts(c, "1.0.10-beta29")
            self.assertEqual(f["CHANNEL_LIST"], "%s-beta:installer %s-test:updater" % (w, w))
            self.assertEqual((f["WIRE"], f["MANIFEST_TAG"], f["OTA_CONF"]), (w, "x50", "yes"))
            self.assertEqual(f["IMAGE"], "lumen-os-%s-1.0.10-beta29-nogms-system.img" % w)
            self.assertEqual(os.path.relpath(f["CERT"], G), "devices/%s/certs/ota.x509.pem" % c)

    def test_full_package_is_the_one_make_ota_writes(self):
        """The full package of a model with an ota table is named by its wire id (make_ota.py --device finish, the
        checks of make_manifest.py and verify_manifest.py), not by its image: the two agree only where the wire id is
        the slug (a model whose wire id is shorter has image lumen-os-<slug>-... and package lumen-os-<wire id>-...).
        model.py ASSETS, ota.sh and verify.sh must name the file finish wrote, for every such model."""
        import make_ota
        v, bad, n = "1.0.10-beta16", [], 0
        for c, d in sorted(devices.load(G).items()):
            if d.get("ota_engine") != "update_engine":
                continue
            if not devices.layered.exists(os.path.join(G, "devices", c, "catalog.conf")):
                continue
            f = model.facts(c, v)
            if f["OTA_CONF"] != "yes":
                continue
            n += 1
            pkg = make_ota.device_package_name({"device": f["WIRE"], "version": v, "type": "full"})
            want = ["SHA256SUMS", "SHA256SUMS.sig", pkg[:-len("-ota.zip")] + "-payload_metadata.bin", pkg, f["IMAGE"]]
            if f["ASSETS"].split() != want:
                bad.append("%s: ASSETS %s, finish writes %s" % (c, f["ASSETS"].split()[3], pkg))
        self.assertGreaterEqual(n, 7)
        self.assertEqual(bad, [])
        for name in ("ota.sh", "verify.sh"):
            self.assertNotIn("${IMAGE%-system.img}", text(name), name + " names the package from the image")

    def test_first_installer_channel_file(self):
        """ota.sh kit writes the Installer's beta channel file of a model whose line has none yet (its first release
        with updates, the betas before were Lumen OS Live only) from the registry and the image: no live file to copy
        from. Only a 404 of the default URL itself means that; a LIVE_BETA that is not there stays an error, and a
        LIVE_BETA may be a plain file (the file the message asks for), whose trial_only is kept as before."""
        import json
        base, t, run = beta_json_rig(self, {"/unavailable": (503, {}, b"")})
        seed = os.path.join(t, "seed.json")
        with open(seed, "w") as f:
            json.dump(LIVE, f)
        url = base + "/update-rs20-beta.json"
        # Automatic bootstrap on a default 404 requires the Installer registry. In an export
        # supply the previous channel explicitly and verify the same output, including eligibility.
        r, out = run(url, "", "first.json")
        if PUBLIC:
            self.assertNotEqual(r.returncode, 0)
            self.assertEqual(r.stdout, "")
            self.assertFalse(os.path.lexists(out))
            self.assertNotIn("Traceback", r.stderr)
            self.assertIn("Installer", r.stderr)
            self.assertIn("LIVE_BETA=<file or URL", r.stderr)
            opened = os.path.join(t, "open.json")
            with open(opened, "w") as f:
                json.dump(dict(LIVE, trial_only=False), f)
            r, out = run(opened, "explicit", "from-seed.json")
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        m = json.load(open(out))
        self.assertEqual((m["device"], m["channel"], m["model"], m["version"], m["version_code"], m["packages"]),
                         (WIRE, WIRE + "-beta", "G0087", "1.0.10-beta16", 1001016, []))
        # G0087 permits installation from the trial in the registry and in the explicit seed above.
        self.assertIs(m["trial_only"], False)
        self.assertEqual(m["requires"], {"vendor_incremental": ["v1.6.52"], "min_version_code": 0,
                                         "blobs_set": ["z9x-v61558-b"]})
        r, out = run(url, "explicit", "given.json")
        self.assertNotEqual(r.returncode, 0)
        self.assertIn("no live", r.stderr + r.stdout)
        self.assertIn("LIVE_BETA", r.stderr + r.stdout)
        self.assertFalse(os.path.exists(out))
        r, out = run(base + "/unavailable", "", "unavailable.json")
        self.assertNotEqual(r.returncode, 0)
        self.assertIn("503", r.stderr)
        self.assertIn("LIVE_BETA", r.stderr)
        self.assertNotIn("Traceback", r.stderr)
        self.assertFalse(os.path.lexists(out))
        r, _ = run(os.path.join(t, "typo.json"), "explicit", "typo.json")
        self.assertNotEqual(r.returncode, 0)
        r, out = run(seed, "explicit", "seeded.json")
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        self.assertIs(json.load(open(out))["trial_only"], True)

    def device_check(self, script, conf):
        """(cbad, allown) the CHECKED-IN lumen_blobs.sh settings check gives for the bytes of a blobs.conf: the lines from
        its `tag=; allown=;` line up to the `[ -z "$cbad" ] || fail` line run under sh (this unit test only; the release
        never runs anything from an image). The harness itself fails closed: a marker missing or twice is an error."""
        import subprocess
        import tempfile
        lines = script.split("\n")
        a = [i for i, x in enumerate(lines) if x.startswith("tag=; allown=;")]
        z = [i for i, x in enumerate(lines) if x.startswith('[ -z "$cbad" ] || fail')]
        self.assertEqual((len(a), len(z)), (1, 1), "the settings check of lumen_blobs.sh has no single start and end marker")
        self.assertLess(a[0], z[0])
        self.assertIn('done < "$CONF"', lines[a[0]:z[0]])
        code = "CONF=$1\n" + "\n".join(lines[a[0]:z[0]]) + '\nprintf "%s|%s|END" "$cbad" "$allown"\n'
        with tempfile.TemporaryDirectory() as d:
            f = os.path.join(d, "blobs.conf")
            with open(f, "wb") as o:
                o.write(conf)
            r = subprocess.run(["sh", "-c", code, "x", f], capture_output=True, timeout=30)
        self.assertEqual(r.returncode, 0, r.stderr)
        out = r.stdout.decode("utf-8", "replace")
        self.assertTrue(out.endswith("|END"), out)
        cbad, allown = out[:-len("|END")].split("|")
        return cbad, allown

    def test_checked_in_blobs_confs_are_accepted_by_the_devices_check(self):
        """The release takes a named allow list only from a blobs.conf of the repo (make_manifest.checked_in_confs) that
        the recipe installs byte for byte. Here the checked-in lumen_blobs.sh settings check runs over every one of them:
        each is accepted and names the list the release reader takes from it; the harness refuses a bad value of every key
        (so it is no rubber stamp); and every blobs.conf a recipe of the registry installs is one of the proven files."""
        sys.path.insert(0, os.path.join(G, "release", "ota"))
        import make_manifest
        script = open(os.path.join(G, make_manifest.READER), encoding="utf-8").read()
        confs = make_manifest.checked_in_confs(G)
        self.assertGreaterEqual(len(confs), 3)
        for c in confs:
            data = open(os.path.join(G, c), "rb").read()
            self.assertEqual(self.device_check(script, data), ("", make_manifest.conf_allow_name(data)), c)
        dev = named_device()
        good = open(os.path.join(G, dev[2]), "rb").read().decode()
        lines = [x for x in good.split("\n") if x and not x.startswith("#")]
        bad = {"eye": ["2", "", "01", "x"], "tag": ["", "Bad", "1x", "a-b", "x-"], "blocks": ["", "0", "1000", "abc", "01"],
               "tmpfs": ["", "0m", "32", "100m", "32M", "m"], "maxf": ["", "123", "012345678", "1234567890", "abcdefg"],
               "src_partition": ["", "2", "x"], "stock_apex": ["", "tar", "ZIP"], "model_prop": ["", "Ro.x", "1abc", "ro.x y", "ro.x-y"],
               "model_code": ["", "[a-z][0-9]", "[A-Z]x", "G0111", "[A-Z][0-9]x"], "allow": ["", "Bad_allow.txt", "x-y_allow.txt",
                                                                                              "list.txt", ".h_allow.txt", "a/b_allow.txt"]}
        self.assertEqual(set(bad), {x.split("=")[0] for x in lines})
        self.assertEqual(self.device_check(script, ("\n".join(lines) + "\n").encode())[0], "")
        for key, values in bad.items():
            for v in values:
                conf = "\n".join(("%s=%s" % (key, v)) if x.split("=")[0] == key else x for x in lines) + "\n"
                self.assertNotEqual(self.device_check(script, conf.encode())[0], "", conf)
            conf = "\n".join(x for x in lines if x.split("=")[0] != key) + "\n"
            self.assertNotEqual(self.device_check(script, conf.encode())[0], "", conf)
        # the harness fails closed when the structure of the script changes
        for changed in (script.replace("tag=; allown=;", "tag=; allowx=;"), script + "\ntag=; allown=;\n",
                        script.replace('[ -z "$cbad" ] || fail', '[ -z "$cbad" ] || fall'), script.replace('done < "$CONF"', "done < /dev/null")):
            with self.assertRaises(AssertionError):
                self.device_check(changed, good.encode())
        # every blobs.conf a recipe installs is one the host test proves
        n = 0
        for c in sorted(devices.load(G)):
            try:
                conf, _, _ = make_manifest.recipe_blobs(c, G)
            except Exception:
                continue
            n += 1
            self.assertIn(conf, confs, c)
        self.assertGreater(n, 0)

    def test_named_blobs_sets_are_the_recipes_files_byte_for_byte(self):
        """For an image that lists no blobs_allow.txt, the set of the allow list comes from the repo's file, and only when
        the image's blobs.conf, allow list (at the name that blobs.conf gives) and lumen_blobs.sh are regular files with the
        bytes the device's recipe installs. One byte more, a symlink, a directory or a missing file stops, and no shell
        runs at release time (what the image holds is never parsed or executed)."""
        import subprocess
        import unittest.mock
        sys.path.insert(0, os.path.join(G, "release", "ota"))
        import make_manifest
        dev = named_device()
        want = [x.split("=", 1)[1].strip() for x in open(os.path.join(G, dev[3]), encoding="utf-8").read().splitlines()
                if x.startswith("set=")]
        self.assertTrue(want)
        real_run = subprocess.run
        ran = []

        def guarded(args, *a, **kw):
            ran.append(args)
            self.assertNotIn(os.path.basename(args[0]), ("sh", "bash", "dash", "mksh", "ksh", "zsh"), args)
            self.assertNotIn("-c", args[1:2], args)
            return real_run(args, *a, **kw)
        import tempfile
        with tempfile.TemporaryDirectory() as t:
            for how, err in (("file", None), ("conf1", "differs from the recipe"), ("allow1", "differs from the recipe"),
                             ("script1", "differs from the recipe"), ("link", "not a regular file"),
                             ("dir", "not a regular file"), ("noallow", "not a regular file"),
                             ("noscript", "not a regular file"), ("noconf", "not a regular file")):
                img, env = fake_image(self, t, how)
                ran.clear()
                with unittest.mock.patch.dict(os.environ, env), unittest.mock.patch.object(subprocess, "run", guarded):
                    if err is None:
                        self.assertEqual(make_manifest.named_blobs_sets(img, dev[0], G), want)
                    else:
                        with self.assertRaises(make_manifest.NamedListError, msg=how) as c:
                            make_manifest.named_blobs_sets(img, dev[0], G)
                        self.assertIn(err, str(c.exception), how)
                self.assertTrue(ran and all(os.path.basename(x[0]) == "dump.erofs" for x in ran), (how, ran))
            # the recipe's files must be proven ones: a conf outside the proven list, another reader, an unknown device
            img, env = fake_image(self, t, "file")
            with unittest.mock.patch.dict(os.environ, env):
                with unittest.mock.patch.object(make_manifest, "checked_in_confs", lambda root=G: []):
                    with self.assertRaises(make_manifest.NamedListError):
                        make_manifest.named_blobs_sets(img, dev[0], G)
                with unittest.mock.patch.object(make_manifest, "READER", "release/ota/image/other.sh"):
                    with self.assertRaises(make_manifest.NamedListError):
                        make_manifest.named_blobs_sets(img, dev[0], G)
                with self.assertRaises(make_manifest.NamedListError):
                    make_manifest.named_blobs_sets(img, "nosuchdevice", G)

    def test_inode_type_is_read_from_its_own_field_only(self):
        """ota_conf.kind takes the inode type only from the exact six-line answer dump.erofs 1.9.1 prints for the path
        asked (dump/main.c erofsdump_show_fileinfo): "Path : <the path asked>" and the five fixed lines, a trailing
        newline, nothing else, and only with a formatter of ota_conf.DUMP_VERSIONS. A type word in the path, a forged
        Size line, an extra line anywhere, a path that differs from the one asked, another version: "other" (a stop);
        a path that is not there: None."""
        import stat
        import tempfile
        sys.path.insert(0, os.path.join(G, "release", "ota"))
        import ota_conf

        def out(path, typ, size="Size: 6  On-disk size: 6  %s"):
            return ("Path : %s\n" % path + size % typ + "\nNID: 22243326   Links: 1   Layout: 2   Compression ratio: 100.00%\n"
                    "Inode size: 32   Xattr size: 16\nUid: 0   Gid: 2000  Access: 0777/rwxrwxrwx\n"
                    "Timestamp: 2026-12-18 23:38:00.000000000\n")
        with tempfile.TemporaryDirectory() as d:
            def make(name, version):
                stub = os.path.join(d, name)
                with open(stub, "w") as f:
                    f.write('#!/bin/sh\ncase "$1" in --version) echo "%s"; exit 0 ;; esac\ncat "$FAKE_OUT"\nexit "${FAKE_RC:-0}"\n' % version)
                os.chmod(stub, os.stat(stub).st_mode | stat.S_IXUSR)
                return stub
            stub = make("dump.erofs", "dump.erofs (erofs-utils) 1.9")

            def info(text, path="/x", rc="0", dump=None):
                with open(os.path.join(d, "out"), "w", encoding="utf-8") as f:
                    f.write(text)
                os.environ["FAKE_OUT"], os.environ["FAKE_RC"] = os.path.join(d, "out"), rc
                try:
                    return ota_conf.kind_info("img", path, dump=dump or stub)
                finally:
                    del os.environ["FAKE_OUT"], os.environ["FAKE_RC"]

            def kind(*a, **kw):
                return info(*a, **kw)[0]
            real = {"regular file": "file", "directory": "dir", "symlink file": "link", "char dev": "other", "block dev": "other",
                    "FIFO file": "other", "SOCK file": "other", "unknown type": "other"}
            for tok, want in real.items():
                p = "/system/etc/lumen/blobs.conf"
                self.assertEqual(kind(out(p, tok), p), want, tok)
            # a type word in the path is not the type (red where the whole answer is searched)
            for p, tok, want in (("/system/etc/regular file", "symlink file", "link"), ("/system/etc/symlink file", "regular file", "file"),
                                 ("/system/etc/ directory", "regular file", "file"), ("/system/etc/regular file", "directory", "dir")):
                self.assertEqual(kind(out(p, tok), p), want, p)
            good = out("/x", "regular file")
            self.assertEqual(kind(good), "file")
            lines = good.split("\n")
            # a path with a newline that forges the Size line, or a path line that is not the path asked
            self.assertEqual(kind(out("/a\nSize: 6  On-disk size: 6  regular file", "symlink file"), "/a"), "other")
            self.assertEqual(kind(out("/a\nSize: 6  On-disk size: 6  symlink file", "regular file"), "/a"), "other")
            self.assertEqual(kind(out("/y", "regular file"), "/x"), "other")
            self.assertEqual(kind(out("/x/", "regular file"), "/x"), "other")
            self.assertEqual(kind(out("/x ", "regular file"), "/x"), "other")
            self.assertEqual(kind(out("/a\nb", "regular file"), "/a\nb"), "other")
            self.assertIn("not the path asked", info(out("/y", "regular file"))[1])
            # an extra line anywhere (between Path and the block: red on the last-five-lines reading), before, after
            for k in range(1, 7):
                self.assertEqual(kind("\n".join(lines[:k] + ["extra line"] + lines[k:])), "other", k)
            self.assertEqual(kind("extra\n" + good), "other")
            self.assertEqual(kind(good + "\n"), "other")
            self.assertEqual(kind(good + "\n       NID TYPE  FILENAME\n"), "other")
            self.assertEqual(kind(good.rstrip("\n")), "other")
            # not the layout: no type, an unknown token, a missing or reordered line, a bad number
            self.assertEqual(kind(out("/x", "", size="Size: 6  On-disk size: 6%s")), "other")
            for tok in ("device file", "regular files", "Regular File", "regular file ", "regular  file"):
                self.assertEqual(kind(out("/x", tok)), "other", tok)
            self.assertEqual(kind("\n".join(lines[:2] + lines[3:])), "other")
            self.assertEqual(kind("\n".join(lines[:2] + [lines[3], lines[2]] + lines[4:])), "other")
            self.assertEqual(kind(good.replace("Uid: 0", "Uid: x")), "other")
            # a path that is not there, or a failing tool
            self.assertIsNone(kind("<E> erofs: read inode failed @ /x\n"))
            self.assertEqual(kind("<E> erofs: warning\n" + good), "other")
            self.assertIsNone(kind(good, rc="1"))
            self.assertIsNone(kind(""))
            # the formatter is pinned: exactly one line of ota_conf.DUMP_VERSIONS on stdout, nothing else, asked every time
            self.assertEqual(ota_conf.DUMP_VERSIONS, ("dump.erofs (erofs-utils) 1.9", "dump.erofs (erofs-utils) 1.9.1"))
            self.assertEqual(kind(good, dump=make("dump191", "dump.erofs (erofs-utils) 1.9.1")), "file")
            for name, version in (("dump110", "dump.erofs (erofs-utils) 1.10"), ("dump18", "dump.erofs (erofs-utils) 1.8.10"),
                                  ("dump19x", "dump.erofs (erofs-utils) 1.9.2"), ("dumpx", "dump.erofs (erofs-utils) 1.9 "),
                                  ("dumpempty", ""), ("dumpother", "mkfs.erofs 1.9"), ("dumpcase", "Dump.erofs (erofs-utils) 1.9"),
                                  ("dumptab", "dump.erofs (erofs-utils)\t1.9")):
                k, why = info(good, dump=make(name, version))
                self.assertEqual(k, "other", version)
                self.assertIn(repr(version + "\n"), why)
            # an approved banner with anything more is not the banner: an extra line before or after, a blank line, a
            # missing newline, a carriage return, text on stderr, a failing exit
            ok = "dump.erofs (erofs-utils) 1.9"
            for name, body in (("vextra", 'echo "%s"; echo "extra"' % ok), ("vbefore", 'echo "extra"; echo "%s"' % ok),
                               ("vblank", 'echo "%s"; echo' % ok), ("vnonl", 'printf "%s"' % ok), ("vcr", 'printf "%s\\r\\n"' % ok),
                               ("verr", 'echo "%s"; echo warn >&2' % ok), ("vrc", 'echo "%s"; exit 1' % ok),
                               ("verrbanner", 'echo "%s" >&2' % ok), ("vtwice", 'echo "%s"; echo "%s"' % (ok, ok))):
                stub = os.path.join(d, name)
                with open(stub, "w") as f:
                    f.write('#!/bin/sh\ncase "$1" in --version) %s; exit 0 ;; esac\ncat "$FAKE_OUT"\n' % body)
                os.chmod(stub, os.stat(stub).st_mode | stat.S_IXUSR)
                self.assertEqual(info(good, dump=stub)[0], "other", name)
            self.assertEqual(info(good, dump=os.path.join(d, "missing"))[0], "other")
            # nothing is remembered between answers: a tool replaced at the same path is validated again
            swap = make("dumpswap", "dump.erofs (erofs-utils) 1.9")
            self.assertEqual(kind(good, dump=swap), "file")
            make("dumpswap", "dump.erofs (erofs-utils) 1.10")
            k, why = info(good, dump=swap)
            self.assertEqual(k, "other")
            self.assertIn("1.10", why)
            make("dumpswap", "dump.erofs (erofs-utils) 1.9")
            self.assertEqual(kind(good, dump=swap), "file")
            # text on stderr next to a valid answer is not a valid answer either
            stub = os.path.join(d, "dumperr")
            with open(stub, "w") as f:
                f.write('#!/bin/sh\ncase "$1" in --version) echo "%s"; exit 0 ;; esac\ncat "$FAKE_OUT"\necho warn >&2\n' % ok)
            os.chmod(stub, os.stat(stub).st_mode | stat.S_IXUSR)
            self.assertEqual(info(good, dump=stub)[0], "other")

    FIELD_TEMPLATE = ("Size: {size}  On-disk size: {disk}  {type}\nNID: {nid}   Links: {links}   Layout: {layout}   "
                      "Compression ratio: {ratio}%\nInode size: {isize}   Xattr size: {xattr}\nUid: {uid}   Gid: {gid}  "
                      "Access: {octal}/{rwx}\nTimestamp: {date}.{nsec}")
    FIELD_VALID = dict(size="6", disk="6", type="regular file", nid="22243326", links="1", layout="2", ratio="100.00",
                       isize="32", xattr="16", uid="0", gid="2000", octal="0777", rwx="rwxrwxrwx",
                       date="2026-12-18 23:38:00", nsec="000000000")

    def test_inode_answer_fields_follow_the_printf_grammar(self):
        """Every field of the inode answer is matched against the grammar of its printf conversion in erofs-utils
        v1.9.1 dump/main.c erofsdump_show_fileinfo (see ota_conf.py), and the derived ones (ratio, access string)
        against the numbers they come from. Table 1: each field with values that the printf can never print (sign,
        leading zero or plus, spaces, extra digits, letters, hex, other digits, empty, out of the C type): every one
        is refused. Table 2: values it can print are taken. Sweep: every single-character change, insertion and
        deletion of the five lines is refused unless it is a digit for a digit that leaves every number in its
        canonical form and keeps the derived fields true."""
        sys.path.insert(0, os.path.join(G, "release", "ota"))
        import ota_conf
        import re

        def fields(**kw):
            f = dict(self.FIELD_VALID)
            f.update(kw)
            return self.FIELD_TEMPLATE.format(**f).split("\n")
        self.assertEqual(ota_conf._inode_fields(fields()), ("regular file", ""))
        u64 = ["", "+6", "-6", "06", " 6", "6 ", "6a", "a6", "0x6", "6.0", "6,0", "\u0666", "\uff16", "18446744073709551616", "1" * 21, "00"]
        u32 = ["", "+1", "-1", "01", " 1", "1 ", "1a", "0x1", "1.0", "\u0661", "4294967296", "99999999999", "00"]
        table = {
            "size": u64, "disk": u64, "nid": u64 + ["-1"], "links": u32, "xattr": u32, "uid": u32, "gid": u32,
            "type": ["", "regular  file", "Regular file", "regular file ", " regular file", "regular file\r", "file", "regular file x",
                     "regular\tfile", "symlink", "dir", "directory ", "device file"],
            "layout": ["", "5", "6", "7", "8", "9", "10", "-1", "+2", "02", "2 ", " 2", "x", "0x2", "2.0", "\u0662"],
            "ratio": ["", "100", "100.0", "100.000", "+100.00", "-100.00", "100.00 ", " 100.00", "1e2", "1.0e2", "nan", "-nan", "inf",
                      "-inf", "NaN", "99.99", "100.01", "100,00", "0100.00", ".00", "100.", "1_00.00", "\u0661\u0660\u0660.00"],
            "isize": ["", "0", "31", "33", "48", "128", "032", "+32", "32 ", " 32", "0x20", "3 2", "-32", "32.0", "\u0663\u0662"],
            "octal": ["", "777", "00777", "0778", "0o77", "+777", "-777", "0 77", "1777", "0777 ", " 0777", "0776", "0000", "0o777", "\u0660777"],
            "rwx": ["", "rwxrwxrw", "rwxrwxrwxx", "rwxrwxrwX", "RWXRWXRWX", "rwxrwxrw-", "rwx rwx rwx", "---------", "rwxrwxrwx ",
                    " rwxrwxrwx", "rwxrwxrwx/", "rwx-wxrwx", "rxwrxwrxw", "r-xr-xr-x", "rwsrwsrws", "rwtrwtrwt"],
            "date": ["", "2026-12-18 23:38", "2026-12-18T23:38:00", "2026-13-18 23:38:00", "2026-00-18 23:38:00", "2026-12-32 23:38:00",
                     "2026-12-00 23:38:00", "2026-02-30 23:38:00", "2025-02-29 23:38:00", "2100-02-29 23:38:00", "2026-04-31 23:38:00",
                     "2026-12-18 24:38:00", "2026-12-18 23:60:00", "2026-12-18 23:38:61", "26-12-18 23:38:00", "+2026-12-18 23:38:00",
                     "2026-12-18  23:38:00", "2026-12-18 23:38:00 ", " 2026-12-18 23:38:00", "2026-1-18 23:38:00", "2026-12-1 23:38:00",
                     "2026-12-18 3:38:00", "2026-12-18 23:3:00", "2026-12-18 23:38:0", "20261218233800", "2026/12/18 23:38:00",
                     "2026-12-18 23-38-00", "1797638280", "-1", "abc", "1", "0", "12345678901234567890", "9223372036854775808",
                     "-9223372036854775809", "01797638280000000", "+6781110000000000000", "2026-12-18 23:38:00 UTC", "\u0662026-12-18 23:38:00"],
            "nsec": ["", "0", "00000000", "0000000000", "+00000000", "-00000000", "00000000x", "000 00000", "1000000000", "-00000001",
                     " 00000000", "00000000 ", "\u0660" * 9, "0.0000000", "0x0000000", "99999999a", "1" * 10, "-" + "1" * 9],
        }
        n = 0
        for name, bad in table.items():
            for v in bad:
                if name == "rwx" and v == "r-xr-xr-x":
                    continue   # a valid string, refused below for its number
                self.assertIsNone(ota_conf._inode_fields(fields(**{name: v}))[0], (name, v))
                n += 1
        self.assertGreater(n, 200)
        # the derived fields must be the ones the numbers give
        self.assertIsNone(ota_conf._inode_fields(fields(rwx="r-xr-xr-x"))[0])
        self.assertIsNone(ota_conf._inode_fields(fields(size="7"))[0])        # ratio of 6/6
        self.assertIsNone(ota_conf._inode_fields(fields(disk="7"))[0])
        self.assertEqual(ota_conf._inode_fields(fields(size="7", disk="7"))[0], "regular file")
        # values the printf can print are taken
        good = [dict(), dict(type="directory"), dict(type="symlink file"), dict(layout="0"), dict(layout="4"), dict(isize="64"),
                dict(uid="4294967295", gid="4294967295", links="4294967295", xattr="4294967295"),
                dict(nid="18446744073709551615"), dict(octal="0000", rwx="---------"), dict(octal="0644", rwx="rw-r--r--"),
                dict(octal="0755", rwx="rwxr-xr-x"), dict(nsec="999999999"), dict(date="2024-02-29 00:00:00"),
                dict(date="2000-02-29 23:59:60"), dict(date="1970-01-01 00:00:00"), dict(date="12345-06-30 12:00:00"),
                dict(date="6781110000000000000"), dict(date="-6781110000000000000"), dict(date="9223372036854775807"),
                dict(size="0", disk="0", ratio="-nan"), dict(size="0", disk="0", ratio="nan"), dict(size="0", disk="5", ratio="inf"),
                dict(size="10", disk="5", ratio="50.00"), dict(size="3", disk="1", ratio="33.33"),
                dict(size="4096", disk="4096", ratio="100.00"), dict(size="1048576", disk="262144", ratio="25.00"),
                dict(size="18446744073709551615", disk="0", ratio="0.00")]
        for g in good:
            self.assertEqual(ota_conf._inode_fields(fields(**g))[1], "", g)
        # a ratio is the value of (double)(100 * disk) / (double)size as %.2f, the product wrapping at 2**64
        self.assertEqual(ota_conf._inode_fields(fields(size="3", disk="6148914691236517205", ratio="%.2f" % (float((100 * 6148914691236517205) % 2**64) / 3.0)))[1], "")
        # sweep: one character replaced, inserted or deleted anywhere in the five lines
        base = fields()
        alphabet = "0123456789+- .xA/rwtT:_\t\r"
        canon = [re.compile(r"Size: (\d+)  On-disk size: (\d+)  .*"), re.compile(r"NID: (\d+)   Links: (\d+)   Layout: (\d+)   .*"),
                 re.compile(r"Inode size: (\d+)   Xattr size: (\d+)"), re.compile(r"Uid: (\d+)   Gid: (\d+)  Access: .*"),
                 re.compile(r"Timestamp: (\d{4,10})-(\d\d)-(\d\d) .*")]
        accepted = checked = 0
        for k, line in enumerate(base):
            variants = {line[:p] + c + line[p + 1:] for p in range(len(line)) for c in alphabet} | \
                       {line[:p] + c + line[p:] for p in range(len(line) + 1) for c in alphabet} | \
                       {line[:p] + line[p + 1:] for p in range(len(line))}
            variants.discard(line)
            for v in variants:
                checked += 1
                mutated = base[:k] + [v] + base[k + 1:]
                tok, _ = ota_conf._inode_fields(mutated)
                if tok is None:
                    continue
                accepted += 1
                # accepted: the same shape with only the digits changed, added or dropped, every number canonical, the derived
                # fields true
                self.assertEqual(re.sub(r"[0-9]+", "#", v), re.sub(r"[0-9]+", "#", line), v)
                m = canon[k].fullmatch(v)
                self.assertTrue(m, v)
                for x in m.groups()[:3 if k == 1 else 2] if k < 4 else ():
                    self.assertEqual(str(int(x)), x, v)
                if k == 1:
                    self.assertLessEqual(int(m.group(3)), 4, v)
                if k == 2:
                    self.assertIn(m.group(1), ("32", "64"), v)
                if k == 4:
                    import datetime
                    if len(m.group(1)) == 4:
                        datetime.date(int(m.group(1)), int(m.group(2)), int(m.group(3)))
                    self.assertTrue(re.fullmatch(r"Timestamp: [0-9]{4,10}-[0-9]{2}-[0-9]{2} [0-9]{2}:[0-9]{2}:[0-9]{2}\.[0-9]{9}", v), v)
        self.assertGreater(checked, 5000)
        self.assertGreater(accepted, 20)

    def test_first_installer_channel_file_blobs_set_of_the_named_allow_list(self):
        """The first Installer channel file of a model (the exact 404 of the default URL, no LIVE_BETA) whose image lists
        no blobs_allow.txt takes the set of the repo's allow list when the image carries the recipe's files byte for
        byte; any difference stops it with a message that names LIVE_BETA. A model with a live file, a LIVE_BETA seed or
        an image with a set of its own builds as before and never reads the named list."""
        import json
        dev = named_device()
        want = [x.split("=", 1)[1].strip() for x in open(os.path.join(G, dev[3]), encoding="utf-8").read().splitlines()
                if x.startswith("set=")]
        base, t, run = beta_json_rig(self, {"/live.json": (200, {}, json.dumps(LIVE).encode())})
        url = base + "/update-rs20-beta.json"
        hows = ("file", "conf1", "allow1", "script1", "link", "dir", "noallow", "noscript", "noconf")
        # A missing explicit LIVE_BETA must fail before reading even a valid image. Only the
        # source kit may bootstrap from the registry; the export tests the explicit URL path.
        given = "explicit" if PUBLIC else ""
        for how in hows:
            img, env = fake_image(self, t, how)
            r, out = run(url, given, how + ".json", bs="", img=img, env=env, cn=dev[0])
            if PUBLIC:
                self.assertNotEqual(r.returncode, 0, how)
                self.assertIn("no live", r.stderr)
                self.assertIn("LIVE_BETA", r.stderr)
                self.assertFalse(os.path.exists(out), how)
                with open(env["FAKE_ERO_LOG"]) as f:
                    self.assertEqual(f.read(), "", how)
            elif how == "file":
                self.assertEqual(r.returncode, 0, how + r.stdout + r.stderr)
                self.assertEqual(json.load(open(out))["requires"]["blobs_set"], want)
            else:
                self.assertNotEqual(r.returncode, 0, how)
                self.assertIn("lists no blobs set", r.stderr + r.stdout)
                self.assertIn("LIVE_BETA", r.stderr + r.stdout)
                self.assertFalse(os.path.exists(out), how)
        # a device the recipe knows nothing of
        img, env = fake_image(self, t, "file")
        r, out = run(url, given, "nodev.json", bs="", img=img, env=env, cn="nosuchdevice")
        self.assertNotEqual(r.returncode, 0)
        self.assertIn("LIVE_BETA", r.stderr + r.stdout)
        seed = os.path.join(t, "seed.json")
        with open(seed, "w") as f:
            json.dump(LIVE, f)
        for how in hows:
            for live, given in ((base + "/live.json", ""), (seed, "explicit")):
                img, env = fake_image(self, t, how)
                r, out = run(live, given, "live-" + how + ".json", bs="", img=img, env=env, cn=dev[0])
                self.assertEqual(r.returncode, 0, how + r.stdout + r.stderr)
                self.assertEqual(json.load(open(out))["requires"]["blobs_set"], ["x"])
                with open(env["FAKE_ERO_LOG"]) as f:
                    self.assertEqual(f.read(), "", how)
        img, env = fake_image(self, t, "file")
        live, given = (seed, "explicit") if PUBLIC else (url, "")
        own = "z9x-v61558-b"
        r, out = run(live, given, "own.json", bs=own, img=img, env=env, cn=dev[0])
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        with open(out) as f:
            self.assertEqual(json.load(f)["requires"]["blobs_set"], [own])
        with open(env["FAKE_ERO_LOG"]) as f:
            self.assertEqual(f.read(), "")

    def test_kit_of_a_model_with_a_seed_does_not_read_the_named_list(self):
        """ota.sh kit end to end (a scratch OUT and image, dump.erofs standing in): with a LIVE_BETA seed the kit is
        built exactly as before and never asks the image for anything, whatever its named list is."""
        import hashlib
        import json
        import subprocess
        import tempfile
        f = model.facts("g0087", "1.0.10-beta16")
        with tempfile.TemporaryDirectory() as t:
            out, kit = os.path.join(t, "out"), os.path.join(t, "kit")
            os.makedirs(os.path.join(out, "channel"))
            img = os.path.join(t, "img")
            with open(img, "wb") as o:
                o.write(b"image")
            with open(os.path.join(out, "SHA256SUMS"), "w") as o:
                o.write("%s  %s\n" % (hashlib.sha256(b"image").hexdigest(), f["IMAGE"]))
            for n in (f["FULL"], f["FULL"][:-len("-ota.zip")] + "-payload_metadata.bin"):
                with open(os.path.join(out, n), "wb") as o:
                    o.write(b"x")
            with open(os.path.join(out, "ota.json"), "w") as o:
                json.dump({"timestamp": 1797198180, "build_id": "lumen-rs20-1.0.10-beta16-1"}, o)
            for cs in f["CHANNEL_LIST"].split():
                if cs.endswith(":updater"):
                    with open(os.path.join(out, "channel", "update-%s.json" % cs.split(":")[0]), "w") as o:
                        o.write("{}\n")
            with open(os.path.join(t, "notes.md"), "w") as o:
                o.write("Lumen OS\n")
            with open(os.path.join(t, "changelog.json"), "w") as o:
                json.dump({"en": "a", "ru": "b"}, o)
            seed = os.path.join(t, "seed.json")
            with open(seed, "w") as o:
                json.dump(LIVE, o)
            for how in ("link", "conf1", "noallow", "noscript"):
                imgdir, env = fake_image(self, t, how)
                env.update(LIVE_BETA=seed)
                r = subprocess.run(["bash", os.path.join(R, "ota.sh"), "kit", "g0087", "1.0.10-beta16", img, out, kit,
                                    os.path.join(t, "notes.md"), os.path.join(t, "changelog.json")],
                                   cwd=G, capture_output=True, text=True, env={**os.environ, **env})
                self.assertEqual(r.returncode, 0, how + r.stdout + r.stderr)
                self.assertIn("KIT_OK g0087", r.stdout)
                with open(env["FAKE_ERO_LOG"]) as o:
                    self.assertNotIn("/system/etc/lumen/blobs.conf", o.read())
                with open(os.path.join(kit, "channel", "update-%s-beta.json" % f["WIRE"])) as o:
                    self.assertEqual(json.load(o)["requires"]["blobs_set"], ["x"])

    def test_first_installer_channel_file_not_after_a_redirect(self):
        """A 404 that comes after a redirect is not the 404 of the default URL: no first file (the previous file's
        checks and its trial_only are skipped by it). A redirect to the live file itself, what GitHub answers for a file
        that exists, is followed as before."""
        import json
        gone = (302, {"Location": "/gone.json"}, b"")
        live = (302, {"Location": "/live.json"}, b"")
        base, t, run = beta_json_rig(self, {"/a.json": gone, "/b.json": live, "/live.json": (200, {}, json.dumps(LIVE).encode())})
        r, out = run(base + "/a.json", "", "redirect404.json")
        self.assertNotEqual(r.returncode, 0, r.stdout)
        self.assertIn("redirect", r.stderr + r.stdout)
        self.assertFalse(os.path.exists(out))
        r, out = run(base + "/b.json", "", "redirect200.json")
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        self.assertIs(json.load(open(out))["trial_only"], True)
        self.assertIn("kept from the live file", r.stdout)

    def test_first_channel_file_has_no_marker(self):
        """The kit writes no marker beside its channel files: whether a channel file may go up is decided by the live
        state alone (channel_guard.py), not by how the kit made the file. A first file (no live file when it was made)
        and a file made from a live file or a LIVE_BETA seed leave the same kit."""
        import json
        base, t, run = beta_json_rig(self, {"/live.json": (200, {}, json.dumps(LIVE).encode())})
        seed = os.path.join(t, "seed.json")
        json.dump(LIVE, open(seed, "w"))
        missing = base + "/update-rs20-beta.json"
        for live, given, n in ((missing, "explicit" if PUBLIC else "", "kitfirst"),
                               (base + "/live.json", "", "kitlive"), (seed, "explicit", "kitseed")):
            r, out = run(live, given, n + "/channel/update-rs20-beta.json")
            if live == missing and given:
                self.assertNotEqual(r.returncode, 0)
                self.assertIn("no live", r.stderr)
                self.assertEqual(os.listdir(os.path.dirname(out)), [], live)
            else:
                self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
                self.assertEqual(os.listdir(os.path.dirname(out)), ["update-rs20-beta.json"], live)
        self.assertNotIn("first_channel_files", text("ota.sh"))

    def test_beta_json_rejects_a_live_file_that_is_not_an_object(self):
        """A live file or LIVE_BETA seed whose JSON is null (or a list, a number, a string) is no channel file: an
        error, never the first-file path, and nothing is written."""
        import json
        base, t, run = beta_json_rig(self, {"/null.json": (200, {}, b"null")})
        cases = []
        for i, body in enumerate(("null", "[]", "3", '"x"')):
            f = os.path.join(t, "seed%d.json" % i)
            open(f, "w").write(body)
            cases.append((f, "explicit", "seed%d.out" % i))
        cases.append((base + "/null.json", "", "response.out"))
        for live, given, name in cases:
            r, out = run(live, given, name)
            self.assertNotEqual(r.returncode, 0, live + "\n" + r.stdout)
            self.assertIn("not a JSON object", r.stderr + r.stdout, live)
            self.assertFalse(os.path.exists(out), live)

    def test_stable_channel_of_every_model(self):
        """Every model with updates has its own stable channel beside its beta (2026-12-10: no model is the only
        one with a stable): the catalog's stable_manifest on the model's channel tag, a channel of its registry entry,
        for a model with an ota table the stable file of the updater's pair (apps/core/lumen-updater ChannelRule.PAIR:
        update-<wire>-nogms.json). A beta publish never writes it (not in CHANNEL_LIST): only `kt promote` does."""
        n = 0
        for c, d in sorted(devices.load(G).items()):
            if d.get("ota_engine") != "update_engine":
                continue
            if not devices.layered.exists(os.path.join(G, "devices", c, "catalog.conf")):
                continue
            f = model.facts(c, "1.0.10-beta3")
            st = f["STABLE_CHANNEL"]
            n += 1
            self.assertEqual(f["STABLE_FILES"], "update-%s.json update-%s.json.sig" % (st, st), c)
            self.assertNotIn(st, [x.split(":")[0] for x in f["CHANNEL_LIST"].split()], c)
            self.assertIn(st, d["channel"], c)
            if f["OTA_CONF"] == "yes":
                self.assertEqual(st, f["WIRE"] + "-nogms", c)
        self.assertGreaterEqual(n, 7)

    def test_stable_channel_pinned(self):
        """What the units read as stable today: the Z9X update-public-nogms.json on z9x (z9x-1.0.10 stays its stable),
        the HB update-hb-nogms.json on z9x-hb, the X50 line update-<wire>-nogms.json on x50."""
        for c, tag, st in (("g0082", "z9x", "public-nogms"), ("g0130", "z9x-hb", "hb-nogms"), ("g0111", "x50", "x50-nogms"),
                           ("g0100", "x50", "x50max-nogms"), ("h0061", "x50", "titannoir-nogms")):
            f = model.facts(c, "1.0.11-beta1")
            self.assertEqual((f["MANIFEST_TAG"], f["STABLE_CHANNEL"]), (tag, st), c)

    def test_stable_channel_refused(self):
        """A model whose catalog names no stable channel, one on another tag, or one a beta publish writes is refused."""
        real = model.layered.effective
        for bad in ("", "https://github.com/Project-Lumen-OS/lumen-os/releases/download/z9x-hb/update-x50-nogms.json",
                    "https://github.com/Project-Lumen-OS/lumen-os/releases/download/x50/update-x50-test.json",
                    "https://github.com/kmuradoff/lumen-os/releases/download/x50/update-x50-nogms.json"):
            def eff(path, bad=bad):
                out = real(path)
                if path.endswith(os.path.join("g0111", "catalog.conf")):
                    out = dict(out, stable_manifest=bad)
                return out
            model.layered.effective = eff
            try:
                with self.assertRaises(ValueError, msg=bad):
                    model.facts("g0111", "1.0.10-beta3")
            finally:
                model.layered.effective = real

    def test_publish_never_moves_latest_or_stable(self):
        """publish.sh: a pre-release with make_latest=false, Latest checked unchanged against what it was at the start
        (no model's release is pinned as Latest), and it refuses a kit whose channel files include the stable one."""
        s = text("publish.sh")
        self.assertIn("-f make_latest=false", s)
        self.assertNotIn("z9x-1.0.10", s)
        self.assertIn('LATEST=$(latest)', s)
        self.assertIn('case " $CHANNELS " in *" update-$STABLE_CHANNEL.json "*)', s)

    def test_one_truth_with_delta(self):
        # delta.py signs the deltas with the key and certificate the full release uses
        for c, d in sorted(devices.load(G).items()):
            if d.get("ota_engine") != "update_engine":
                continue
            f, fam = model.facts(c), delta.family(c)
            if not fam["conf"]:
                self.assertEqual(fam["cert"], RELEASE_CERT, c)
            with open(f["CERT"], "rb") as full, open(fam["cert"], "rb") as incremental:
                self.assertEqual(full.read(), incremental.read(), c)
            self.assertEqual(f["OTA_KEY"], fam["key"], c)
            self.assertEqual(f["OTA_CONF"] == "yes", fam["conf"], c)


class Scripts(unittest.TestCase):
    def test_channels_come_from_the_list(self):
        for name in ("ota.sh", "sign.sh", "verify.sh"):
            s = text(name)
            self.assertIn("for cs in $CHANNEL_LIST; do", s, name)
            self.assertNotIn("for ch in beta test", s, name)
            self.assertNotIn("$WIRE-test.json", s, name)
            self.assertNotIn("$WIRE-beta.json", s, name)
        self.assertIn("for f in $CHANNELS; do", text("publish.sh"))

    def test_ota_sh_per_shape(self):
        s = text("ota.sh")
        # finish writes the updater files only, kit makes the installer files and copies the updater ones
        self.assertEqual(s.count('[ "${cs#*:}" = updater ] || continue'), 1)
        self.assertIn('if [ "${cs#*:}" = updater ]; then', s)
        # without an ota table: the model's super group, its certificate and the release gate of the image
        self.assertIn('--super-group "$SUPER_GROUP"', s)
        self.assertIn('make_ota.py finish --out "$OUT" --cert "$CERT" --name "$FULL"', s)
        self.assertIn('python3 -B release/ota/check_release_assets.py "$IMG" "$OUT/$FULL"', s)
        self.assertIn('sign_payload.py "$OUT" --image "$IMG" --check-only', s)
        self.assertIn("--unsigned $VARGS $BARGS", s)

    def test_sign_and_verify(self):
        self.assertIn("KEY=${OTA_KEY:-", text("sign.sh"))
        self.assertIn('assert m["channel"] == sys.argv[5]', text("sign.sh"))
        self.assertIn('if shape == "installer":', text("verify.sh"))


if __name__ == "__main__":
    unittest.main(verbosity=1)
