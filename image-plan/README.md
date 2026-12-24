# From the checkout to a system image

```sh
./gradlew image -Pmodel=g0111                    # the newest stock of the model
./gradlew image -Pmodel=g0111 -Pstock=v1.3.38
./gradlew images -Pmodels=g0111,g0063 --continue
```

That is all on a computer that has the Android bases. The project does not give them out, so everybody else builds one and adds `-Pbase=<dir>` ([SELFBUILD.md](SELFBUILD.md)). The build fetches the inputs of [inputs.lock](../inputs.lock), makes the packages that this model has, puts both and the system layer on the Android base and packs
`image-plan/build/images/<model>-<stock>/system.img`. The first time needs Linux, the programs that `./gradlew doctor` names, some gigabytes to download and 14 GB of free disk
(see [ENVIRONMENT.md](../docs/ENVIRONMENT.md)). The image is **unsigned**: it cannot be installed, and nothing here is a permission to publish it.

| property | meaning |
| --- | --- |
| `-Pmodel` `-Pstock` | one image, for its newest stock if none is named. The names stand in [registry.toml](registry.toml) |
| `-Pmodels=a,b` `-Pfamily=x50` `-Pbrand=xgimi` `-Pall` | several, for `images`. A family is a recipe, a line or a family of the registry. All words have to fit. `-PallStocks` takes every stock instead of the newest one |
| `-PbuildId=yyyyMMddHHmm` | the minute in UTC that the image shows as its build. Without it, it is that of the commit, so the same commit gives the same image |
| `-PimageVersion=1.0.12` | the version of a release, see below. Without it the image is a checking build with the version 0.0.0 |
| `-PlumenApps=<dir>` | finished packages with their `apps.tsv`, as `./gradlew apps` leaves them in `build/apps/packages`, instead of those that this build would make |
| `-PlumenInputs=<dir>` | a directory with files of `inputs.lock`, for a computer without a network |
| `-Pbase=<dir>` | an Android base of your own, see [SELFBUILD.md](SELFBUILD.md) |
| `-PkeepWork` | leave the trees and the archive in `build/images/work` |

Beside the image lie `summary.tsv` (what it was made from, with the SHA-256 of every package, and what was asked of it), `stage.tsv`, `differences.tsv` and `inputs.tsv`.

An image whose files are all the same is not made again, and one whose build fails is not there at all: neither the new nor an earlier one. `images` makes one image after the other and
does what they have in common once. Its last lines say which ones are made, and with `--continue` it goes on after a failure.

## What happens to an image

`need` sees whether the image is there already and whether this computer can make it. `stage` builds the tree. `archive` writes it into one tar file, and `verify` reads that again. `pack`
runs the packer twice, and both runs have to write the same bytes: `mkfs.erofs` with lz4hc, or `mke2fs` and `debugfs` for a model with ext4. `check` compares every node of the image with the tree, with a
reader of its own, and then the UUID and the time. Each step is a process that works the tree out again from the tables and takes nothing over from the one before.

The packers are pinned by SHA-256 (`PinnedTools.kt`, `Ext4Tools.kt`). A checking build takes another version too and says so, because the image can have other bytes then. A release does not.
The compiled code that the Play 6 has beside six packages is made from the packages of the same build, with the compiler of its base (`compiler-arm32` in `inputs.lock`).

## The tables

| table | what it says |
| --- | --- |
| [registry.toml](registry.toml) | every model: brand, line, recipe, file system, stocks, apps, and what the owner has decided about it |
| `revisions.tsv` `app-labels.tsv` `app-operations.tsv` | which stock may be installed how, the label of the packages of a pair, and where a recipe puts them |
| [apps/packages.tsv](apps/packages.tsv) | the packages that are built. Which of them a model gets, and its version, is said by the recipes of the apps, see [README-apps.md](README-apps.md) |
| [layer/](layer/FORMAT.md) | the system layer: recipes, the facts of each model, the questions about the finished tree, and the reviewed plan of each model |
| `layer/bases.tsv` `bases/<name>/` | the three Android bases and the records about each: every node, what it was built from, what proves it, which files may have capabilities |
| `restored-bases.tsv` | the decision about the one base whose list of files is lost |
| `reviews.tsv` | what a person has looked at for each pair of a model and a stock |
| `published/` | the version codes that went out, and what a release may lack against the one before |
| `src/main/kotlin/org/lumen/imageplan/Reviewed.kt` | the digests of the reviewed tables. `reviewedReport` writes it |

`matrixCheck` asks everything about them that needs no base: some seconds, a part of `check`. It names each wrong row with its line and the models that take it. [ADDING_A_MODEL.md](ADDING_A_MODEL.md) says what a
new model needs. The suites about packaging run on [tables of their own](src/test/fixtures/registry/README.md), so a model that is not finished turns only the checks of the models red.

## How a review works

`reviews.tsv` has a row for each pair: its state, digests of the base, of every path that the image changes, of all owners, modes and labels, and of the capabilities, then a short mark for each changed path. A checking
build compares the image with it. What differs is printed by its path and written to `differences.tsv`, and the image is made all the same. An image of a release is only made without a difference.

The state is `checking`: the paths were looked at, and nobody has tried this image on a projector. Who has tried it writes `tried` there by hand, and the next change of the image takes the word back.
Every row says `checking` today.

The review is about the image without its version, its build id and its commit, which only stand in the property files. So one row is good for every version, and it can be a part of the commit that is released. It is also about the
base as its Android build made it, so it stays good when a base is published again with other files blanked.

