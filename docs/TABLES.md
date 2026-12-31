# Which file do I edit

Every fact has one place. If two files say the same, one of them is made of the other, and its head or [the last table](#files-that-nobody-edits) says by which command. `<model>` is the model code in small letters, `<maker>` a folder of `vendors`.

A value that several models share stands in the file of their family, the line `extends` in `model.toml` names it. `git grep -n <value>` finds the place.

## A projector

| to change | edit |
|---|---|
| its stock versions, its apps, its chip, its place in the image, who gets a release | `devices/<model>/model.toml`, every key is in [devices/README.md](../devices/README.md) |
| a row of its menu, or the reason why it has none | `devices/<model>/menu.json`, or the layer of its family that `include` names |
| a new projector | [ADD_A_MODEL.md](ADD_A_MODEL.md) |
| what somebody has read in its original firmware | `stock.tsv` and `stock/v<version>.tsv` beside its `model.toml` or that of its family. The rules hold the menu and the model to it |
| what the settings app of a maker has | `vendors/<maker>/stock-settings` |
| at which temperature a guard of Lumen acts, and what it does (JMGO) | `hal/heat_guard.tsv` of the line, `hal/dmd.tsv` of the model or of its line, `hal/heat.tsv` for the thermistors |
| which event of a vendor that guards over the heat itself turns the projector off, and after how many seconds | `vendors/<maker>/heat_events.tsv` |
| the picture modes, the light levels, the sensors, the signal panel | `hal/picture_modes.tsv`, `hal/stock_rows.tsv`, `hal/light.tsv`, `sensors.tsv`, `signal.tsv` of the model or of its family |

## The hardware

| to change | edit |
|---|---|
| a call to the service of a vendor, and what its arguments may be | `calls.tsv` of the adapter, such as [vendors/xgimi/hal/hidl-gmpf/calls.tsv](../vendors/xgimi/hal/hidl-gmpf/calls.tsv), then `./gradlew generateHalCodes` |
| the numbers of the calls of a firmware | nothing by hand: `tools/kt/kt hal-codes` reads them out of the library of the stock into `vendors/<maker>/hal-tables` |
| a call that nobody may send | `banned.tsv` in `vendors/<maker>/hal-tables` |
| a remote and its keys | [vendors/xgimi/remotes](../vendors/xgimi/remotes) and the key layout in `vendors/<maker>/image/keylayout`, then `./gradlew generateRemotes` |
| the defaults of HDMI-CEC | `vendors/<maker>/cec_defaults.tsv`, then `./gradlew generateCec` |
| the kernel of a stock and its modules | [vendors/xgimi/image/kprofiles.tsv](../vendors/xgimi/image/kprofiles.tsv) |

## An image

| to change | edit |
|---|---|
| a file, a property or a check of every image | [image-plan/layer/parts/every_image.tsv](../image-plan/layer/parts/every_image.tsv), see [FORMAT.md](../image-plan/layer/FORMAT.md) |
| the same for the images of a recipe | `image-plan/layer/recipes/<recipe>.tsv`, or a part in `image-plan/layer/parts` that several of them include |
| what an app is made of | its recipe, `app.layers` beside the app or `app/<App>.layers` of a model or a family, see [README-apps.md](../image-plan/README-apps.md) |
| which packages are built, and where in the system they lie | [image-plan/apps/packages.tsv](../image-plan/apps/packages.tsv) and [image-plan/apps/places.tsv](../image-plan/apps/places.tsv) |
| what no image may have, and which file of a maker one may take | [image-plan/policy](../image-plan/policy/README.md) |
| what happens to a service when the memory gets short | [image-plan/policy/services.tsv](../image-plan/policy/services.tsv) and its init file |
| which key signs what | [image-plan/layer/signing.tsv](../image-plan/layer/signing.tsv) |
| the Android base | [BASE.md](BASE.md). `image-plan/bases` has the records of the ones that are there, and nobody writes them by hand |

## A release

| to change | edit |
|---|---|
| what comes next for a model | [tools/release/wave.tsv](../tools/release/wave.tsv), by `./gradlew releaseNext` |
| what the owner has decided about it | `[release]` in its `model.toml` |
| what users read | a file in `changes` and a line in `changes/notes.toml` |
| the version codes that went out | [image-plan/published/codes.tsv](../image-plan/published/codes.tsv), behind a release |

## The rest

| to change | edit |
|---|---|
| a file that Git cannot hold | `inputs.lock` |
| a version of the Android SDK, of a library, of a program of the build | `android-sdk.lock`, `gradle/libs.versions.toml`, [tools/container/programs.tsv](../tools/container/programs.tsv) |
| a colour, a size or a time of the look | `tools/theme/tokens.json`, then `./gradlew generateTheme` |
| an exception of a check of the texts or of the private data | `tools/i18n` and `tools/privacy`, each with its reason |

## Files that nobody edits

They are in Git because somebody reads them without a build: another program, a projector, the signer, or a person who reviews. A check of `./gradlew guards check` compares each of them with what it is made of.

| file | made of | by |
|---|---|---|
| `image-plan/layer/plans/<model>.tsv`, every file of an image, for the review | the recipes and the models | `./gradlew :image-plan:layerReport`, and you copy it |
| `Models.java`, `GmpfModels.java`, `InstallModels.java`, `VcontrolModels.java`, `cast/models.tsv`, `dlp_parts.tsv` of the apps, `tools/sign/keys.tsv`, `devices/models.tsv`, the rows about models in `packages.tsv`, `core_permissions.tsv` and `device_files.tsv` | the models | `./gradlew :image-plan:modelTables -PmodelTablesWrite=true` |
| `HalCodes.java`, `GmpfCall.java` | `calls.tsv` and `hal-tables` | `./gradlew generateHalCodes` |
| `RemoteCatalog.java`, `KeyTable.java` | `vendors/xgimi/remotes` | `./gradlew generateRemotes` |
| `lumen_cec.xml` | `cec_defaults.tsv` | `./gradlew generateCec` |
| the colours and sizes in `lumen-ui` and in the overlays | `tokens.json` | `./gradlew generateTheme` |
| the list of the models in `.github/workflows/image.yml` | the models | `./gradlew :image-plan:imageForms -PimageFormsWrite=true` |
| `apps/core/lumen-menu/test/snapshots` | the menus | `./gradlew :lumen-menu:test`, and you copy them |

## The forms

* **A table** (`*.tsv`) has a tab between two cells and `-` for an empty one. A line that begins with `#` is a note, and the first other one names the columns. It is right for many short rows of one kind.
* **A `toml` file** is right for one thing with many words, or for a list in a word. `tools/models` reads both, and an error of either has the file, the line and what belongs there.
* **A new table** needs a reader that refuses a row that it does not understand, a reason for every row that is a decision, and a line on this page. If a program can work it out of other files, it is no table: let the program ask those files.
