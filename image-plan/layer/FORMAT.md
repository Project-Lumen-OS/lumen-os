# The tables of the system layer, format 2

A layer is what an image has beside its base and its packages: files, removals, edits. The logic is in
`src/packaging/kotlin/org/lumen/imageplan/systemlayer` and exists once. What differs between recipes and models is data and stands here.
A table names a file by its path in the checkout: `platform/image/lumen_kmod.rc`. Two first directories are none of the checkout. `made/` is what the build makes before
the image: `made/devices/<model>/image/otacerts.zip` and `capabilities_prop.txt` there, which `modelFiles` makes of the `model.toml` of the model, `made/arm32-legacy/<App>.odex` and `.vdex`,
and `made/gmsprops/` with the files of the sign-in helper ([lineage/gmsprops](../../lineage/gmsprops/README.md)). `inputs/<name>` is a file that Git cannot hold, by its name in `inputs.lock`.
No table has the digest of a file, so a changed file needs no second change here. The image names the digest of the plan with all of them, in the row `layer`.

| file | rows |
| --- | --- |
| `bases.tsv` | `base image source product published abi uffd`: the SHA-256 of each recorded base, its source key and the product of its Android build. The time and the UUID of an image follow from these. `published` is the SHA-256 of the file that is read, if it is another one than the recorded image because some of its files are blanked, see `bases/<base>/blanked.tsv`. `abi` are its programs, `arm64` or `arm32`. `uffd` is `yes` if its boot classes are compiled for a kernel with userfaultfd |
| `recipes/<recipe>.tsv` | the rows of a recipe, each of which changes or asks something |
| `parts/<part>.tsv` | the same for rows that an `include` row names. What several recipes have in common stands here once |
| `questions.tsv` | `question recipe when times`, which questions a recipe has to ask |
| `signing.tsv` | `recipe found what role public`, which key takes the place of which certificate in the signed images of a recipe |
| `left.tsv` | `recipe when state what`, what no image of a recipe has or was asked, one sentence for each fact |
| `plans/<model>.tsv` | what the tables give for this model, as a person reviewed it. `layerReport` writes them, and nothing reads them while an image is made |