```sh
./gradlew matrixStage -Pmodels=g0111,g0063    # the finished tree without an image, some seconds for each pair, all of them without a word
./gradlew reviewDraft                         # build/review-draft/reviews.tsv, and for each pair delta.tsv and differences.tsv
cp image-plan/build/review-draft/reviews.tsv image-plan/reviews.tsv
git diff --stat image-plan/reviews.tsv
```

`delta.tsv` has every path that differs from the base, as it was and as it will be, and `differences.tsv` those that nobody has looked at. Copy the table only after you have. A changed file of the layer and a changed package need new
rows for every pair that has them.

## What a release asks more

`PackRelease.kt` has the list, and it is the only place: a recorded base and one commit without a changed file, an entry for the stock and the version in `candidates` of `registry.toml`, no package with a lower version code than the one that went
out (`published/codes.tsv`), no package of the base without the fixes of `layer/base-fixes.tsv`, and a review without a difference. The image is as local and unsigned as any other one. What
it lacks until it is signed stands in its rows `unsigned`, which come from `layer/left.tsv`.

`publishedList -PpublishedImage=<image> -PpublishedModel=<model>` writes down what the last published image has, and `publishedReport -PpublishedPair=<model>-<stock> -PpublishedList=<model>.tsv` names every file, entry of a package and
property that the new one lacks. Each of them needs a reason in `published/changes.tsv`, or in a table of your own of the same form with `-PpublishedDecisions=<file>`. The lists name the files of a base, so they stay outside of the repository.

## The packages

```sh
./gradlew apps                          # every package of the images
./gradlew app -Papp=LumenHome           # all packages of one app
./gradlew app -Papp=Projector-g0111     # one, by its key in apps/packages.tsv
./gradlew storeApps                     # the apps of the Store that no image has, in build/apps/store
```

It needs the Android SDK and `framework-headers.jar`, see [docs/ENVIRONMENT.md](../docs/ENVIRONMENT.md). `assembleApps` puts the sources together ([README-apps.md](README-apps.md)), and then each package is a task of its own. So a change builds what it touches, and whatever nobody has changed comes from the last build or from the build cache. The result is `build/apps/packages`: `<key>.apk` for each package and `apps.tsv` with the name, the version, the models, the size and the SHA-256 of each. `image` makes the packages of its model by itself and no others. `-PlumenApps=<dir>` gives it a directory like this one instead. The packages are unsigned. That is a step of its own, which needs the keys of whoever publishes.

| task | makes |
| --- | --- |
| `androidPlatform` | what javac sees: the `java.base` of Android, and `hidden-api.jar` with the classes of `apps/hidden-api.txt` out of `framework-headers.jar`. An app that needs another hidden class of Android gets it by a line there |
| `appRules` | nothing. It asks the sources before a package is made of them, see below |
| `code<key>` | the classes and the resources of an app. The Projectors of models with the same `projector` in `registry.toml` share theirs and differ only in their assets |
| `package<key>` | the package: resources, assets and classes, aligned |
| `gmsProps` | the [Google sign-in helper](../lineage/gmsprops/README.md) of the images for both processors, compared with its recorded SHA-256 |
| `nativeAirPlay` | the library of LumenAirPlay for both processors, out of the submodules in `apps/third_party`, with the NDK r29 of `android-sdk.lock` |

Nobody has to write down what is in a package. Its task holds it to its sources: every asset with its bytes and no other file, no signature, `classes.dex` and fonts uncompressed, SDK 34, a name and a version. An overlay has to be static and without classes. A Projector has to have the classes and resources that it shares. A file in the sources that would not get into the package is refused, and so are native libraries that the build has not made itself. The same sources give the same bytes in every directory and on every computer with the same JDK 21.

**What an app may send to a projector** is asked twice, before a package is made and in its finished classes (`tools/apps/rules.py`). An app talks to the vendor interface only as the tables of the model allow: every call has been reviewed for this firmware, and no banned one can be sent. A model that names such an app has to have it, so the question cannot get lost. The same task refuses a menu with a row that nobody has and a list of global keys that Android would not read.

LumenAirPlay is the one app with code for the processor. No image has it, and only `storeApps` and `app -Papp=LumenAirPlay` build it: the submodules with the four sources of others and `./gradlew sdk -PwithNdk=true` come first ([docs/BUILD.md](../docs/BUILD.md#lumenairplay)), and a build without them says so. Its libraries lie uncompressed at pages of 16 KB in the package, for Android loads them from there.

Tests that are scripts ask about recipes and menus with [tools/apps/app](../tools/apps/app), the program behind `assembleApps`. A test that needs an app of its own on an emulator makes it with `tools/apps/test_package.sh`.

`-PtmdbKeyFile=<file>` puts a key of the film database into LumenHome, for the posters. Without it the app works and shows none, and the build says so. The key is in no log and in no key of Gradle, and a package with it is never put into a build cache. `apps.tsv` says in its column `tmdb` whether there is one.

## What proves a base

The records of a base are compared with the image that is read, node by node, without mounting it. Its content has to agree with the list of files that the Android build wrote (`BUILD_STAGE`). The list of the base `g0155` is lost and was made again
from the directory of the same build. That is a `RESTORED_STAGE`, which `restored-bases.tsv` accepts for exactly this image, and every answer says so. A base of your own is `SELF_BUILD`. An inventory that was only read out of the image itself is never taken.

`blanked.tsv` names files whose content is zeros in the published image of a base, because they have no licence of their own to be published. Every recipe takes them away, and an image that would still have one is refused.

`./gradlew :image-plan:baseRecords -PbaseName=arm64 -PbaseBuild=<directory of the build>` makes the records from a finished Android build. It holds every column against a record of the build, and packs the staged tree a
second time with the tools of that build, because Android keeps no list of owners, labels and capabilities. Only times may differ.
