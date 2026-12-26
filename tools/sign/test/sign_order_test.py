#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""sign_order.py with made-up packages and throwaway keys: what it signs, what it keeps, what it refuses. The real modules are in
sign_order_module_test.py, here only the comparison of two file systems is asked, with made-up nodes."""
import contextlib
import hashlib
import io
import json
import os
import re
import shutil
import subprocess
import sys
import tempfile
import types
import zipfile

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(os.path.dirname(os.path.dirname(HERE)))
sys.path.insert(0, os.path.dirname(HERE))
import key_files  # noqa: E402
import sign_order  # noqa: E402

SDK = os.environ["ANDROID_HOME"]
TOOL = os.environ.setdefault("BUILD_TOOLS", os.path.join(SDK, "build-tools/36.0.0"))
MANIFEST = '<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="%s"><uses-sdk android:minSdkVersion="%d" android:targetSdkVersion="34"/><application/></manifest>'
AOSP = os.path.join(ROOT, "apps/sdk/testkeys/platform")        # the public AOSP platform key, as every package of a base has it
bad = 0


def check(name, good, seen=""):
    global bad
    print("%s %s%s" % ("ok  " if good else "FAIL", name, "" if good else ": %s" % (seen,)))
    bad += not good


def sha(data):
    return hashlib.sha256(data).hexdigest()


def read(path):
    with open(path, "rb") as f:
        return f.read()


def write(path, data):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "wb") as f:
        f.write(data)
    return path


def key(folder, name, bits=2048):
    os.makedirs(folder, mode=0o700, exist_ok=True)
    base = os.path.join(folder, name)
    subprocess.run(["openssl", "req", "-x509", "-newkey", "rsa:%d" % bits, "-nodes", "-keyout", base + ".tmp", "-out", base + ".x509.pem", "-days", "9000", "-subj", "/CN=throwaway " + name], check=True, capture_output=True)
    subprocess.run(["openssl", "pkcs8", "-topk8", "-nocrypt", "-in", base + ".tmp", "-outform", "DER", "-out", base + ".pk8"], check=True)
    os.remove(base + ".tmp")
    os.chmod(base + ".pk8", 0o600)
    return base


def certificate(base):
    return sha(key_files.pem_to_der(read(base + ".x509.pem")))


def package(top, name, min_sdk=34, aligned=True):
    """A small package with a packed and a stored file, on a page of 16 KB if it is aligned"""
    xml, apk = write(os.path.join(top, name + ".xml"), (MANIFEST % (name, min_sdk)).encode()), os.path.join(top, name + ".apk")
    subprocess.run([os.path.join(TOOL, "aapt2"), "link", "--manifest", xml, "-I", os.path.join(SDK, "platforms/android-34/android.jar"), "-o", apk], check=True)
    with zipfile.ZipFile(apk, "a") as z:
        z.writestr(zipfile.ZipInfo("classes.dex", (2009, 1, 1, 0, 0, 0)), name.encode() * 500, zipfile.ZIP_DEFLATED)
        z.writestr(zipfile.ZipInfo("lib/arm64-v8a/a.so", (2009, 1, 1, 0, 0, 0)), b"\x7fELF" * 100, zipfile.ZIP_STORED)
    if aligned:
        subprocess.run([os.path.join(TOOL, "zipalign"), "-P", "16", "-f", "4", apk, apk + ".aligned"], check=True)
        os.replace(apk + ".aligned", apk)
    return apk


def lies_on(page, apk):
    return subprocess.run([os.path.join(TOOL, "zipalign"), "-c", *page, "4", apk], capture_output=True).returncode == 0


def signed(apk, base, *flags):
    subprocess.run([os.path.join(TOOL, "apksigner"), "sign", "--key", base + ".pk8", "--cert", base + ".x509.pem", *flags, "--v4-signing-enabled", "false", apk], check=True)
    return apk


def said(file):
    return subprocess.run([os.path.join(TOOL, "apksigner"), "verify", "-v", "--print-certs", file], capture_output=True, text=True).stdout


def order(top, model, certificates, rows, facts=(), change=lambda text: text):
    """ORDER/<model> for rows (path, kind, role, file, inner)"""
    f = dict({"model": model, "version": "1.2.3-beta4", "buildId": "20261225", "commit": "a" * 40, "baseSha256": "b" * 64, "reviewSha256": "c" * 64}, **dict(facts))
    lines = [("lumen-sign-order", "1"), *f.items(), *[("certificate", *c) for c in certificates], sign_order.COLUMNS]
    for path, kind, role, file, inner in rows:
        data = read(file)
        write(os.path.join(top, "objects", sha(data)), data)
        lines.append((path, kind, role, sha(data), str(len(data)), inner))
    write(os.path.join(top, model, "order.tsv"), change("".join("\t".join(line) + "\n" for line in lines)).encode())
    return top


def ask(*args):
    """(exit code, what the program said)"""
    out = io.StringIO()
    with contextlib.redirect_stdout(out), contextlib.redirect_stderr(out):
        try:
            code = sign_order.main(list(args))
        except SystemExit as e:
            code = e.code
    return code, out.getvalue()


def files(top):
    return sorted(os.path.relpath(os.path.join(d, f), top) for d, _, names in os.walk(top) for f in names)


# An installed projector takes no package with another key, so what each model has had from its first image on stays: the folder of its keys, and what gets one
rules = sign_order.key_rules()
check("the keys of a model lie in the folder of its name, but for the three oldest", {m: folder for m, (folder, _, _) in rules.items() if folder != m} == {"g0058": "play6", "g0082": ".", "g0130": "goat_elegant"}, rules)
check("only the Z9X is signed in full", {m: roles for m, (_, roles, _) in rules.items() if roles != {"platform"}} == {"g0082": set(sign_order.ROLES)}, rules)
check("only its modules and those of the Play 6 have keys of their own", {m: own for m, (_, _, own) in rules.items() if own != "module"} == {"g0058": "changed", "g0082": "release"}, rules)


with tempfile.TemporaryDirectory() as t:
    keys, fin, apks = [os.path.join(t, d) for d in ("keys", "finished", "apks")]
    os.makedirs(keys, mode=0o700)
    one, two, hb, stranger = key(keys + "/g0063", "platform"), key(keys + "/g0111", "platform"), key(keys + "/goat_elegant", "platform"), key(t + "/other", "stranger")
    shutil.copy(AOSP + ".pk8", t + "/aosp.pk8")
    shutil.copy(AOSP + ".x509.pem", t + "/aosp.x509.pem")
    aosp = t + "/aosp"
    base = signed(package(apks, "org.base"), aosp, "--v1-signing-enabled", "false")
    only2 = signed(package(apks, "org.two"), aosp, "--v1-signing-enabled", "false", "--v3-signing-enabled", "false")
    old = signed(package(apks, "org.old", 21), aosp)
    own = package(apks, "org.own")
    crooked = package(apks, "org.crooked", aligned=False)
    foreign = signed(package(apks, "org.foreign"), stranger)
    cert = {b: certificate(b) for b in (one, two, hb)}

    def rows(*files):
        return [("system/app/%d/a.apk" % n, "apk", "platform", f, "-") for n, f in enumerate(files)]

    def run(top, *more, out=None, keys=keys):
        return ask(top, out or top + "-signed", "--keys", keys, "--finished", fin, *more)

    # ---- what it signs
    o = order(t + "/o", "g0063", [("platform", cert[one])], rows(base, own, only2, old, crooked))
    order(o, "g0111", [("platform", cert[two])], rows(base, own))
    order(o, "g0130", [("platform", cert[hb])], rows(base))
    code, text = run(o, "--check")
    check("--check asks the order and the keys and writes nothing", code == 0 and not os.path.exists(o + "-signed") and files(fin) == [], text)
    code, text = run(o)
    check("three models", code == 0 and "8 files signed now" in text and "checked: 8 files for 3 models" in text, text)
    answer = {m: [line.split("\t") for line in read(o + "-signed/%s/signed.tsv" % m).decode().splitlines()] for m in ("g0063", "g0111", "g0130")}
    check("the head of an answer", answer["g0063"][:3] == [["lumen-signed", "1"], ["order", sha(read(o + "/g0063/order.tsv"))], ["path", "unsigned", "signed", "size"]], answer["g0063"][:3])
    check("one row for each row, in the same order", [r[:2] for r in answer["g0063"][3:]] == [[p, sha(read(f))] for p, _, _, f, _ in rows(base, own, only2, old, crooked)], answer["g0063"])
    there = {m: [o + "-signed/objects/" + r[2] for r in a[3:]] for m, a in answer.items()}
    check("each file lies under its sha256 with its size", all(sha(read(o + "-signed/objects/" + r[2])) == r[2] and os.path.getsize(o + "-signed/objects/" + r[2]) == int(r[3]) for a in answer.values() for r in a[3:]))
    check("nothing else is there", files(o + "-signed") == sorted(["%s/signed.tsv" % m for m in answer] + ["objects/" + r[2] for a in answer.values() for r in a[3:]]), files(o + "-signed"))
    check("each model has its own certificate", all("Signer #1 certificate SHA-256 digest: " + cert[k] in said(f) and "Number of signers: 1" in said(f) for m, k in (("g0063", one), ("g0111", two), ("g0130", hb)) for f in there[m]))

    def schemes(file):
        return re.findall(r"^Verified using (v[123]) scheme .*: true$", said(file), re.M)

    check("a package without a signature gets v2 and v3", set(sign_order.signing_block(read(there["g0063"][1]))) >= {sign_order.V2, sign_order.V3} and "v1" not in schemes(there["g0063"][1]))
    check("one that had v2 alone stays so", sign_order.V3 not in sign_order.signing_block(read(there["g0063"][2])) and schemes(there["g0063"][2]) == ["v2"], schemes(there["g0063"][2]))
    check("one for old systems keeps v1", "v1" in schemes(old) and "v1" in schemes(there["g0063"][3]), (schemes(old), schemes(there["g0063"][3])))
    check("the files in a package stay", all(sign_order.entries(read(a)) == sign_order.entries(read(b)) for a, b in zip((base, own, only2, old, crooked), there["g0063"])))
    check("a stored library stays on its page of 16 KB", lies_on(["-P", "16"], base) and all(lies_on(["-P", "16"], f) for f in there["g0063"]))
    check("a package that is not aligned is so afterwards", not lies_on([], crooked) and lies_on([], there["g0063"][4]))
    direct = signed(shutil.copy(own, t + "/direct.apk"), one, "--min-sdk-version", "34", "--v1-signing-enabled", "false", "--v2-signing-enabled", "true", "--v3-signing-enabled", "true", "--alignment-preserved", "true")
    check("the bytes are those of apksigner alone", read(direct) == read(there["g0063"][1]))
    secrets = [read(b + ".pk8") for b in (one, two, hb)]
    check("no private key is in what it writes", not any(s in read(os.path.join(d, f)) for d in (fin, o + "-signed") for f in files(d) for s in secrets))

    play6 = key(keys + "/play6", "platform")
    code, text = run(order(t + "/o4", "g0058", [("platform", certificate(play6))], rows(own, base)))
    check("the keys of the Play 6 lie in the folder of its own name", code == 0 and all("certificate SHA-256 digest: " + certificate(play6) in said(os.path.join(t, "o4-signed/objects", f)) for f in os.listdir(t + "/o4-signed/objects")), text)

    # ---- the key of the film database, which Lumen Home gets here
    def home(name, version, *more, film=None, model="g0111", file=own):
        top = order("%s/%s" % (t, name), model, [("platform", cert[two])], [("system/app/0/a.apk", "apk", "platform", own, "-"), ("system/priv-app/LumenHome/LumenHome.apk", "apk", "platform", file, "-")], [("version", version)])
        code, text = run(top, *more)
        signed_files = {} if code else {line.split("\t")[0]: top + "-signed/objects/" + line.split("\t")[2] for line in read(top + "-signed/%s/signed.tsv" % model).decode().splitlines()[3:]}
        return code, text, signed_files
    film = write(t + "/film", b"0123456789abcdef0123456789abcdef\n")
    os.chmod(film, 0o600)
    code, text, _ = home("h1", "1.0.10-beta5")
    check("no release without it", code == 1 and "g0111: Lumen Home has no key of the film database, and there is none in %s/tmdb_key" % keys in text, text)
    code, text, got = home("h2", "0.0.0")
    check("a checking build goes without", code == 0 and all(sign_order.FILM not in zipfile.ZipFile(f).namelist() for f in got.values()), text)
    code, text, got = home("h3", "1.0.10-beta5", "--film-key", film)
    a, b = [got[p] for p in sorted(got)]
    check("Lumen Home gets it as its last entry, and no other package does", code == 0 and zipfile.ZipFile(b).namelist() == zipfile.ZipFile(own).namelist() + [sign_order.FILM] and zipfile.ZipFile(b).read(sign_order.FILM) == read(film).strip()
          and zipfile.ZipFile(a).namelist() == zipfile.ZipFile(own).namelist(), text)
    check("its signature holds, and a stored library stays on its page", "certificate SHA-256 digest: " + cert[two] in said(b) and lies_on(["-P", "16"], b), said(b))
    check("nobody reads the key in the log", read(film).strip().decode() not in text, text)
    with_key = shutil.copy(own, t + "/with-key.apk")
    with zipfile.ZipFile(with_key, "a") as z:
        z.writestr(zipfile.ZipInfo(sign_order.FILM, (2009, 1, 1, 0, 0, 0)), b"another-key-of-somebody")
    code, text, got = home("h4", "1.0.10-beta5", "--film-key", film, file=with_key)
    check("one that has a key keeps it", code == 0 and zipfile.ZipFile(got["system/priv-app/LumenHome/LumenHome.apk"]).read(sign_order.FILM) == b"another-key-of-somebody", text)
    os.chmod(film, 0o644)
    check("a key that others can read is refused", "must have the mode 600" in home("h5", "1.0.10-beta5", "--film-key", film)[1])
    os.chmod(film, 0o600)
    write(film, b"two\nlines of something\n")
    check("a file that is no key is refused", "is no file with a key in one line" in home("h6", "1.0.10-beta5", "--film-key", film)[1])
    for path, more, good in (("system/priv-app/LumenHome/LumenHome.apk", "film", True), ("system/app/0/a.apk", "film", False), ("system/priv-app/LumenHome/LumenHome.apk", "other", False)):
        lies = t + "/check-%d" % good + more + path.replace("/", "-")
        after = shutil.copy(own, t + "/after.apk")
        with zipfile.ZipFile(after, "a") as z:
            z.writestr(sign_order.FILM if more == "film" else "assets/other", b"x")
        signed(after, two, "--v1-signing-enabled", "false")
        write(lies + "/order/objects/" + sha(read(own)), read(own))
        write(lies + "/signed/objects/" + sha(read(after)), read(after))
        try:
            sign_order.check_pair(lies + "/order", lies + "/signed", types.SimpleNamespace(path=path, kind="apk", sha=sha(read(own))), sha(read(after)), os.path.getsize(after), cert[two], None)
            seen = True
        except sign_order.Refused as e:
            seen = str(e)
        check("the last check about one more file (%s in %s)" % (more, path), (seen is True) == good, seen)

    # ---- what it does not do again
    before = {f: os.stat(os.path.join(fin, f)).st_mtime_ns for f in files(fin)}
    tables = {m: read(o + "-signed/%s/signed.tsv" % m) for m in answer}
    code, text = run(o)
    check("a second run signs nothing", code == 0 and " 0 files signed now" in text and before == {f: os.stat(os.path.join(fin, f)).st_mtime_ns for f in files(fin)}, text)
    code, text = run(o, "--models", "g0111", out=t + "/part")
    check("--models takes one", code == 0 and sorted(os.listdir(t + "/part")) == ["g0111", "objects"] and len(files(t + "/part/objects")) == 2, text)
    code, text = run(o, "--models", "g0063", out=t + "/part")
    check("the answer for another model stays beside it", code == 0 and tables == {**tables, **{m: read(t + "/part/%s/signed.tsv" % m) for m in ("g0063", "g0111")}} and len(files(t + "/part/objects")) == 7, text)
    hurt = [f for f in files(fin) if f.endswith(answer["g0130"][3][2])][0]
    os.chmod(os.path.join(fin, hurt), 0o644)
    write(os.path.join(fin, hurt), b"other")
    code, text = run(o, out=t + "/again")
    check("a damaged finished file is made anew", code == 0 and " 1 files signed now" in text and "is damaged" in text and tables == {m: read(t + "/again/%s/signed.tsv" % m) for m in answer}, text)
    os.chmod(there["g0111"][0], 0o644)
    os.remove(there["g0111"][0])
    write(there["g0111"][0], b"other")
    code, text = run(o)
    check("a damaged file of the answer ends it", code == 1 and "is not the file that its name says" in text, text)
    order(t + "/o2", "g0063", [("platform", cert[one])], rows(own))
    shutil.copytree(t + "/part", t + "/part2")
    code, text = run(t + "/o2", out=t + "/part2")
    check("the answer to somebody else's order stays alone", code == 1 and "has something else: g0111" in text, text)
    order(t + "/o3", "g0063", [("platform", cert[one])], rows(own))
    order(t + "/o3", "g0111", [("platform", cert[two])], rows(own))
    code, text = run(t + "/o3", "--models", "g0063", out=t + "/part2")
    check("an answer to an older order is refused", code == 1 and "is not the answer to this order" in text, text)
    code, text = run(t + "/o3", out=t + "/part2")
    check("until it is signed anew, and its files are gone then", code == 0 and len(files(t + "/part2/objects")) == 2, text)

    # ---- what it refuses
    number, tools = 0, t + "/tools"      # programs that nothing gets as far as to start
    for name in sign_order.AOSP_TOOLS:
        os.chmod(write(tools + "/bin/" + name, b"#!/bin/false\n"), 0o755)

    def refuse(name, want, files=(base, own), certificates=None, facts=(), change=lambda text: text, spoil=lambda top: None, more=(), keys=keys, model="g0063", table=None):
        global number
        number += 1
        top = order("%s/r%d" % (t, number), model, certificates or [("platform", cert[one])], table or rows(*files), facts, change)
        spoil(top)
        had = files_of_finished()
        code, text = run(top, *more, keys=keys)
        check(name, code not in (0, None) and want in text and files_of_finished() == had and not os.path.exists("%s-signed/%s/signed.tsv" % (top, model)), "%s: %s" % (code, text))

    def files_of_finished():
        return files(fin)

    def swap(a, b):
        def change(text):
            assert a in text, (a, text)
            return text.replace(a, b, 1)
        return change

    refuse("another form", "is no order of this form", change=swap("lumen-sign-order\t1", "lumen-sign-order\t2"))
    refuse("a cut off order", "does not end with a line", change=lambda text: text[:-1])
    refuse("a missing fact", "says nothing of reviewSha256", change=swap("reviewSha256\t%s\n" % ("c" * 64), ""))
    refuse("an unknown fact", "order.tsv: colour blue", change=swap("version\t", "colour\tblue\nversion\t"))
    refuse("a fact twice", "order.tsv: version 1", change=swap("version\t", "version\t1\nversion\t"))
    refuse("a model that the table of the keys does not know", "g0999 has no row in keys.tsv", model="g0999")
    refuse("the order of another model", "is the order of g0111", facts=[("model", "g0111")])
    refuse("no table", "has no table", change=lambda text: text[:text.index("path\tkind")])
    refuse("other columns", "order.tsv: path sort", change=swap("path\tkind", "path\tsort"))
    refuse("no rows", "the files are not sorted", change=lambda text: text[:text.index("system/")])
    refuse("rows that are not sorted", "the files are not sorted", change=lambda text: "".join([*text.splitlines(True)[:-2], *reversed(text.splitlines(True)[-2:])]))
    refuse("a file twice", "one is there twice", change=lambda text: text + text.splitlines(True)[-1])
    refuse("a path that leaves the image", "is no path", change=swap("system/app/0/a.apk", "system/../../a.apk"))
    refuse("a path from the root", "is no path", change=swap("system/app/0/a.apk", "/system/app/0/a.apk"))
    refuse("an unknown kind", "kind jar", change=swap("\tapk\t", "\tjar\t"))
    refuse("an unknown role", "role ota for kind apk", change=swap("\tapk\tplatform", "\tapk\tota"))
    refuse("an inner package in a package", "inner x.apk=platform", change=lambda text: text[:-2] + "x.apk=platform\n")
    refuse("no certificate for a role", "names no certificate for platform", change=swap("certificate\tplatform\t%s\n" % cert[one], ""))
    refuse("a certificate that nothing gets", "a certificate that nothing gets: media", certificates=[("platform", cert[one]), ("media", cert[one])])
    refuse("another certificate than the one of the key", "the order wants " + cert[two], certificates=[("platform", cert[two])])
    refuse("another key than platform for this model", "signs with the key platform alone, not with shared", certificates=[("platform", cert[one]), ("shared", cert[one])],
           table=[("system/a.apk", "apk", "platform", base, "-"), ("system/b.apk", "apk", "shared", own, "-")])
    module = [("system/apex/m.apex", "apex", "module", own, "app/a.apk=platform")]
    refuse("a module with release keys for this model", "role release is not for this model", table=[("system/apex/m.apex", "apex", "release", own, "app/a.apk=platform")])
    refuse("a module that nothing happens to", "does not belong into an order", table=[("system/apex/m.apex", "apex", "module", own, "-")], certificates=[])
    for_play6 = {"model": "g0058", "certificates": [("platform", certificate(play6))]}
    refuse("a module that keeps the AOSP keys on the Play 6", "role module is not for this model", table=module, **for_play6)
    refuse("a module of the Play 6 that nothing happens to", "does not belong into an order", table=[("system/a.apk", "apk", "platform", own, "-"), ("system/apex/m.apex", "apex", "release", own, "-")], **for_play6)
    refuse("a module of the Play 6 without the folder for its keys", "no folder of keys %s/play6/apex" % os.path.realpath(keys), table=[("system/apex/m.apex", "apex", "release", own, "app/a.apk=platform")], more=("--apex-tools", tools), **for_play6)
    refuse("a module without the AOSP tools", "--apex-tools has no apexer", table=module)
    refuse("an inner package twice", "app/a.apk twice", table=[("system/apex/m.apex", "apex", "module", own, "app/a.apk=platform,app/a.apk=platform")])
    refuse("an object that no order names", "no order names", spoil=lambda top: write(top + "/objects/" + "d" * 64, b"stray"))
    refuse("a file beside the order", "is no folder with an order.tsv alone", spoil=lambda top: write(top + "/g0063/notes.txt", b"stray"))
    refuse("a folder without an order", "is no folder with an order.tsv alone", spoil=lambda top: os.makedirs(top + "/g0111"))
    refuse("a missing object", "is missing", spoil=lambda top: os.remove(top + "/objects/" + sha(read(own))))
    refuse("an object with another content", "is not the file that its name says", spoil=lambda top: write(top + "/objects/" + sha(read(own)), read(own)[:-1] + b"x"))
    refuse("an object with another size", "is not the file that its name says", change=lambda text: text.replace("\t%d\t" % len(read(own)), "\t%d\t" % (len(read(own)) + 1)))
    refuse("a model without an order", "no order for g0999", more=("--models", "g0063,g0999"))
    refuse("a package of somebody else", "which is not the one that platform replaces", files=(foreign,))
    broken = write(apks + "/broken.apk", read(base).replace(b"org.baseorg.base", b"org.baseorg.basf") if b"org.baseorg.base" in read(base) else read(base).replace(b"\x7fELF", b"\x7fELG", 1))
    refuse("a package whose signature does not hold", "has a signature that does not hold", files=(broken,))

    def with_keys(name, spoil):
        folder = "%s/keys-%s" % (t, name)
        shutil.copytree(keys, folder)
        spoil(folder + "/g0063")
        return folder

    refuse("a key that others can read", "must have the mode 600", keys=with_keys("open", lambda k: os.chmod(k + "/platform.pk8", 0o644)))
    refuse("a folder of keys that others can enter", "must be 700", keys=with_keys("folder", lambda k: os.chmod(k, 0o755)))
    refuse("a key of another certificate", "does not belong to", keys=with_keys("pair", lambda k: shutil.copy(two + ".pk8", k + "/platform.pk8")))
    refuse("no key", "no key file", keys=with_keys("none", lambda k: os.remove(k + "/platform.pk8")))

    def public(k):
        for end in (".pk8", ".x509.pem"):
            shutil.copy(aosp + end, k + "/platform" + end)
        os.chmod(k + "/platform.pk8", 0o600)

    refuse("the public key as the key of a model", "is a public AOSP key", keys=with_keys("public", public), certificates=[("platform", certificate(aosp))])
    good = order(t + "/both", "g0063", [("platform", cert[one])], rows(own))
    order(good, "g0111", [("platform", cert[one])], rows(own))
    had = files(fin)
    code, text = run(good)
    check("a wrong certificate of one model stops all before the first signature", code == 1 and "g0111: the order wants" in text and files(fin) == had and not os.path.exists(good + "-signed"), text)

    # ---- the certificates of AOSP
    named = json.loads(read(sign_order.KEYMAP))["test_certs"]
    here = os.path.join(ROOT, "tools/sign/testcerts/")
    check("keymap.json names the certificates of testcerts", all(digest == certificate(here + of["aosp"]) and of["release"] in sign_order.ROLES for digest, of in named.items()) and len(named) == 8, named)

    # ---- the last check, asked alone
    row = types.SimpleNamespace(path="p", kind="apk", sha=sha(read(own)))
    lie = t + "/lie/objects/"
    for name, want, file in (("a file with the certificate of another model", "has the certificates", there["g0111"][1]), ("a file with other content", "has other files than the unsigned one", there["g0063"][0]), ("the unsigned file", "is not signed", own)):
        write(lie + sha(read(file)), read(file))
        try:
            sign_order.check_pair(t + "/o", t + "/lie", row, sha(read(file)), os.path.getsize(file), cert[one], None)
            seen = "taken"
        except sign_order.Refused as e:
            seen = str(e)
        check("the last check sees " + name, want in seen, seen)

    # ---- two file systems of a module
    node = ["Type: regular    Mode:  0644   Flags: 0x80000", "User:  1000   Group:  1000   Project:     0   Size: 42", "ctime: 0x00000000:00000000", 'security.selinux (26) = "u:object_r:system_file:s0\\000"']
    nodes, content = {"/": ["Type: directory"], "/a.apk": node, "/lib/b.so": node}, {"/a.apk": "1", "/lib/b.so": "2"}

    def differ(name, want, nodes_after, content_after=content, new={"/a.apk": "3"}):
        try:
            sign_order.Signer.compare(types.SimpleNamespace(path="m"), nodes, {**nodes, **nodes_after}, content, {**content, "/a.apk": "3", **content_after}, new)
            seen = ""
        except sign_order.Refused as e:
            seen = str(e)
        check(name, seen == want if not want else want in seen, seen)

    def line(at, a, b):
        return [x.replace(a, b) if n == at else x for n, x in enumerate(node)]

    differ("only the named package is another one", "", {"/a.apk": line(1, "42", "43")}, {"/a.apk": "3"})
    differ("another mode", "m!/a.apk was", {"/a.apk": line(0, "0644", "0600")}, {"/a.apk": "3"})
    differ("another owner", "m!/lib/b.so was", {"/lib/b.so": line(1, "1000", "0")}, {"/a.apk": "3"})
    differ("another time", "m!/lib/b.so was", {"/lib/b.so": line(2, "0x00000000", "0x00000001")}, {"/a.apk": "3"})
    differ("another label", "m!/a.apk was", {"/a.apk": line(3, "system_file", "vendor_file")}, {"/a.apk": "3"})
    differ("another size of a file that stays", "m!/lib/b.so was", {"/lib/b.so": line(1, "42", "43")}, {"/a.apk": "3"})
    differ("another content of a file that stays", "m!/lib/b.so has another content", {}, {"/a.apk": "3", "/lib/b.so": "4"})
    differ("a package that is not the signed one", "m!/a.apk is not the signed package", {}, {"/a.apk": "1"})
    differ("one path more", "other paths: /c", {"/c": node}, {"/a.apk": "3", "/c": "5"})

print("sign_order_test: %s" % ("%d FAILED" % bad if bad else "all good"))
sys.exit(1 if bad else 0)
