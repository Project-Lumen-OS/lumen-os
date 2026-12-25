# Add a projector

A new model is data as long as its parts are known here: chip, hardware interface, file system. Then nobody writes code, and the tables are an evening of work. This guide goes the whole way with an example, an invented sister of the RS 20 Plus (`g0063`) with the code `G0990`. It was built in this way up to its first image.

What you may do with the image is another question. It is not signed and has the version 0.0.0 ([RELEASE.md](RELEASE.md)).

## 1. Ask the projector

You need these facts of the original firmware. `adb shell getprop` prints them, and nothing on the projector is changed:

| property | what for |
|---|---|
| `ro.boot.xgimi.modelname` (`ro.boot.jmgo.device` on a JMGO) | the model code. Its lower case form is the name of the folder and of all rows |
| `ro.board.platform`, `ro.vndk.version`, `ro.product.cpu.abi` | the chip, the Android version of the vendor part, 64 or 32 bit |
| `ro.vendor.build.version.incremental` or the version in the settings | the stock version |

Then look for the most similar model in `vendors/<vendor>/lines` and in `image-plan/registry.toml`: the same chip, the same interface to the hardware, the same menu in the original settings. Here it is `g0063`. If there is none, read [the last chapter](#no-model-is-like-it) first.

Never copy a file of the original firmware into the repository. Values, names and SHA-256 are fine.

## 2. The folder of the model

```sh
mkdir -p devices/g0990/image devices/g0990/certs
cp devices/g0063/model.toml devices/g0063/menu.json devices/g0990/
cp devices/g0063/image/g0063_model_prop.txt devices/g0990/image/g0990_model_prop.txt
```

| file | what has to be changed |
|---|---|
| `model.toml` | what the model is, see below |
| `menu.json` | `device`, `model`, and what the menu has more or less than its family |
| `image/g0990_model_prop.txt` | the properties that the original firmware sets for this model only |
| `certs/ota.x509.pem` | the public certificate of its updates. No two models may have the same one. Whoever publishes has the key and makes it. For a first image make one yourself, and keep no key: |

```sh
openssl req -x509 -newkey rsa:4096 -sha256 -nodes -days 10000 -subj "/CN=G0990 test" \
    -keyout /dev/null -out devices/g0990/certs/ota.x509.pem
```

### model.toml

This file and those of its families are the only description of a model. `extends` names the nearest family, here the one of the stock version. For each key of the tables below the word of the nearest folder counts, and an empty text `''` takes away what a family says. `without = 'catalog installer ota'` beside `extends` takes whole tables of the families away, as for a projector that Lumen OS is only started live on. So a model says only what is different, and `guards` names a line that repeats its family.

Most words follow from who the model is. `{code}`, `{name}`, `{id}` and `{slug}` stand for the four lines of `[facts]`, any other key that a model writes there can be used in the same way, and `{codename}` is the name of its folder. `vendors/xgimi/xgimi.toml` has the rules that are made of them, from the tags of the releases to the update channels. Any other name in braces, like `{version}`, belongs to whoever reads the text.

| table | what it says |
|---|---|
| `[facts]` | who the model is: `code`, `name` (what users see), `id` (its name in downloads and updates, never changed once it was shipped) and `slug` (the short name in tags and files) |
| `[device]` | the projector: what differs from its family. `models` only if it is sold under more codes than one. `apps` is the one list of the apps in its image, `vendor_firmware` that of the stock versions, `product` the product name of its stock firmware (`ro.vendor.xgimi.product.name`, the installer refuses a projector that says another one), `phone_remote` the version of the phone remote in it |
| `[image]` | what its image is made of: `recipe`, `base`, `uffd` (does the stock kernel have userfaultfd), `projector` (which build of the Projector, `ProjectorCase.kt`), `flags`, `budget` and the words of the recipe, see [FORMAT.md](../image-plan/layer/FORMAT.md#modelstsv). `{product}` stands for the product name here, `{platform_cert}` for the SHA-256 of `certs/platform.x509.pem` |
| `[capabilities]` | what a script of the image has to know and cannot see on the projector, see `Capability.kt`. Mostly the family says it |
| `[release]` | the decisions of the owner about this model. No family can have this table, because nothing of it follows from a sister |
| `[catalog]` `[installer]` `[ota]` | where its builds and updates are. They follow from `[facts]`. Only the way back to the original system is of the model itself: `restore_file`, `restore_files` and `restore_stock` in `[catalog]`. `layout` in `[installer]` is a word of the family: the rules for its partitions when Lumen OS is installed from a trial, a function in `Profile.java` of `apps/live-installer` |
| `[cast]` `[wallcolor]` | screen mirroring and the wall colour, mostly said by the family |

The model of the example is whole with this:

```toml
extends = 'vendors/xgimi/firmware/rs20-1.6.52'

[facts]
code = 'G0990'
name = 'XGIMI RS 20 X'
id = 'rs20x'
slug = 'rs20x'

[device]
product = 'Product_x'
app_prefix = 'Rs20X'

[catalog]
restore_file = 'XGIMI_HORSEPOPULAR_XR0990A.bin'
# ... and the two other keys of the way back

[release]
decision = 'OPEN'
install = [
    'G0990 v1.6.52 dry',
]
```

| key of `[release]` | what it says |
|---|---|
| `decision` | `OPEN`, `LIVE_ONLY` (never installed), `OUTSIDE_WAVE` (in no beta), `NEVER_PUBLISHED` or `HOLD` (no image at all) |
| `install` | one line for each code and each stock version, `CODE STOCK live`, `dry` or `refuse`: may it be installed for good? `dry` is the word for a model that nobody has tried yet: only the check and a dry run. Behind `dry` and `refuse` stands the reason for the report of the installer, and `refuse` needs one. A pair without a line stops the build, and a version that is not named here is refused on the projector. The installer, the catalog of Lumen OS Live and the planner all read these lines. A model with `install_flow = 'live'` has neither |
| `starts` | `CODE STOCK SOURCE` for each stock that Lumen OS Live may start, with one of two sources: `catalog SERIAL, VERSION`, the published catalog that offers it, or `owner DD.MM.YYYY, WHERE IT IS WRITTEN`. It can come later. Until then the image can be built and its beta is closed |
| `candidates` | `STOCK VERSION DECISION`, a version of a release that may be built. Without it every image is 0.0.0 |

### The tables that are made of it

```sh
git add devices/g0990
./gradlew :image-plan:modelTables -PmodelTablesWrite=true
./gradlew guards
```

`modelTables` writes `registry.toml`, `revisions.tsv`, `layer/models.tsv`, `ci/live-starts.tsv` and the row of the Projector in `apps/packages.tsv`, all in `image-plan`, and the tables that the apps, the installer and the statistics carry (`AppTables.kt` and `InstallTables.kt` have the list). Nobody edits them by hand, and `guards` refuses one that says something else than the models. It also names a script that several models share and that does not know the new code: add it to the list there, as the message says.

The guards look only at files that Git knows, so `git add` comes first.

All other apps are those of its sisters. If one is not, `assembleApps` names it and the files that are different. Which words a model of another recipe needs is in [the table of the recipes](../image-plan/ADDING_A_MODEL.md#the-words-and-files-of-each-recipe).

## 3. Look at what the tables give

Two files are written by a task and copied by a person, so that nobody changes another model without seeing it:

```sh
./gradlew :image-plan:reviewedReport
cp image-plan/build/reviewed/Reviewed.kt image-plan/src/main/kotlin/org/lumen/imageplan/Reviewed.kt
./gradlew :image-plan:layerReport
cp image-plan/build/layer/plans/*.tsv image-plan/layer/plans/
git status image-plan/layer/plans                                        # one new file, no changed one
diff image-plan/layer/plans/g0063.tsv image-plan/layer/plans/g0990.tsv   # only names and own files
```

A changed plan of another model is a mistake in a family. Now everything can be asked:

```sh
./gradlew check
```

It names everything that is missing or wrong with its table and line. [ADDING_A_MODEL.md](../image-plan/ADDING_A_MODEL.md#if-something-is-missing) explains the messages.

## 4. The first image

An image stands on an Android base that the project does not give out ([BASE.md](BASE.md)). **Without it you are done with step 3**: open the pull request, and we make the image and its row in `reviews.tsv`. If you have built a base of your own, add `-Pbase=<directory>` to the first two commands and look at the result, but do not copy `reviews.tsv`: its rows are about our base.

```sh
./gradlew image -Pmodel=g0990
./gradlew reviewDraft -Pmodels=g0990,g0063
diff image-plan/build/review-draft/g0063-v1.6.52/delta.tsv image-plan/build/review-draft/g0990-v1.6.52/delta.tsv
```

`delta.tsv` has every path that an image changes in the Android base. Two sisters of the RS 20 line differ in four: the Projector with its menu, the two `build.prop` and `otacerts.zip`. If that is what you meant, take the review over:

```sh
cp image-plan/build/review-draft/reviews.tsv image-plan/reviews.tsv
git diff --stat image-plan/reviews.tsv
```

It also has new rows for other models if one of their packages has changed since the last review. Keep only the new line of your model in the commit.

For the list in the workflow of the images run `./gradlew :image-plan:imageForms -PimageFormsWrite=true`.

## 5. What the script tests ask for

`./gradlew hostSuites` ([TESTING.md](TESTING.md)) holds the data of a model against facts of its original firmware. It needs:

| where | what |
|---|---|
| `devices/g0990/stock.tsv` | the facts, each with the file of the firmware that it was read from |
| `vendors/xgimi/remotes/remotes.tsv` | the code in the row of each remote that comes with the projector or works with it |
| `hal/stock_rows.tsv` and `hal/picture_modes.tsv` of the model or its line, on the MT9681 | what the original menu and light have. Add the code to the rows of its line only after you have read its own firmware: without a row it has no light level, no iris and no dynamic black |
| `devices/_menu/stock_anti_rbe.tsv` | does the original menu have a switch against the rainbow effect? |
| `devices/_image/cec_stock.tsv` | the digest of the HDMI-CEC settings, then `python3 -B tools/devices/cec_defaults.py write` |
| `apps/core/lumen-menu/test/snapshots` | the menu as text: `sh apps/core/lumen-menu/test/run.sh --update`. Read what it has written. |
| `vendors/xgimi/modules/lumen-fwcopy/src/org/lumen/fwcopy/FwModel.java` | only with updates: the partitions that the firmware writes itself |
| `tools/devices/test/check_release_x50_test.py`, `apps/core/lumen-updater/test` | they count the models. Raise the number |


## Another stock version of a model

The version in `vendor_firmware` of the model (or of the family that it comes from), a line about it in `install` of every model that has it, `modelTables`, then steps 3 and 4. If the hardware interface has changed with it, the model needs its own table in `vendors/<vendor>/hal-tables`.

## No model is like it

**A new family of a known brand:** a folder in `vendors/<vendor>/lines/<family>` with `<family>.toml`, its menu layer `<family>.menu.json` and its files in `image/`. Models name it with `extends`. An MT9681 family with other hardware than its parent also says which optional parts its projector app has: `app/LumenProjector.parts` with the class `Parts` beside it ([README](../apps/LumenProjector/host/activity/README.md)). The build refuses parts that do not fit the menu.

**A new brand:** `vendors/<vendor>` with `vendor.conf` (name, the property with the model code, the interfaces to the hardware) and `live.conf` (how Lumen OS Live finds out what the projector is). [vendors/jmgo](../vendors/jmgo) is a small example with one model, `devices/kd11cn`.

**A new hardware interface** is code: an adapter in `vendors/<vendor>/hal/<interface>` that gives the menu and the services the same functions as the other ones, a table of the calls that it may make in `hal-tables`, and tests for both. Without it a projector can start Lumen OS and play, but its light, focus and keystone do not answer.

**A new file system, chip or way to install** is a new recipe in `image-plan/layer/recipes`, or a condition in an existing one ([FORMAT.md](../image-plan/layer/FORMAT.md)).

These four ways are not walked through here. Open an issue before you begin, with the output of `getprop`.
