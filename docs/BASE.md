# The Android base

Every image stands on a system image of LineageOS 21 (Android 14) with a few patches of ours. A base is made for a kind of projector and not for a model. Two things decide, and both are given by the stock system, which keeps its kernel and its vendor partition:

* **The programs of the vendor**, 64 or 32 bit. A 32 bit vendor with a 64 bit kernel needs a 32 bit base.
* **`CONFIG_USERFAULTFD` of the kernel.** With it Android 14 always uses the garbage collector that needs it, whatever a property says. A base whose boot classes are compiled for the other collector works, but the projector compiles all of them again before anything else starts: on each empty /data, so after each installation and at each new Lumen OS Live, and after each update.

| recipe | for | models |
|---|---|---|
| `arm64` | 64 bit, userfaultfd | Z9X, RS 20, X50, TITAN, JMGO N5S Ultra Max |
| `arm32` | 32 bit, userfaultfd | RS 30, MIRA, AURA, Dangbei S9 Ultra Max, Z9X HB, Z6X Pro |
| `arm32-legacy` | 32 bit, a kernel without userfaultfd | Play 6 |

A recorded base has the name of its recipe. `base` and `uffd` in the table `[image]` of a `model.toml` or of its family say which one a model has and what its kernel is, and `matrixCheck` refuses a base that does not fit. `tools/kt/kt kmod config BOOT_IMAGE` prints the configuration in a stock boot image: look for `CONFIG_USERFAULTFD=y`. What `ro.dalvik.vm.enable_uffd_gc` says on the stock system is no answer, it belongs to the boot classes of that system.

The project does not give the recorded images out. Whoever wants to build an image of Lumen OS builds a base first, from the public sources and the patches here. For the packages alone no base is needed.

A build of Android never gives the same bytes twice. A base of your own is therefore another base than the recorded one, even from the same sources.

## A recipe

`lineage/bases/<recipe>.toml` has three keys:

| key | what |
|---|---|
| `product` | the product of LineageOS: `gsi_tv_arm64` or `gsi_tv_arm` |
| `sets` | which patches, names of `lineage/bases/sets.toml` |
| `uffd_gc` | `true` if the boot classes are compiled for the collector with userfaultfd |

`sets.toml` has two lists of directories of `lineage/patches`: `every`, which every base has, and `play6` for the Play 6 alone. A fix belongs into `every`, also if only some projectors need it: then it has to find out on the projector whether it has something to do. A patch that would harm another projector goes into a list that only its base names.

## Building one

You need Docker, 250 GB of free disk, 32 GB of memory and some hours. The sources take 115 GB, the build of a base 65 to 80 GB.

```sh
./gradlew basePlan -Pbase=arm64                                  # what will be done, without doing it
./gradlew baseSources -PbaseSources=/big/android                 # the Android sources, 115 GB
./gradlew basePatches -Pbase=arm64 -PbaseSources=/big/android    # do the patches belong to these sources?
./gradlew buildBase -Pbase=arm64 -PbaseSources=/big/android -PbaseOut=/big/arm64
```

* The sources are those of `lineage/manifests/lumen-lineage-21.xml`, every project at one commit. Where the manifest names a tag, `tags.tsv` beside it has the commit. If the download stops, start it again.
* The sources are only read. A patched file is a copy in `overrides` of the build and is mounted over the original, so one tree of sources serves all bases. A patch has to fit exactly, line by line.
* The Android build runs in the container of `lineage/Dockerfile`, where every version is fixed.
* Sources that are copied from another computer need `.repo` too. The object store in it may be left out but for the commit that each project stands at: the build asks `repo` for them and writes them into `etc/build-manifest.xml` of the image.
* Keep the directory of the build. The next build of the same base then makes only what has changed.

Where Gradle itself runs in a container without docker, `basePatches` and `basePlan` do their part there. The last lines of the plan are the order for docker and the source key.

At the end `/big/arm64` has the image in `target/product/generic_arm64/system.img`, its SHA-256 in `BASE_INFO.txt` and in `base-sources.txt` everything it was made from. How an image is built on it is in [SELFBUILD.md](../image-plan/SELFBUILD.md). Two overlays name resources of Android's own apps by their numbers, which other sources can change: `tools/kt/kt stub-ids` holds them to the two apps of the new image. A third one has the texts of LineageOS with our name in them, and `tools/kt/kt lineage-overlay` makes it anew.

