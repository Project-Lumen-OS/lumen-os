# What a projector is

Every projector has a folder here, with its model code in small letters as its name. Its file `model.toml` is the only description of the model: every table about models in the image build, in the installer, in the
apps and on the server is made of it. [docs/ADD_A_MODEL.md](../docs/ADD_A_MODEL.md) is the way to a new one.

| in the folder | what |
| --- | --- |
| `model.toml` | what the model is, see below |
| `menu.json` | its layer of the menu, see [the menu](#the-menu) |
| `image/` | the files that only its image has: the properties of its stock (`<code>_model_prop.txt`), the list of the codec files that its image may take from the projector, and what its recipe names |
| `certs/` | the public certificates of its keys: `platform`, `ota`, and `apex/` if its modules have keys of their own. There is no private key in this repository |
| `hal/` `signal.tsv` `source.tsv` `sensors.tsv` | tables of its app: picture modes, rows of the original menu, the signal panel, the inputs, the sensors. Most models take those of their family |
| `app/` | a recipe or an optional part of an app that only this model has |
| `stock.tsv` `stock/` | the evidence: facts of the original firmware, each with the file that it was read from. What one version alone says is in `stock/v1.2.28.tsv`. A fact with the name of a word about the hardware, such as `platform`, is held against that word. Never a file of the firmware itself |

A model with `image = 'none'` in `[device]` is in preparation: it is described, has no table `[release]` and gets no image, no start and no release. `./gradlew :image-plan:modelGaps` says what it still lacks.

A code that is sold with the image of another one has no folder: `models` of that model names it, as `g0130` does with G0148 and G0118. `_menu` and `_image` have what is the same for all, and `ALIASES.tsv` the names that folders had before.

## Families

`extends` at the top of `model.toml` names the next wider folder, `vendors/<maker>/<axis>/<family>` with a file `<family>.toml`, and that one can extend another one:

```
devices/g0111  ->  vendors/xgimi/lines/x50-ultra  ->  vendors/xgimi/lines/x50  ->  vendors/xgimi/platforms/mt9681  ->  vendors/xgimi
```

* For each key the word of the nearest folder counts. An empty text `''` takes away what a family says, and `without = 'catalog installer ota'` beside `extends` whole tables.
* A model says only what is different. `guards` names a line that repeats its family, and one that all models of a family have in common.
* The same goes for files. An app and a recipe take `{device}/signal.tsv` from the nearest folder that has one.

`{code}`, `{name}`, `{id}`, `{slug}` and any other key of `[facts]` stand for the text of the model, `{codename}` for the name of its folder. Another name in braces, like `{version}`, belongs to whoever reads the text.

## model.toml

| table | what it says |
| --- | --- |
| `[facts]` | who the model is: `code`, `name` (what users see), `id` (its name in downloads and updates, never changed once it was shipped), `slug` (the short name in tags and files) |
| `[device]` | the projector: chip, interface to the hardware, file system, slots, stock versions (`vendor_firmware`), the one list of its `apps`. [DeviceKey.kt](../tools/models/src/main/kotlin/org/lumen/models/DeviceKey.kt) has every key |
| `[capabilities]` | what a script of the image has to know and cannot see on the projector, see below |
| `[image]` | what its image is made of: `recipe`, `base`, `uffd`, `projector`, `flags`, `budget`, `cluster` and the words of the recipe, see [FORMAT.md](../image-plan/layer/FORMAT.md#modelstsv) |
| `[release]` | the decisions of the owner. No family can have it, because nothing follows from a sister |
| `[build]` | `tag`, what the names of its releases begin with |
| `[catalog]` `[installer]` `[ota]` | where its builds and updates are. They follow from `[facts]`. Of the model itself is only the way back to the original system: `restore_files`, `restore_stock` where a stock has no file of its own, and `restore_names` where the stick of a code wants another name. `layout` in `[installer]` is a word of the family: the rules for its partitions, in `Profile.java` of the installer and in `FwModel.java`. `super_room` there is the free space of super beside the stock, from an lpdump of a unit; `modelRules` holds `budget` in `[image]` against it, so an image that could no longer be installed from Lumen OS Live stops its own build. |
| `[cast]` `[wallcolor]` | screen mirroring and the wall colour |

**`[release]`**

| key | what it says |
| --- | --- |
| `decision` | `OPEN`, `LIVE_ONLY` (never installed), `OUTSIDE_WAVE` (in no beta), `NEVER_PUBLISHED` or `HOLD` (no image at all) |
| `install` | `CODE STOCK live`, `dry` or `refuse` for each code and stock version: may it be installed for good? `dry` is for a model that nobody has tried yet: only the check and a dry run. Behind the word stands the reason, and `refuse` needs one. A stock without a line stops the build, and a version that is not named is refused on the projector. It says nothing about Lumen OS Live: `refuse` forbids no start |
| `starts` | `CODE STOCK SOURCE` for each stock that Lumen OS Live may start: `catalog SERIAL, VERSION` or `owner DD.MM.YYYY, WHERE IT IS WRITTEN`. The lists of Lumen OS Live have these stocks and no others. Every stock that `install` opens needs a line here |
| `candidates` | `VERSION DECISION`, the version of a release that may be built, one line for the image of the model. Without it every image is 0.0.0 |

**`[capabilities]`** The image says each word as a property, `ro.lumen.cap.<name>`, and the script asks for it. So no script and no app has a list of models. A new capability is a line in `Capability.kt`, with the script that asks.

| key | words | who asks |
| --- | --- | --- |
| `hdmi_receiver` | `yes` `no` | `lumen_hdmirx.sh`: the kernel tells the format of the HDMI signal |
| `eye_card` | `lumen` `vendor` `none` | `nui_fifo.sh`: who covers the picture when somebody is in front of the lens. `lumen` needs the fact `eye_detector` in `stock.tsv` of a new model. With `none` the menu has no row `eye` |
| `edid_bridge` | `yes` `no` | `lumen_edid.sh`: an HDMI input can offer other sound formats than those of the stock |

## The menu

The menu of a model is made of layers, `devices/_menu/base.menu.json` first, then those of its families, then `menu.json`. Each one names the one below it with `include` and says only what is different.
What projectors of several makers have in common, such as `no_game_menu.menu.json`, lies in `devices/_menu` too.

| key | what it does |
| --- | --- |
| `features` | adds a row or replaces it in its place. `after` names the row that a new one stands behind |
| `off` | says why a row is not there, and takes it away if a layer below gives it |
| `hints` `keys` `game_menu` | merged key by key, `null` takes one away |
| `sections` | the order of the original menu for the pages keystone and picture. `stock` beside it names the tree of the original settings that it was read from: each model names its own |
| `model_rows` | only in the widest layer: the rows of General, Network, Input source, Bluetooth and For developers that not every model has. Any other row of these pages belongs to all |
| `note` | where the facts were found. It is for the reader and does not get into the app |

A list of one row can differ between models that have the same code table: the RS 20 with Dolby Vision have two picture modes more. Then the family has a second layer with the row (`rs20-dolby.menu.json`), `codes.from` makes a
layer of the code table on each of the two (its `menu` lines), and `menu.json` includes the one that fits.

A row that is a switch on most projectors can have strengths on one: with `options` (`off`, `low`, `medium`, `high`) and `ordered` in its `features` it is a choice there, as AI contrast on the JMGO N5S Ultra Max. Its adapter
speaks the words of the options.

Every model answers for every row that any menu has: it shows the row, or says in `off` why not. A reason stands once, in the widest layer where it is true, and counts until a nearer layer gives the row or a reason of its own. Rows that
share a reason stand in one line, with a space between them. `./gradlew :image-plan:modelRules` names the rows and models about which nothing is said.

The reason is a text if the projector has no such thing, or has it in another place. If it could have the row, the reason says what is missing:

```json
"off": {
  "boost": "feature.xml support_brightness_boost=0",
  "picture.3d picture.dble_off_3d": "no 3D in the stock settings (image_3d_info_state)",
  "power.on_ac": {"state": "adapter", "why": "needs a vendor call that nobody has seen on a unit"},
  "projection.mode": {"state": "unread", "why": "its vendor calls are in an app that no report has"}
}
```

`adapter` means that code or a look at a unit is missing, `unread` that nobody has read the files of the stock that would say it. A new model inherits reasons as well, so read them against
its stock. The rules help with that: where a node of the original settings is known to belong to a row (`stock-settings/nodes.tsv` of its maker) and the facts of the model have it, a plain text is refused.

## What each model has

```sh
./gradlew :image-plan:featureMatrix      # image-plan/build/reports/matrix/features.md and features.tsv
```

Every row of the menu, every part of the Projector, every app and capability by every model, with the reason where one lacks something and with the stock versions where only some have it. Nobody keeps this table, it is read
out of the files above.

## What is made of these files

The build of the images, the workflows, the signer's orders and the releases read these files themselves. For whoever cannot, such as the class of an app, a table is made of them:

```sh
./gradlew :image-plan:modelTables -PmodelTablesWrite=true
```

| table | for |
| --- | --- |
| the Projectors in `image-plan/apps/packages.tsv` | the build of the packages |
| `InstallModels.java` `FwCodes.java` | the installer and the updates: decisions, partitions |
| `keys.tsv` in `tools/sign` | the computer that signs: where the keys of a model lie and what gets one |
| `GmpfModels.java` | the apps for the stable AIDL interface of XGIMI: which hashes a firmware may answer with |
| `Models.java` `VcontrolModels.java` `cast/models.tsv` `dlp_parts.tsv` | statistics, the phone remote, screen mirroring, the page About |
| `lumen_model_props.rc` beside `lumen_model_props.tsv` | an image that serves several codes or stock versions: the properties that the stock sets for each |
| the rows `family` of `apps/store/core_permissions.tsv` and the lists of the models in `image-plan/policy/device_files.tsv` | the Store, which asks what the Core of an image may do, and the policy of the images. The other rows of both are written by hand |
| `models.tsv` in this folder | whoever meets a projector from outside of this repository: each model code with its name for users, its name in the statistics and the tags of its releases. The server of the statistics has a copy |

They are committed, so a change of a family is read there model by model, and in the plans of the images (`image-plan/layer/plans`), which have every file of an image. Nobody edits them, and `guards` refuses one that says something else. Two files are only made for an image, by `modelFiles`:
`capabilities_prop.txt` and `otacerts.zip`.
