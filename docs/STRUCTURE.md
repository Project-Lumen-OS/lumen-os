# The map of the repository

What the parts do and how they hold together is on one page with a scheme, [ARCHITECTURE.md](ARCHITECTURE.md). This one says where they are.

| folder | what is in it |
|---|---|
| `apps/` | the apps of Lumen OS, one folder for each: `home`, `setup`, `files`, `store`, `updater`, `tvinput`, `miracast`, `airplay`, `speech`, `keyboard`, and `LumenProjector`, which has the quick menu and all settings of the projector |
| `apps/core/` | modules that several apps share, such as `lumen-ui` (look and theme), `lumen-panel` (windows, pages and rows of the projector app, without a feature), `lumen-menu`, `lumen-hdmi`, `lumen-signal`. Each has its texts, its resources and its tests beside its code |
| `apps/overlays/` | resource overlays for Android itself |
| `vendors/<vendor>/` | everything about the projectors of one manufacturer: `hal` (the ways to talk to the hardware) with `hal-tables` (the calls that a firmware knows), `lines`, `platforms` and `firmware` (the families: what the models of one line, one chip or one firmware share), `modules` (what several of its adapters or apps share), `apps` (the sources of the apps that only its projectors have: the installer inside of Lumen OS Live and the eye protection of the MT9681), `app` (no sources, but the recipes of apps for all of its models), `overlays`, `remotes`, `kernel`, `image` |
| `devices/<model>/` | what only this model has: `model.toml`, its menu, its files for the image, its public certificates ([README](../devices/README.md)). A folder has the model code of the manufacturer, `./gradlew models` prints them with their names |
| `platform/` | files and kernel modules for every image, whoever made the projector |
| `lineage/` | the Android base: the pinned sources, our patches, the recipes of the bases. In `gmsprops` the Google sign-in helper of the images |
| `image-plan/` | the build of packages and images: `layer/` says what an image has beside its base and its packages, `apps/` which packages there are and where they lie, `src/` is the program, which reads out of `devices/<model>/model.toml` what a model is, `test/` the tests of all of it (`./gradlew :image-plan-test:check`) |
| `build-logic/` | the plugins of the root build: tests, guards of the tree, files from outside |
| `release/`, `tools/release/`, `tools/sign/` | what follows an image: signature, update package, publication ([RELEASE.md](RELEASE.md)) |
| `keys/public/` | public certificates. There is no private key here but the test key that Android itself publishes |
| `tools/` | generators and checks. `tools/models` reads what a model is, for all of them. `tools/kt` is the command line for whoever works on a projector or reads a stock, `tools/container` the environment of the build, `tools/shell-testkit` the made-up projector for the tests of its scripts |
| `docs/` | these guides, among them [how fast it has to be and how that is measured](PERFORMANCE.md), and the guides for people who only use Lumen OS (`docs/install`, `docs/guide`) |

The server that counts the projectors and takes their problem reports is not here, because it belongs to no projector and no build. What the apps say to it is described beside them:
[lumen-stats](../apps/core/lumen-stats/README.md), [lumen-report](../apps/core/lumen-report/README.md), [lumen-hdmi-report](../apps/core/lumen-hdmi-report/README.md). What it keeps is in [docs/privacy](privacy/PAGE_EN.md).

In the root: `inputs.lock` lists the files that Git cannot hold, `android-sdk.lock` and `android-tools.lock` the parts of the Android SDK, `gradle/libs.versions.toml` the libraries of the apps, of the programs of the build and of the tests.

## Where something new goes

[Which file do I edit](TABLES.md) answers it for everything that is there already.

| what it is | where |
|---|---|
| a rule, a row of the menu, a window that is the same for every maker | a module of `apps/core`, or `apps/LumenProjector` |
| a call to the vendor, its code, a property or a file of its firmware | the adapter `vendors/<vendor>/hal/<interface>`, or `vendors/<vendor>/modules` if several adapters need it |
| a fact about a model: a row of its menu, a table, a file of its image | `devices/<model>`, or the highest family for which it is true |

Shared code asks for no maker and no model. It has an interface that the adapter implements, such as `AkHost` or `SleepPath`, and what a maker adds to a shared page its
adapter installs when the app starts, as in `StockSystemPage`. A name that a vendor really has stands in one class: the property of the model code in `UnitModel` of `lumen-system`,
the keys of XGIMI's path switch in `HalSink` of `xgimi-audio`. The keys of the volume are data, `audio/chip_volume.tsv`.

Some words of the code: the **stock** is the firmware of the maker. **gmpf** is the service of XGIMI for light, motors, picture and power, over HIDL or AIDL. **AK** is the
auto keystone and **AF** the autofocus. **STR** is the deep sleep, suspend to RAM. **Live** is Lumen OS started from the stock without an installation. The **X50 line** is five
models, the X50 Ultra, the X50 Ultra Max and the three TITAN Noir. What holds for every projector with their chip, the RS30, MIRA,
AURA and Dangbei S9 too, is said of the **MT9681**. A folder `app` has recipes, `apps` has sources.

