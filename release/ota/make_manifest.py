#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""make_manifest.py: write and sign a model's update manifest (only on the signing computer; uses the model's OTA key). One program for
every update_engine model (tools/release/README.md): one package reader, one signed writer; the
checks, the defaults and the key come from the model.

    make_manifest.py --version 1.0.1 --version-code 10002 --build-id lumen-1.0.1-20261020 \\
        --build-utc 1792490000 --image system.img --full DIR/lumen-os-1.0.1-full-ota.zip \\
        [--delta DIR/lumen-os-1.0.1-from-1.0.0-ota.zip=lumen-1.0.0-20261008 ...] \\
        --changelog changelog.json [--vendor v6.15.58 ...] [--blobs-set z9x-v61558-b ...] \\
        [--min-version-code 10000] [--channel public-nogms|public-beta|public|stable] [--repo Project-Lumen-OS/lumen-os] --out DIR
                                                                                       the Z9X (no ota.conf)
    make_manifest.py --device CODENAME [--root DIR] --image system.img --channel hb-nogms \\
        --full DIR/lumen-os-<id>-<ver>-nogms-full-ota.zip [--delta DIR/...-nogms-from-<old>-ota.zip=FROM_BUILD_ID ...] \\
        --changelog changelog.json [--version V] [--version-code N] [--build-id ID] [--build-utc N] \\
        [--vendor INCREMENTAL ...] [--min-version-code N] [--keys FOLDER] --out DIR
                                                                        a model with devices/<codename>/ota.conf

