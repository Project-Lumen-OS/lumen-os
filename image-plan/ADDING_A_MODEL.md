# Adding a model: the tables

[docs/ADD_A_MODEL.md](../docs/ADD_A_MODEL.md) walks through it with an example. This page has every table, word and message.

For a projector whose capabilities exist already: its platform, HAL, file system, slots, installer and recipe are those of a model that is
here. A new capability is new code and comes first, in a change of its own. Nothing here allows an installation, a signature or a release.

All paths are below `image-plan/`. `NEW` is the identifier of the new model, `LIKE` the model that it resembles most.

Three families are no declaration only today. The first is a second model of the HB recipe with updates: the device that asks for updates, its certificates and its address
stand in the code and in the files of G0130, and `matrixCheck` refuses another channel. Without updates (`word.ota_channel` is `none`, as for G0147) such a model takes the way below.
The other two are the recipes `z9x` and `play6`, which have one model each: their rows name the files of G0082 and of G0058. So do the rows of `x50` without the flag `xgimi` with those of KD11CN.

## What only a person knows

| file | what to add |
| --- | --- |
| `devices/NEW/model.toml` | what the model is, with `extends` for its family, and the decisions of the owner in `[release]`. [docs/ADD_A_MODEL.md](../docs/ADD_A_MODEL.md#modeltoml) has every table and key of it |
| `devices/NEW/image/` | the files that only this model has, see the next table |

`./gradlew :image-plan:modelTables -PmodelTablesWrite=true` makes the rest of it: `registry.toml`, `revisions.tsv`, `ci/live-starts.tsv`, `layer/models.tsv` and the row `Projector-NEW` in `apps/packages.tsv`. These tables are committed, so that a person reads there what a change of a family does to each of its models. `guards` and `check` compare them.

The apps of the model come from the recipes, see [README-apps.md](README-apps.md). The Projector reads `devices/NEW/menu.json`.
Any other app needs a row in `apps/packages.tsv` only if the model has another build of it than all models before. `assembleApps` says so, with the files that differ. A new base needs a row in `layer/bases.tsv`, its records in `bases/`, and its files in `inputs.lock` with `-` as address and in the release `build-inputs-1` of the private repository, where the runners take them from.
With the tables done the image can be made. For a release it needs [a review](#the-review-of-a-pair) too.

### The words and files of each recipe

What such a model says in its table `[image]` and has in its directory. The family says the rest, and most words of the model follow from its name, its code, its `installer_id` and its `slug`. `matrixCheck` names a word that is
the one of another model, and a file that is not there. It cannot say so about `PROPF`, `MODEL_PROPS`, `ALLOWF` and `budget`, which two models may share.

| recipe | family | keys of `[image]` | files in `devices/NEW/image` |
| --- | --- | --- | --- |
| `x50` | `lines/titan` | none | the two property files `NEW_prop_pub.txt` and `NEW_model_prop.txt` |
| `rs20` | `lines/rs20`, by the stock version | none | `NEW_model_prop.txt` |
| `rs30` | `lines/rs30` or one of its lines | `budget` if it is another one, `word.ALLOWF` if another model has the same list. `product` in `[device]` | `NEW_model_prop.txt`, and `NEW_blobs_allow.txt` if no other model has it |
| `rs30` without updates | `lines/mira` | the same. A model of another line takes the words about updates away as `devices/g0153` does | the same |
| `hb` without updates | `lines/hb` | `flags` `uuid` `word.ADD_CODE` `word.MODEL_PROPS` `word.PROPF` `word.LPROPF` `word.build_id` `word.ota_channel` `word.tag`, as `devices/g0147` | the property files of `PROPF` and `LPROPF`, `lumen_model_props.tsv`, every property file that this table names (`MODEL_PROPS` has the same ones), `lumen_model_props.rc` |

* `otacerts.zip`, the certificates for the updates of a model, is made by the task `otaCerts`.
* `lumen_model_props.rc` has to be byte for byte what `LayerModelProps.rc` gives for the table: a fixed head, the notes of the table and one block for each of its rows.
  No task writes it. Begin with the one of G0147. The row `check model-props` of the recipe refuses any other one.
* Three scripts that several recipes share know a projector by its code, and on another one they refuse the work: `lumen_hdmirx.sh` (what the panel says about the HDMI signal), `nui_fifo.sh` (the card
  of the eye protection) and `lumen_edid.sh` (the sound formats that an HDMI input offers). Whether a model belongs into such a list is said by its `[capabilities]`, and `modelTables` names every code that is
  missing in a list or stands there by mistake. The HB recipe puts `ADD_CODE` into the first two itself. For any other recipe the code has to be in the script.

## What repeats it, and has to be there too

The list of the button in `.github/workflows/image.yml`, because GitHub takes the words of a list only as text. `./gradlew :image-plan:imageForms -PimageFormsWrite=true` writes it, and `imageRunTest` refuses another one. The forms of a repository with runners get theirs in the same way, see [docs/CI.md](../docs/CI.md). Until then the model is typed into the field `models`.

## The reviewed digests

They are the second edit on purpose. A task writes them, a person looks at what is different and copies the file.

```sh
./gradlew :image-plan:reviewedReport   # build/reviewed/Reviewed.kt -> src/main/kotlin/org/lumen/imageplan/Reviewed.kt
./gradlew :image-plan:layerReport      # build/layer/plans/NEW.tsv  -> layer/plans/NEW.tsv
./gradlew :image-plan:check
```

`reviewedReport` comes first, because nothing else reads tables that are not reviewed. It comes after `modelTables`. It prints each digest that is different and how many
models, layouts and packages there are now. A digest of a table that you did not mean to change says that a row of another model was changed. `layerReport` leaves the whole plan of each model in `build/layer/plans/`. The one of the new model is new, and no other one may differ from the file in `layer/plans/`.
Compare it with the plan of the model that it is like: `diff layer/plans/LIKE.tsv layer/plans/NEW.tsv` shows everything that the new model changes. The questions of its recipe
(`layer/questions.tsv`) and what is left for it (`layer/left.tsv`) come along. Only a flag that no other model of the recipe has can need rows of its own there.

## The review of a pair

The rows of `reviews.tsv` are about the recorded bases, which only the project has. Everybody else leaves this part to us.

```sh
./gradlew matrixStage -Pmodels=NEW,LIKE
./gradlew reviewDraft -Pmodels=NEW,LIKE
diff image-plan/build/review-draft/LIKE-STOCK/delta.tsv image-plan/build/review-draft/NEW-STOCK/delta.tsv
```

`matrixStage` works out the finished tree of both and names everything that is wrong. `delta.tsv` has every path that differs from the base, as it was and as it will be.
A model of the RS 20 recipe that differs from the other one only in its words and its own files differs there in four rows: its package of the Projector, `build.prop`, `product/etc/build.prop` and `etc/security/otacerts.zip`.
One of the HB recipe differs in two: `etc/init/lumen_model_props.rc` and `product/etc/build.prop`. With the flag `addcodes` the two scripts that get its code differ too, `etc/xgimi/lumen_nui_fifo.sh` and `etc/lumen/lumen_hdmirx.sh`.
The person decides whether that is what the new model should change, and nothing else. Only then `build/review-draft/reviews.tsv` is copied over [reviews.tsv](reviews.tsv). See [how a review works](README.md#how-a-review-works).

## Another version of an app

Change the app and its version where they are: in its manifest, in the `version` line of its recipe or in `BUILD_VERSION` beside it. No table has a digest of a source or of a package. `matrixCheck` says whether the version is lower than the one that went out.

`published/codes.tsv` stays as it is until a release has the new version. If Lumen Store delivers the package, its row gets the version, a name such as `lumen-store-100` with the serial of the
catalog, and the word `store`, and the same commit raises the version in the sources: Android goes on running the copy of the Store until an image brings a higher one.

## If something is missing

| message | what it means |
| --- | --- |
| `missing or unreviewed snapshot: registry.toml`, `PIN` in `matrixCheck` | the tables are not those in `Reviewed.kt`. Run `reviewedReport` |
| `controlled inventory differs from reference, now ...` in `verifyTreeControls` | the one digest that `reviewedReport` does not write. Put the one that it says to `tree-controls` in `Reviewed.kt` |
| `NO_ROW` in `matrixCheck` | the table that it names has no row for this pair. |
| `registry.toml line N has ..., and the models say ...` in `modelTables` | somebody has changed a `model.toml` or a family and not the tables. Run it with `-PmodelTablesWrite=true` and read what has changed |
| `[release] install: no line for CODE STOCK` | nobody has decided whether this stock may be installed for good. The line can say `refuse` |
| `SCRIPT does not name CODE, and [capabilities] ...` | the model can do what this script does, and the script refuses it. Add the code to its list, or correct the word in the family |
| `[image] has an unknown key ...`, `[capabilities] ..., which no program asks for` | a key is written wrong, or its reader is gone |
| `live-starts.tsv has no record that this stock was ever started on a projector ...` in the plan of a beta | the stock has no row there. See above what its source is |
| `live-starts.tsv line N: ...` | this row is about a pair that is not declared, about one that the owner holds or never publishes, or about a projector with a single slot, or it is there twice, or its source has neither of the two forms, a day that is none or a version that is none |
| `CODE` in `matrixCheck` | a package would go out with a lower version code or another name than in the release that `published/codes.tsv` names. Raise its version. See `PublishedCodes.kt` |
| `no word about the version that LumenX went out with` | a new app needs a row in `published/codes.tsv`, with `-` from the code on. A new model or line needs none |
| `NO_TABLES NEW` in `matrixCheck` | the model has no rows in `layer/models.tsv`. Run `modelTables` |
| `ABI` or `KERNEL` in `matrixCheck` | the model stands on a base that does not fit its vendor or its kernel. Give it another `base` in the table `[image]` of its `model.toml` or its family, see [layer/FORMAT.md](layer/FORMAT.md#modelstsv) |
| `FILE signing.tsv line N: devices/NEW/certs/platform.x509.pem` in `matrixCheck` | the public certificate of the model is not there, or its recipe has no key of its own. `tools/devices/gen_device_keys.sh` makes the key once, on the computer that has the others. A new recipe needs its rows in `layer/signing.tsv` |
| `UNUSED ... which no model needs` in `matrixCheck` | the code has an editor, a word or an operation that no table uses any more. Take it out of the code too |
| `DUPLICATE models.tsv NEW word.NAME is that of g0125 too` | two models have the same name, certificate, update channel, property file or image name |
| `not as in the public image` in `planCases`, `are not the flags of its public image` in `matrixCheck` | `flags` in `[image]` or the switches of the apps are those of no model with the same recipe |
| `REVIEWED plans/NEW.tsv ...` | the tables give another plan than the reviewed one, or nobody has reviewed one. The message has the first line that differs as both have it. Run `layerReport`, look at the difference and copy the file |
| `POLICY ...` in `matrixStage`, or a list that `imagePolicyTest` misses | the tree has something that no image may have, and the line says what and where, see [policy/](policy/README.md). A list of the files that the image takes from its projector needs a row in `policy/device_files.tsv` |
| `questions.tsv line N: the recipe ... has to ask ...`, `asks ..., and questions.tsv does not know it ...` | a recipe has lost a question or has a new one, see [layer/FORMAT.md](layer/FORMAT.md#questionstsv) |
| `LAYER_RULE` | the directory of a package has another mode, owner or label in the base than every package has it |
| `ROW` in `matrixCheck` | the row in this line of `revisions.tsv` or `app-operations.tsv` cannot be read, is there twice or does not fit the others. Only the pairs that take it are left out. A build says the same as `revisions.tsv line N: ...` |
| `there is no package of LumenX for NEW` | the packages were made before the model was there, or only some of them. Run `./gradlew apps` |
| `X is not the package of apps.tsv`, `X.apk is missing, and apps.tsv has it`, `beside the packages of apps.tsv lies the foreign ...` | the directory with the packages is a mixture of two builds, or somebody has put something into it. Run `./gradlew apps` |
| `INPUT_UNKNOWN` | a row of a recipe names a file that is not in the checkout, not in `inputs.lock` and not one that the build makes |
| `EVIDENCE_DOCUMENT` | the records of a base were changed, and its `origin.tsv` names another digest. The message has the right one |
| `REVIEW` | an image with the version of a release differs from `reviews.tsv`, or has no row there. Run `reviewDraft` to see what stands behind it |
| `RELEASE` | the version of a release is asked for and something that it needs is not there, see [README.md](README.md#what-a-release-asks-more) |
| `... looks like a suite and is not in the book`, `... never compares its cases ...` | a new suite has no place or does not hold its cases to the list, see below |
| `the cases of X are not those of ci/suite-cases.tsv` | a suite has another case than its reviewed rows. Add or take away the rows that it names |
| `... rows of [X], and no such check is in this build` | the suite X is gone and its rows are still there |

`check` needs no input from outside and starts no program that packs an image. A pull request is asked the same, and beside it `verifyTreeControls`, which has a digest of its own for a new model:
ask `ciFast` before you send one. Before a merge ask `checkAll`, which names what it could not run, see [TESTING.md](../docs/TESTING.md#the-checks-of-image-plan).
As long as the model is not finished, only the suites about the models are red: `planRegistry`, `planCases`, `matrixCheck` and the few others that read the real tables. The suites about packaging run on
[teaching tables](src/test/fixtures/registry/README.md) and need no row for it. One of them that is red has found something else.
`imageRunTest` runs the whole image workflow with neutral files and belongs to a change of the models too.

## Adding a suite

A suite says once, where it is registered, what it is: `packagingCheck` and `adapterCheck` do it by themselves, any other script with
`suites.add(name, KIND, start classes)` before `gradle/source-checks.gradle.kts` is applied. What `checkAll` asks follows from that, and `suiteBook`, a part of `check`,
holds the book to the tasks. What a suite reads is declared as inputs of its task and nowhere else: Gradle decides by them when it runs again, and a `SuiteRun` does not even
see any other file of the module. A suite about packaging is given `teachingRegistry`, or `teachingDirectory` if it goes through the packages of the apps, and reads [the teaching tables](src/test/fixtures/registry/README.md).
`projectDir` stands for the real tables and belongs to a suite about the models alone. A check that is no suite says why with `suites.apart`. A task counts as a check by its type, by its name or by its main class, if that lies
among the test sources.

Every case of a suite has a row in `ci/suite-cases.tsv`, so that nobody loses one unseen. The suite compares them itself at its end, with `GateReceipt.asked()?.write(cases, passed)`. A new suite names the rows that it needs at the end of its
first run. The row `*` stands for more cases that follow from the registry.

An input from outside gets its line in `IsolatedInputs.kt`, with the form of its value, and is read with `isolated("name")` while the task
is configured. A task that goes on without it says there what it leaves out then, `isolated("name", without = "...")`, and `checkAll` repeats it. `isolatedReaders` prints who reads which one, and refuses an input that no task of a complete run asks for.