## Families

A model takes everything from its families and says only what is different. `extends` in `devices/<model>/model.toml` names the nearest family:

```
devices/g0111/model.toml  ->  vendors/xgimi/lines/x50-ultra  ->  vendors/xgimi/lines/x50  ->  vendors/xgimi/platforms/mt9681  ->  vendors/xgimi
```

This is the only description of a model, and the planner, the workflows, the orders for the signatures and the releases read it themselves. What a change of a family does to each model is read in the plans, `image-plan/layer/plans`. The few files that a program without this reader needs are made by `./gradlew :image-plan:modelTables -PmodelTablesWrite=true`, and `./gradlew guards` refuses one that is out of date.

Put a file at the highest place where it is true for everybody below. Code never asks for the name of a model. It asks for a property that the data of the model gives: an app for a row of its menu or a table in its assets, a script of the image for `ro.lumen.cap.*`. [devices/README.md](../devices/README.md) has every file and key of a model, and `./gradlew :image-plan:featureMatrix` shows what each one has.

## From a fault to its class

An example: on the RS 20 the light does not come back after a screensaver.

1. **The part.** The [table of the parts](../apps/LumenProjector/README.md) has `screensaver`, and that it asks the adapter for a `ScreensaverLight`. Another app has a table of its classes in its own README.
2. **The adapter.** [vendors/xgimi/hal](../vendors/xgimi/hal/README.md) says that the RS 20 has `gmpf` and `hidl-gmpf`. `git grep -l ScreensaverLight -- vendors` names the class in them, `dream/DreamLamp`. The state and the decision are there: which level is owed, and when it may go back.
3. **The call.** The class asks a client, `GmpfClient.setLampLevel`. The call and its values are a line of `vendors/xgimi/hal/hidl-gmpf/calls.tsv`, and its number is that of the firmware in `vendors/xgimi/hal-tables/gmpf-hidl/codes.tsv`.
4. **The test.** `git grep -l DreamLamp -- '*Test.java'` names `LentLightTest`, and `./gradlew :hidl-gmpf:robolectricTest --tests '*LentLightTest'` asks only this one ([which task a test has](TESTING.md#modules-with-junit)).

## The modules of the Store

A module adds something to the menu, such as Dynamic laser or CEC tools. The modules are not here but in [lumen-modules](https://github.com/Project-Lumen-OS/lumen-modules), and nothing here knows their names. An image has Lumen Store and Lumen Core. Everything else comes through the Store, and a new version of a module, or of Lumen Core itself, needs no new image.

What a module is built from is here: [what Lumen Core offers](architecture/LUMEN_CORE_API.md), [every name of that protocol](architecture/LUMEN_CORE_API_REF.md), `apps/core/lumen-module-api` and the shared modules of `apps/core` that the recipes of lumen-modules name. It has no copy of them: its `gradle.properties` names one commit of this repository (`lumenOsCommit`), and its build fetches that. A change goes one way: it is merged here, then lumen-modules names the newer commit.

Whether the modules still work with a change here says `./gradlew storeModules`: it builds and tests the modules with this tree, and asks the menus and the Store rules, when something that they read has changed. A pull request is asked the same.

**If the modules have to follow a change**, it is made in both repositories, in this order:

1. A branch with the same name in both. `store-modules` in the pull request here takes the branch of that name from lumen-modules itself, not from a fork. Until lumen-os is merged, `lumenOsCommit` there names a commit of the branch here that is on GitHub.
2. The pull request here is merged first, with a merge commit and never squashed: so every commit that lumen-modules has named stays in `main`.
3. In lumen-modules `lumenOsCommit` becomes the commit that `main` here has now, and its checks run with it.
4. Then lumen-modules is merged. Its `main` goes on with the earlier commit until then, so it never waits for this repository.

## From a source file to an image

**A file of an app**, for example `apps/home/src/org/lumen/home/HomeActivity.java`:

1. The recipe `apps/home/app.layers` says which folders and modules make up the app. A model or a family can have a recipe of its own ([README-apps.md](../image-plan/README-apps.md)).
2. `assembleApps` puts the source tree together: `image-plan/build/app-sources/trees/Home`. The list beside it says of every file where it came from.
3. `apps` compiles the tree to a package.
4. `apps` in the `model.toml` of the model or of its family says which models have the app, and `image-plan/apps/places.tsv` where in the system it goes.
5. `image` puts the packages and the layer on the Android base and packs all of it.

**A file of the system**, for example `platform/image/lumen_kmod.rc`:

1. A row in `image-plan/layer/recipes/<recipe>.tsv`, or in `parts/` for several recipes, gives its place, owner, mode and label.
2. `image-plan/layer/plans/<model>.tsv` has the same row for every model that gets the file. This is the text that a reviewer reads ([FORMAT.md](../image-plan/layer/FORMAT.md)).
3. `image` puts it into the system.

[BUILD.md](BUILD.md) has the commands, [ADD_A_MODEL.md](ADD_A_MODEL.md) goes this way for a new projector.
