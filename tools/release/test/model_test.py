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
WIRE = model.facts("g0087", "1.0.10-beta16")["WIRE"]   # the published id of G0087, from its registry row


def text(name):
    return open(os.path.join(R, name), encoding="utf-8").read()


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

    def run(live, given, name):
        out = os.path.join(t, name)
        os.makedirs(os.path.dirname(out), exist_ok=True)
        r = subprocess.run(["bash", "-c", fn + '\nbeta_json "$@"', "x", out, ota, cl, live, WIRE, WIRE + "-beta",
                            "1.0.10-beta16", "1001016", "G0087", "img", "a" * 64, "4096", "https://x/img", "v1.6.52",
                            "z9x-v61558-b", given], cwd=G, capture_output=True, text=True)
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
                         open(os.path.join(G, "tools", "sign", "release_certs", "ota.x509.pem"), "rb").read())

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
        base, t, run = beta_json_rig(self, {})
        seed = os.path.join(t, "seed.json")
        json.dump(LIVE, open(seed, "w"))
        url = base + "/update-rs20-beta.json"
        r, out = run(url, "", "first.json")
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        m = json.load(open(out))
        self.assertEqual((m["device"], m["channel"], m["model"], m["version"], m["version_code"], m["packages"]),
                         (WIRE, WIRE + "-beta", "G0087", "1.0.10-beta16", 1001016, []))
        # the registry opens the install from the trial for G0087 (Lumen OS Live install for good, 2026-12-16)
        self.assertIs(m["trial_only"], False)
        self.assertEqual(m["requires"], {"vendor_incremental": ["v1.6.52"], "min_version_code": 0,
                                         "blobs_set": ["z9x-v61558-b"]})
        r, _ = run(url, "explicit", "given.json")
        self.assertNotEqual(r.returncode, 0)
        self.assertIn("no live", r.stderr + r.stdout)
        r, _ = run(os.path.join(t, "typo.json"), "explicit", "typo.json")
        self.assertNotEqual(r.returncode, 0)
        r, out = run(seed, "explicit", "seeded.json")
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        self.assertIs(json.load(open(out))["trial_only"], True)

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
        for live, given, n in ((base + "/update-rs20-beta.json", "", "kitfirst"), (base + "/live.json", "", "kitlive"),
                               (seed, "explicit", "kitseed")):
            r, out = run(live, given, n + "/channel/update-rs20-beta.json")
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
            self.assertEqual(open(f["CERT"], "rb").read(), open(fam["cert"], "rb").read(), c)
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
