# From the checkout to a system image

```sh
./gradlew image -Pmodel=g0111
./gradlew images -Pmodels=g0111,g0063 --continue
```

That is all on a computer that has the Android bases. The project does not give them out, so everybody else builds one and adds `-Pbase=<dir>` ([SELFBUILD.md](SELFBUILD.md)). The build fetches the inputs of [inputs.lock](../inputs.lock), makes the packages that this model has, puts both and the system layer on the Android base and packs
`image-plan/build/images/<model>/system.img`. A model has one image, one review and one sign order for all of its stocks: a stock is a row of what may be installed over it (`revisions.tsv`) and started (`ci/live-starts.tsv`). The first time needs Linux, the programs that `./gradlew doctor` names, and 14 GB of free disk
(see [ENVIRONMENT.md](../docs/ENVIRONMENT.md)). The image is **unsigned**: it cannot be installed, and nothing here is a permission to publish it. [Signed files](#signed-files) says how the signatures get into it.

| property | meaning |
| --- | --- |
| `-Pmodel` | one image. The names stand in [registry.toml](registry.toml) |
| `-Pmodels=a,b` `-Pfamily=x50` `-Pbrand=xgimi` `-Pall` | several, for `images`. A family is a recipe, a line or a family of the registry. All words have to fit |
| `-PbuildId=yyyyMMddHHmm` | the minute in UTC that the image shows as its build. Without it, it is that of the commit, so the same commit gives the same image |
| `-PimageVersion=1.0.12` | the version of a release, or of [a trial](../docs/RELEASE.md#a-trial), see below. Without it the image is a checking build with the version 0.0.0 |
| `-PsignedFiles=<dir>` | what came back from the signing computer for the order of `signOrder`, see below. Without it the image is unsigned |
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
The compiled code that the Play 6 has beside six packages is made from the packages of the same build, with the compiler of its base (`compiler-arm32-legacy` in `inputs.lock`).

## The tables

| table | what it says |
| --- | --- |
| [registry.toml](registry.toml) | every model: brand, line, recipe, file system, stocks, apps, and what the owner has decided about it |
| `revisions.tsv` `app-operations.tsv` | which stock may be installed how, and where a recipe puts the packages |
| [apps/packages.tsv](apps/packages.tsv) | the packages that are built. Which of them a model gets, and its version, is said by the recipes of the apps, see [README-apps.md](README-apps.md) |
| [layer/](layer/FORMAT.md) | the system layer: recipes, the facts of each model, the questions about the finished tree, and the reviewed plan of each model |
| [policy/](policy/README.md) | what no image of any model may be: an open adb, a key, a foreign app, a file of a manufacturer. The build asks it of every tree, and every step of a release asks it of the finished image |
| `layer/bases.tsv` `bases/<name>/` | the three Android bases and the records about each: every node, what it was built from, what proves it, which files may have capabilities |
| `layer/signing.tsv` | which key takes the place of which certificate, and where its public certificate lies |
| `reviews.tsv` | what a person has looked at for each model |
| `published/` | the version codes that went out, and what a release may lack against the one before |
| `src/main/kotlin/org/lumen/imageplan/Reviewed.kt` | the digests of the reviewed tables. `reviewedReport` writes it |

Nobody writes `registry.toml`, `revisions.tsv`, `ci/live-starts.tsv`, `layer/models.tsv` and the Projectors in `apps/packages.tsv` by hand. What a model is stands in `devices/<model>/model.toml` and in the files of its families ([devices/README.md](../devices/README.md)), and
`./gradlew :image-plan:modelTables -PmodelTablesWrite=true` makes the tables of them (`ModelTables.kt`, and the reader of the files in `tools/models`). Without the property the task compares them, as `guards` and `check` do.

`matrixCheck` asks everything about them that needs no base: some seconds, a part of `check`. It names each wrong row with its line and the models that take it. [docs/ADD_A_MODEL.md](../docs/ADD_A_MODEL.md) says what a
new model needs, and [the last chapter](#what-a-message-means) what the messages mean. The suites about packaging run on [tables of their own](src/test/fixtures/registry/README.md), so a model that is not finished turns only the checks of the models red.

## How a review works

`reviews.tsv` has a row for each model: its state, digests of the base, of every path that the image changes, of all owners, modes and labels, and of the capabilities, then a short mark for each changed path. A checking
build compares the image with it. What differs is printed by its path and written to `differences.tsv`, and the image is made all the same. An image of a release is only made without a difference.

The state is `checking`: the paths were looked at, and nobody has tried this image on a projector. Who has tried it writes `tried` there by hand, and the next change of the image takes the word back.
Every row says `checking` today.

The review is about the image without its version, its build id and its commit, which only stand in the property files. So one row is good for every version, and it can be a part of the commit that is released. It is also about the
recorded base as its Android build made it, so nobody can make a row on a base of his own.

```sh
./gradlew matrixStage -Pmodels=g0111,g0063    # the finished tree without an image, some seconds for each model, all of them without a word
./gradlew reviewDraft                         # build/review-draft/reviews.tsv, and for each model delta.tsv and differences.tsv
cp image-plan/build/review-draft/reviews.tsv image-plan/reviews.tsv
git diff --stat image-plan/reviews.tsv
```

`delta.tsv` has every path that differs from the base, as it was and as it will be, and `differences.tsv` those that nobody has looked at. Copy the table only after you have. A changed file of the layer and a changed package need new
rows for every model that has them.

## What a release asks more

`PackRelease.kt` has the list, and it is the only place: a recorded base and one commit without a changed file, an entry for the version in `candidates` of `registry.toml`, no package with a lower version code than the one that went
out (`published/codes.tsv`), and a review without a difference. All of that is asked about the unsigned tree. An image of a release is only finished with its
signed files. What an unsigned one lacks stands in its rows `unsigned`, which come from `layer/left.tsv`.

## Signed files

The keys are on a computer of their own that builds nothing. It gets the files that need another signature and gives them back, and the build proves what came back. No key is needed here, only the public certificates.

```sh
./gradlew signOrder -Pmodels=g0114,g0115 -PimageVersion=1.0.12-beta1     # build/sign-order: what has to be signed
./gradlew images    -Pmodels=g0114,g0115 -PimageVersion=1.0.12-beta1 -PsignedFiles=<dir>
```

`signOrder` works out the finished trees and asks everything that an image is asked. Then it reads the certificate of every package and module and looks it up in [layer/signing.tsv](layer/FORMAT.md#signingtsv). A certificate that nobody knows
is a refusal. `build/sign-order/<model>/order.tsv` has a row for each file that gets another signature, and `objects/` the files by their SHA-256, each of them once for all models:

| line | what |
| --- | --- |
| `lumen-sign-order 1` | the form |
| `model` `version` `buildId` `commit` `baseSha256` `reviewSha256` | what the files are for. The last one is the SHA-256 of `delta.tsv` of `reviewDraft`. Another commit or version needs another order |
| `certificate <role> <SHA-256>` | the certificate that comes out, for each role that a file has |
| `path kind role sha256 size inner` | then one row for each file, sorted by its path. `kind` is `apk`, `apex` or `capex`. The role of a module is `module` if it keeps its keys and `release` if it gets those of its name. `inner` has the packages in a module that change, as `<path in the payload>=<role>` with commas, or `-` |

What comes back is `<model>/signed.tsv` with `lumen-signed 1`, `order <SHA-256 of order.tsv>`, `path unsigned signed size` and one row for each row of the order, and `objects/` with the signed files. The build works the order out again and takes nothing of it for granted:

* the table answers exactly this order, with no row more or less, and no object lies there that no table names,
* a package has the same entries in the same order with the same bytes, nothing lies between them, and its one signer has the certificate of the order, by the second and the third signature scheme. Only Lumen Home may have one more, `assets/tmdb_key`: the computer with the keys puts the key of the film database in, so no build computer has it,
* a module has the same container but for its payload, the payload the same files but for the packages that the order names, and its seal is right and made with the key that the module has to have,
* no package of the finished tree, also none in a module, has the test key that gave way or the key of another model.

The build itself writes the certificate of the model into `plat_mac_permissions.xml`, by which Android knows the packages of the platform. Every process behind that, from the stage to the check of the image, works out the signed tree again.
`summary.tsv` says `signed` with the SHA-256 of both tables, `signed-by` with each certificate and `signed-file` with every path that has changed and its file before and after.

A checking build with the version 0.0.0 can be signed in the same way. One for a projector of ours has a version of its own, see [a trial](../docs/RELEASE.md#a-trial).

`publishedList -PpublishedImage=<image> -PpublishedModel=<model>` writes down what the last published image has, and `publishedReport -PpublishedModel=<model> -PpublishedList=<model>.tsv` names every file, entry of a package and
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
| `resources<key>` | the compiled resources of an app and its classes `R`. A translation changes no name in them, so nothing compiles the classes of the app again |
| `code<key>` | the classes of an app. The Projectors of models with the same `projector` in `registry.toml` share theirs, and their resources, and differ only in their assets |
| `package<key>` | the package: resources, assets and classes, aligned |
| `gmsProps` | the [Google sign-in helper](../lineage/gmsprops/README.md) of the images for both processors, compared with its recorded SHA-256 |
| `nativeAirPlay` | the library of LumenAirPlay for both processors, out of the rows `airplay-*` of `inputs.lock`, with the NDK r29 of `android-sdk.lock`. It brings the NDK if there is none |

Nobody has to write down what is in a package. Its task holds it to its sources: every asset with its bytes and no other file, no signature, `classes.dex` and fonts uncompressed, SDK 34, a name and a version. An overlay has to be static and without classes. A Projector has to have the classes and resources that it shares. A file in the sources that would not get into the package is refused, and so are native libraries that the build has not made itself. The same sources give the same bytes in every directory and on every computer with the same JDK 21.

**What an app may send to a projector** is asked twice, before a package is made and in its finished classes (`appRules` and `dexRules`, the package `apprules` of the planner). An app reaches a vendor HAL through one class alone, and that class takes only the calls of a typed list. The list is compared with the tables of every model that has the app, `hal_calls` in its `model.toml`: every call has been reviewed, its number is this call in the code table of each firmware, and no banned one is in it. What the arguments may be and which firmwares have a call stands in the list too, and there the transport refuses the rest. A model that names such an app has to have it, so the question cannot get lost.

The same task refuses a list of global keys that Android would not read, a button of a remote that reaches nobody, a manifest with a class that the app does not have, and a table for a module with a row that the module does not know. `./gradlew check` and every pull request ask it. The rows of a menu are asked while the sources are put together (`MenuGuard`).

**What has to hold for every model**, whichever recipe and menu it has, is asked by `modelRules` in the same way, the package `modelrules`. No rule has a list of models, so a new one is asked from its first day:

| class | what it asks |
| --- | --- |
| `ImageRules` | what a plan forgets: a path that an init file names and nobody makes, the net under an installation, a part of the updates in an image that is only started live |
| `ServiceRules` | a decision in `policy/services.tsv` for every service, what happens to it when the memory gets short |
| `KeyRules` | the power buttons and the gear of every remote, in the key layouts as the image has them in the end |
| `StockRules` | the menu and the profile against what somebody has read in the stock: `stock.tsv` and `research/stock_v*.tsv` of the model, `devices/_menu` for all |

**What a model does not have is not in its image, and what it has is there.** `isolation` (the package of the same name, a part of `check`) puts what each model needs, by its files, beside what its assembled packages and its plan have, and names every difference in both directions:

| kind | needed | found |
| --- | --- | --- |
| classes, components and resources | the folders that a recipe takes with `parts`, and the parts of the tables `<folder>.features`: by the row of the menu that a part serves (`row:NAME`), else by the line `feature` of the recipe. The game menu by the menu itself | files from there or a copy of them, and what the manifest declares |
| texts and pictures | the ones that some app names: `R.string.x`, `@string/x`, a word of a table in the assets, or `"x"` in a class. A name that is put together at run time begins with one text in quotes that ends with `_` | the resources of the apps, without the overlays |
| the rest of an app | nothing: what only some of the models with one vendor interface have is a part, or lies in the folder of the model or of a family | files that a sister lacks or has from another place |
| programs of the image | `[capabilities]`, `hal_family` and `kernel` of the model | the sources in its plan |
| kernel modules | `kernel` in `[device]`, by the table `image/kprofiles.tsv` of the vendor | every `.ko` in the plan and in the apps |
| vendor interface | `hal_family`, and the family with a table of codes (`hal/app`) | the folders that the classes of the app come from |
| packages | `apps` of the model | the packages that it gets |
| what the image keeps of its base and others do not | the libraries for the Android of its vendor, `vendor_sdk` in `[device]` | the rows of [debloat.tsv](../platform/image/debloat.tsv) that name its recipe in the column `kept` |

A new part needs nothing here, and neither does a new model. The task prints model, stock versions, base, image and the size of each optional part (of its sources, before anything is compiled), and writes them to `build/reports/isolation/images.tsv` and `parts.tsv`.

LumenAirPlay is the one app with code for the processor. No image has it, and only `storeApps` and `app -Papp=LumenAirPlay` build it ([docs/BUILD.md](../docs/BUILD.md#lumenairplay)). Its libraries lie uncompressed at pages of 16 KB in the package, for Android loads them from there.

The tests of the modules read about recipes, menus and manifests what `./gradlew appReports` writes with the program behind `assembleApps`.

`-PtmdbKeyFile=<file>` puts a key of the film database into LumenHome, for the posters. Without it the app works and shows none, and the build says so. The key is in no log and in no key of Gradle, and a package with it is never put into a build cache. `apps.tsv` says in its column `tmdb` whether there is one.

## What proves a base

The records of a base are compared with the image that is read, node by node, without mounting it. Its content has to agree with the list of files that the Android build wrote (`BUILD_STAGE`). A base of your own is `SELF_BUILD`,
and every answer about its image says so. An inventory that was only read out of the image itself is never taken.

`blanked.tsv` names files whose content is zeros in the image of a base that is read, because they have no licence of their own to be given to anybody. Every recipe takes them away, and an image that would still have one is refused.

`./gradlew :image-plan:baseRecords -PbaseName=arm64 -PbaseBuild=<directory of the build>` makes the records from a finished Android build. It holds every column against a record of the build, and packs the staged tree a
second time with the tools of that build, because Android keeps no list of owners, labels and capabilities. Only times may differ.

## What a message means

`NEW` is the model that somebody adds.

| message | what it means |
| --- | --- |
| `missing or unreviewed snapshot: registry.toml`, `PIN` in `matrixCheck` | the tables are not those in `Reviewed.kt`. Run `reviewedReport` |
| `controlled inventory differs from reference, now ...` in `verifyTreeControls` | the one digest that `reviewedReport` does not write. Put the one that it says to `tree-controls` in `Reviewed.kt` |
| `NEW is in preparation and has no image yet` in `image` | `[device] image` is `'none'`. `./gradlew :image-plan:modelGaps -Pmodel=NEW` says what the model lacks, see [ADD_A_MODEL.md](../docs/ADD_A_MODEL.md#a-model-in-preparation) |
| `devices/NEW/stock.tsv: platform is ..., and [device] platform is ...` in `modelTables` | the family says another word than the stock of this model. Give the model a word of its own |
| `core_permissions.tsv: no row family has a model with the vendor interface ...` in `modelTables` | the first model of a new interface. `apps/store/core_permissions.tsv` needs a row `family` with it, and the permissions of its Projector |
| `NO_ROW` in `matrixCheck` | the table that it names has no row for this model. |
| `registry.toml line N has ..., and the models say ...` in `modelTables` | somebody has changed a `model.toml` or a family and not the tables. Run it with `-PmodelTablesWrite=true` and read what has changed |
| `[release] install: no line for CODE STOCK` | nobody has decided whether this stock may be installed for good. The line can say `refuse` |
| `devices/NEW/menu.json shows the row eye, and [capabilities] ...` | the menu offers something that a script of the image refuses. Correct the word in the family, or take the row away with a reason |
| `SCRIPT does not ask for ro.lumen.cap...` | a capability has no reader any more. Take it out of `Capability.kt` and of the models |
| `[image] has an unknown key ...`, `[capabilities] ..., which no program asks for` | a key is written wrong, or its reader is gone |
| `live-starts.tsv has no record that this stock was ever started on a projector ...` in the plan of a beta | the stock has no row there, `starts` in `[release]` of the model |
| `live-starts.tsv line N: ...` | this row is about a stock that is not declared, about a model that the owner holds or never publishes, or about a projector with a single slot, or it is there twice, or its source has neither of the two forms, a day that is none or a version that is none |
| `CODE` in `matrixCheck` | a package would go out with a lower version code or another name than in the release that `published/codes.tsv` names. Raise its version. See `PublishedCodes.kt` |
| `no word about the version that LumenX went out with` | a new app needs a row in `published/codes.tsv`, with `-` from the code on. A new model or line needs one only if its package has another package name |
| `unknown Projector build` | the word `projector` in `[image]` is new. It needs its line in `ProjectorCase.kt`, with the vendor interface that this build speaks |
| `Projector build for another vendor interface` | `projector` in `[image]` and `hal_family` in `[device]` do not belong together |
| `INPUT_UNKNOWN` in `matrixCheck` | a row of a recipe or a part names a file that is not there, for the model in the line |
| `LumenX of devices/NEW has no recipe`, `no menu.json in devices/NEW ...` in `assembleApps` | an app in the list `apps` of the model has no recipe for it, or the recipe takes a table that neither the model nor a family of it has |
| `... say the same about features.X. Move it into a layer below both` in `assembleApps` | two menus repeat each other. The row belongs into the menu of their family |
| `NO_TABLES NEW` in `matrixCheck` | the model has no rows in `layer/models.tsv`. Run `modelTables` |
| `ABI` or `KERNEL` in `matrixCheck` | the model stands on a base that does not fit its vendor or its kernel. Give it another `base` in the table `[image]` of its `model.toml` or its family, see [layer/FORMAT.md](layer/FORMAT.md#modelstsv) |
| `FILE signing.tsv line N: devices/NEW/certs/platform.x509.pem` in `matrixCheck` | the public certificate of the model is not there, or its recipe has no key of its own. `new-keys` of [tools/sign](../tools/sign/README.md#the-keys-of-a-new-model) makes the key once, on the computer that has the others. A new recipe needs its rows in `layer/signing.tsv` |
| `UNUSED ... which no model needs` in `matrixCheck` | the code has an editor, a word or an operation that no table uses any more. Take it out of the code too |
| `DUPLICATE models.tsv NEW word.NAME is that of g0125 too` | two models have the same name, certificate, update channel, property file or image name |
| `not as in the public image` in `planCases`, `are not the flags of its public image` in `matrixCheck` | `flags` in `[image]` or the switches of the apps are those of no model with the same recipe |
| `REVIEWED plans/NEW.tsv ...` | the tables give another plan than the reviewed one, or nobody has reviewed one. The message has the first line that differs as both have it. Run `layerReport`, look at the difference and copy the file |
| `POLICY ...` in `matrixStage`, or a list that `imagePolicyTest` misses | the tree has something that no image may have, and the line says what and where, see [policy/](policy/README.md). A list of the files that the image takes from its projector has a row in `policy/device_files.tsv`. `modelTables` writes it if the list is the word `ALLOWF` of the model, and the list of a recipe is written there by hand |
| `questions.tsv line N: the recipe ... has to ask ...`, `asks ..., and questions.tsv does not know it ...` | a recipe has lost a question or has a new one, see [layer/FORMAT.md](layer/FORMAT.md#questionstsv) |
| `LAYER_RULE` | the directory of a package has another mode, owner or label in the base than every package has it |
| `ROW` in `matrixCheck` | the row in this line of `revisions.tsv` or `app-operations.tsv` cannot be read, is there twice or does not fit the others. Only the models that take it are left out. A build says the same as `revisions.tsv line N: ...` |
| `there is no package of LumenX for NEW` | the packages were made before the model was there, or only some of them. Run `./gradlew apps` |
| `X is not the package of apps.tsv`, `X.apk is missing, and apps.tsv has it`, `beside the packages of apps.tsv lies the foreign ...` | the directory with the packages is a mixture of two builds, or somebody has put something into it. Run `./gradlew apps` |
| `INPUT_UNKNOWN` | a row of a recipe names a file that is not in the checkout, not in `inputs.lock` and not one that the build makes |
| `EVIDENCE_DOCUMENT` | the records of a base were changed, and its `origin.tsv` names another digest. The message has the right one |
| `REVIEW` | an image with the version of a release differs from `reviews.tsv`, or has no row there. Run `reviewDraft` to see what stands behind it |
| `RELEASE` | the version of a release is asked for and something that it needs is not there, see [above](#what-a-release-asks-more) |
| `... looks like a suite and is not in the book` | a new suite has no place there, see [TESTING.md](../docs/TESTING.md#adding-a-suite-of-image-plan) |

`check` needs no input from outside and starts no program that packs an image. A pull request is asked the same, and beside it `verifyTreeControls`, which has a digest of its own for a new model:
ask `ciFast` before you send one. Before a merge ask `checkAll`, which names what it could not run, see [TESTING.md](../docs/TESTING.md#the-checks-of-image-plan).
As long as the model is not finished, only the suites about the models are red: `planRegistry`, `planCases`, `matrixCheck` and the few others that read the real tables. The suites about packaging run on
[teaching tables](src/test/fixtures/registry/README.md) and need no row for it. One of them that is red has found something else.
`imageRunTest`, a part of `check`, runs the whole image workflow with neutral files. It reads the real tables too.
