# Third-party notices

Lumen OS is the work of Kamal Muradov, licensed under the PolyForm Noncommercial License 1.0.0 (LICENSE), except the parts below.
They were written by other people and keep their own licences: nothing here relicenses them. A
file that mixes upstream code with our changes stays under the upstream licence. release/ota/licences.py
finds these files and checks that none of them carries the Lumen licence.

## Android Open Source Project and LineageOS

- Licence: Apache-2.0 (LICENSES/Apache-2.0.txt)
- Copyright: Copyright The Android Open Source Project; Copyright The LineageOS Project
- Source: https://android.googlesource.com, https://github.com/LineageOS
- What: upstream files and our changed copies of them: the keyboard (LeanbackIME, apps/keyboard/LICENSE), the resource overlays of framework and system apps, key layouts, TvSettings sources and compile stubs of their APIs, avbtool, the published AOSP test keys, our patches to LineageOS
- Files (333):
  - `apps/keyboard/` (2)
  - `apps/keyboard/res/` (220)
  - `apps/keyboard/src/` (10)
  - `apps/overlays/framework/` (5)
  - `apps/sdk/testkeys/` (2)
  - `devices/g0058/overlays/` (3)
  - `devices/kd11cn/image/` (21)
  - `devices/kd11cn/overlays/` (1)
  - `lineage/patches/adb/` (1)
  - `lineage/patches/bt/` (2)
  - `lineage/patches/bt-sbc48k/` (2)
  - `lineage/patches/codec2/` (1)
  - `lineage/patches/dsu/` (1)
  - `lineage/patches/hdmi/` (3)
  - `lineage/patches/input/` (1)
  - `lineage/patches/inputreader/` (1)
  - `lineage/patches/intentresolver/` (1)
  - `lineage/patches/kernel-compat/` (1)
  - `lineage/patches/packageinstaller/` (1)
  - `lineage/patches/settings/` (2)
  - `lineage/patches/settings-fixes/` (5)
  - `lineage/patches/sf/` (1)
  - `lineage/patches/tvinput/` (1)
  - `lineage/patches/wifi/` (1)
  - `tools/sign/testcerts/` (9)
  - `tools/sign/third_party/` (2)
  - `vendors/xgimi/image/` (26)
  - `vendors/xgimi/lines/` (4)
  - `vendors/xgimi/platforms/` (3)

## Material Symbols (google/material-design-icons)

- Licence: Apache-2.0 (LICENSES/Apache-2.0.txt)
- Copyright: Copyright Google LLC
- Source: https://github.com/google/material-design-icons
- What: the Lumen icon set, vector drawables made from their SVG files
- Files (110):
  - `apps/core/lumen-icons/` (108)
  - `apps/keyboard/res/` (2)

## Lucide icons

- Licence: ISC (LICENSES/ISC-Lucide.txt)
- Copyright: Copyright (c) Lucide Icons and Contributors; icons derived from Feather: Copyright (c) 2013-present Cole Bemis (MIT)
- Source: https://github.com/lucide-icons/lucide
- What: icon drawables drawn from Lucide paths (problem report screens, quick menu, game menu)
- Files (33):
  - `apps/core/lumen-gamemenu/` (1)
  - `apps/core/lumen-menu/` (15)
  - `apps/core/lumen-report/` (17)

## Gradle Wrapper

- Licence: Apache-2.0 (gradle/GRADLE-LICENSE.txt, gradle/GRADLE-NOTICE.txt)
- Copyright: Copyright 2015 the original author or authors
- Source: https://github.com/gradle/gradle
- What: the scripts and the small program that fetch the pinned Gradle distribution
- Files (6):
  - `./` (2)
  - `gradle/` (2)
  - `gradle/wrapper/` (2)

## Inter typeface

- Licence: OFL-1.1 (apps/core/lumen-ui/assets/fonts/OFL-Inter.txt)
- Copyright: Copyright (c) 2016 The Inter Project Authors
- Source: https://github.com/rsms/inter
- What: the font of the shared look
- Files (2):
  - `apps/core/lumen-ui/` (2)

## 3D controller models

