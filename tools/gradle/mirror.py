#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""mirror.py: a directory with the libraries of the host tests, for a computer without network.

Every file that the build may download is listed with its sha256 in gradle/verification-metadata.xml, and Gradle refuses any
other one. LUMEN_MAVEN names a plain Maven directory with exactly those files. ./gradlew -Plumen.maven=DIR reads it before
every remote repository (settings.gradle.kts), and a file that it lacks comes from Maven Central, checked in the same way.

  LUMEN_MAVEN=DIR python3 tools/gradle/mirror.py update   with network: renew the verification metadata, resolve every
                                                          configuration, then fill the directory
  LUMEN_MAVEN=DIR python3 tools/gradle/mirror.py fill     fill the directory from the cache of Gradle, without network
  python3 tools/gradle/mirror.py check DIR                every listed file is there with its digest, or exit 1
"""
import glob
import hashlib
import os
import shutil
import subprocess
import sys
import xml.etree.ElementTree as ET

HERE = os.path.dirname(os.path.abspath(__file__))
G = os.path.abspath(os.path.join(HERE, "..", ".."))
META = os.path.join(G, "gradle", "verification-metadata.xml")
NS = "{https://schema.gradle.org/dependency-verification}"
CACHE = os.path.join(os.environ.get("GRADLE_USER_HOME", os.path.expanduser("~/.gradle")), "caches", "modules-2",
                     "files-2.1")


def mirror_dir():
    d = os.environ.get("LUMEN_MAVEN")
    if not d:
        sys.exit("mirror.py: LUMEN_MAVEN=DIR says where the files go")
    return d


def artifacts():
    """[(group, name, version, file, sha256)] of the verification metadata."""
    out = []
    for c in ET.parse(META).getroot().iter(NS + "component"):
        for a in c.iter(NS + "artifact"):
            sha = a.find(NS + "sha256")
            out.append((c.get("group"), c.get("name"), c.get("version"), a.get("name"), sha.get("value")))
    return out


def sha256(p):
    h = hashlib.sha256()
    with open(p, "rb") as f:
        for b in iter(lambda: f.read(1 << 20), b""):
            h.update(b)
    return h.hexdigest()


def rel(g, n, v, f):
    return os.path.join(*g.split("."), n, v, f)


def module_urls(path):
    """{file name: url relative to the component folder} of a Gradle .module whose variants point elsewhere (Guava's
    -android module names ../33.4.3-jre/guava-33.4.3-jre.jar)."""
    import json
    out = {}
    try:
        data = json.load(open(path, encoding="utf-8"))
    except (OSError, ValueError):
        return out
    for v in data.get("variants", []):
        for f in v.get("files", []):
            if "/" in f.get("url", ""):
                out[f["name"]] = f["url"]
    return out


def fill():
    m, bad, n = mirror_dir(), 0, 0
    arts = artifacts()
    for g, name, v, f, sha in arts:
        dst = os.path.join(m, rel(g, name, v, f))
        if os.path.exists(dst) and sha256(dst) == sha:
            continue
        src = [p for p in glob.glob(os.path.join(CACHE, g, name, v, "*", f)) if sha256(p) == sha]
        if not src:
            print("MISSING in Gradle's cache: %s:%s:%s %s" % (g, name, v, f))
            bad += 1
            continue
        os.makedirs(os.path.dirname(dst), exist_ok=True)
        shutil.copyfile(src[0], dst)
        n += 1
    # a file the .module places in another version's folder is read from there
    for g, name, v, f, sha in arts:
        if not f.endswith(".module"):
            continue
        comp = os.path.join(m, rel(g, name, v, ""))
        for fname, url in module_urls(os.path.join(comp, f)).items():
            have = os.path.join(comp, fname)
            dst = os.path.normpath(os.path.join(comp, url))
            if os.path.isfile(have) and not os.path.isfile(dst):
                os.makedirs(os.path.dirname(dst), exist_ok=True)
                shutil.copyfile(have, dst)
                n += 1
    print("mirror %s: %d files copied, %d missing" % (m, n, bad))
    return 1 if bad else check(m)


def check(m=None):
    m = m or mirror_dir()
    arts = artifacts()
    bad = [a for a in arts if not os.path.isfile(os.path.join(m, rel(*a[:4])))
           or sha256(os.path.join(m, rel(*a[:4]))) != a[4]]
    for g, name, v, f, _ in bad:
        print("BAD %s:%s:%s %s" % (g, name, v, f))
    size = sum(os.path.getsize(os.path.join(m, rel(*a[:4]))) for a in arts if a not in bad)
    print("mirror %s: %d of %d artifacts with their sha256 (%.0f MB)" % (m, len(arts) - len(bad), len(arts), size / 1e6))
    return 1 if bad else 0


def update():
    env = dict(os.environ)
    r = subprocess.run([os.path.join(G, "gradlew"), "-p", G, "--console=plain", "-q", "--write-verification-metadata",
                        "sha256", "help"], env=env)
    return r.returncode or fill()


def main(argv):
    if len(argv) < 2 or argv[1] not in ("update", "fill", "check"):
        print(__doc__)
        return 2
    if argv[1] == "check":
        return check(argv[2] if len(argv) > 2 else None)
    return {"update": update, "fill": fill}[argv[1]]()


if __name__ == "__main__":
    sys.exit(main(sys.argv))