What differs between two models of a recipe is no row here. It is the table `[image]` in the `model.toml` of the model or in the files of its families, see [below](#what-a-model-says).

All of them are UTF-8 with tabs, a kind and a version in line 1 (`layer-recipe 2`), then a head, then the names of the columns. `-` is an
empty cell. `LayerTables.audit()` refuses a file that is no known table, a table, input or row that no model uses, a word that no model of its recipe
takes (a family can bring one along that one of its models leaves), and a condition that no model fulfils.

## What a model says

The keys of `[image]`. The names, the certificate and the update channel of a model may not be those of another one, but any number of models can have the channel `none`. There are `recipe`,
`base` (a row of `bases.tsv`), `uffd` (whether the stock kernel has `CONFIG_USERFAULTFD`: `yes`, `no`, or `unread` if nobody has seen its configuration. `tools/kt/kt kmod config` prints it from a boot image), `word.<NAME>`, `mark` (comment line
above the properties of the model), `uuid` (a text with words, from which the UUID follows. For a model with ext4 the UUID itself, with
`word.hash_seed` and `word.reserve` beside it, the free bytes. The image is compared with these three), `tag` (its {tag}, of the public variant), `epoch`, `budget`, `labels` (`contexts` if
the labels, modes and owners follow from the file contexts and the rules of Android and not from the recipe. The table has what came out:
0755 0 2000 for a file in `bin/` of the system, product or system_ext directory, 0644 0 0 for any other one, 0755 0 0 for a directory, 0751 0 2000 for one of `bin/`, and every label),
`cluster` (`65536`: the packer compresses up to 64 KiB of an EROFS image into one piece instead of 4 KiB, which makes it an eighth smaller. The stock kernel has to be Linux 5.13 or newer).

`uuid`, `tag`, `epoch` and `budget` are about the image and not about a row. The time and the UUID of an image are worked out from them and from its version, build id and base (`LocalImage.kt`).
The packer refuses an image over the budget. Whether they are the right ones is for the person who reviews the plan: they are its first lines.

A base has to fit the projector: `matrixCheck` refuses a model whose vendor has other programs than its base (`abi` in `[device]`), or whose `uffd` is another one than that of the base.
On such a base the projector starts, but it compiles all boot classes again before anything else on each empty /data and after each update, which took more than a minute and a half.

A cell can hold `{NAME}`, also as a part of a path: `made/devices/{codename}/image/otacerts.zip`. `{codename}` is the model, `{v}` and `{bid}` are the version
and the build id of the image. A word can hold other words. One is for what differs between models of a recipe:
a value, or a file of their own in the place of another one (`{OTA_GATE}`, `{GAPPS_ALLOW}`).

Every word stands once in `LayerTerm`, with its spelling in the tables, in an image check (`otach` for `{ota_channel}`) and in the edits of a property
file (`@STATSAPPS@`), and with the place that its value comes from. A name that is not there is refused. What a word stands for is said in `LayerWords`:
a new one does not compile without it.

## Texts with words

Some files are texts with words and operations of their own: `check` (an image check), `block` (the recipe of a block of properties) and `edits` (edits of a property file). The first two have rows with tabs:
a condition as in a recipe, an operation and its arguments. The build reads out of the file itself which words it takes from its row, which operations it has and which other files it names, each under its
condition, and compares that with what the editor of the row hands on. So a wrong word, operation or file name is known for every model before anything of a base is read (`LayerContract`, asked by
`matrixCheck` too). It also refuses a check that looks for `ro.lumen.version` in another file than the recipe of the model writes, and a row with another number of arguments.

### Image checks

`check image-asked` asks the finished tree, with the packages in it, what neither the plan nor the [policy](../policy/README.md) can say. The plan says which file is where, with its owner, mode and label, so
a check never repeats that. The policy says what no image of any recipe may be. What is left is what several files say together, and what the properties leave in force. The first input is the table, the
other ones are the lists that it names. `{codename}` and `{v}` are always there, and every other word stands in the value of the row: `model={MODEL}|prefix={PREFIX}`.

[platform/image/arm64_verify.tsv](../../platform/image/arm64_verify.tsv) is asked of every image on the base arm64, and beside it each family has a table of its own. A path is the one below the system directory. A property file is read
as init reads it: blanks do not count, and the last line of a key wins. A file that is not there is a problem of its own.

| operation | arguments | what it asks |
| --- | --- | --- |
| `prop-is` | file, `KEY=VALUE`... | each key has this value |
| `prop-like` | file, `KEY=PATTERN`... | the whole value fits the regular expression. `\Q{v}\E` is a word as it is |
| `prop-none` | file, key... | the file has none of the keys |
| `prop-only` | file, beginning, `KEY=VALUE`... | the keys with this beginning are these and no other one |
| `prop-list` | file, list | every line of the list is in force |
| `append` | file, list | it begins with what the base has there. With a list this is asked without the lines of its keys, which `edit first-start` takes out there and puts at the end |
| `absent` | path... | nothing is there, no package and no directory either |
| `no-text` | directory, text, file... | no file below it has the text, but for the ones named |
| `art` | pattern, file... | the properties whose key has the pattern in it are those of the base |
| `oat-gc` | file... | the compiled classes are for the garbage collector that `ro.dalvik.vm.enable_uffd_gc` switches on |
| `zip-names` | archive, names | its entries, with commas between them, `-` for none |
| `zip-pems` | archive | each entry is a certificate, and none is that of the platform |
| `own-apks` | pattern, list | each package whose name fits is of this build, but for the ones that the list keeps. It looks at the whole partition |
| `grants` | | each file with permissions that is new or changed is about packages that are there |
| `hal-app` | name, list | the app with this name in the list is there |
| `hal-scan` | name, pattern... | nothing that is new or changed names this interface of the vendor, but for the apps of `hal-app` |

### Blocks of properties

`edit props-block` and `edit props-play6` put a block behind the lines that the base has in the property file of the row. The first input is its recipe. The second one is for a model without files of its own behind the words `PROPF` and `LPROPF`. No key
may be in a block twice, because init takes the last line.

| operation | arguments | what it puts there |
| --- | --- | --- |
| `line` | text | this line, or an empty one |
| `rows` | file | the lines of the file without its comments |
| `about` | version | the row with the version that the settings app shows |
| `ota` | file, channel | the properties of the updates, for this channel |

What adb may do stands in no block, no edits and no other row: the policy writes it behind the last row that changes a property file.

## recipes and parts

Head: `type <SELinux type>` for each type that a file gets and that no label of the base has. Columns:

    when operation by path source value mode uid gid label

A recipe says what is special about its images. What every image has stands in two parts that every recipe includes: `every_image` at its beginning, and `every_image_end` behind the last row that
changes something. The end puts the settings of the first start behind all other properties, makes the list of the privileged apps and asks for both. The other parts:

| part | what it is for |
| --- | --- |
| `arm32_layer`, `arm64_layer` | what follows from the programs of the base |
| `arm64_layer_z9x` | the Z9X, and the RS 20 and T10 with nearly the same system |
| `xgimi_image` | every XGIMI projector: the kernel modules and the keys of its remotes, which are all files of `vendors/xgimi/image/keylayout` |
| `xgimi_idc` | the pointers of the remotes, for every XGIMI projector but the HB line and the Play 6, which have the one of 000d:3841 alone |
| `xgimi_ab` | every XGIMI projector but the Play 6: the HDMI receiver and the picture settings that Lumen OS Live takes along |
| `mt9681` | the X50, TITAN, RS30, MIRA and AURA models, and that of Dangbei |
| `nui_fifo` | the models on which our own program reads the eye protection of the vendor |
| `blobs_reader`, `codec_places` | the files that a projector brings along itself, and the empty places for them |
| `gapps_addon`, `live_install`, `update_client` | Google services from the installer, the installation out of Lumen OS Live, the updates |
| `start_watch` | the way back from a start that never completes, for every projector with two system halves, also where only Lumen OS Live starts |
| `jmgo_n5s` | the N5S line of JMGO: its remotes, the list of its codec files, the size of its composer |

`when` is the condition: `*`, a word, `!` not, `,` and, `|` or. Nobody writes the words down for a model, they follow from its other ones (`flags` in `Model.kt`):

| word | the model |
| --- | --- |
| `xgimi`, `jmgo` | its `vendor`, whoever sells it |
| `ota` | its public image has the app for updates, `LumenUpdater` |
| `install` | its image has the app that installs Lumen OS for good, `LumenDsuInstall` |
| `liveonly` | it takes no updates at all (`ota_engine = 'none'`), so its image is only started from Lumen OS Live |

`path` is below the
system directory, `.` is this directory. The `mode` of a script below `etc/` is the word `script`: 0755, or 0644 for a model with `labels contexts`. `value` is a text for the row, in `"` if it begins or ends with a blank or a `"`.

| operation | cells |
| --- | --- |
| `include` | source = the name of a part: `arm64_layer` is `parts/arm64_layer.tsv` |
| `directory` | path mode uid gid, label or `-`. `/name` is a directory beside the system directory |
| `file`, `empty` | path mode uid gid label, source for `file`. by = `over` for a file in the place of one from an earlier row |
| `folder` | path mode uid gid label, source = a folder of the checkout: every file of it, or those whose name fits the pattern in value, each one below path. The plan has a row for each of them, so a new file there is a new line for the review and no row here |
| `remove` | path, or `.` with source = the removal list, see below |
| `append` | path source, the content of the source behind that of the file |
| `edit` | by = an editor, the rest as the editor needs it |
| `check` | the same for an editor that only asks |
| `present` `absent` | path. `absent` and `no-line` may have `*` in it |
| `line` `line-start` `no-line` | path, value = the line, its beginning, a regular expression |
| `link` `no-name` | path, value = the target, a pattern with `*` |

In the rows from `present` on `by` says which tree is meant: `-` as the rows before left it, `base`, or `final`, the finished one with the
packages in it. A row that changes something never comes after a `final` one. Two `directory` rows of one path become one row.
A package has no row here, it is in the application plan. Neither has the directory that it has for itself: `PackDirectories` in `PackLayer.kt` says its mode, owner and label once for every image,
and nothing else can. The rows work in their order: what a later one asks or changes is the tree as the earlier ones left it. Two equal `check` rows
with no change between them are a mistake. So is a row that asks for a file as an earlier row has placed it: the plan says that.

The property files: `props-edits` for the system file and for the product file, `props-model` (left out if the model has
no file for it), `props-vendor`, `props-more` for each further file, `props-word` with value `NAME={NAME}` for each other word. `STATSAPPS` are the packages of the Projector and the Updater, if the image has them.

A file of several models in which one of them has other words: `edit patch` puts a unified diff on the file that an earlier row has placed. It has to fit exactly, so a change of the shared file at that place is noticed, and
any other one reaches every model. What stands behind a file needs no diff but a row `append`.

The modules: `edit unpack` makes the plain `.apex` out of every `.capex` in the directory, or only of those that its value names. The part `platform_modules` names the four with a package that has the platform certificate:
signing changes that one, so they lie unpacked in every image but that of the Z9X, whose modules are packed again after it.

The privileged apps: `edit priv-apps` reads the manifests of our apps in `priv-app/` and lists every permission of the framework that Android gives a privileged app only by a list. It
asks at once whether every privileged app of the image has its answers, those of the base too, so nothing may come after it. Nobody writes such a list by hand. A permission that another package defines, as
those of the TV provider, needs no row: Android 14 asks the lists only about the ones of the framework (`PermissionManagerServiceImpl.checkPrivilegedPermissionAllowlist`).

The removal list: [platform/image/debloat.tsv](../../platform/image/debloat.tsv) says what the images leave out of their base, once for all recipes: `path kept why`. `*` stands for any part of a
name, and what lies below a path goes with it. `kept` names the recipes whose images keep it, which is the exception and needs a reason of its own in the review. Every row has to be about
something in every base, and a module with jars on the class path of the system is never taken away, because every start would compile the system again.

## questions.tsv

A question is the word of an editor that only asks, and a recipe can lose one unseen: whoever takes the row out of the recipe writes a new plan too. So this table says a second time
who has to ask what: `times` is how many rows of the plan ask the question for a model of the `recipe` for which `when` holds. Several rows about one question that hold for a model
add up. `LayerContract` counts for every model, in `matrixCheck` and in each build, and refuses a question that is missing, one too many and one that the table does not know of the recipe.

## signing.tsv

What becomes of a signature. `signOrder` reads the certificate of every package and of every package inside a module out of the finished tree and looks it up here, so no list says which files are signed.
A certificate that has no row for the recipe is a refusal, and so is a package without a signature that is none of ours.

| column | what |
| --- | --- |
| `recipe` | one or more, with commas. A recipe without rows has no signed images |
| `found` | the SHA-256 of a certificate, `unsigned` for a package as the build makes it, or `module` for every APEX module. The last two stand once for each recipe |
| `what` | whose certificate it is, for the reader |
| `role` | the key that signs instead: `platform`, `shared`, `media`, `networkstack`, `releasekey`, `sdk_sandbox`, `bluetooth`, `nfc`. `-` for a signature that stays |
| `public` | where the certificate of that key lies in the checkout, with `{codename}` for the model. `-` if nothing changes |

A module has the role `module` if it keeps the keys of the base: it is only signed again if a package in it is, and the recipe has to unpack it before. With `release` every module gets the keys of its own name, with
`changed` only a module with a package that changes does, and the others stay as they are. For both `public` has `{module}` in it, and the public key of the payload lies beside the certificate with the ending `.avbpubkey`.

## left.tsv

What an image of a recipe does not have, or what nobody has asked it, and what must not be forgotten before a release. One sentence for each fact, which ends with a dot.
What a table of its own says is named there and not repeated here. `stage.tsv` and `summary.tsv` count the facts of the model by their state, in the rows `layer-key-rows` to `layer-open-rows`.

| state | what is left |
| --- | --- |
| `key` | what needs the platform key: signatures, and questions about them |
| `stock-data` | a comparison with files of a device or of its stock firmware, which the build does not have |
| `input-missing` | what needs a file that nobody recorded |
| `in-part` | the other half of something that a row of the recipe does |
| `open` | anything else that nobody does yet |

Whoever does one of these things takes the row away in the same change.

## plans/

`plans/<model>.tsv` is the plan of a model as the tables give it: every word resolved, the facts of the model as its head, then one line for each row in the order in which they work. It is
the review: a build and `matrixCheck` compare it with the tables and stop with `REVIEWED`, the file, the line and both texts of the first difference. So a row that is lost, new or another one
shows in a commit as a line, for every model that has it. It names a file by its path and says nothing about the content: a changed file changes no plan. The digest of
the plan with the content of every file is in the row `layer` of `stage.tsv` and `summary.tsv`.

    ./gradlew :image-plan:layerReport
    cp image-plan/build/layer/plans/*.tsv image-plan/layer/plans/
    git diff image-plan/layer/plans

Look at the difference before you commit it: nothing but what you wanted may have changed, and only for the models that you meant. That is the second edit on purpose.

## A new file in the system, step by step

1. The file itself, where it belongs in the checkout: `platform/image` if it is for every projector, `vendors/<vendor>/image` or `devices/<model>/image` otherwise. One that Git cannot hold gets a row in `inputs.lock`.
2. One row in the recipe, or in a part if several recipes get the file: `*  file  -  etc/lumen/new.conf  platform/image/new.conf  -  0644  0  0  u:object_r:system_file:s0`, with tabs.
   Its directory has to be in the base or needs a `directory` row before it. A label with a type that the base does not have needs a `type` line in the head.
3. `layerReport`, then the copy of the plans as above. The new line has to stand in the plan of every model that you meant and in no other one.
4. `matrixCheck`, which needs nothing from outside, and `matrixStage`, which works out the finished trees.
5. `reviewDraft`, a look at `differences.tsv` of each model that gets the file, and the copy of `reviews.tsv`, see [how a review works](../README.md#how-a-review-works). This and `matrixStage` need the recorded bases, so in a pull request from outside we do both.

A file that goes, or gets another place, mode or label, takes the same steps. A file with another content alone needs only the last one.

## A new editor

A pure function in a file of its own in `src/main/kotlin/org/lumen/imageplan/systemlayer`, bytes in, bytes out, `layerRefuse` for what does not
fit, and one line at the marked place in `LayerEditors.kt`:

    LayerEditor("zip-empty") { it.only(LayerEdits.emptyZip(it.bytes())) },

`LayerCall` gives the function its inputs, the tree as the
rows before left it and the packages, and no word of the model. It returns only what changes, each path the one of the row or below it. `baseNode` and `baseBytes` have what the base has there. A big
content is a `LayerContent` that writes it, so it is not kept in memory. `placed` is for a new file with the owner, mode and
label of the row, `asks` for a `check`, which needs its rows in `questions.tsv` too, `many` if a plan can have it more than once.

If the first input is a text with words, `hands` says which kind and which terms it gets: those that it always gets, and how the text of the row names further ones.
Only the function of such an editor gets words, as its second argument: `given.names` goes to whoever reads the text, and `given.flags` are the flags of the model. It cannot ask for a word.
`layerPlanTest` calls each of these editors with a neutral row and the flags of every public image. A new one has to bring its row (`calls` in `LayerContractCases.kt`). `files` has the files of the tree that the function reads beside the one of the row,
`base = true` for one that has to be as the base has it. Both are asked without a tree.
A new operation of a check is a value of `LayerQuestion`, and the compiler names the place in `LayerEditImage` that has to answer it.
What no image of any recipe may be is no row of a check but one of the [policy](../policy/README.md): adb, keys, the version code, foreign apps, files of the manufacturer. The build asks it behind the last row, and what the policy writes stands in the property files before the first check looks at them.

An editor can also place a file that a pinned program made before, as `compiled` does with the code of a package. Then the file has a path below `made/`,
and the editor asks whether it belongs there. The directory of a package comes with the package, so a row can place something in it.