- Licence: CC-BY-4.0 (https://creativecommons.org/licenses/by/4.0/)
- Copyright: "PS5 Controller" by Taohid Animation, "Xbox One Controller Free" by paxillop, "Nintendo Switch OLED" by Wille Evensson
- Source: https://sketchfab.com/3d-models/ps5-controller-b7bb9c5102a04cb0b1966c6d02bad7d6, https://sketchfab.com/3d-models/xbox-one-controller-free-97fb54c001f84a6896b6ce8eb7a1814d, https://sketchfab.com/3d-models/nintendo-switch-oled-aa2c7d815a104accae7709eb39ac2184
- What: game menu pictures and meshes. Changed: logos, letters and markings removed, recoloured, reduced and converted to a real-time model, rendered to images
- Files (11):
  - `apps/core/lumen-gamemenu/` (11)

## Blender open movies

- Licence: CC-BY-3.0 / CC-BY-4.0 (https://creativecommons.org/licenses/by/3.0/, https://creativecommons.org/licenses/by/4.0/)
- Copyright: (c) Blender Foundation, https://www.blender.org
- Source: Sintel, Cosmos Laundromat, Spring, Big Buck Bunny, Caminandes, Sprite Fright, Tears of Steel, Coffee Run
- What: film stills inside screenshots and the home screen preview of Lumen Setup
- Files (13):
  - `apps/setup/res/` (4)
  - `docs/images/readme/` (9)

## Lumen AirPlay receiver

- Licence: GPL-3.0-only (some files GPL-3.0-or-later) (apps/airplay/LICENSE, apps/airplay/NOTICE, apps/airplay/assets/licenses/)
- Copyright: android-airplay-server by jqssun; UxPlay; and the authors listed in apps/airplay/NOTICE
- Source: https://github.com/jqssun/android-airplay-server, https://github.com/FDH2/UxPlay
- What: the whole app adapts GPL code, so all of it stays under the GPL
- Files (118):
  - `apps/airplay/` (7)
  - `apps/airplay/assets/` (12)
  - `apps/airplay/jni/` (32)
  - `apps/airplay/res/` (22)
  - `apps/airplay/src/` (30)
  - `apps/airplay/store/` (3)
  - `apps/airplay/test/` (12)

## Lumen HDR kernel module

- Licence: GPL-2.0-only (vendors/xgimi/modules/lumen-hdr-mt9681/kernel/LICENSE)
- Copyright: Copyright (c) 2026 Kamal Muradov
- Source: this repository, vendors/xgimi/modules/lumen-hdr-mt9681/kernel and its build tools tools/kt/src/main/kotlin/org/lumen/kt/hdr
- What: Lumen's own HDR10 tone curve as a Linux kernel module (the Lumen HDR Store module loads it): GPL-2.0 like the kernel it is loaded into; the rest of Lumen HDR is under the Lumen licence
- Files (34):
  - `tools/kt/src/` (5)
  - `vendors/xgimi/modules/` (29)

## Lumen kernel modules

- Licence: GPL-2.0-only (platform/kernel/lumen_port/LICENSE)
- Copyright: Copyright (c) 2026 Kamal Muradov
- Source: this repository: platform/kernel, vendors/<vendor>/kernel and the hub's build tools tools/kt/src/main/kotlin/org/lumen/kt/kmod/{Ko,Symvers}.kt
- What: the Lumen kernel hub lumen_port with its vendor bindings, lumen_kexec of the Play 6 line and the scripts that build them: GPL-2.0 like the kernel they are loaded into; Linux code they carry (relocate_kernel.S, libfdt) keeps its upstream licence
- Files (50):
  - `platform/kernel/lumen_port/` (13)
  - `platform/kernel/tools/` (5)
  - `tools/kt/src/` (2)
  - `vendors/xgimi/kernel/` (30)

## Values read from XGIMI stock firmware

- Licence: NOASSERTION
- Copyright: XGIMI
- Source: stock firmware of the projectors
- What: facts the code must match to work with the hardware (feature tables, EDID, model files) kept as test data. The Lumen licence does not cover them
- Files (89):
  - `apps/core/lumen-menu/` (3)
  - `devices/g0092/research/` (1)
  - `devices/g0100/research/` (1)
  - `devices/g0104/research/` (1)
  - `devices/g0109/research/` (1)
  - `devices/g0110/research/` (1)
  - `devices/g0111/research/` (7)
  - `devices/g0114/research/` (1)
  - `devices/g0115/research/` (1)
  - `devices/g0124/research/` (1)
  - `devices/g0125/research/` (1)
  - `devices/g0130/research/` (5)
  - `devices/g0147/research/` (1)
  - `devices/g0155/research/` (6)
  - `devices/g0168/research/` (1)
  - `devices/g0170/research/` (2)
  - `devices/g0171/research/` (4)
  - `devices/h0061/research/` (1)
  - `devices/h0062/research/` (2)
  - `devices/h0063/research/` (1)
  - `vendors/xgimi/hal/` (2)
  - `vendors/xgimi/lines/` (9)
  - `vendors/xgimi/modules/` (36)

## Inside own files

- Icon outlines from Lucide (ISC, LICENSES/ISC-Lucide.txt) are written out in these own files. The outlines stay under ISC: `apps/core/lumen-menu/src/org/lumen/projector/panel/PinRow.java`, `apps/core/lumen-menu/src/org/lumen/projector/panel/MenuLabels.java`, `apps/core/lumen-menu/src/org/lumen/projector/panel/MenuRowFrame.java`.
- `installer/lumen-install.sh`: pt_reap, the wait for a finished adb or fastboot call that bash 3.2 cannot miss, by saandrevv (https://github.com/saandrevv), Apache-2.0 (LICENSES/Apache-2.0.txt), the part between SPDX-SnippetBegin and SPDX-SnippetEnd.

## Not in this repository, shipped with the system image

- Android Open Source Project and LineageOS 21: Apache-2.0 and the licences listed in the image's /system/etc/NOTICE.xml.gz.
- Git submodules under apps/third_party, each with its own licence: UxPlay (GPL-3.0), android-airplay-server (GPL-3.0), libplist (LGPL-2.1), Apple ALAC (Apache-2.0), BoringSSL (Apache-2.0). LumenAirPlay is compiled from them, together with the C++ library of the Android NDK (Apache-2.0 WITH LLVM-exception). Their parts with a licence of their own are in apps/airplay/NOTICE.
- Lumen Play (the prebuilt player of earlier images, its NOTICE.txt beside the APK): GPL-3.0 as a whole, with libVLC (LGPL-2.1), the Jellyfin Media3 FFmpeg decoder (GPL-3.0), TorrServer (GPL-3.0) and AndroidX Media3 (Apache-2.0).
- Android Platform-Tools are downloaded from Google by the installer for a computer.
- Not shipped at all: Google apps (MindTheGapps), XGIMI and MediaTek files (NOTICE).
