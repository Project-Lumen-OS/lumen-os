# Add a projector

A new model is data as long as its parts are known here: the chip, the interface to its hardware, the file system. Then nobody writes code. [devices/README.md](../devices/README.md) has every file and key that this page names.

| your projector | what you write | where to begin |
|---|---|---|
| belongs to a family that is here: the same chip, the same interface, nearly the same menu | its data | [step 1](#1-ask-the-projector) to [step 4](#4-the-first-image) |
| is the second one of a maker that has one model here | a family, made of the first model, and its own data | step 1, then [a sister of a model that stands alone](#a-sister-of-a-model-that-stands-alone), then steps 3 and 4 |
| is not known in all parts yet: no dump, no keys, no answer to a question below | what has been read, and no image | step 1, then [a model in preparation](#a-model-in-preparation) |
| speaks to its hardware through an interface that nobody has written an adapter for, of a known maker or a new one | an adapter in Java and data | step 1, then [another vendor interface](#another-vendor-interface), then steps 3 and 4 |

What you may do with the image is another question. It is not signed and has the version 0.0.0 ([RELEASE.md](RELEASE.md)). Never copy a file of the original firmware into the repository. Values, names and SHA-256 are fine.

## 1. Ask the projector

`adb shell getprop` under the original firmware prints the properties, and nothing on the projector is changed. The last three rows are a file, the boot image and the vendor partition of the firmware:

| what | what for |
|---|---|
| `ro.boot.xgimi.modelname` (`ro.boot.jmgo.device` on a JMGO) | the model code. Its lower case form is the name of the folder |
| `ro.board.platform`, `ro.product.cpu.abi` | the chip, 64 or 32 bit |
| `ro.vendor.build.version.incremental` | the stock version |
| `ro.vendor.xgimi.product.name` | the product name. The installer refuses a projector that says another one |
| `ro.vndk.version` | `vendor_sdk` in `[device]`: the Android version of the vendor part, and so which libraries of the base the image keeps for its programs |
| `/proc/version` (`adb shell cat /proc/version`) | `kernel` in `[device]`: the name of the row with this line in `vendors/<maker>/image/kprofiles.tsv` |
| `CONFIG_USERFAULTFD` in its boot image (`tools/kt/kt kmod config BOOT_IMAGE`) | `uffd` in `[image]`, and with it the Android base ([BASE.md](BASE.md)) |
| the library of the interface `gmpf` in its vendor partition (`tools/kt/kt hal-codes hidl LIB rs20-v1.6.60 "where it is from"`, or `aidl LIB JAR ...`) | `hal_firmwares` in `[device]`: the numbers of its calls come into `vendors/xgimi/hal-tables`, and the tool says which interface is the nearest and what is different |

**A fact that nobody has read has a word of its own.** `uffd = 'unread'`, `kernel = 'none'` (then no module of Lumen is in the image), `hdmi_receiver = 'no'`, a row of the menu that is off with the state `unread`
([the menu](../devices/README.md#the-menu)). Never write the value of a sister because it is probably the same: two firmwares with one name for an interface can have other numbers for its calls, and a wrong number moves a motor or switches a laser.

Then find its nearest family in `vendors/<maker>/lines`: the same chip, the same interface, the same menu in the original settings. `./gradlew :image-plan:featureMatrix` shows what the models of a family have.

Write each answer into `devices/<code>/stock.tsv` as you get it, one line with tabs: `fact`, a name, the value, where it was read. A fact with the name of a word about the hardware (`platform`, `hardware`, `abi`, `vendor_sdk`, `kernel`, `image_fs`, `slots`,
`hal_transport`, `hal_family`, `uffd`) is held against that word, so `modelTables` finds one that the family has and the projector has not: `devices/<code>/stock.tsv: platform is mt5877, and [device] platform is mt5999 (<the file that says it>)`.
The SHA-256 of a file that the image takes from the stock is a fact `blob_<name>`, above all `blob_audio_policy` for `vendor/etc/audio_policy_configuration.xml`, which XGIMI changed in v1.6.52 of the RS 20. `modelRules` holds it against the list of the model (`word.ALLOWF`): `<list> does not know blob_audio_policy of the stock v1.6.52, <SHA-256>`. Without the fact the first to find out is an owner who cannot install Lumen OS for good.

## A model in preparation

A family gives a new model every word at once, also those that nobody has looked up on that projector. So a model can stand here before all is known, with `image = 'none'` in `[device]` and without a table `[release]`. It has a name in the statistics and nothing else: no image,
no start in Lumen OS Live, no release, and `image -Pmodel=<code>` refuses it. `model.toml`, `stock.tsv` and a `README.md` are enough. [devices/g0092](../devices/g0092/README.md) is one of them, and [devices/kd21cn](../devices/kd21cn/README.md) was one until its first beta.

```sh
./gradlew :image-plan:modelGaps                    # every model in preparation, or one with -Pmodel=<code>
```

It says which words of the family nobody has read on this projector and where to look, which files its nearest sister has of its own and this model has not (its keys, its properties, its list of codec files, its menu), and which Android base it needs. This was the answer for the KD21CN when its stock was read and it had no keys yet:

```
JMGO N5S Ultra (kd21cn), stock 1.1.31.16 1.1.31.18: in preparation, no image. Its nearest sister is kd11cn
Read on this projector:
  platform hardware abi vendor_sdk image_fs slots hal_transport hal_family kernel uffd
Not there yet:
  [release]: the decision about it, once [device] image = 'none' goes
  devices/kd21cn/certs/ota.x509.pem: the public half of a key that whoever signs makes (tools/sign/README.md, the keys of a new model)
  ...
```

Before somebody had read its kernel, there was a part more:

```
A word of the family that nobody has read on this projector:
  [device] kernel = 'none' (vendors/jmgo/lines/n5s/n5s.toml): /proc/version, beside image/kprofiles.tsv of the maker
```

When the list is short enough, `image = 'none'` goes, `[release]` comes, and steps 3 and 4 follow. Not on the list is what no file can know: whether the calls of the interface have the same numbers on this firmware. The README of the model says that.

## 2. Write its files

| file | what |
|---|---|
| `devices/<code>/model.toml` | `extends`, the four `[facts]`, and only what differs from the family |
| `devices/<code>/menu.json` | `include` of the family, the rows that it has more or less, and in `sections` the `stock` of the pages keystone and picture: the tree of its own settings, as in `devices/g0125/menu.json` |
| `devices/<code>/image/<code>_model_prop.txt` | the properties that the original firmware sets for this model only |
| `devices/<code>/certs/ota.x509.pem` and `ota_next.x509.pem` | the public certificates of its updates, the one in use and the spare one. No other model may have the same. Whoever publishes makes the keys ([tools/sign](../tools/sign/README.md#the-keys-of-a-new-model)). For a first image two without a key will do, see below |
| `devices/<code>/certs/platform.x509.pem` | the public certificate of its packages. Every recipe wants one but `z9x` |
| `devices/<code>/stock.tsv` | the facts of step 1, each with the property or the file of the firmware that it was read from |
| what its recipe names beside that | [the table below](#what-a-recipe-needs) |

The `model.toml` of a sister of the RS 20 Plus, and certificates for a first image:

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
restore_files = 'v1.6.52:<bytes>:<address of the official file>'   # the way back to the original system

[release]
decision = 'OPEN'
install = [
    'G0990 v1.6.52 dry nobody has tried it yet',
]
```

```sh
for name in platform ota ota_next; do
  openssl req -x509 -newkey rsa:4096 -sha256 -nodes -days 10000 -subj "/CN=G0990 $name test" \
      -keyout /dev/null -out "devices/g0990/certs/$name.x509.pem"
done
```

## 3. Make the tables and look at them

```sh
git add devices/g0990                                                    # the guards see only files that Git knows
./gradlew :image-plan:modelTables -PmodelTablesWrite=true
./gradlew :image-plan:layerReport
cp image-plan/build/layer/plans/*.tsv image-plan/layer/plans/
git status image-plan/layer/plans                                        # one new file, no changed one
diff image-plan/layer/plans/g0063.tsv image-plan/layer/plans/g0990.tsv   # only names and own files
./gradlew :image-plan:imageForms -PimageFormsWrite=true                  # the list in the workflow of the images
./gradlew :lumen-menu:test                                               # red: nobody has read the menu of the new model yet
cp -r build/gradle/lumen-menu/recorded/. apps/core/lumen-menu/test/snapshots/   # its menu as text, read it
./gradlew guards check
```

The plans and the texts of the menu are written by a task and copied by a person, so that nobody changes another model without seeing it. A changed plan of another model is a mistake in a family. `check` names everything that is missing or wrong with
its table and line, and [the list of messages](../image-plan/README.md#what-a-message-means) says what to do.

These tables are still written by hand, because they are evidence or a decision and follow from nothing:

| where | what |
|---|---|
| `vendors/<maker>/remotes/remotes.tsv` | the code in the row of each remote that comes with the projector or works with it, if the maker has this table |
| `vendors/<maker>/stock-settings/*.tsv` | facts of the original menu and of its HDMI-CEC settings, if the maker has this folder |
| `projection_screen.json` and `picture_image.json` in `apps/core/lumen-menu/test/stock` | the nodes of its tree of the original settings, if the tree that its `sections` name is not there yet |
| `vendors/<maker>/remotes/own_remotes.tsv` | the remote that it comes with, if its menu has the row `focus.guide`. Where units come with different ones there is no row, and the hint in its menu is `focus_guide_remote` |
| `hal/stock_rows.tsv` and `hal/picture_modes.tsv` of the line, on the MT9681 | the light and the picture modes. Add the code only after you have read its own firmware: without a row it has no light level, no iris and no dynamic black, and without its row `proven` no motor, no corner and no placement moves. What the table does not have is `off` in its menu |
| the line `SET_CUSTOMIZED_3D_LUT` in `vendors/xgimi/hal/mt9681-aidl/calls.tsv` | the path of the model's own colours, `/mnt/vendor/xgimiconfig/<CODE>/HDR/3dlut0.cube`, as the numbers that go to the vendor: its length, then two characters in each number, the first in the low half. Then `./gradlew generateHalCodes`. Without it the row `picture.style_filter` cannot be taken back |
| `image-plan/published/codes.tsv` | a row with the name of the line, only if a package of this line has another package name than that of the others |
| `tools/release/wave.tsv` | a row, once it is a part of the betas. Its family and its note in `changes/notes.toml` and its file in `changes` come with the row and not before it: without one the next wave puts them away as told |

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

A later build of a stock that is there already can be the same in all that Lumen OS uses: the hash of the interface, the kernel banner and modules, the properties of the model, the originals of the blobs list and the partitions. Compare them with two reports of Lumen OS Live, one of each version. Then nothing new is to be made, and the version goes beside the one it equals:

| where | what | who says that it is missing |
|---|---|---|
| `vendor_firmware` | the version | nobody: without it the version is unknown everywhere |
| `install` and `starts` in `[release]` | a line for each code | `modelTables` for `install`. Without a line in `starts` Lumen OS Live does not offer it |
| `<code>_model_props.tsv`, if the image has one | a row for each code with the same file | `modelRules` |
| `firmwares.tsv` in `vendors/<maker>/hal-tables`, and `hal_firmwares` in `[device]` | a line with the interface and what the service answers there, and its name in the word | `modelRules`, if `stock/v*.tsv` of the model has the hash. Else nobody, and the projector app sends nothing at all on it |
| `restore_files`, and `restore_stock` if a stock has no file of its own | the official file, never an older one | nobody: About shows only the name for the stick |
| the guide of the line in `docs/install` | the version | nobody |

## When a value is missing

A word that neither the model nor a family of it says is never guessed. These are the answers of the tasks of step 3 if a word or a file is not there:

| what is missing | who says it | the answer |
|---|---|---|
| `vendor_firmware`, `kernel`, or another word of `[device]` that every model has | `modelTables` | `neither this file nor a family of it has [device] vendor_firmware` |
| `[release]` | `modelTables` | `[release] has no decision` |
| a word of `[capabilities]` | `modelTables` | `neither this file nor a family of it has [capabilities] hdmi_receiver` |
| a line in `install` for a stock version | `modelTables` | `install: no line for CODE STOCK` |
| `uffd` in `[image]` | `matrixCheck` | `FACT <code>`, its file and `no uffd` |
| `projector` in `[image]` | every task that reads the models | `[image] projector names the build of LumenProjector, and it is there with the app alone` |
| the interface in `families` of `vendor.conf` | `modelTables` | `[device] hal_family is one of the families in vendors/<maker>/vendor.conf, not x` |
| a file that the recipe names, such as `<code>_model_prop.txt` | `matrixCheck` | `INPUT_UNKNOWN <code>`, the table, its line and the path |
| `certs/platform.x509.pem` | `matrixCheck`, `modelTables` | `FILE signing.tsv line N: devices/<code>/certs/platform.x509.pem`, `[image] word.PCERT has {platform_cert}, and <code> has no such word` |
| `certs/ota.x509.pem` or `certs/ota_next.x509.pem` of a model with updates | `modelFiles`, a part of `image` | `no certificate devices/<code>/certs/ota_next.x509.pem` |
| `menu.json`, or another table that the recipe of the projector app takes with `{device}/` | `assembleApps` | the recipe with its line, `no menu.json in devices/<code>` and the folders of the families where it was looked for too |
| `stock` beside an order in `sections` | `assembleApps` | `sections.keystone has an order of its own, and no "stock" that says where it was read` |
| a row in `stock_rows.tsv` for a row of the menu | `./gradlew :mt9681-aidl:check` | `the menu has <row>, which is not proven in its stock_rows.tsv` |
| the answer to a row of the menu that another model has, `features` or `off` | `modelRules` | `nothing is said about the row <row> on <code>` |
| the recipe of an app in `apps` | `assembleApps` | `LumenX of devices/<code> has no recipe` |
| the list of codec files in `word.ALLOWF`, for a recipe that has none of its own | `imagePolicyTest` | `device_files.tsv has no devices/<code>/image/<code>_blobs_allow.txt, which the image of <code> has` |
| the permissions of Core for a new vendor interface | `modelTables` | `core_permissions.tsv: no row family has a model with the vendor interface x` |
| the row in `codes.tsv` | `matrixCheck` | `CODE <code>`, `LumenX is the package A, and it went out as B` |
| a new text of the menu in `snapshots` | `./gradlew :lumen-menu:check` | the first line that differs |
| the certificates of a model of Lumen OS Live alone, `live.conf` or `trial.sh.in` of the maker | nobody in step 3 | the catalog of Lumen OS Live has no row that fits the projector, and the kit of a release stops |

[The list of messages](../image-plan/README.md#what-a-message-means) has the other ones. Two things are not an error, because only a person can know them: a stock version without a line
in `starts` gets no beta, and a model without a review gets no release.

## A sister of a model that stands alone

The second model of a maker needs a family first: what both share moves out of the folder of the first one. The JMGO projectors are the example in the tree. The N5S Ultra Max (`devices/kd11cn`) stood alone until the KD21CN came, and now both extend `vendors/jmgo/lines/n5s`.

| step | what was done for the JMGO |
|---|---|
| **1. Find out what both share** | The properties of both stocks side by side, their services, the files `*.kl` of their remotes. A maker often builds one system app for several codes and says so in its name: `hippo_KD11CN_KD21CN_K983CN`. Such an app can have a folder of values for each code, so the dump of one model answers questions about its sister ([what was read](../devices/kd21cn/README.md#what-was-read-and-where)) |
| **2. Make the family** | `vendors/jmgo/lines/n5s/n5s.toml` has the tables `[device]`, `[image]`, `[capabilities]`, `[cast]`, `[build]` and `[catalog]` of the first model without `vendor_firmware`. Where a text has the name of the model it gets a word in braces: `'{keys}/{codename}'`, `'{id}-{v}-pub'`, `'devices/{codename}/image/{codename}_model_prop.txt'`. `projector = 'kd11cn'` stays: it is the name of a build of the app, and all models of the line have the same one |
| **3. Move the files** | with `git mv`: `app`, `overlays`, `keylayout`, `idc`, `blobs.conf`, `verify.tsv`, the tables of the picture modes and the thermistors, `menu.json` as `n5s.menu.json`, and the property edits, in which `@NAME@`, `@MODEL@`, `@CODENAME@` and `@PREFIX@` stand for the model |
| **4. Name the new places** | the part `image-plan/layer/parts/jmgo_n5s.tsv`, the last row of `image-plan/layer/recipes/x50.tsv`, the line `patch` in `LumenProjector.layers`, the rows of `image-plan/published/codes.tsv`, which get the name of the line, the paths in the tests of the adapter. `guardTexts` names the documents that still have the old place |
| **5. Leave in the first model** | `extends`, `[facts]`, `vendor_firmware`, `[release]`, its own words for the catalog, its properties, its light levels, its certificates, and a `menu.json` with `include`. Now do step 3 of this page, before there is a second model: the plan of the first one may differ only in the moved paths and in the rows that put the four words in. This is a pull request of its own |
| **6. Write the second model** | the files of [step 2](#2-write-its-files), or only those of [a model in preparation](#a-model-in-preparation) |

**Who guards over its heat** is a question to every new model too, before its first start ([the families of today](STATE.md#who-guards-over-the-heat)):

| question | how it is read | the answer |
|---|---|---|
| Does the guard run under Lumen? | which process of the stock reads the sensors and steps the fans: a service of the vendor partition runs, an app of the system partition does not | a service: nothing to do for the guard. An app: a guard of Lumen with its numbers comes first (`heat_guard.tsv`), and until then no light above the one of the start |
| How does it say that the projector has to turn off? | the callback of the service, and who listens to it in the stock (`WarnTipUIV2` in the SystemUI of XGIMI) | on an interface of XGIMI the words are those of `vendors/xgimi/heat_events.tsv`: look for them in its `libxgimi.so` and in its SystemUI. Other words or other seconds are other rows, with the place where they were read |
| Has it the callback? | `setTemperatureListener` or `setTemperatureCallback` in `hal-tables`, a column for each firmware | without it nothing turns a hot projector off but the vendor itself. Diagnostics and `heat.txt` of a report say so |

On the projector, without heating it: **For developers, Diagnostics** has the line `Heat callback: registered`. `adb shell am broadcast -a org.lumen.projector.action.TEST_HEAT_EVENT -p org.lumen.projector --ei type 4 --es text HightPowernDown` plays the event: the warning counts 15 seconds,
and **the projector turns off**.

Nothing of `vendors/jmgo` beside the line has changed for it: `vendor.conf`, `live.conf`, `trial.sh.in`, the adapter `jmgo-hidl` with its two bridges, the tables of their calls, the recipe `x50` with its rows for `jmgo`, the base and all apps. The tests of the adapter take every model
that has it (`Model.on` in the test support of `lumen-menu`).

What the stock of a second JMGO has to answer before its first start, because no table can know it:

| question | how it is read | where the answer goes | KD21CN |
|---|---|---|---|
| Have the calls of `jmgo-shark` the same numbers there? | the proxy library of the HAL and the class with the ids, as the heads of `transactions.tsv` and `functions.tsv` in `vendors/jmgo/hal-tables/shark` say for the KD11CN | the same: nothing to do. Others: a second table beside `shark`, and the bridge gets its numbers from the table of the model | the same: the proxy library is the same file, and hippo sends the same numbers |
| Has the TV service of the chip the same calls and settings? | the client library of the service in the vendor and `libtv_setting_api_impl.so` of hippo, as the heads of `transactions.tsv` and `keys.tsv` in `vendors/jmgo/hal-tables/tvapi` say for the KD11CN | the same: `jmgo-tv` stays as it is. Another: no picture rows before the tables have a second set | the same: the client library is the same file, and the library of hippo, played beside the other one, sends the same |
| Is the boot loader unlocked, and does its first stage start a system from memory? | `devices/kd11cn/README.md`, "Stock facts" | `[release]`: a model that cannot start one stays without `starts` | the unit that was read is locked |
| Which size does its composer work with, and does it know the calls of Android 14? | the same file, "Display" | `word.VPROPF` in `[image]`, the row `vendor_display_size.rc` in `jmgo_n5s.tsv` | the same mode, size and library |
| Which currents has each level of its light? | `DISPLAY_BRIGHTNESS_INTERPOLATOR` of its own folder in the assets of hippo, and whether a log of the unit has another `display.brightness_value` at level 1 | `hal/light.tsv`. Without the file the light has no row | read: other ones than on the KD11CN |
| Which rows has its menu? | `jmgo.option.*`, `jmgo.mode.*` and `jmgo.range.*` in its properties | its `menu.json`, and `image/<code>_model_prop.txt` | the rows of the family, three reasons of its own |
| Which remotes does it have? | the files `Vendor_<vendor>_Product_<product>.kl` in `usr/keylayout` of its vendor partition. `tools/kt/kt key-layouts VENDOR LABELS OUT vendors/jmgo/keylayout_map.tsv` makes ours of them | its own `image/keylayout`, if they are not those of the family | 20, all of them those of the family |
| Which kernel does it have? | `/proc/version` and the boot image | `kernel` and `uffd`, `none` and `unread` until then | read: no module of Lumen, `uffd` is `yes` |

### What it costs

The KD21CN was first only a description. Then it was complete up to its keys, and with them and the decision it got its first beta. In between, a complete one with made-up values was made and thrown away, to see what else is asked: its plan, its packages and its menu came out, and `guards` and the checks about the models found nothing.

| | only described | complete, up to the base |
|---|---|---|
| files written by hand | 4 | 11, three of them the evidence and three certificates |
| lines in them | 96, half of them the page about the projector | about 420, with the 148 properties of the stock, 59 lines of evidence and 87 lines of certificates |
| tables with a row by hand | none | none for a JMGO. The other rows of [step 3](#3-make-the-tables-and-look-at-them) are about parts that it has not |
| lines of code | none | none |
| written by the tasks, for a person to read | 2 files | 9 files: four tables, its plan, the list of the images, three texts of the menu |
| places to know | the folder `devices/<code>` | that folder and the commands of step 3 |

The family itself was the larger work, once: 33 files moved, two were written, and about 15 that name them or ask for the first model by its name were changed by hand.

## Another vendor interface

For a projector whose hardware nobody here can speak to yet, of a new maker or a known one. The JMGO KD11CN is the smallest example in the tree: its adapter has about 750 lines, more than half of them the menu, and gives an image that starts, plays, takes the keys of its remote, switches its light at sleep, and has the menu of Lumen with the rows whose calls are known. Open an issue before you begin, with the output of `getprop`.

| part of the tree | reused as it is | written once for the interface or its maker | written for each model |
|---|---|---|---|
| **Apps** | all of `apps/`: Home, Setup, Store, Files, the modules in `apps/core`, `core` and `parts` of the projector app | the adapter `vendors/<maker>/hal/<interface>`, the bridge to the service of the vendor, the recipe `LumenProjector.layers` | `menu.json` and the tables that the recipe takes with `{device}/` |
| **Image** | `image-plan`, `platform/`, the parts of the recipes for every image and for the base | the key layouts of the remotes, `verify.tsv`, the settings of the blobs reader, a recipe, or rows with the name of the maker as their condition | the two property files, the list of the codec files |
| **Android base** | `lineage/`, one of the three bases | nothing | the words `base` and `uffd` |
| **Lumen OS Live** | the app and its catalog | `vendor.conf`, `live.conf`, `trial.sh.in` | `[catalog]`, `[release]` |
| **Kernel** | the hub in `platform/kernel` | `vendors/<maker>/image/kprofiles.tsv`, and only if a module of Lumen shall load | `kernel` in `[device]` |
| **Tools, tests, releases** | all | nothing | nothing |

Nothing below `vendors/xgimi` is needed, and nothing there may be taken into the app of another maker: if two makers need a class, it moves to `apps/LumenProjector/parts` or `apps/core`.

**1. Say who the maker is.** `vendors/<maker>/vendor.conf` has `name`, `model_prop` (the property with the model code) and `families` (the names of its interfaces). `live.conf` says to the app Lumen OS Live how it finds out the
model and the stock version and how it gets root, and `trial.sh.in` is the start from a computer. Both formats are explained at the head of the files of XGIMI. Without the first one `modelTables` says `[device] vendor is <maker>, and there is no vendors/<maker>/vendor.conf with its families`,
without `trial.sh.in` the kit of a release stops with `the start of a trial on the stock system of this vendor`.

**2. Write down the calls.** `vendors/<maker>/hal-tables/<table>` has one row for each call that Lumen may send: its number, its arguments, and the class of the stock that sends it. Name the firmware that you have read. A number belongs to this firmware alone until somebody has compared it
with the next one. Rows for a call that you only guess are worse than none.

**3. Write the bridge.** A module `vendors/<maker>/modules/<bridge>` with `module.conf`: the calls as a closed list (`SharkCall`), the transport with the one place that sends (`SharkHidl`), and the sequences of the stock over an interface that a test can play (`DlpPower`). Its folder `test` with
`build.gradle.kts` makes it a project, so `./gradlew :<bridge>:check` runs its tests, and one of them holds the list of calls to the table of step 2. `hal_tables` and `hal_firmwares` in `[device]` name what is known of the vendor, and `appRules` compares the list `calls.tsv` beside the bridge with it. It knows the two ways
of XGIMI, HIDL and AIDL. With `none` nobody asks but your own test.

**4. Write the adapter.** `vendors/<maker>/hal/<interface>/src/org/lumen/projector` has four classes that every adapter needs, and `vendors/jmgo/hal/jmgo-hidl` shows how little each of them can be:

| class | what it answers |
|---|---|
| `Family` | what core and the parts ask their projector. A question that it does not answer stops the compiler in `./gradlew app`, with the name of the method |
| `ProjectorModules` | what starts with the process and in which order, what happens when the screen goes off and on. Each part starts as a message of its own and must not wait: a question that takes long goes to a thread of the part. Until the last one runs a key waits (`PartsStart`) |
| `KeyActions` | what the keys of the remote do |
| `MenuParts` | the rows of the menu, how each is read and written. A row that it does not know is not shown |

Then add one part after the other: `feature focus` in the recipe, the interface that the part asks for in the adapter, the rows in the menu, a test that plays the vendor. [apps/LumenProjector](../apps/LumenProjector/README.md) has the list of the parts with the interface of each. `isolation` refuses a menu with a row
whose part is not in the app, and a part whose rows no menu shows.

**What the second maker needed.** This is what the KD11CN took to get its menu, in the order in which it paid off:

1. **A menu first, and a reason for every row.** Of the 45 rows that the KD11CN shows only five ask its hardware. Language, storage, screensaver, parental controls, the remote and the sleep timer work by themselves. `include` of `devices/_menu/base.menu.json`, and `off` with the class or the property of the stock for everything else.
   The list of options that the stock itself reads (`jmgo.option.*` in `image/kd11cn_model_prop.txt`) says quickly what the model has. A row is `adapter` when the projector could do it, and only a text when its stock has no such thing. `featureMatrix` then has no `unread` left.
2. **A mode of the class decides about a number.** The class of the stock with the ids had two numbers for most calls, one for DLP and one for LCoS, chosen at the start. Reading only the first branch gave a wrong actuator number for three weeks. Look for the switch, and for the line in a log of the unit that says which way it went.
3. **The layout of a call comes from the proxy library**, not from the Java class: `llvm-objdump -d` of `<interface>.so` shows the order of `writeUint32`, `writeBuffer` and the transaction code.
4. **A limit that Lumen cannot keep is a limit of its own.** The stock lowers the light by the temperature of the lasers and drives the fan. None of that runs under Lumen, so the light level goes only below the light that the projector had at the start (`DlpBrightness`). A row without such a bound stays off: no focus, no zoom, no iris.
5. **Numbers are translated in the adapter.** The projection modes 1 and 2 of this vendor are those of XGIMI the other way round. The shared rule (`Placement`) keeps its own, and `JmgoFeatures` has a table of four.
6. **Nobody outside of the menu has a list of its rows.** With the part `menu-requests` the round button of Lumen Home opens the quick menu, and a place that this menu does not have opens the card. What a button of the remote can do beside opening an app says in `vendors/<maker>/remotes/key_actions.tsv` which row it needs.
7. **The power key of a remote and the one on the projector are two keys.** Give the first the label `STB_POWER WAKE` for Lumen's power menu, and leave the second `POWER`, so that the projector can be switched off without the app.

**5. Give the build of the app its name.** `projector` in `[image]` says which build of the projector app a model has. All models with one word have the same classes and differ only in their tables. A new word needs no line anywhere else. `hal_transport` in `[device]` is `hidl` or `aidl`, and a third way is a word of `Transport` in `Model.kt` of `tools/models`. With the word of a build for another interface `modelTables` says `[image] projector is <word>, the build of <model> for <adapter>, and this model has <adapter>`. The recipe is `app/LumenProjector.layers` in the folder of the model or of its family.

**6. Give models with one interface their optional parts.** Not before the second model has less or more than the first. There are two ways, and the first is the better one:

- A part that more than one adapter serves is a folder in `apps/LumenProjector/parts`, and `feature <part>` in a recipe takes it.
- A part of one adapter stays in the folder of that adapter, for example `vendors/xgimi/hal/mt9681-aidl/src/org/lumen/projector/parts/zoom`. `vendors/xgimi/hal/mt9681-aidl.features` says which files belong to which part, and which row of the menu it is for. Each family there has a file `app/LumenProjector.parts` with its line `feature`, and beside it in `app/parts` a class `Parts` with the same parts for
  the code. `PartsTest` in `./gradlew :LumenProjector:check` compares the two. A family with another list needs a word of its own for `projector`.

**7. Choose the recipe.** Take the one of the nearest chip: `x50` and `rs30` are for 64 and 32 bit on the MT9681. A row for one maker has the name of the maker as its condition, `xgimi` or `jmgo` in `x50`, and that is the word `vendor` of the model: nobody writes it down again. So the rows of a third maker
begin with its name. A new file system or another way to install is a recipe of its own, or a condition in an existing one ([FORMAT.md](../image-plan/layer/FORMAT.md)).

**8. Describe the model** with steps 1 to 4 of this page. Begin with `decision = 'LIVE_ONLY'`, `install_flow = 'live'`, `ota_engine = 'none'`, `kernel = 'none'`, `hdmi_receiver = 'no'`, `eye_card = 'none'` and `edid_bridge = 'no'`, and change a word when somebody has seen the thing on a unit.
Without an adapter a projector can start Lumen OS and play, but its light, focus and keystone do not answer. If its stock protects eyes with its own app, say in `note.en` and `note.ru` of `[catalog]` that Lumen OS Live has no such protection there.

**A new family of a known maker with a known interface** needs none of this: a folder `vendors/<maker>/lines/<family>` with `<family>.toml`, its menu layer `<family>.menu.json` and its files in `image/`.

## What a recipe needs

What such a model says in its table `[image]` and has in `devices/<code>/image`. The family says the rest, and most words follow from `[facts]`. `matrixCheck` names a word that is the one of another model and a file that is not there. It cannot
say so about `PROPF`, `MODEL_PROPS`, `ALLOWF` and `budget`, which two models may share.

| recipe | family | keys of `[image]` | files |
|---|---|---|---|
| `x50` | `lines/titan` | none | `<code>_model_prop.txt`. The property edits are the one text of the line |
| `x50`, its rows for `jmgo` | `vendors/jmgo/lines/n5s` | `word.ALLOWF` if its stock has other codec files | `<code>_model_prop.txt`, and `<code>_blobs_allow.txt` with that word. The property edits and the list are those of the line |
| `rs20` | `lines/rs20`, by the stock version | none. The file of a stock version has `word.ALLOWF` if its codec and sound files are others | `<code>_model_prop.txt` |
| `rs30` | `lines/rs30` or one of its lines | `budget` if it is another one, `word.ALLOWF` if another model has the same list | `<code>_model_prop.txt`, and `<code>_blobs_allow.txt` if no other model has it |
| `rs30` without updates | `lines/mira` | the same. A model of another line takes the words about updates away as `devices/g0153` does | the same |
| `hb` without updates | `lines/hb` | `uuid` `word.MODEL_PROPS` `word.PROPF` `word.LPROPF` `word.build_id` `word.ota_channel` `word.tag`, as `devices/g0147` | the property files of `PROPF` and `LPROPF`, `lumen_model_props.tsv` with every file that it names, and `lumen_model_props.rc`, which `modelTables` writes |

Three families are not only data yet. The recipes `z9x` and `play6` have one model each, and their rows name the files of G0082 and of G0058. A second model of the recipe `hb` with updates needs code: the certificates and the address of the updates are those of G0130 there, and
`matrixCheck` refuses another channel.
