# The Android bases: what they are, licences, sources

This text belongs to the files that `inputs.lock` lists. The release `build-inputs-1` has those with an address there. The bases, the compiler and the OTA tools are not given out: they are in this text because every image or update package of Lumen OS is made with them.

**The bases** `base-*.system.img.zst` are system images of [LineageOS](https://lineageos.org) 21 (Android 14, AP2A.240905.003, products `lineage_gsi_tv_arm64` and `lineage_gsi_tv_arm`), packed with zstd. They were built from public sources with the patches in `lineage/patches` and are signed with the public test keys of Android. Nothing of the manufacturer of a projector is in them. They are parts for building an image and cannot be installed.

Six files in each of them have zeros in the place of their content: the packages `TVLauncherNoGMS` and `TVRecommendationsNoGMS` in `product/priv-app` with their compiled code. LineageOS takes them as finished packages without a licence of their own. No image of Lumen OS uses them. In `base-arm64` the error correction data behind the file system is zeros too, because parts of the packages could be computed from it.

* **Licences.** LineageOS and Android consist of many projects with licences of their own, most of them Apache-2.0, others GPL, LGPL, BSD, MIT and more. Every image has a list of the Android build with texts and the files they are for: `system/etc/NOTICE.xml.gz`. The build leaves six projects of LineageOS out of that list. Their texts are in [licences](licences). Of these programs an image of Lumen OS has only ntfs-3g, the others are only in the bases:

  | program | licence |
  |---|---|
  | bash, nano | GPL-3.0-or-later: [bash.txt](licences/bash.txt), [nano.txt](licences/nano.txt) |
  | rsync | GPL-3.0-or-later with an exception for OpenSSL and xxHash: [rsync.txt](licences/rsync.txt) |
  | htop | GPL-2.0-or-later: [htop.txt](licences/htop.txt) |
  | ntfs-3g | GPL-2.0-or-later, its part libfuse-lite LGPL-2.0-or-later: [ntfs-3g.txt](licences/ntfs-3g.txt), [ntfs-3g-library.txt](licences/ntfs-3g-library.txt) |
  | vim | Vim licence: [vim.txt](licences/vim.txt) |
* **Web view.** `product/app/webview` is the finished package of LineageOS, built from [Chromium](https://chromium.googlesource.com/chromium/src/+/refs/tags/154.0.8037.57) 154.0.8037.57. Neither the package nor the list above has its licences: they are in `LICENSE` and `third_party` of these sources.
* **Sources.** `lineage/manifests/lumen-lineage-21.xml` names every project with its address and commit. `./gradlew baseSources` downloads them, `image-plan/bases/<name>/sources.tsv` lists the patches that a recorded base was built with, and `./gradlew basePlan -Pbase=<name>` those of the next one. How it is built is in [docs/BASE.md](../docs/BASE.md).
* **Trademarks.** Lumen OS is not made or approved by LineageOS or Google. LineageOS and Android are names of their owners.

`base-*.installed-files.json` is the list of files that the Android build writes about its image.

**`compiler-arm32-legacy-*.tar.zst`** has the compiler `dex2oatd64` of Android and the boot classes from the build of `base-arm32-legacy`, as that build left them. G0058 gets some packages compiled ahead of time with it. The compiler and the classes of Android are under Apache-2.0. `core-oj.jar` has classes of OpenJDK under GPL-2.0 with the Classpath Exception, other boot classes are from ICU and Bouncy Castle: [libcore.txt](licences/libcore.txt), [icu.txt](licences/icu.txt), [bouncycastle.txt](licences/bouncycastle.txt). Their sources are the projects `libcore`, `external/icu` and `external/bouncycastle` of the same manifest.

**`ota-tools-*.tar.zst`** has the programs `delta_generator` and `ota_extractor` of Android (`system/update_engine`) with the libraries that they load, built from the sources of `base-arm64`. They make and read the update packages, and no image has them. update_engine and most of the libraries are under Apache-2.0. The others have licences of their own: BoringSSL, the base library of Chromium, Protocol Buffers, libevent, LZ4, PCRE2, zlib, libselinux and e2fsprogs. Their sources, with these texts, are projects of the same manifest.

**`framework-headers.jar`** has the names and signatures of the classes of the Android framework, without code, from the build of `base-arm64`. Apache-2.0.

**`lumen_port_k*.ko`** are builds of the Lumen kernel hub, a kernel module under GPL-2.0. The sources are in `platform/kernel/lumen_port` and `vendors/xgimi/kernel/lumen_port`, with the script that builds them. The record beside each build in `vendors/xgimi/kernel/lumen_port/prebuilt` has the SHA-256 of every source file it was made from.

**`bootctl-arm`** is the program `bootctl` of Android (`system/extras/bootctl`, Apache-2.0) for a 32 bit system.
