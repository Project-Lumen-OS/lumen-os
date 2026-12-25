#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""The source zip of the AirPlay receiver (tools/devices/airplay_source.py) has everything that its licence asks for.
python3 tools/devices/test/airplay_source_test.py ; exit 0 = all passed."""
import os
import shutil
import subprocess
import sys
import tempfile
import zipfile

G = os.path.dirname(os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__)))))
sys.path.insert(0, os.path.join(G, "tools", "devices"))
import airplay_source  # noqa: E402

fails = runs = 0


def ok(what, cond):
    global fails, runs
    runs += 1
    if not cond:
        fails += 1
        print("FAIL " + what)


def main():
    # the source zip: the app, its native part, the modules, no binaries, same bytes twice
    d = tempfile.mkdtemp()
    try:
        a, b = os.path.join(d, "a.zip"), os.path.join(d, "b.zip")
        airplay_source.build(G, a)
        airplay_source.build(G, b)
        ok("source zip is reproducible", open(a, "rb").read() == open(b, "rb").read())
        names = zipfile.ZipFile(a).namelist()
        for need in ("apps/airplay/src/org/lumen/airplay/CastActivity.java", "apps/airplay/LICENSE",
                     "apps/airplay/jni/build_native.sh", "apps/airplay/NOTICE", ".gitmodules",
                     "apps/airplay/app.layers", "apps/core/lumen-ui/src/org/lumen/ui/Palette.java",
                     "apps/core/lumen-icons/res/drawable/lumen_ic_tiles.xml", "README-SOURCE.txt",
                     "image-plan/gradle/apps.gradle.kts", "image-plan/src/main/kotlin/org/lumen/imageplan/appsource/Assembler.kt",
                     "image-plan/packaging-tasks/src/main/kotlin/org/lumen/gradle/apps/NativeLibraries.kt", "build-logic/build.gradle.kts", "gradlew",
                     "gradle/verification-metadata.xml",
                     "apps/airplay/test/native/run.sh"):
            ok("source zip has " + need, need in names)
        # the sources of others are named by the commits that the repository really has
        links = subprocess.run(["git", "-C", G, "ls-tree", "HEAD", "apps/third_party/"], capture_output=True, text=True).stdout.split()
        with open(os.path.join(G, "apps/airplay/NOTICE"), encoding="utf-8") as f:
            notice = f.read()
        for commit, name in zip(links[2::4], links[3::4]):
            ok("NOTICE has the commit of " + name, commit[:8] in notice)
        ok("source zip has the patches", any(n.startswith("apps/airplay/jni/patches/uxplay/") for n in names))
        ok("source zip has no binary", not any(n.endswith((".so", ".apk", ".ttf")) or "/lib/" in n for n in names))
    finally:
        shutil.rmtree(d)
    print("%s airplay_source_test: %d/%d" % ("OK" if fails == 0 else "RED", runs - fails, runs))
    return 1 if fails else 0


if __name__ == "__main__":
    sys.exit(main())
