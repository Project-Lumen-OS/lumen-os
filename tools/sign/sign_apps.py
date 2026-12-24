#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""sign_apps.py: sign the packages of one model with its platform key. Only on the computer that has the keys.

  sign_apps.py MODEL OUT [--packages DIR] [--keys DIR] [--no-tmdb-key] [--check]

It takes the unsigned packages out of DIR, where ./gradlew apps leaves them with their list apps.tsv, and writes the ones that the model
signs itself (apps in devices/<model>/model.toml) as OUT/<app>.apk. DIR is image-plan/build/apps/packages, and the key lies in the
keys_dir of the model. The private key is read by apksigner only and is never copied. --check does everything but the signing and needs no key.

Refused: a package that is not the one of the list, one that has a signature already, a Home without the key of the film database (its posters
would be missing on this model; --no-tmdb-key says that this is meant), and a certificate that is not the one of the model or that
another projector trusts (tools/devices/check_device_signers.py, rule S1).
"""
import argparse
import hashlib
import os
import re
import subprocess
import sys

sys.dont_write_bytecode = True
ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
for d in ("tools/devices", "tools/sign", "tools/play6"):
    sys.path.insert(0, os.path.join(ROOT, d))
HOME, NO_KEY = "LumenHome", "-"


def die(why):
    sys.exit("sign_apps: " + why)


def sha256(path):
    with open(path, "rb") as f:
        return hashlib.sha256(f.read()).hexdigest()


def listed(packages, model, wanted, home_without_key=False):
    """{app: its package} for the apps that MODEL signs, out of the list beside the packages. Every package is held to its line."""
    table = os.path.join(packages, "apps.tsv")
    if not os.path.isfile(table):
        die("no %s, ./gradlew apps makes it" % table)
    with open(table, encoding="utf-8") as f:
        head, *rows = [line.rstrip("\n").split("\t") for line in f]
    mine = {r["app"]: r for r in (dict(zip(head, r)) for r in rows) if model in r["models"].split(",")}
    lacks = [a for a in wanted if a not in mine]
    if lacks:
        die("%s signs %s, and no package in %s is for it" % (model, ", ".join(lacks), packages))
    out = {}
    for app in wanted:
        row = mine[app]
        file = os.path.join(packages, row["key"] + ".apk")
        if not os.path.isfile(file) or sha256(file) != row["sha256"]:
            die("%s is not the package of its list" % file)
        with open(file, "rb") as f:
            if b"APK Sig Block 42" in f.read():
                die("%s is signed already" % file)
        if app == HOME and row["tmdb"] == NO_KEY and not home_without_key:
            die("%s has no key of the film database and would show no posters: ./gradlew apps -PtmdbKeyFile=<file>" % app)
        out[app] = file
    return out


def main(argv):
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("model")
    ap.add_argument("out")
    ap.add_argument("--packages", default=os.path.join(ROOT, "image-plan/build/apps/packages"))
    ap.add_argument("--keys")
    ap.add_argument("--no-tmdb-key", action="store_true")
    ap.add_argument("--check", action="store_true")
    a = ap.parse_args(argv)
    import check_device_signers
    import devices
    registry = devices.load(ROOT)
    if a.model not in registry:
        die("no model %s" % a.model)
    d = registry[a.model]
    wanted = d.get("apps") or []
    wanted = wanted.split() if isinstance(wanted, str) else wanted
    if not wanted:
        die("%s lists no apps in devices/%s/model.toml" % (a.model, a.model))
    found = listed(os.path.abspath(a.packages), a.model, wanted, a.no_tmdb_key)
    certificate = check_device_signers.foreign_sets(ROOT, a.model)[3]    # ends here if another projector trusts it
    pem = os.path.join(ROOT, "devices", a.model, "certs", "platform.x509.pem")
    if a.check:
        print("sign_apps: %s: %d packages are ready for the certificate %s" % (a.model, len(found), certificate))
        return 0
    keys = os.path.expanduser(a.keys or d["keys_dir"])
    if os.path.realpath(keys).startswith(os.path.realpath(ROOT) + os.sep):
        die("the keys lie outside of the repository, not in %s" % keys)
    key = os.path.join(keys, "platform.pk8")
    if not os.path.isfile(key):
        die("no %s, tools/devices/gen_device_keys.sh makes it once for a model" % key)
    sdk = os.environ.get("ANDROID_HOME") or os.path.join(os.environ.get("LUMEN_CACHE") or os.path.expanduser("~/.cache/lumen"), "android-sdk")
    signer = os.path.join(sdk, "build-tools/36.0.0/apksigner")
    os.makedirs(a.out, exist_ok=True)
    for app, file in found.items():
        to = os.path.join(a.out, app + ".apk")
        subprocess.run([signer, "sign", "--key", key, "--cert", pem, "--min-sdk-version", "34", "--v1-signing-enabled", "false", "--v2-signing-enabled",
                        "true", "--v3-signing-enabled", "true", "--alignment-preserved", "true", "--out", to, file], check=True)
        said = subprocess.run([signer, "verify", "--min-sdk-version", "34", "--print-certs", to], check=True, capture_output=True, text=True).stdout
        if re.findall(r"^Signer #\d+ certificate SHA-256 digest: (\w+)", said, re.M) != [certificate]:
            os.remove(to)
            die("%s is not signed with the certificate %s of %s" % (app, certificate, a.model))
        print("sign_apps: %s %s" % (app, sha256(to)))
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
