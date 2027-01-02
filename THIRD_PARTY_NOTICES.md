# Third-party notices

Lumen OS is the work of Kamal Muradov, licensed under the PolyForm Noncommercial License 1.0.0 (LICENSE), except the parts below.
They were written by other people and keep their own licences: nothing here relicenses them. A
file that mixes upstream code with our changes stays under the upstream licence. LICENSES/parts.toml says
which files these are, and `./gradlew guardSource` asks whether none of them carries the Lumen licence.

## Lucide icons

- Licence: ISC (LICENSES/ISC-Lucide.txt)
- Copyright: Copyright (c) Lucide Icons and Contributors; icons derived from Feather: Copyright (c) 2013-present Cole Bemis (MIT)
- Source: https://github.com/lucide-icons/lucide
- What: icon drawables drawn from Lucide paths (problem report screens, quick menu, game menu)
- Files:
  - `apps/core/lumen-gamemenu/`
  - `apps/core/lumen-menu/`
  - `apps/core/lumen-report/`

## Material Symbols (google/material-design-icons)

- Licence: Apache-2.0 (LICENSES/Apache-2.0.txt)
- Copyright: Copyright Google LLC
- Source: https://github.com/google/material-design-icons
- What: the Lumen icon set, vector drawables made from their SVG files
- Files:
  - `apps/core/lumen-icons/`
  - `apps/keyboard/res/`

## Android Open Source Project and LineageOS

- Licence: Apache-2.0 (LICENSES/Apache-2.0.txt)
- Copyright: Copyright The Android Open Source Project; Copyright The LineageOS Project
- Source: https://android.googlesource.com, https://github.com/LineageOS
- What: upstream files and our changed copies of them: the keyboard (LeanbackIME, apps/keyboard/LICENSE), the resource overlays of framework and system apps, key layouts, TvSettings sources and compile stubs of their APIs, the published AOSP test keys, our patches to LineageOS
- Files:
  - `apps/keyboard/`
  - `apps/keyboard/res/`
  - `apps/keyboard/src/`
  - `apps/overlays/framework/`
  - `apps/sdk/testkeys/`
  - `devices/g0058/overlays/`
  - `lineage/patches/activitymanager/`
  - `lineage/patches/adb/`
  - `lineage/patches/audio/`
  - `lineage/patches/bt/`
  - `lineage/patches/bt-sbc48k/`
  - `lineage/patches/codec2/`
  - `lineage/patches/dsu/`
  - `lineage/patches/hdmi/`
  - `lineage/patches/input/`
  - `lineage/patches/inputreader/`
  - `lineage/patches/intentresolver/`
  - `lineage/patches/kernel-compat/`
  - `lineage/patches/packageinstaller/`
  - `lineage/patches/settings/`
  - `lineage/patches/settings-fixes/`
  - `lineage/patches/sf/`
  - `lineage/patches/storage/`
  - `lineage/patches/tvinput/`
  - `lineage/patches/wifi/`
  - `tools/sign/testcerts/`
  - `vendors/jmgo/lines/`
  - `vendors/xgimi/image/`
  - `vendors/xgimi/lines/`
  - `vendors/xgimi/platforms/`

## Gradle Wrapper

- Licence: Apache-2.0 (gradle/GRADLE-LICENSE.txt, gradle/GRADLE-NOTICE.txt)
- Copyright: Copyright 2015 the original author or authors
- Source: https://github.com/gradle/gradle
- What: the scripts and the small program that fetch the pinned Gradle distribution
- Files:
  - `./`
  - `gradle/`
  - `gradle/wrapper/`

## Inter typeface

- Licence: OFL-1.1 (apps/core/lumen-ui/assets/fonts/OFL-Inter.txt)
- Copyright: Copyright (c) 2016 The Inter Project Authors
- Source: https://github.com/rsms/inter
- What: the font of the shared look
- Files:
  - `apps/core/lumen-ui/`

## 3D controller models

