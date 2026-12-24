# The Android base

Every image stands on a system image of LineageOS 21 (Android 14) with a few patches of ours. There are three of them:

| base | models | recipe |
|---|---|---|
| `arm64` | Z9X, RS 20, X50, TITAN and the other models with a 64 bit system | `lineage/bases/arm64/arm64.toml` |
| `arm32` | Play 6 (G0058), Z9X HB (G0130), G0147 | `[base]` in `devices/g0058/model.toml` |
| `g0155` | RS 30 and MIRA | `[base]` in `devices/g0155/model.toml` |

The project does not give these three images out. Whoever wants to build an image of Lumen OS builds a base first, from the public sources and the patches here. For the packages alone no base is needed.

A build of Android never gives the same bytes twice. A base of your own is therefore another base than the recorded one, even from the same sources.

## Building one

You need Docker, 400 GB of free disk, 32 GB of memory and some hours.

```sh
./gradlew basePlan -Pbase=arm64                                  # what will be done, without doing it
./gradlew baseSources -PbaseSources=/big/android                 # the Android sources, about 200 GB
./gradlew basePatches -Pbase=arm64 -PbaseSources=/big/android    # do the patches belong to these sources?
./gradlew buildBase -Pbase=arm64 -PbaseSources=/big/android -PbaseOut=/big/arm64
```

* The sources are those of `lineage/manifests/lumen-lineage-21.xml`, every project at one commit. Where the manifest names a tag, `tags.tsv` beside it has the commit. If the download stops, start it again.
* The sources are only read. A patched file is a copy in `overrides` of the build and is mounted over the original, so one tree of sources serves all bases. A patch has to fit exactly, line by line.
* The Android build runs in the container of `lineage/Dockerfile`, the next base in that of `lineage/Dockerfile.next`, where every version is fixed.
* Keep the directory of the build. The next build of the same base then makes only what has changed.

At the end `/big/arm64` has the image in `target/product/generic_arm64/system.img`, its SHA-256 in `BASE_INFO.txt` and in `base-sources.txt` everything it was made from. How an image is built on it is in [SELFBUILD.md](../image-plan/SELFBUILD.md).

| property | what for |
|---|---|
| `-PbaseRecipe=next` | also the patches and the container for the next base, see below |
| `-PbaseTargets=bootctl` | only these modules of Android instead of the image |
| `-PbaseJobs=8` `-PbaseMemory=40g` `-PbaseNice=19` | how much of the computer the build may take |
| `-PbaseFloorMb=6144` | the build is stopped if less memory is free. 0 is never |
| `-PbaseCcache=<directory>` `-PbaseCcacheProgram=<static ccache>` | a cache for the C compiler |

## The header jar

The packages are compiled against `framework-headers.jar`: the names and signatures of the classes of the system, without code. The public Android SDK shows only a part of them. The recorded file is in `inputs.lock`. The build of the `arm64` base makes it on its way, as `soong/.intermediates/frameworks/base/framework/android_common/<digest>/turbine-combined/framework.jar`. This command finds and copies it, and says whether it is the recorded one:

```sh
./gradlew frameworkHeaders -PbaseOut=/big/arm64
```

It lands in `build/gradle/framework-headers`. You need your own only if you change the API of the system.

## Patches

A set is a directory of `lineage/patches`, and `patches` in a recipe names the sets of a base in their order. The recipes describe the recorded bases. `lineage/bases/recorded.tsv` has their keys, and `./gradlew check` stops if a recipe or one of its patches is changed.

A new patch therefore goes into a set of its own, which `lineage/bases/next.toml` names. `-PbaseRecipe=next` builds with it. The sets that are there now came after the recorded bases were built.