| property | what for |
|---|---|
| `-PbaseTargets=bootctl` | only these modules of Android instead of the image |
| `-PbaseJobs=8` `-PbaseMemory=40g` `-PbaseNice=19` | how much of the computer the build may take. Without the first one it is 12 jobs. Many Java steps take 3 GB each and start together: 20 GB are enough for 5 jobs, not for 9. For `arm64` the step that reads all `Android.bp` files needs more: it was killed at 24 GB with swap and went through with 32 GB |
| `-PbaseFloorMb=6144` | the build is stopped if less memory is free. 0 is never |
| `-PbaseCcache=<directory>` `-PbaseCcacheProgram=<static ccache>` | a cache for the C compiler |

## The header jar

The packages are compiled against `framework-headers.jar`: the names and signatures of the classes of the system, without code. The public Android SDK shows only a part of them. The recorded file is in `inputs.lock`. The build of the `arm64` base makes it on its way, as `soong/.intermediates/frameworks/base/framework/android_common/<digest>/turbine-combined/framework.jar`. This command finds and copies it, and says whether it is the recorded one:

```sh
./gradlew frameworkHeaders -PbaseOut=/big/arm64
```

It lands in `build/gradle/framework-headers`. You need your own only if you change the API of the system.

## A changed recipe and the recorded bases

A changed patch or recipe is in no image before a new base is built with it and recorded. `lineage/bases/recorded.tsv` has the source key of each recorded base beside the one that its recipe gives now, and `./gradlew check` stops if the second one is not up to date. So whoever changes a patch writes the new key there, and the two different keys say that the images do not have the change yet. Where the rows of a menu hang on a patch, `./gradlew :image-plan:modelRules` holds them against `sources.tsv` of the recorded base: the keystone of a projector that leaves the picture to SurfaceFlinger is off without `sf` and has to come back with it.

What a recorded base was built with is in `image-plan/bases/<base>/sources.tsv`. The recorded `arm32-legacy` of 31.12.2026 has all that its recipe has. The other two lack `bt/0006`, which nobody misses as long as Bluetooth audio runs in one direction alone (`vendors/xgimi/image/bt_roles.rc`), and `storage`: until their next build the check of a slow USB stick can hold up the whole system for some seconds. The recorded `arm32` of 29.12.2026 has `sf`, the keystone in SurfaceFlinger, as it was before the second sample a pixel: a strong correction of the Z6X Pro Flagship goes in steps as on the stock. The recorded `arm64` has no part of `sf`, and its projectors should not need it (below).

On `arm32` the Z6X Pro Flagship needs the patch for every corner of its interface. The Z9X HB should need it for the moment in which a correction runs: that follows from logs of older versions. No projector has started an image on this base yet. Each image on a 32 bit base is refused without the patch (`check keystone` in `image-plan/layer/parts/arm32_layer.tsv`).

Whether SurfaceFlinger has to bend is said by two properties of the vendor. With `vendor.mstar.trapezoid.enable` = 1 it draws every picture that it composes with 4 samples, as the stock does for the edges. `vendor.mstar.hwc.glcomposite` = 1 says that the HWC bends, and then the patch does nothing. Read both with `getprop` before a model gets a base with the patch. All that were read have the first one, on the stock:

| `glcomposite` | base | models |
|---|---|---|
| 1 | `arm32` | RS 30: G0114, G0115, G0124, G0125, G0168, G0169, G0170, G0171. MIRA: G0110. Dangbei S9 Ultra Max: G0153 |
| 1 | `arm32`, by the file of a sister | G0104 and G0109, whose firmware is one file with that of the G0110. G0155 on v1.1.66, v1.1.78 and v1.2.28, one file with that of the G0171 |
| 1 | `arm64` | G0063, G0070, G0078, G0082, G0088, G0100, G0111, H0061, H0062, H0063, KD11CN, KD21CN, and by the file of a sister G0067, G0077, G0079, G0086, G0089 |
| none | `arm32` | G0147, whose SurfaceFlinger bends everything. G0130, where it bends only while something moves and so pays with the 4 samples all the time, as far as the properties say. Nobody has measured what that costs |
| not read | both | G0155 on its first firmware v1.1.42, G0087 |