Writes DIR/update-<channel>.json and DIR/update-<channel>.json.sig: RSA-4096 PKCS#1 v1.5 SHA-256 over the exact JSON
bytes with the model's OTA key (verified before writing). The updater checks it with the FIRST certificate in
/system/etc/security/otacerts.zip (ota), then the zip's sha256, then update_engine checks the payload signatures
itself. For every package: size + sha256 of the zip, the byte offset/size of the STORED payload.bin inside it (what
UpdateEngine.applyPayload needs), payload_properties.txt lines, and the URL of the side-car
<name>-payload_metadata.bin (must sit next to the zip; it must equal the payload's metadata prefix). Format:
ota/update-stable.example.json (schema 1). Nothing is uploaded: publishing is a separate, explicit step.

The Z9X: key {keys}/ota.pk8 ($KEYS_DIR, --keys). Package URLs point at the release z9x-<version>
(tools/release/README.md); 1.0.7 and older used v<version>. Refuses PRIVATE packages (make_ota.py --private:
"-PRIVATE-" in the name or lumen-variant=private in META-INF/com/android/metadata). The variant is re-derived on the
signing computer: --image (the system image every listed payload installs) is scanned file by file
(check_release_assets.scan_image) and must be clean, and every package's payload new_partition_info SHA-256 must equal
sha256(--image). Exception, clean deltas only (make_ota.py --clean-delta, lumen-variant=clean-delta): --image may be a
private image when there is no --full and every package is a clean delta that delta_proof.py proves here, against
--image and --old-image, to carry no MediaTek / XGIMI byte. Channels (release/ota/image/README.md): packages that install a
clean (public) image go only into a channel whose name starts with "public"; clean deltas between private images only
into another one (update-stable.json). Editions: the --channel must be exactly the one
the image reads, basename(ro.lumen.ota.manifest_url of --image, and of --old-image) == update-<channel>.json
(public-nogms: Lumen OS without Google, the only edition that is published; public: the Google edition's public image,
never published; stable: the maintainer's private image), and every package's lumen-edition (make_ota.py) must be the
image's edition. Beta channel (the updater's "Beta updates" switch): public-beta is the no-Google edition's beta,
update-public-beta.json beside update-public-nogms.json on the channel tag z9x (never releases/latest). Its packages
come from a no-Google image (one that reads update-public-nogms.json) and their URLs point at the version's own
pre-release z9x-<version>, where --version may carry -betaN (only with --channel public-beta). Version codes:
version_code below (from 1.0.11 on x.y.z-betaN = x*1000000 + y*10000 + z*100 + N, the final
x.y.z ends in 99), so a unit on a beta is offered the next beta and the final.

A --device model: the registry must say ota_engine=update_engine and list the channel; key <keys_dir>/ota/ota.pk8 of
the registry, verified with devices/<codename>/certs/ota.x509.pem, then the whole file checked again by
verify_manifest.check (round trip). The manifest goes on the fixed pre-release tag of ota.conf (manifest_tag) with
`gh release upload <tag> update-<channel>.json update-<channel>.json.sig --clobber`, never on releases/latest; then
check_release.py. --image passes the device's public-image check here (ota_conf.check_image) and gives the
defaults: --version (ro.lumen.version), --version-code (ro.lumen.version_code, which must be the O1 code of the
version), --build-id (ro.lumen.build_id), --build-utc (ro.build.date.utc); given values must equal the image's. Every
package's payload installs exactly --image (new_partition_info SHA-256), updates exactly system with the dynamic
partition metadata of ota.conf, and its zip says pre-device=<wire id>, lumen-edition=nogms, lumen-device=<wire id>.
Channel: the image's own channel (basename of ro.lumen.ota.manifest_url), or the ota.conf stage_channel. A channel
other than stage_channel is public: it is refused until devices/<codename>/install/OTA_RESULTS.tsv records T7 as
passed (ota_conf.channel_open). requires: vendor_incremental (default: the registry's vendor_firmware),
min_version_code (default 1000000: the first code of the O1 formula), blobs_set (the set= lines of the image's
/system/etc/lumen/blobs_allow.txt). Package URLs: https://github.com/<repo>/releases/download/<package_tag>/<name>.
"""
import argparse
import hashlib
import json
import os
import re
import shutil
import struct
import subprocess
import sys
import tempfile
import time
import zipfile

sys.dont_write_bytecode = True
HERE = os.path.dirname(os.path.abspath(__file__))
G = os.path.dirname(os.path.dirname(HERE))
sys.path.insert(0, HERE)
sys.path.insert(1, os.path.join(G, "tools", "sign"))
import ota_conf  # noqa: E402
import sign_payload as spl  # noqa: E402
import sign_tar  # noqa: E402
import verify_manifest as vm  # noqa: E402


def die(m):
    print("make_manifest: ERROR: " + m, file=sys.stderr)
    sys.exit(1)


def sha256(p):
    h = hashlib.sha256()
    with open(p, "rb") as f:
        for b in iter(lambda: f.read(1 << 22), b""):
            h.update(b)
    return h.hexdigest()


# ------------------------------------------------------------------ one package reader, one signed writer
def payload_location(zpath):
    """(offset, size, metadata size, payload_properties.txt words, payload manifest) of a package's STORED
    payload.bin."""
    with zipfile.ZipFile(zpath) as z:
        info = z.getinfo("payload.bin")
        if info.compress_type != zipfile.ZIP_STORED:
            die(f"{zpath}: payload.bin must be STORED")
        props = z.read("payload_properties.txt").decode().split()
    with open(zpath, "rb") as f:
        f.seek(info.header_offset)
        h = f.read(30)
        sig, _, _, _, _, _, _, _, _, nlen, xlen = struct.unpack("<IHHHHHIIIHH", h)
        if sig != 0x04034B50:
            die(f"{zpath}: bad local header")
        off = info.header_offset + 30 + nlen + xlen
        f.seek(off)
        hdr = f.read(24)
        magic, ver, msize, ssize = struct.unpack("!IQQL", hdr)
        if magic != 0x43724155:
            die(f"{zpath}: payload.bin at {off} is not a CrAU payload")
        manifest = f.read(msize)
    return off, info.file_size, 24 + msize + ssize, props, manifest


def package(zpath, kind, base_url, from_id=None, check=None):
    """The manifest entry of one package zip; check(name, payload manifest) runs the model's payload checks."""
    name = os.path.basename(zpath)
    meta = os.path.join(os.path.dirname(zpath), name[:-len("-ota.zip")] + "-payload_metadata.bin")
    off, size, msize, props, manifest = payload_location(zpath)
    if check:
        check(name, manifest)
    if not os.path.isfile(meta):
        die(f"missing side-car {meta}")
    with open(zpath, "rb") as f:
        f.seek(off)
        prefix = f.read(msize)
    if open(meta, "rb").read() != prefix:
        die(f"{meta} is not the metadata of {name}")
    p = {"type": kind}
    if from_id:
        p["from_build_id"] = from_id
    p.update({
        "url": base_url + name, "size": os.path.getsize(zpath), "sha256": sha256(zpath),
        "payload_offset": off, "payload_size": size,
        "metadata_url": base_url + os.path.basename(meta), "metadata_size": msize,
        "metadata_sha256": hashlib.sha256(prefix).hexdigest(),
        "payload_properties": props,
    })
    for k in ("FILE_HASH=", "FILE_SIZE=", "METADATA_HASH=", "METADATA_SIZE="):
        if not any(x.startswith(k) for x in props):
            die(f"{name}: payload_properties.txt lacks {k}")
    return p


def write_signed(out_dir, channel, m, pk8, pub):
    """DIR/update-<channel>.json (the exact bytes signed) and its .sig, verified with pub before both are kept.
    -> (path, data)."""
    data = (json.dumps(m, indent=2, ensure_ascii=False) + "\n").encode("utf-8")
    os.makedirs(out_dir, exist_ok=True)
    out = os.path.join(out_dir, f"update-{channel}.json")
    open(out + ".part", "wb").write(data)
    subprocess.run(["openssl", "dgst", "-sha256", "-keyform", "DER", "-sign", pk8,
                    "-out", out + ".sig.part", out + ".part"], check=True)
    r = subprocess.run(["openssl", "dgst", "-sha256", "-verify", pub(), "-signature", out + ".sig.part", out + ".part"],
                       capture_output=True, text=True)
    if r.returncode:
        die("manifest signature does not verify")
    os.replace(out + ".part", out)
    os.replace(out + ".sig.part", out + ".sig")
    return out, data


def throwaway_key(tmp):
    """An RSA-4096 key and certificate made in tmp for --unsigned (never the OTA key)."""
    q = dict(check=True, capture_output=True)
    subprocess.run(["openssl", "genrsa", "-out", tmp + "/k.pem", "4096"], **q)
    subprocess.run(["openssl", "pkcs8", "-topk8", "-nocrypt", "-in", tmp + "/k.pem", "-outform", "DER",
                    "-out", tmp + "/k.pk8"], **q)
    subprocess.run(["openssl", "req", "-new", "-x509", "-key", tmp + "/k.pem", "-subj", "/CN=throwaway", "-days",
                    "1", "-out", tmp + "/c.pem"], **q)
    return {"pk8": tmp + "/k.pk8", "pem": tmp + "/c.pem"}


def summary(pk):
    return ", ".join(f"{p['type']}{'<-' + p['from_build_id'] if 'from_build_id' in p else ''} {p['size']} B" for p in pk)


def changelog(path):
    ch = json.load(open(path, encoding="utf-8"))
    if "en" not in ch:
        die("changelog needs at least 'en'")
    return ch


# ------------------------------------------------------------------ the Z9X (no ota.conf)
CHANNELS = ("stable", "public", "public-nogms", "public-beta")
# a beta channel -> the channel of the images its packages come from (the updater reads both with the switch on)
IMAGE_CHANNEL = {"public-beta": "public-nogms"}
# a beta channel -> the pre-release tag its packages go on ({version} = the manifest's version, x.y.z or
# x.y.z-betaN): the release naming scheme z9x-<version>, a pre-release, never Latest
PACKAGE_TAG = {"public-beta": "z9x-{version}"}
# --version: x.y.z, and for a beta channel also x.y.z-betaN
VERSION_RE = re.compile(r"\d+\.\d{1,2}\.\d{1,2}")
BETA_VERSION_RE = re.compile(r"(\d+\.\d{1,2}\.\d{1,2})-beta([1-9]\d?)")
# requires.vendor_incremental when no --vendor is given: the XGIMI firmware the installer accepts
# (installer/lib/devices.conf z9x.VENDOR_OK, a test keeps them equal).
VENDOR_DEFAULT = ["v6.15.58", "v6.15.62", "v6.15.19"]


def image_props(image):
    """The product build.prop of an erofs system image (dump.erofs --cat, read only), as a dict."""
    dump = os.environ.get("DUMP") or shutil.which("dump.erofs")
    if not dump:
        die("dump.erofs not found (brew install erofs-utils): cannot read the image's edition")
    r = subprocess.run([dump, "--cat", "--path=/system/product/etc/build.prop", image], capture_output=True)
    if r.returncode or not r.stdout:
        die(f"{image}: no /system/product/etc/build.prop")
    return ota_conf.props_text(r.stdout)


def package_tag(version):
    """The GitHub release that holds a version's packages: z9x-<version> (the tags v<version> end at 1.0.7)."""
    return f"z9x-{version}"


def package_base(repo, channel, version):
    """The release URL folder of a channel's packages: z9x-<version> (the tags v<version> end at 1.0.7; the manifest
    itself goes on the channel tag z9x and, for Z9X images up to 1.0.7, as a copy on the Latest release,
    tools/release/README.md), a beta channel its
    own pre-release (PACKAGE_TAG)."""
    return f"https://github.com/{repo}/releases/download/" + PACKAGE_TAG.get(channel, package_tag("{version}")).replace(
        "{version}", version) + "/"


def check_edition(image, old_image, zips, channel):
    """The channel is the image's own manifest file (a beta channel: that of its edition, IMAGE_CHANNEL); packages
    carry the image's edition."""
    p = image_props(image)
    mf = os.path.basename(p.get("ro.lumen.ota.manifest_url", ""))
    if mf != f"update-{IMAGE_CHANNEL.get(channel, channel)}.json":
        die(f"--channel {channel}: --image reads {mf or 'no manifest'} (ro.lumen.ota.manifest_url): "
            f"its packages belong in --channel {mf[len('update-'):-len('.json')] if mf.startswith('update-') else '?'}")
    edition = "nogms" if p.get("ro.lumen.gms") == "0" else "gms"
    if old_image:
        po = image_props(old_image)
        mo = os.path.basename(po.get("ro.lumen.ota.manifest_url", ""))
        eo = "nogms" if po.get("ro.lumen.gms") == "0" else "gms"
        if (mo, eo) != (mf, edition):
            die(f"--old-image is another edition / variant ({mo}, {eo}) than --image ({mf}, {edition})")
    for z in zips:
        md = vm.zip_lines(z)
        if md is None:
            die(f"{os.path.basename(z)}: no META-INF/com/android/metadata")
        got = [x.split("=", 1)[1] for x in md if x.startswith("lumen-edition=")]
        if got != [edition]:
            die(f"{os.path.basename(z)}: lumen-edition={got[0] if got else 'missing'}, --image is the {edition} edition")
        if (edition == "nogms") != ("-nogms-" in os.path.basename(z)):
            die(f"{os.path.basename(z)}: -nogms- in the name if and only if the package is the no-Google edition")
    print(f"edition: {edition}, channel {channel} " + ("= the image's" if channel not in IMAGE_CHANNEL
                                                         else "is the beta of the image's") + f" {mf}")
    return edition


def variant_marker(zpath):
    md = vm.zip_lines(zpath)
    if md is None:
        return "unknown"
    v = [x.split("=", 1)[1] for x in md if x.startswith("lumen-variant=")]
    return v[0] if v else "public"


def is_private(zpath):
    """True for a make_ota.py --private package (name or metadata marker)."""
    if "PRIVATE" in os.path.basename(zpath).upper():
        return True
    md = vm.zip_lines(zpath)
    if md is None:
        return True                      # no metadata: not ours, fail closed
    return "lumen-variant=private" in md


def z9x_package(zpath, kind, base_url, from_id=None):
    if not os.path.isfile(zpath):
        die(f"no {zpath}")
    name = os.path.basename(zpath)
    if is_private(zpath):
        die(f"{name} is a PRIVATE package (MediaTek / XGIMI files inside): never in a manifest or a release")
    if not name.endswith("-ota.zip"):
        die(f"{name}: package names end with -ota.zip")
    return package(zpath, kind, base_url, from_id)


def bind_to_clean_image(image, zips, old_image=None, has_full=True):
    """The variant comes from the bound image, never from a name or the build computer's metadata alone."""
    import check_release_assets as cra
    if not os.path.isfile(image):
        die(f"no {image}")
    errs = []
    print(f"scanning {image} (must be clean: no MediaTek / XGIMI content) ...", flush=True)
    if not cra.scan_image(image, errs):
        if has_full or not old_image or not all(variant_marker(z) == "clean-delta" for z in zips):
            die("--image is not a clean public image: " + "; ".join(errs[:8]) + " (a private --image is allowed "
                "only for clean deltas: no --full, every package lumen-variant=clean-delta, --old-image)")
        import delta_proof
        for z in zips:
            e2 = []
            if not delta_proof.prove(z, image, old_image, e2):
                die(f"{os.path.basename(z)}: delta proof failed: " + "; ".join(e2[:8]))
            print(f"{os.path.basename(z)}: delta proof OK, no MediaTek / XGIMI byte")
        return "clean-delta"
    want = sha256(image)
    for z in zips:
        e2 = []
        got = cra.ota_new_hash(z, e2)
        if got is None:
            die(f"{os.path.basename(z)}: " + "; ".join(e2))
        if got != want:
            die(f"{os.path.basename(z)}: its payload installs system sha256 {got[:16]}..., --image is {want[:16]}...")
    print(f"bound: {len(zips)} package(s) install exactly --image ({want[:16]}...), which scans clean")
    return "public"


Z9X_PUBLISHED = {"1.0.11-beta1": 10013}   # it went out before the Z9X took the common formula


def version_code(version):
    """ro.lumen.version_code of a Z9X release: major*10000 + minor*100 + patch + 1, + 2 since 1.0.8 (1.0.9 = 10011), and from
    1.0.11 on the formula of all models (ota_conf.version_code). The updater offers only a higher code."""
    if version in Z9X_PUBLISHED:
        return Z9X_PUBLISHED[version]
    x, y, z = (int(n) for n in version.split("-")[0].split("."))
    if (x, y, z) >= (1, 0, 11):
        return ota_conf.version_code(version)
    base = x * 10000 + y * 100 + z
    return base + (2 if base >= 10008 else 1)


def check_version(version, channel):
    """--version is x.y.z (minor, patch below 100); a beta channel (PACKAGE_TAG) also takes x.y.z-betaN."""
    if VERSION_RE.fullmatch(version):
        return
    if BETA_VERSION_RE.fullmatch(version):
        if channel not in PACKAGE_TAG:
            die(f"version {version!r}: a -betaN version only goes into a beta channel ({', '.join(PACKAGE_TAG)})")
        return
    die(f"version {version!r}: expected major.minor.patch (minor, patch below 100)"
        + (", or major.minor.patch-betaN" if channel in PACKAGE_TAG else ""))


def z9x_main(argv):
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--version", required=True)
    ap.add_argument("--version-code", type=int, required=True)
    ap.add_argument("--build-id", required=True)
    ap.add_argument("--build-utc", type=int, required=True)
    ap.add_argument("--image", required=True, help="the clean system.img every listed payload installs (scanned here)")
    ap.add_argument("--full", help="the full package (required unless every package is a clean delta)")
    ap.add_argument("--old-image", help="clean deltas: the exact source image, for delta_proof.py")
    ap.add_argument("--delta", action="append", default=[], help="ZIP=FROM_BUILD_ID")
    ap.add_argument("--changelog", required=True, help='JSON {"en": "...", "ru": "...", ...}')
    ap.add_argument("--vendor", action="append", default=[],
                    help="allowed ro.vendor.build.version.incremental (default: %s)" % " ".join(VENDOR_DEFAULT))
    ap.add_argument("--blobs-set", action="append", default=[])
    ap.add_argument("--min-version-code", type=int, default=10000)
    ap.add_argument("--channel", default="stable", choices=CHANNELS)
    ap.add_argument("--repo", default="Project-Lumen-OS/lumen-os")
    ap.add_argument("--out", required=True)
    ap.add_argument("--keys", default=os.environ.get("KEYS_DIR") or os.environ.get("LUMEN_KEYS") or os.path.expanduser("~/.lumen-keys"))
    ap.add_argument("--unsigned", action="store_true",
                    help="the build host: write the JSON and check it with a throwaway key made here, then drop that "
                         ".sig; the signing computer signs these exact bytes with the OTA key (tools/release/sign.sh)")
    a = ap.parse_args(argv)

    # version_code : major*10000 + minor*100 + patch + 1 since 1.0.0 (the 1.0 test builds carry
    # 10000), + 2 from 1.0.8 (the withdrawn first 1.0.8 build had 10009), decision O1 from 1.0.11
    check_version(a.version, a.channel)
    vc = version_code(a.version)
    if vc != a.version_code:
        die(f"version_code {a.version_code} != {vc}")
    ch = changelog(a.changelog)
    if not a.full and not a.delta:
        die("no package (--full and/or --delta)")
    variant = bind_to_clean_image(a.image, ([a.full] if a.full else []) + [d.split("=", 1)[0] for d in a.delta],
                                  a.old_image, bool(a.full))
    # release/ota/image/README.md: public images read update-public.json (tools/lumen_v1.sh VARIANT=public sets
    # ro.lumen.ota.manifest_url), the maintainer's private images update-stable.json: a manifest never offers one
    # variant's packages to the other (a public full package would leave a private projector without its
    # lumen_blobs partition: no sound, no secure video)
    if (variant == "public") != a.channel.startswith("public"):
        die(f"--channel {a.channel}: packages for {'PUBLIC' if variant == 'public' else 'PRIVATE (clean delta)'} images "
            f"belong in {'a public channel (update-public-nogms.json)' if variant == 'public' else 'a non-public channel (update-stable.json)'}")
    check_edition(a.image, a.old_image, ([a.full] if a.full else []) + [d.split("=", 1)[0] for d in a.delta], a.channel)
    base = package_base(a.repo, a.channel, a.version)
    pk = [z9x_package(d.split("=", 1)[0], "delta", base, d.split("=", 1)[1]) for d in a.delta]
    if a.full:
        pk.append(z9x_package(a.full, "full", base))
    m = {
        "schema": 1, "device": "z9x", "channel": a.channel, "published_utc": int(time.time()),
        "version": a.version, "version_code": a.version_code, "build_utc": a.build_utc,
        "build_id": a.build_id,
        "requires": {"vendor_incremental": a.vendor or VENDOR_DEFAULT, "min_version_code": a.min_version_code,
                     "blobs_set": a.blobs_set},
        "changelog": ch, "packages": pk,
    }
    if a.unsigned:
        key = throwaway_key(tempfile.mkdtemp(prefix="lumen-mm-"))
    else:
        sign_tar.check_keys_dir(a.keys)
        key = sign_tar.release_cert(a.keys, "ota", "openssl", need_key=True)

    def pub():
        p = os.path.join(tempfile.mkdtemp(), "pub.pem")
        subprocess.run(f'openssl x509 -in "{key["pem"]}" -pubkey -noout > "{p}"', shell=True, check=True)
        return p
    out, data = write_signed(a.out, a.channel, m, key["pk8"], pub)
    if a.unsigned:
        os.remove(out + ".sig")
        shutil.rmtree(os.path.dirname(key["pk8"]), ignore_errors=True)
        print(f"OK {out} ({len(data)} bytes), unsigned (the throwaway signature round trip passed); packages: "
              + summary(pk))
        return
    print(f"OK {out} ({len(data)} bytes) + .sig; packages: " + summary(pk))


# ------------------------------------------------------------------ a model with devices/<codename>/ota.conf
MIN_VERSION_CODE = 1000000


def device_package(dev, zpath, kind, base_url, version, image_sha, from_id=None):
    c = dev["ota"]
    if not os.path.isfile(zpath):
        die(f"no {zpath}")
    name = os.path.basename(zpath)
    pre = f"lumen-os-{c['wire_id']}-{version}-nogms-"
    if kind == "full" and name != pre + "full-ota.zip":
        die(f"{name}: the full package of {version} is {pre}full-ota.zip")
    if kind == "delta" and not re.fullmatch(re.escape(pre) + r"from-[0-9][A-Za-z0-9.-]*-ota\.zip", name):
        die(f"{name}: a delta of {version} is {pre}from-<old version>-ota.zip")
    md = vm.zip_lines(zpath)
    if md is None:
        die(f"{name}: no META-INF/com/android/metadata")
    for line in (f"pre-device={c['wire_id']}", "lumen-edition=nogms", f"lumen-device={c['wire_id']}"):
        if line not in md:
            die(f"{name}: no {line} in META-INF/com/android/metadata (made for another device?)")

    def check(name, manifest):
        try:
            top = spl.top_fields(manifest)
        except ValueError as e:
            die(f"{name}: payload manifest: {e}")
        spl.system_update(top)
        if not top.get(16, [0])[0]:
            die(f"{name}: not a partial update")
        spl.check_dpi(top, c)
        got = spl.ota_new_hash(manifest)
        if got != image_sha:
            die(f"{name}: its payload installs system sha256 {str(got)[:16]}..., --image is {image_sha[:16]}...")
        pu = {n: v for n, _, v, _ in spl.fields(top[13][0])}
        if (kind == "delta") != (6 in pu):
            die(f"{name}: a {kind} package, but the payload {'has' if 6 in pu else 'has no'} old_partition_info")
    return package(zpath, kind, base_url, from_id, check)


# The allow list of a first Installer channel file, for an image that lists no blobs_allow.txt (the line keeps its list
# under the name its blobs.conf gives): nothing is parsed or run from the image. The set is taken only when the image
# carries, byte for byte, the files the repo's own recipe for the device installs (blobs.conf, the allow list at the
# name that blobs.conf gives, lumen_blobs.sh), as regular files; the name and the set come from the repo's files.
# That the device accepts that blobs.conf is proven in the unit test (model_test.py), which runs the checked-in
# lumen_blobs.sh settings check over every blobs.conf CHECKED_IN_CONFS lists; the recipe's conf must be one of them.
NAMED_ALLOW = re.compile(r"(?!\.)[a-z0-9_.]*_allow\.txt")
READER = "release/ota/image/lumen_blobs.sh"


class NamedListError(Exception):
    pass


def checked_in_confs(root=G):
    """The blobs.conf files of the tree (repo paths): the ones the unit test proves the device's reader accepts."""
    import glob
    pats = ("devices/*/image/blobs.conf", "vendors/**/image/blobs.conf", "release/ota/image/blobs.conf")
    return sorted({os.path.relpath(p, root) for x in pats for p in glob.glob(os.path.join(root, x), recursive=True)})


def recipe_blobs(codename, root=G):
    """(blobs.conf, allow list, reader) repo paths of the files that the image of CODENAME gets."""
    p = os.path.join(root, "tools", "devices")
    if p not in sys.path:
        sys.path.insert(0, p)
    import image_plan
    files = image_plan.plan(codename, root).files()
    conf, reader = files.get("etc/lumen/blobs.conf"), files.get("etc/lumen/lumen_blobs.sh")
    if not conf or not reader:
        raise NamedListError("the image of %s has no blobs.conf or no reader" % codename)
    with open(os.path.join(root, conf), encoding="utf-8") as f:
        name = next((line[6:].strip() for line in f if line.startswith("allow=")), "")
    allow = files.get("etc/lumen/" + name)
    if not allow:
        raise NamedListError("the image of %s has no list %r, which %s names" % (codename, name, conf))
    return conf, allow, reader


def conf_allow_name(conf, what="blobs.conf"):
    """The allow list name of a blobs.conf of the repo (bytes): its one allow= line, a name the device's reader accepts
    (the host test runs the reader's own settings check over every checked-in blobs.conf and compares)."""
    try:
        names = [x[len("allow="):] for x in conf.decode("utf-8").split("\n") if x.startswith("allow=")]
    except UnicodeDecodeError:
        names = []
    if len(names) != 1 or not NAMED_ALLOW.fullmatch(names[0]):
        raise NamedListError("%s gives no single allow list name" % what)
    return names[0]


def named_blobs_sets(img, codename, root=G):
    """The set= lines of the allow list the repo's recipe for CODENAME installs, for an image that carries exactly the
    files of that recipe (blobs.conf, the allow list at the name blobs.conf gives, lumen_blobs.sh: regular files, same
    sha256). Anything else raises NamedListError with the reason."""
    try:
        conf, allow, reader = recipe_blobs(codename, root)
        if conf not in checked_in_confs(root):
            raise NamedListError("the recipe's %s is not one of the checked-in blobs.conf files the host test proves" % conf)
        if reader != READER:
            raise NamedListError("the recipe's reader is %s, not %s" % (reader, READER))
        repo = {p: open(os.path.join(root, p), "rb").read() for p in (conf, allow, reader)}
        name = conf_allow_name(repo[conf], conf)
        for path, ipath in ((conf, "blobs.conf"), (allow, name), (reader, "lumen_blobs.sh")):
            ipath = "/system/etc/lumen/" + ipath
            k, why = ota_conf.kind_info(img, ipath)
            if k != "file":
                raise NamedListError("the image's %s is not a regular file%s" % (ipath, " (%s)" % why if why else ""))
            got = ota_conf.cat(img, ipath)
            if got is None or hashlib.sha256(got).digest() != hashlib.sha256(repo[path]).digest():
                raise NamedListError("the image's %s differs from the recipe's %s" % (ipath, path))
        sets = [x.split("=", 1)[1].strip() for x in repo[allow].decode("utf-8", "replace").splitlines() if x.startswith("set=")]
        if not sets:
            raise NamedListError("%s lists no set=" % allow)
        return sets
    except NamedListError:
        raise
    except Exception as e:
        raise NamedListError("%s: %s" % (type(e).__name__, e))


def blobs_sets(img):
    """The set= lines of the image's /system/etc/lumen/blobs_allow.txt."""
    b = ota_conf.cat(img, "/system/etc/lumen/blobs_allow.txt")
    if b is None:
        return []
    return [x.split("=", 1)[1].strip() for x in b.decode("utf-8", "replace").splitlines() if x.startswith("set=")]


def device_main(argv):
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--device", required=True)
    ap.add_argument("--root", default=ota_conf.ROOT, help="the tree whose registry is read (tests: a scratch copy)")
    ap.add_argument("--version")
    ap.add_argument("--version-code", type=int)
    ap.add_argument("--build-id")
    ap.add_argument("--build-utc", type=int)
    ap.add_argument("--image", required=True, help="the public system.img every listed payload installs")
    ap.add_argument("--full", required=True, help="the full package")
    ap.add_argument("--delta", action="append", default=[], help="ZIP=FROM_BUILD_ID")
    ap.add_argument("--changelog", required=True, help='JSON {"en": "...", "ru": "...", ...}')
    ap.add_argument("--vendor", action="append", default=[], help="allowed ro.vendor.build.version.incremental")
    ap.add_argument("--min-version-code", type=int, default=MIN_VERSION_CODE)
    ap.add_argument("--channel", required=True)
    ap.add_argument("--out", required=True)
    ap.add_argument("--keys", help="the OTA key folder (default: the registry's keys_dir/ota)")
    ap.add_argument("--unsigned", action="store_true",
                    help="the build host: write the JSON and check it with a throwaway key made here, then drop that "
                         ".sig; the signing computer signs these exact bytes with the model's key (tools/release/sign.sh)")
    a = ap.parse_args(argv)

    try:
        dev = ota_conf.device(os.path.abspath(a.root), a.device, publish=True)
        c = dev["ota"]
        if a.channel not in dev["channels"]:
            raise ota_conf.OtaError(f"--channel {a.channel}: {dev['name']}'s channels are {' '.join(dev['channels'])}")
        ota_conf.channel_open(dev, a.channel)
        if a.keys:
            ota_conf.refuse_keys(ota_conf.devices.load(dev["root"]), a.device, a.keys)
        props, img_ch = ota_conf.check_image(dev, a.image)
    except ota_conf.OtaError as e:
        die(str(e))
    if a.channel != img_ch and a.channel != c.get("stage_channel"):
        die(f"--channel {a.channel}: --image reads update-{img_ch}.json (ro.lumen.ota.manifest_url): its packages "
            f"belong in --channel {img_ch}" + (f" (or the staging channel {c['stage_channel']})" if c.get("stage_channel") else ""))
    version = a.version or props["ro.lumen.version"]
    try:
        vc = ota_conf.version_code(version)
    except ota_conf.OtaError as e:
        die(str(e))
    want = {"version": (version, props["ro.lumen.version"]),
            "version-code": (a.version_code if a.version_code is not None else vc, int(props["ro.lumen.version_code"])),
            "build-id": (a.build_id or props["ro.lumen.build_id"], props["ro.lumen.build_id"])}
    if props.get("ro.build.date.utc", "").isdigit():
        want["build-utc"] = (a.build_utc if a.build_utc is not None else int(props["ro.build.date.utc"]),
                             int(props["ro.build.date.utc"]))
    elif a.build_utc is None:
        die("--image has no ro.build.date.utc: give --build-utc")
    else:
        want["build-utc"] = (a.build_utc, a.build_utc)
    for k, (given, img) in want.items():
        if given != img:
            die(f"--{k} {given} != the image's {img}")
    if a.version_code not in (None, vc):
        die(f"version_code {a.version_code}: {version} needs {vc} (x*1000000 + y*10000 + z*100 + n)")
    if a.min_version_code < MIN_VERSION_CODE or a.min_version_code > vc:
        die(f"--min-version-code {a.min_version_code}: between {MIN_VERSION_CODE} and {vc}")
    ch = changelog(a.changelog)
    base = vm.base_url(dev, version)
    image_sha = sha256(a.image)
    pk = [device_package(dev, d.split("=", 1)[0], "delta", base, version, image_sha, d.split("=", 1)[1])
          for d in a.delta if "=" in d]
    if len(pk) != len(a.delta):
        die("--delta ZIP=FROM_BUILD_ID")
    pk.append(device_package(dev, a.full, "full", base, version, image_sha))
    print(f"bound: {len(pk)} package(s) install exactly --image ({image_sha[:16]}...), which passed {c['scanner']}")
    m = {
        "schema": 1, "device": c["wire_id"], "channel": a.channel, "published_utc": int(time.time()),
        "version": version, "version_code": vc, "build_utc": want["build-utc"][0],
        "build_id": want["build-id"][0],
        "requires": {"vendor_incremental": a.vendor or dev["vendor_firmware"], "min_version_code": a.min_version_code,
                     "blobs_set": blobs_sets(a.image)},
        "changelog": ch, "packages": pk,
    }
    if a.unsigned:
        tmp = ota_conf.temp_dir()
        q = dict(check=True, capture_output=True)
        subprocess.run(["openssl", "genrsa", "-out", tmp + "/k.pem", "4096"], **q)
        subprocess.run(["openssl", "pkcs8", "-topk8", "-nocrypt", "-in", tmp + "/k.pem", "-outform", "DER",
                        "-out", tmp + "/k.pk8"], **q)
        subprocess.run(["openssl", "req", "-new", "-x509", "-key", tmp + "/k.pem", "-subj", "/CN=throwaway", "-days",
                        "1", "-out", tmp + "/c.pem"], **q)
        key, cert = {"pk8": tmp + "/k.pk8"}, tmp + "/c.pem"
    else:
        try:
            key = ota_conf.signing_key(dev, a.keys)
        except ota_conf.OtaError as e:
            die(str(e))
        cert = ota_conf.tree_cert(dev)
    out, data = write_signed(a.out, a.channel, m, key["pk8"], lambda: ota_conf.pubkey(cert, ota_conf.temp_dir()))
    zips = os.path.dirname(os.path.abspath(a.full))
    errs, _ = vm.check(dev, out, out + ".sig", cert,
                       zips if all(os.path.dirname(os.path.abspath(d.split("=", 1)[0])) == zips for d in a.delta) else None)
    if errs:
        for p in (out, out + ".sig"):
            os.remove(p)
        die("the written manifest does not pass verify_manifest: " + "; ".join(errs))
    if a.unsigned:
        os.remove(out + ".sig")
        print(f"OK {out} ({len(data)} bytes), unsigned (the throwaway signature round trip passed); packages: "
              + summary(pk))
        return
    print(f"OK {out} ({len(data)} bytes) + .sig; packages: " + summary(pk))
    print(f"Publish (owner): gh release upload {c['manifest_tag']} {out} {out}.sig --clobber, then "
          f"python3 -B {os.path.relpath(os.path.join(HERE, 'check_release.py'), G)} --device {a.device}")


def main(argv):
    if any(x == "--device" or x.startswith("--device=") for x in argv):
        device_main(argv)
    else:
        z9x_main(argv)


if __name__ == "__main__":
    main(sys.argv[1:])
