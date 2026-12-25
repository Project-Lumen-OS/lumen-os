# Add a projector

A new model is data as long as its parts are known here: the chip, the interface to its hardware, the file system. Then nobody writes code. [devices/README.md](../devices/README.md) has every file and key that this page names.

What you may do with the image is another question. It is not signed and has the version 0.0.0 ([RELEASE.md](RELEASE.md)). Never copy a file of the original firmware into the repository. Values, names and SHA-256 are fine.

## 1. Ask the projector

`adb shell getprop` under the original firmware prints these, and nothing on the projector is changed:

| property | what for |
|---|---|
| `ro.boot.xgimi.modelname` (`ro.boot.jmgo.device` on a JMGO) | the model code. Its lower case form is the name of the folder |
| `ro.board.platform`, `ro.vndk.version`, `ro.product.cpu.abi` | the chip, the Android version of the vendor part, 64 or 32 bit |
| `ro.vendor.build.version.incremental` | the stock version |
| `ro.vendor.xgimi.product.name` | the product name. The installer refuses a projector that says another one |

Then find its nearest family in `vendors/<maker>/lines`: the same chip, the same interface, the same menu in the original settings. `./gradlew :image-plan:featureMatrix` shows what the models of a family have.

## 2. Write its files

| file | what |
|---|---|
| `devices/<code>/model.toml` | `extends`, the four `[facts]`, and only what differs from the family |
| `devices/<code>/menu.json` | `include` of the family, `device`, `model`, the rows that it has more or less |
| `devices/<code>/image/<code>_model_prop.txt` | the properties that the original firmware sets for this model only |
| `devices/<code>/certs/ota.x509.pem` | the public certificate of its updates, no other model may have the same one. Whoever publishes makes the keys with `tools/devices/gen_device_keys.sh`. For a first image one without a key will do, see below |
| `devices/<code>/stock.tsv` | the facts, each with the file of the firmware that it was read from |
| what its recipe names beside that | [the table below](#what-a-recipe-needs) |

A sister of the RS 20 Plus is whole with this:

```toml
extends = 'vendors/xgimi/firmware/rs20-1.6.52'

[facts]
code = 'G0990'
name = 'XGIMI RS 20 X'
id = 'rs20x'
slug = 'rs20x'

[device]
product = 'Product_x'

[catalog]
restore_file = 'XGIMI_HORSEPOPULAR_XR0990A.bin'
# ... and restore_files and restore_stock, the way back to the original system

[release]
decision = 'OPEN'
install = [
    'G0990 v1.6.52 dry nobody has tried it yet',
]
```

```sh
openssl req -x509 -newkey rsa:4096 -sha256 -nodes -days 10000 -subj "/CN=G0990 test" \
    -keyout /dev/null -out devices/g0990/certs/ota.x509.pem
```

## 3. Make the tables and look at them

```sh
git add devices/g0990                                                    # the guards see only files that Git knows
./gradlew :image-plan:modelTables -PmodelTablesWrite=true
./gradlew :image-plan:reviewedReport
cp image-plan/build/reviewed/Reviewed.kt image-plan/src/main/kotlin/org/lumen/imageplan/Reviewed.kt
./gradlew :image-plan:layerReport
cp image-plan/build/layer/plans/*.tsv image-plan/layer/plans/
git status image-plan/layer/plans                                        # one new file, no changed one
diff image-plan/layer/plans/g0063.tsv image-plan/layer/plans/g0990.tsv   # only names and own files
./gradlew :image-plan:imageForms -PimageFormsWrite=true                  # the list in the workflow of the images
./gradlew guards check
```

`Reviewed.kt` and the plans are written by a task and copied by a person, so that nobody changes another model without seeing it. A changed plan of another model is a mistake in a family. `check` names everything that is missing or wrong with
its table and line, and [the list of messages](../image-plan/README.md#what-a-message-means) says what to do.

These tables are still written by hand, because they are evidence or a decision and follow from nothing:

| where | what |
|---|---|
| `vendors/<maker>/remotes/remotes.tsv` | the code in the row of each remote that comes with the projector or works with it |
| `devices/_menu/stock_*.tsv`, `devices/_image/cec_stock.tsv` | facts of the original menu and of its HDMI-CEC settings |
| `hal/stock_rows.tsv` and `hal/picture_modes.tsv` of the line, on the MT9681 | the light and the picture modes. Add the code only after you have read its own firmware: without a row it has no light level, no iris and no dynamic black |
| `image-plan/policy/device_files.tsv` | a row, if the model has a list of codec files of its own |
| `apps/store/core_permissions.tsv` | the model in the row `family` of the recipe that its Projector has |
| `tools/release/wave.tsv` | a row, once it is a part of the betas |
| `apps/core/lumen-menu/test/snapshots` | the menu as text: `./gradlew :lumen-menu:test` writes the new texts to `build/gradle/lumen-menu/recorded`. Read them and copy them over the old ones |

## 4. The first image

An image stands on an Android base that the project does not give out ([BASE.md](BASE.md)). **Without it you are done**: open the pull request, and we make the image and its row in `reviews.tsv`. If you have built a base of your own, add
`-Pbase=<directory>` to the first two commands and look at the result, but do not copy `reviews.tsv`: its rows are about our base.

```sh
./gradlew image -Pmodel=g0990
./gradlew reviewDraft -Pmodels=g0990,g0063
diff image-plan/build/review-draft/g0063/delta.tsv image-plan/build/review-draft/g0990/delta.tsv
cp image-plan/build/review-draft/reviews.tsv image-plan/reviews.tsv      # keep only the new line of your model
```

`delta.tsv` has every path that an image changes in the Android base. Two sisters of the RS 20 line differ in four: the Projector with its menu, the two `build.prop` and `otacerts.zip`. Copy the review only if yours differs in what you meant.

## Another stock version of a model

The version in `vendor_firmware` of the model or of its family, a line about it in `install` of every model that has it, then step 3 and step 4. If the interface to the hardware has changed with it, it needs its own table in `vendors/<maker>/hal-tables`.

## A sister of a model that stands alone

As an example a second JMGO, the KD21CN, an invented sister of the N5S Ultra Max (`devices/kd11cn`), which is the only model of its maker. What both share becomes a family first.

| step | files |
|---|---|
| **Reused as it is** | `vendors/jmgo/vendor.conf` and `live.conf` (which property has the model code, how Lumen OS Live gets in), the adapter `vendors/jmgo/hal/jmgo-hidl` with the bridge `modules/jmgo-shark`, the table of the calls `hal-tables/shark`, `keylayout_map.tsv`, the readers in `tools/`, the recipe `x50` without the flag `xgimi`, and all apps. Of the projector app that is [`apps/LumenProjector`](../apps/LumenProjector/README.md) with `core` and the parts that the adapter serves, and nothing of `vendors/xgimi` |
| **Moved into a family** | `vendors/jmgo/lines/n5s/n5s.toml` gets every key of `devices/kd11cn/model.toml` that is true for both: chip, interface, slots, apps, recipe, base, capabilities, the notes of the catalog. `app/`, `image/keylayout`, `image/idc`, `image/blobs.conf` and `image/verify.tsv` go to the folder of the family too, and `layer/parts/model_steps.tsv` and `layer/recipes/x50.tsv` name them there |
| **Left in `devices/kd11cn`** | `extends = 'vendors/jmgo/lines/n5s'`, `[facts]`, its stock version, `[release]`, its properties, its list of codec files, its certificates. Its plan may change in nothing but the moved paths, and its image in nothing at all |
| **Written for `devices/kd21cn`** | the same few files: `model.toml`, `image/kd21cn_prop.txt` (names and version), `image/kd21cn_model_prop.txt` (the options that its stock sets), `image/kd21cn_blobs_allow.txt` (names and SHA-256 of its codec and sound files), `certs/`. The row of the allow list in `model_steps.tsv` names the file of the model with `{codename}` |

```toml
extends = 'vendors/jmgo/lines/n5s'

[facts]
code = 'KD21CN'
name = 'JMGO KD21CN'
id = 'kd21cn'
slug = 'jmgo-kd21cn'

[device]
vendor_firmware = '1.2.0.1'

[release]
decision = 'LIVE_ONLY'
starts = [
    'KD21CN 1.2.0.1 owner 01.01.2027, the notes of the first start',
]
```

Two things have to be read on the unit before the first start, because no table can know them: whether the calls of `jmgo-shark` have the same ids there, and whether its composer needs `composer3_prefreeze_prop.txt` as well (`devices/kd11cn/README.md` tells how both were found).

## No model is like it

**A new family of a known maker:** a folder `vendors/<maker>/lines/<family>` with `<family>.toml`, its menu layer `<family>.menu.json` and its files in `image/`.

**A new maker:** `vendors/<maker>` with `vendor.conf` (name, the property with the model code, the interfaces to the hardware) and `live.conf` (how Lumen OS Live finds out what the projector is).

**A new interface to the hardware** is code: an adapter in `vendors/<maker>/hal/<interface>` that gives the menu and the services the same functions as the other ones, a table of the calls that it may make in `hal-tables`, and tests for both.
What the projector app of every maker has already, and which parts of it wait for an adapter, is in [apps/LumenProjector](../apps/LumenProjector/README.md). Everything below `vendors/xgimi` belongs to XGIMI alone.
Without it a projector can start Lumen OS and play, but its light, focus and keystone do not answer.

**A new file system, chip or way to install** is a new recipe in `image-plan/layer/recipes`, or a condition in an existing one ([FORMAT.md](../image-plan/layer/FORMAT.md)).

These four are not walked through here. Open an issue before you begin, with the output of `getprop`.

## What a recipe needs

What such a model says in its table `[image]` and has in `devices/<code>/image`. The family says the rest, and most words follow from `[facts]`. `matrixCheck` names a word that is the one of another model and a file that is not there. It cannot
say so about `PROPF`, `MODEL_PROPS`, `ALLOWF` and `budget`, which two models may share.

| recipe | family | keys of `[image]` | files |
|---|---|---|---|
| `x50` | `lines/titan` | none | `<code>_model_prop.txt`. The property edits are the one text of the line |
| `rs20` | `lines/rs20`, by the stock version | none | `<code>_model_prop.txt` |
| `rs30` | `lines/rs30` or one of its lines | `budget` if it is another one, `word.ALLOWF` if another model has the same list | `<code>_model_prop.txt`, and `<code>_blobs_allow.txt` if no other model has it |
| `rs30` without updates | `lines/mira` | the same. A model of another line takes the words about updates away as `devices/g0153` does | the same |
| `hb` without updates | `lines/hb` | `flags` `uuid` `word.MODEL_PROPS` `word.PROPF` `word.LPROPF` `word.build_id` `word.ota_channel` `word.tag`, as `devices/g0147` | the property files of `PROPF` and `LPROPF`, `lumen_model_props.tsv` with every file that it names, and `lumen_model_props.rc`, byte for byte what `LayerModelProps.rc` gives for that table |

Three families are not only data yet. The recipes `z9x` and `play6` have one model each, and their rows name the files of G0082 and of G0058. A second model of the recipe `hb` with updates needs code: the certificates and the address of the updates are those of G0130 there, and
`matrixCheck` refuses another channel.