- Licence: CC-BY-4.0 (https://creativecommons.org/licenses/by/4.0/)
- Copyright: "PS5 Controller" by Taohid Animation, "Xbox One Controller Free" by paxillop, "Nintendo Switch OLED" by Wille Evensson
- Source: https://sketchfab.com/3d-models/ps5-controller-b7bb9c5102a04cb0b1966c6d02bad7d6, https://sketchfab.com/3d-models/xbox-one-controller-free-97fb54c001f84a6896b6ce8eb7a1814d, https://sketchfab.com/3d-models/nintendo-switch-oled-aa2c7d815a104accae7709eb39ac2184
- What: game menu pictures and meshes. Changed: logos, letters and markings removed, recoloured, reduced and converted to a real-time model, rendered to images
- Files:
  - `apps/core/lumen-gamemenu/`

## Blender open movies

- Licence: CC-BY-3.0 / CC-BY-4.0 (https://creativecommons.org/licenses/by/3.0/, https://creativecommons.org/licenses/by/4.0/)
- Copyright: (c) Blender Foundation, https://www.blender.org
- Source: Sintel, Cosmos Laundromat, Spring, Big Buck Bunny, Caminandes, Sprite Fright, Tears of Steel, Coffee Run
- What: film stills inside screenshots and the home screen preview of Lumen Setup
- Files:
  - `apps/setup/res/`
  - `docs/images/readme/`

## Licences of the recogniser in Lumen Speech

- Licence: Apache-2.0, MIT, BSD-2-Clause, BSD-3-Clause, MPL-2.0 (apps/speech/NOTICE, apps/speech/assets/licenses/)
- Copyright: Xiaomi Corporation, Microsoft Corporation and the authors listed in apps/speech/NOTICE
- Source: https://github.com/k2-fsa/sherpa-onnx, https://github.com/microsoft/onnxruntime
- What: the texts of the licences only. The library itself is not in this repository
- Files:
  - `apps/speech/assets/`

## Lumen AirPlay receiver

- Licence: GPL-3.0-only (some files GPL-3.0-or-later) (apps/airplay/LICENSE, apps/airplay/NOTICE, apps/airplay/assets/licenses/)
- Copyright: android-airplay-server by jqssun; UxPlay; and the authors listed in apps/airplay/NOTICE
- Source: https://github.com/jqssun/android-airplay-server, https://github.com/FDH2/UxPlay
- What: the whole app adapts GPL code, so all of it stays under the GPL
- Files:
  - `apps/airplay/`
  - `apps/airplay/assets/`
  - `apps/airplay/jni/`
  - `apps/airplay/res/`
  - `apps/airplay/src/`
  - `apps/airplay/store/`
  - `apps/airplay/test/`

## Lumen HDR kernel module

- Licence: GPL-2.0-only (vendors/xgimi/modules/lumen-hdr-mt9681/kernel/LICENSE)
- Copyright: Copyright (c) 2026 Kamal Muradov
- Source: this repository, vendors/xgimi/modules/lumen-hdr-mt9681/kernel and its build tools tools/kt/src/main/kotlin/org/lumen/kt/hdr
- What: Lumen's own HDR10 tone curve as a Linux kernel module (the Lumen HDR Store module loads it): GPL-2.0 like the kernel it is loaded into; the rest of Lumen HDR is under the Lumen licence
- Files:
  - `tools/kt/src/`
  - `vendors/xgimi/modules/`

## Lumen kernel modules

- Licence: GPL-2.0-only (platform/kernel/lumen_port/LICENSE)
- Copyright: Copyright (c) 2026 Kamal Muradov
- Source: this repository: platform/kernel, vendors/<vendor>/kernel and the hub's build tools tools/kt/src/main/kotlin/org/lumen/kt/kmod/{Ko,StockKernel,Symvers}.kt
- What: the Lumen kernel hub lumen_port with its vendor bindings, lumen_kexec of the Play 6 line and the scripts that build them: GPL-2.0 like the kernel they are loaded into; Linux code they carry (relocate_kernel.S, libfdt) keeps its upstream licence
- Files:
  - `platform/kernel/lumen_port/`
  - `platform/kernel/tools/`
  - `tools/kt/src/`
  - `vendors/xgimi/kernel/`

## Values read from XGIMI stock firmware

- Licence: NOASSERTION
- Copyright: XGIMI
- Source: stock firmware of the projectors
- What: facts the code must match to work with the hardware (feature tables, EDID, model files) kept as test data. The Lumen licence does not cover them
- Files:
  - `apps/core/lumen-menu/`
  - `devices/g0058/stock/`
  - `devices/g0063/`
  - `devices/g0067/`
  - `devices/g0070/`
  - `devices/g0077/`
  - `devices/g0078/`
  - `devices/g0079/`
  - `devices/g0086/`
  - `devices/g0087/`
  - `devices/g0088/`
  - `devices/g0089/`
  - `devices/g0104/stock/`
  - `devices/g0109/stock/`
  - `devices/g0110/stock/`
  - `devices/g0113/`
  - `devices/g0113/stock/`
  - `devices/g0114/stock/`
  - `devices/g0115/stock/`
  - `devices/g0124/stock/`
  - `devices/g0125/stock/`
  - `devices/g0147/`
  - `devices/g0147/stock/`
  - `devices/g0153/stock/`
  - `devices/g0155/stock/`
  - `devices/g0168/stock/`
  - `devices/g0170/stock/`
  - `devices/g0171/stock/`
  - `vendors/xgimi/firmware/`
  - `vendors/xgimi/hal/`
  - `vendors/xgimi/hal-tables/`
  - `vendors/xgimi/lines/`
  - `vendors/xgimi/modules/`

## Inside own files

- Something of Lucide icons (ISC, LICENSES/ISC-Lucide.txt) is written out in these own files and stays under its licence: `apps/core/lumen-menu/src/org/lumen/projector/panel/PinRow.java`, `apps/core/lumen-menu/src/org/lumen/projector/panel/MenuRowFrame.java`.

## Not in this repository, shipped with the system image

- Android Open Source Project and LineageOS 21: Apache-2.0 and the licences listed in the image's /system/etc/NOTICE.xml.gz.
- LumenAirPlay of Lumen Store, in no image, is compiled from the archives airplay-* of inputs.lock, each with its own licence: UxPlay (GPL-3.0), libplist (LGPL-2.1), Apple ALAC (Apache-2.0), BoringSSL (Apache-2.0), together with the C++ library of the Android NDK (Apache-2.0 WITH LLVM-exception). Their parts with a licence of their own are in apps/airplay/NOTICE.
- LumenSpeech of Lumen Store, in no image, has the library of sherpa-onnx 2.0.4 (Apache-2.0) with ONNX Runtime (MIT) as their makers have compiled it, speech-sherpa-onnx in inputs.lock. What is inside of it is in apps/speech/NOTICE. The models of the languages (Apache-2.0) are not in the package.
- Lumen Play (the prebuilt player of earlier images, its NOTICE.txt beside the APK): GPL-3.0 as a whole, with libVLC (LGPL-2.1), the Jellyfin Media3 FFmpeg decoder (GPL-3.0), TorrServer (GPL-3.0) and AndroidX Media3 (Apache-2.0).
- Gson (https://github.com/google/gson, Copyright 2008 Google LLC): Apache-2.0 (LICENSES/Apache-2.0.txt), unchanged from Maven Central, inside the apps that read or write JSON for others (`library gson` in a recipe, `libraries=gson` in a module.conf).
- QR Code generator library (https://www.nayuki.io/page/qr-code-generator-library, Copyright Project Nayuki): MIT (LICENSES/MIT-qrcodegen.txt), unchanged from Maven Central, inside the apps that draw a QR code (`libraries=qrcodegen` of lumen-qr).
- Not shipped at all: Google apps (MindTheGapps), XGIMI and MediaTek files (NOTICE).
