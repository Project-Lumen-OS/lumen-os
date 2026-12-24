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

Then look for the most similar model in `image-plan/registry.toml` and in `vendors/<vendor>/lines`: the same chip, the same interface to the hardware, the same menu in the original settings. It is `like` below. If there is none, read [the last chapter](#no-model-is-like-it) first.

Never copy a file of the original firmware into the repository. Values, names and SHA-256 are fine.

## 2. The folder of the model

```sh
mkdir -p devices/g0990/image devices/g0990/certs
cp devices/g0063/model.toml devices/g0063/menu.json devices/g0990/
cp devices/g0063/image/g0063_model_prop.txt devices/g0990/image/g0990_model_prop.txt
```

| file | what has to be changed |
|---|---|
| `model.toml` | code, name, short name (`rs20plus` becomes `rs20x`) everywhere, `extends` for the family of the firmware. The tables `catalog`, `installer` and `ota` belong to a release |
| `menu.json` | `device`, `model`, and what the menu has more or less than its family |
| `image/g0990_model_prop.txt` | the properties that the original firmware sets for this model only |
| `certs/ota.x509.pem` | the public certificate of its updates. No two models may have the same one. Whoever publishes has the key and makes it. For a first image make one yourself, and keep no key: |

```sh
openssl req -x509 -newkey rsa:4096 -sha256 -nodes -days 10000 -subj "/CN=G0990 test" \
    -keyout /dev/null -out devices/g0990/certs/ota.x509.pem
```

Two places outside of the folder name each model too. Copy the row of the similar one in `devices/_control/vcontrol.tsv` (the phone remote of XGIMI), and add the code to `MODELS` in `apps/core/lumen-signal/image/lumen_hdmirx.sh` if the firmware tells the format of the HDMI signal. Then write the files that are made from the folders and tables:

```sh
git add devices/g0990
python3 -B tools/devices/cast_models.py write
python3 -B tools/stats/gen_models.py --write
python3 -B tools/control/gen_vcontrol.py --write
./gradlew guards
```

The guards look only at files that Git knows, so `git add` comes first.

## 3. The rows for the image

All in `image-plan`, columns are separated by tabs.

`registry.toml`, beside its sisters. `parent` has everything that it shares with them, `layer_rs20_1_6_52` here also the stock version:

```toml
[model_g0990]
parent = 'layer_rs20_1_6_52'
brand = 'xgimi'
members = 'g0990'
recipe = 'rs20'
revision = 'g0990'
beta = 'REVIEW_ONLY'
```

`revisions.tsv`, may it be installed for good? `DRY` is the word for a model that nobody has tried yet. The fifth column is the next free number:

```
g0990	g0990	1.6.52	DRY	351	0
g0990	g0990	ANY	REFUSE	352	0
```

`app-labels.tsv`: `g0990	v1.6.52	u:object_r:system_file:s0`, as its sisters have it.

`apps/packages.tsv`: `Projector-g0990	LumenProjector	g0990`. All other apps are those of its sisters. If one is not, `assembleApps` names it and the files that are different.

`layer/models.tsv`, first `like`, then only what is different:

```
g0990	like	g0063
g0990	word.MODEL	G0990
g0990	word.MPROPF	devices/g0990/image/g0990_model_prop.txt
g0990	word.NAME	XGIMI RS 20 X
g0990	word.OTADEV	rs20x
g0990	word.TAGP	rs20x
g0990	word.ota_channel	rs20x-test
```

Which words a model of another recipe needs is in [the table of the recipes](../image-plan/ADDING_A_MODEL.md#the-words-and-files-of-each-recipe).

## 4. Look at what the tables give

Two files are written by a task and copied by a person, so that nobody changes another model without seeing it:

```sh
./gradlew :image-plan:reviewedReport
cp image-plan/build/reviewed/Reviewed.kt image-plan/src/main/kotlin/org/lumen/imageplan/Reviewed.kt
./gradlew :image-plan:layerReport
cp image-plan/build/layer/plans/*.tsv image-plan/layer/plans/
git status image-plan/layer/plans                                        # one new file, no changed one
diff image-plan/layer/plans/g0063.tsv image-plan/layer/plans/g0990.tsv   # only names and own files
```

A changed plan of another model is a mistake in one of the rows. Now everything can be asked:

```sh
./gradlew check
```

It names every row that is missing or wrong with its table and line. [ADDING_A_MODEL.md](../image-plan/ADDING_A_MODEL.md#if-something-is-missing) explains the messages.

## 5. The first image

An image stands on an Android base that the project does not give out ([BASE.md](BASE.md)). **Without it you are done with step 4**: open the pull request, and we make the image and its row in `reviews.tsv`. If you have built a base of your own, add `-Pbase=<directory>` to the first two commands and look at the result, but do not copy `reviews.tsv`: its rows are about our base.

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

## 6. What the script tests ask for

`./gradlew hostSuites` ([TESTING.md](TESTING.md)) holds the data of a model against facts of its original firmware. It needs:

| where | what |
|---|---|
| `devices/g0990/stock.tsv` | the facts, each with the file of the firmware that it was read from |
| `vendors/xgimi/remotes/remotes.tsv` | the code in the row of each remote that comes with the projector or works with it |
| `devices/_menu/stock_anti_rbe.tsv` | does the original menu have a switch against the rainbow effect? |
| `devices/_image/cec_stock.tsv` | the digest of the HDMI-CEC settings, then `python3 -B tools/devices/cec_defaults.py write` |
| `apps/core/lumen-menu/test/snapshots` | the menu as text: `sh apps/core/lumen-menu/test/run.sh --update`. Read what it has written. The two new files need rows in `tools/arch/KNOWN_LAYERS.tsv`, because their names are those of a model |
| `vendors/xgimi/modules/lumen-fwcopy/src/org/lumen/fwcopy/FwModel.java` | only with updates: the partitions that the firmware writes itself |
| `tools/devices/test/check_release_x50_test.py`, `apps/core/lumen-updater/test` | they count the models. Raise the number |


## Another stock version of a model

The version in `stock` of the registry (or of the layer that it comes from), a row in `revisions.tsv` and one in `app-labels.tsv`, then steps 4 and 5. If the hardware interface has changed with it, the model needs its own table in `vendors/<vendor>/hal-tables`.

## No model is like it

**A new family of a known brand:** a folder in `vendors/<vendor>/lines/<family>` with `<family>.toml`, its menu layer `<family>.menu.json` and its files in `image/`. Models name it with `extends`. In `registry.toml` it is a `[layer_...]` with the keys that its models share.

**A new brand:** `vendors/<vendor>` with `vendor.conf` (name, the property with the model code, the interfaces to the hardware) and `live.conf` (how Lumen OS Live finds out what the projector is). [vendors/jmgo](../vendors/jmgo) is a small example with one model, `devices/kd11cn`.

**A new hardware interface** is code: an adapter in `vendors/<vendor>/hal/<interface>` that gives the menu and the services the same functions as the other ones, a table of the calls that it may make in `hal-tables`, and tests for both. Without it a projector can start Lumen OS and play, but its light, focus and keystone do not answer.

**A new file system, chip or way to install** is a new recipe in `image-plan/layer/recipes`, or a condition in an existing one ([FORMAT.md](../image-plan/layer/FORMAT.md)).

These four ways are not walked through here. Open an issue before you begin, with the output of `getprop`.
