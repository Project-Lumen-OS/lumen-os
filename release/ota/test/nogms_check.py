#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""Host test of the no-Google release gate (tools/sign/check_image.py check_nogms + check_variant,
docs/NOGMS_PLAN.md section 13 item 3), on the Mac, no base tar, no Google file:

    python3 release/ota/test/nogms_check.py

A small synthetic signed tar (made-up members, a fake APK manifest) and its all_signers.tsv: the clean one
must pass; a leftover presigned / unknown signer row, a com.google.* APK, a gapps.rc, a member under a
nogms_remove.txt path, a sysconfig naming com.android.vending and a build.prop with
ro.com.google.gmsversion must each fail. check_variant: the exact manifest URL per variant and edition,
ro.lumen.gms=0 only on no-Google images, the build id suffix formula, no-Google only as a public image.
Exit status 0 only when every case passes. Writes only into its own temp dir.
"""
import io
import os
import sys
import tarfile
import tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
GSI = os.path.dirname(os.path.dirname(os.path.dirname(HERE)))
sys.path.insert(0, os.path.join(GSI, "tools", "sign"))
sys.path.insert(0, os.path.join(GSI, "release", "ota"))
import check_image as ci  # noqa: E402
import check_release_assets as cra  # noqa: E402

BASE = "https://github.com/Project-Lumen-OS/lumen-os/releases/download/z9x/"
PROD = ("ro.lumen.variant=public\nro.lumen.gms=0\nro.lumen.build_id=lumen-1.0.1-20261009enp\n"
        "ro.lumen.ota.manifest_url=" + BASE + "update-public-nogms.json\n")
SYSCONFIG = (b'<config>\n    <initial-package-state package="org.lumen.updater" stopped="false" />\n</config>\n')


def clean_members():
    return {
        "system/build.prop": b"ro.build.type=userdebug\n",
        "system/product/etc/build.prop": PROD.encode(),
        "system/app/Ok/Ok.apk": cra.fake_apk("org.lumen.selftest"),
        "system/app/Web/Web.apk": cra.fake_apk("com.android.webview"),
        "system/etc/sysconfig/z9x.xml": SYSCONFIG,
        "system/etc/permissions/privapp-permissions-lineage-atv.xml":
            b'<permissions><privapp-permissions package="com.google.android.tvlauncher" /></permissions>\n',
        "system/etc/init/lumen_ota_v1.rc": b"on post-fs-data\n    exec -- /system/bin/true\n",
    }


def signers(paths, extra=()):
    rows = ["# kind\tpath\tsigner_sha256\tsigner\tDN"]
    for p in sorted(paths):
        if p.endswith(".apk"):
            rows.append(f"apk\t{p}\t{'0' * 64}\tplatform\tCN=Lumen OS platform, OU=kmuradoff, O=Lumen OS")
    rows.append(f"apex-apk\tsystem/apex/x.apex!app/A.apk\t{'1' * 64}\treleasekey\tCN=Lumen OS releasekey")
    rows.append(f"apex\tsystem/apex/x.apex\t{'2' * 64}\tapex:x\tCN=Lumen OS APEX x")
    return "\n".join(rows + list(extra)) + "\n"


def run_case(td, name, members, extra_rows=()):
    d = os.path.join(td, name)
    os.makedirs(d)
    tar = os.path.join(d, "t.tar")
    with tarfile.open(tar, "w", format=tarfile.PAX_FORMAT) as t:
        for n, b in sorted(members.items()):
            ti = tarfile.TarInfo(n)
            ti.size, ti.mode = len(b), 0o644
            t.addfile(ti, io.BytesIO(b))
    with open(os.path.join(d, "all_signers.tsv"), "w") as f:
        f.write(signers(members, extra_rows))
    sha, _, data = ci.read_members(tar, set(ci.PROP_FILES))
    p = {}
    for f in ci.PROP_FILES:
        if f in data:
            p.update(ci.props_of(data[f]))
    return ci.check_nogms(d, sha, data, p)


def main():
    fails = 0

    def expect(what, errs, want_ok, why=""):
        nonlocal fails
        ok = not errs
        right = ok == want_ok and (want_ok or any(why in e for e in errs))
        if not right:
            fails += 1
        print(f"{'ok  ' if right else 'FAIL'} {what}: {'passes' if ok else 'fails'}"
              + ("" if right else f" (want {'pass' if want_ok else 'fail: ' + why}): {errs}"))

    with tempfile.TemporaryDirectory(prefix="z9x_nogms_check.") as td:
        m = clean_members()
        expect("clean no-Google tar", run_case(td, "clean", m), True)
        expect("presigned signer row", run_case(td, "presigned", m, [
            f"apk\tsystem/product/overlay/X.apk\t{'3' * 64}\tpresigned:MindTheGapps release key\tCN=x"]), False,
            "not a Lumen release key")
        expect("unknown signer row in an APEX", run_case(td, "other", m, [
            f"apex-apk\tsystem/apex/y.apex!app/B.apk\t{'4' * 64}\tother\tCN=Android"]), False, "not a Lumen release key")
        g = dict(m)
        g["system/app/Gms/Gms.apk"] = cra.fake_apk("com.google.android.gms")
        expect("com.google.* APK", run_case(td, "gpkg", g), False, "Google package com.google.android.gms")
        g = dict(m)
        g["system/app/Play/Play.apk"] = cra.fake_apk("com.android.vending")
        expect("Play Store APK", run_case(td, "vending", g), False, "Google package com.android.vending")
        g = dict(m)
        g["system/product/etc/init/gapps.rc"] = b"on post-fs\n    setprop ro.com.google.gmsversion 14_202403\n"
        errs = run_case(td, "gapps", g)
        expect("gapps.rc (path)", errs, False, "nogms_remove.txt: system/product/etc/init/gapps.rc")
        expect("gapps.rc (gmsversion)", errs, False, "sets gmsversion")
        g = dict(m)
        g["system/product/priv-app/PrebuiltGmsCorePano/readme.txt"] = b"x\n"
        expect("member under a removed path", run_case(td, "under", g), False, "PrebuiltGmsCorePano")
        g = dict(m)
        g["system/etc/sysconfig/z9x.xml"] = SYSCONFIG.replace(b"org.lumen.updater", b"com.android.vending")
        expect("sysconfig naming Play", run_case(td, "sysconfig", g), False, 'names package="com.android.vending"')
        g = dict(m)
        g["system/product/etc/build.prop"] = (PROD + "ro.com.google.gmsversion=14_202403\n").encode()
        expect("build.prop with gmsversion", run_case(td, "prop", g), False, "sets ro.com.google.gmsversion")
        with open(os.path.join(td, "clean", "edition.txt")) as f:
            expect("edition.txt written", [] if f.read().startswith("edition=nogms") else ["no edition.txt"], True)

    # ---- check_variant: manifest URL, ro.lumen.gms, suffix formula, public only
    def props(variant, gms_prop, mf, bid):
        p = {"ro.lumen.build_id": bid, "ro.lumen.ota.manifest_url": BASE + mf}
        if variant == "public":
            p["ro.lumen.variant"] = "public"
        if gms_prop is not None:
            p["ro.lumen.gms"] = gms_prop
        return p
    cases = [
        ("public nogms", "public", "0", props("public", "0", "update-public-nogms.json", "lumen-1.0.1-20261009enp"), True, ""),
        ("public gms", "public", "1", props("public", None, "update-public.json", "lumen-1.0.1-20261009ep"), True, ""),
        ("private gms", "private", "1", props("private", None, "update-stable.json", "lumen-1.0.1-20261009e"), True, ""),
        ("nogms reading update-public.json", "public", "0", props("public", "0", "update-public.json", "lumen-1.0.1-20261009enp"),
         False, "expected"),
        ("nogms without ro.lumen.gms", "public", "0", props("public", None, "update-public-nogms.json", "lumen-1.0.1-20261009enp"),
         False, "ro.lumen.gms=None"),
        ("nogms suffix ep", "public", "0", props("public", "0", "update-public-nogms.json", "lumen-1.0.1-20261009ep"),
         False, "must end in 'np'"),
        ("gms suffix enp", "public", "1", props("public", None, "update-public.json", "lumen-1.0.1-20261009enp"),
         False, "no-Google 'n'"),
        ("gms with ro.lumen.gms", "public", "1", props("public", "0", "update-public.json", "lumen-1.0.1-20261009ep"),
         False, "only GMS=0 images"),
        ("private nogms", "private", "0", props("private", "0", "update-stable-nogms.json", "lumen-1.0.1-20261009en"),
         False, "public image only"),
        ("private suffix p", "private", "1", props("private", None, "update-stable.json", "lumen-1.0.1-20261009ep"),
         False, "reserved for public"),
        # since 1.0.8 the image reads the channel tag z9x, never releases/latest (what 1.0.7 and older read)
        ("nogms reading releases/latest", "public", "0",
         dict(props("public", "0", "update-public-nogms.json", "lumen-1.0.8-20261105anp"),
              **{"ro.lumen.ota.manifest_url": "https://github.com/Project-Lumen-OS/lumen-os/releases/latest/download/update-public-nogms.json"}),
         False, "expected"),
    ]
    for what, variant, gms, p, want_ok, why in cases:
        expect("variant: " + what, ci.check_variant(variant, gms, p), want_ok, why)
    # ---- the table of prebuilt apps (tools/build/prebuilt.py): the public export carries devices/_image/prebuilt.tsv
    # with no rows (export_repo.py writes it): the gate (prebuilt_pins) finds no pin there, and a recipe or a step that
    # names a prebuilt app stops, because the name has no row
    sys.path.insert(0, os.path.join(GSI, "tools", "build"))
    import prebuilt
    import build as lbuild
    row = "\t".join(("Sample", "arm64", "org.example.sample", "1", "sample.apk", "1", "a" * 64, "b" * 64,
                      "https://example.org/sample.apk", "notice.txt"))
    header = "# name\tabi\tpackage\tversion\tfile\tsize\tsha256\tsigner\turl\tnotice\n"
    table = "devices/_image/prebuilt.tsv"
    CONF = {"codename": "m1", "model": "M1", "keys": "k", "ota_channel": "ch", "base": "dir x", "base_pin": "none", "apps": "",
            "props": "", "overlays": "", "tools": "", "steps": "devices/m1/image/steps.tsv", "host": "h",
            "remote_dir": "r", "variants": "std:", "fs": "erofs", "pack": "erofs", "pack_tool": "/bin",
            "version": "release:1\\.0\\.0", "tag": "t", "build_id": "b", "samples": "1.0.0", "release": "1.0.0",
            "options": "self:self", "steps.self": "devices/m1/image/selfbuild.tsv"}

    def tree(files, fn):
        """FN(root) on a made-up tree holding FILES"""
        with tempfile.TemporaryDirectory(prefix="prebuilt_table.") as r:
            for rel, text in files.items():
                os.makedirs(os.path.dirname(os.path.join(r, rel)), exist_ok=True)
                with open(os.path.join(r, rel), "w") as f:
                    f.write(text)
            return fn(r)

    def pins_of(files):
        try:
            return tree(files, lambda r: ([], ci.prebuilt_pins(r)))
        except prebuilt.PrebuiltError as e:
            return [str(e)], None

    errs, pins = pins_of({table: header})
    expect("prebuilt table: the export's header-only table has no pin", errs or ([] if pins == {} else [repr(pins)]), True)
    errs, pins = pins_of({table: header + row + "\n"})
    expect("prebuilt table: a row pins its signer", errs or ([] if pins == {"system/app/Sample/Sample.apk": "b" * 64} else [repr(pins)]), True)
    expect("prebuilt table: no table is an error again", pins_of({})[0], False, "no prebuilt.tsv")
    expect("prebuilt table: a wrong row is an error", pins_of({table: "Sample\tarm64\n"})[0], False, "columns")

    def row_of(text, name, abi):
        def one(r):
            try:
                prebuilt.row(prebuilt.load(os.path.join(r, table)), name, abi)
                return []
            except prebuilt.PrebuiltError as e:
                return [str(e)]
        return tree({table: text}, one)
    expect("prebuilt row: a name of the header-only table has no row", row_of(header, "Sample", "arm64"), False, "no Sample row")
    expect("prebuilt row: a name of a table with its row", row_of(header + row + "\n", "Sample", "arm64"), True)
    expect("prebuilt row: the other ABI has none", row_of(header + row + "\n", "Sample", "arm32"), False, "no Sample row")

    # the rows every self-build file carries since the statistics switch (build.py self_stats_apps_problems): the product
    # tail takes text:ro.lumen.stats.apps={stats_apps}, a tar_resub puts the tail into the product build.prop, a spec row
    # checks the line. The list itself is derived from the consent apps of a real tree (a recipe whose module says
    # consent=statistics), which this made-up tree has none of: the derivation answers one package here.
    STATS_ROWS = ("*\tjoin\t{t}/product_tail.txt\ttext:ro.lumen.stats.apps={stats_apps}\n"
                  "*\ttar_resub\tsystem/product/etc/build.prop\t^# end of file$\t@file({t}/product_tail.txt)\\n# end of file\n"
                  "*\tspec\tT\tsystem/product/etc/build.prop\tro.lumen.stats.apps={stats_apps}\n")

    def self_errors(selfsteps, text):
        """the errors of build.py check_self for a self-build file of a made-up model, with the table TEXT"""
        files = {"devices/m1/build.conf": "".join("%s=%s\n" % kv for kv in CONF.items()),
                 "devices/m1/image/steps.tsv": "*\techo\tx\n", "devices/m1/image/selfbuild.tsv": STATS_ROWS + selfsteps, table: text}

        def one(r):
            errs, derived = [], lbuild.self_stats_apps_of
            lbuild.self_stats_apps_of = lambda root, d: "org.example.sample"
            try:
                lbuild.check_self(r, lbuild.descriptor(r, "m1"), errs.append)
            finally:
                lbuild.self_stats_apps_of = derived
            return errs
        return tree(files, one)
    S = "*\t%s\tSample\tarm64\tsystem/app\n"
    for what, steps, text, want_ok, why in (
            ("a clean self-build file", "*\techo\tprebuilt tar_prebuilt\n", header, True, ""),
            ("a tar_prebuilt step, header-only table", S % "tar_prebuilt", header, False, "no Sample row"),
            ("a prebuilt step, header-only table", S % "prebuilt", header, False, "no Sample row"),
            ("a step behind the flag of the self-build, header-only table", "self\ttar_prebuilt\tSample\tarm64\td\n", header, False,
             "no Sample row"),
            ("an include of a file a step writes (the engine stops on its rows)", "*\tinclude\t{t}/apk_rows.tsv\n", header, True, ""),
            ("a tar_prebuilt step of a row of the table", S % "tar_prebuilt", header + row + "\n", True, ""),
            ("a tar_prebuilt step of the other ABI", "*\ttar_prebuilt\tSample\tarm32\td\n", header + row + "\n", False, "no Sample row")):
        expect("check_self: " + what, self_errors(steps, text), want_ok, why)
    import engine

    def engine_errors(steps):
        """the error of the engine for STEPS of the self-build of a made-up model whose table has no rows"""
        files = {"devices/m1/build.conf": "".join("%s=%s\n" % kv for kv in CONF.items()), "devices/m1/image/steps.tsv": "*\techo\tx\n",
                 "devices/m1/image/selfbuild.tsv": "*\techo\tx\n", table: header, "seed.txt": "x\n"}

        def one(r):
            v = lbuild.descriptor(r, "m1").resolve("1.0.0", ["self"], env=dict(os.environ), out=os.path.join(r, "out"), indir=r)
            os.makedirs(v.vals["t"], exist_ok=True)
            try:
                engine.Engine(v, r).run(steps)
                return []
            except engine.BuildError as e:
                return [str(e)]
        return tree(files, one)
    gen = "{t}/rows.tsv"
    for what, steps, want_ok, why in (
            ("a tar_prebuilt step", [(1, "tar_prebuilt", ["Sample", "arm64", "system/app"])], False, "no Sample row"),
            ("a prebuilt step", [(1, "prebuilt", ["Sample", "arm64", "system/app"])], False, "no Sample row"),
            ("a tar_prebuilt step of a file a step writes (include)", [
                (1, "sub_file", [gen, "seed.txt", "^x$", "*\ttar_prebuilt\tSample\tarm64\tsystem/app"]), (2, "include", [gen])],
             False, "no Sample row"),
            ("a step that names none", [(1, "echo", ["no app"])], True, "")):
        expect("engine, header-only table: " + what, engine_errors(steps), want_ok, why)
    print("nogms check: " + ("FAILED %d" % fails if fails else "all passed"))
    return 1 if fails else 0


if __name__ == "__main__":
    sys.exit(main())
