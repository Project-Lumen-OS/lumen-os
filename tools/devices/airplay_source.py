#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""airplay_source.py: the Corresponding Source of the AirPlay receiver (GPL-3.0) as one zip, for EVERY release of
every model whose image ships it (every model since 2026-11-21: screen casting is shared). GPL-3.0 section 6(d):
the source sits next to the image at the same place (the GitHub release), named lumen-os-<version>-airplay-source.zip.

  airplay_source.py [--root DIR] OUT.zip

The zip holds what the package is built from, as apps/airplay/app.layers puts it together: the app (Java, resources, assets, manifest, NOTICE,
LICENSE), its native part (jni/: the glue, the patches, build_native.sh), the shared modules it takes, and the build itself: Gradle with its
wrapper and checksums, the plugins in build-logic and the tasks and tables of image-plan that make a package. The sources of others are
submodules of the repository, and NOTICE has the commit of each. No binary (*.so, *.apk, the font file: its licence is in), fixed times
and sorted entries, so the same tree always gives the same bytes. Exit 0 and the sha256 on stdout.
"""
import argparse
import hashlib
import os
import sys
import zipfile

PARTS = ("apps/airplay", "apps/core/lumen-ui", "apps/core/lumen-icons", "apps/core/lumen-common-strings")
FILES = ("gradlew", "settings.gradle.kts", "build.gradle.kts", "gradle.properties", "gradle/libs.versions.toml", "gradle/verification-metadata.xml",
         "gradle/wrapper/gradle-wrapper.jar", "gradle/wrapper/gradle-wrapper.properties", "android-sdk.lock", "android-tools.lock", "inputs.lock",
         ".gitmodules", "image-plan/build.gradle.kts", "image-plan/registry.toml", "image-plan/README.md", "image-plan/README-apps.md")
# the plugins, and the tasks that put the sources together and make a package
BUILD = ("build-logic", "image-plan/apps", "image-plan/gradle", "image-plan/packaging-tasks", "image-plan/src/main")
SKIP_EXT = (".so", ".apk", ".ttf", ".otf", ".pyc", ".DS_Store")
STAMP = (1980, 1, 1, 0, 0, 0)
README = """AirPlay receiver of Lumen OS (org.lumen.airplay): complete source, GPL-3.0 (apps/airplay/LICENSE).

This is the part of https://github.com/Project-Lumen-OS/lumen-os that the app is made of, at the version that this file came with. Build it in a
clone of that version, with JDK 21:

  git submodule update --init --depth 1 apps/third_party/UxPlay apps/third_party/libplist apps/third_party/boringssl apps/third_party/alac
  ./gradlew sdk -PwithNdk=true
  ./gradlew fetchInputs -Pinputs=framework-headers
  ./gradlew app -Papp=LumenAirPlay

The package is image-plan/build/apps/store/AirPlay.apk. Sign it with a key of your own. apps/airplay/NOTICE has the commits of the submodules and
the licences, and apps/airplay/jni/build_native.sh builds the library alone. The Inter font is from github.com/rsms/inter
(SIL Open Font License 1.1, assets/licenses/OFL-1.1-Inter.txt in the app).
"""


def entries(root):
    out = []
    for part in PARTS:
        top = os.path.join(root, part)
        for d, dirs, files in os.walk(top):
            rel_d = os.path.relpath(d, top)
            skip = {"build", "__pycache__"} | ({"lib"} if rel_d == "." else set())
            if part != "apps/airplay" and rel_d == ".":
                skip |= {"test", "tools"}      # a module's tests and tools are not compiled into the APK
            dirs[:] = sorted(x for x in dirs if x not in skip)
            for f in sorted(files):
                if f.endswith(SKIP_EXT) or f.startswith("._"):
                    continue
                out.append(os.path.relpath(os.path.join(d, f), root))
    for part in BUILD:
        for d, dirs, files in os.walk(os.path.join(root, part)):
            dirs[:] = sorted(x for x in dirs if not x.startswith(".") and x != "build")
            out.extend(os.path.relpath(os.path.join(d, f), root) for f in sorted(files) if not f.startswith("."))
    out.extend(FILES)
    return sorted(set(out))


def build(root, dest):
    names = entries(root)
    with zipfile.ZipFile(dest, "w", zipfile.ZIP_DEFLATED) as z:
        info = zipfile.ZipInfo("README-SOURCE.txt", STAMP)
        info.external_attr = 0o644 << 16
        z.writestr(info, README, zipfile.ZIP_DEFLATED)
        for n in names:
            info = zipfile.ZipInfo(n, STAMP)
            mode = 0o755 if n.endswith(".sh") or n == "gradlew" else 0o644
            info.external_attr = mode << 16
            with open(os.path.join(root, n), "rb") as f:
                z.writestr(info, f.read(), zipfile.ZIP_DEFLATED)
    return names


def main(argv):
    ap = argparse.ArgumentParser()
    ap.add_argument("--root", default=os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__)))))
    ap.add_argument("out")
    a = ap.parse_args(argv)
    names = build(a.root, a.out)
    h = hashlib.sha256(open(a.out, "rb").read()).hexdigest()
    print("airplay_source: %s %d files sha256 %s" % (a.out, len(names), h))
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
