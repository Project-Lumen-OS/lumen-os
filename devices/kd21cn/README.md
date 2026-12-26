# JMGO KD21CN: in preparation

A description and no more. There is no image, no start in Lumen OS Live, no release and no update for it (`image = 'none'` in `model.toml`), and nothing of Lumen has run on one. It is the second JMGO of the
line `vendors/jmgo/lines/n5s`, beside the [KD11CN](../kd11cn/README.md). The name under which it is sold is not known: its stock says the code everywhere.

```sh
./gradlew :image-plan:modelGaps -Pmodel=kd21cn      # what is still missing before its first image
```

## What was read, and where

**On one unit that ran 1.1.31.16** (Android 14, userdebug, December 2026). Only properties and lists were read, and nothing was changed. No partition of it was read. The facts that the image rests on are the lines of [`stock.tsv`](stock.tsv). Beside them:

- 85 properties about the build, the platform, the boot and the display were compared with those of a KD11CN on 1.1.52.6. Only the code itself, the date of the security patch (2026-04-05, there 2026-06-05) and the state of one service (`gsid`) differ.
- The 80 system services that were listed are on the KD11CN too, the service of the light engine and the TV service of the chip (`vendor.mediatek.api.mtktvapi.IMtkTvApi/default`) among them.
- The middleware, the autofocus and the auto keystone are one build for the codes KD11CN, KD21CN and K983CN, as the names of their folders in `system_ext/app` say. hippo is 9.5.0.6560 here and 9.5.0.6759 in the KD11CN 1.1.52.6.
- The key layouts have the same 20 names. Those of the infrared receiver (3697:0001), of the keypad (3697:0002) and of 0525:0001 were compared key by key: they are those of the KD11CN, so the ones of the line fit.
- Android has 3840x2160 at 60 Hz as its one display mode and draws at 1920x1080, as on the KD11CN. HDR types 1, 2 and 3.
- The boot loader is locked, the verified boot state is green, SELinux is permissive. An image of Lumen OS Live needs an unlocked boot loader ([KD11CN](../kd11cn/README.md#stock-facts-dump-of-a-unit-on-11526-android-14-userdebug-slot-a)).

**In the stock 1.1.52.6 of a KD11CN**, whose hippo has a folder of settings for each code (`assets/KD21CN/hippo_configs.xml` and `configs.json5`). Against `assets/KD11CN`:

| | KD21CN | KD11CN |
| --- | --- | --- |
| light engine | the same kind (`TYPE_DLP84XX`) | |
| light levels | [`hal/light.tsv`](hal/light.tsv): red and green are lower at some levels | `devices/kd11cn/hal/light.tsv` |
| numbers of the picture modes | the same: one `PICTURE_MODE_REMAP` for all codes | |
| step of the manual focus, distance of the eye protection | the same: 16 and 900 mm | |
| keystone | `KEYSTONE_COMPATIBLE_ID` 264 | 520 |
| dynamic black | by the currents (`DynamicBlackPolicy`) | in the light engine (`DynamicBlackByDlpPolicy`) |
| `SCREEN_FREQ_VAL_DEFAULT` | 60 | 120 |
| thermistors at the lasers and the lens, limits of the laser temperature | the same, so `hal/heat.tsv` is that of the line | |
| fan | limits of its own | |

So a value of the KD11CN is not one of the KD21CN because the two are sisters.

## What nobody has read yet

| what | how |
| --- | --- |
| The numbers of the calls of `vendors/jmgo/hal-tables/shark` and `tvapi` on 1.1.31.16. A wrong number moves a motor or switches a laser, so there is no start before | hippo and the vendor libraries of this version, as the heads of the tables say for the KD11CN |
| Its options: `jmgo.*` and `vendor.jmgo.*`. They say which rows its menu has, so there is no `menu.json` yet | `adb shell getprop`, or `/system/build.prop` |
| The codec and sound files that its image may take from it, with their SHA-256 | its vendor partition and its VNDK APEX |
| The configuration of its kernel and the line of its build (`uffd`, `kernel`) | its boot image, `/proc/version` |
| Whether its display service asks for the calls of Android 14 QPR1, which kept the first image of the KD11CN from starting | `/vendor/lib64/android.hardware.graphics.composer3-V3-ndk.so` |
| What it does with its fan and its lasers when hippo is not there | a unit |

[Add a projector](../../docs/ADD_A_MODEL.md#a-sister-of-a-model-that-stands-alone) says where each answer goes.
