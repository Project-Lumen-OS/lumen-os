# How an app is put together

The sources of an app are not in one folder. Apps share modules, a vendor adds its interface, a model adds its data. A **recipe** says which files make up an app, and the task `assembleApps` puts them together:

```sh
./gradlew :image-plan:assembleApps                                # everything that an image needs
./gradlew :image-plan:assembleApps -Papp=LumenHome                # all packages of one app
./gradlew :image-plan:assembleApps -Papp=Home,Projector-g0111     # single packages
```

It needs the checkout and nothing else: no Android SDK, no network. The result is in `image-plan/build/app-sources`:

| path | what |
| --- | --- |
| `trees/<key>/` | the sources of one package: `AndroidManifest.xml`, `res/`, `assets/`, `src/`, `R_EXTRA_PACKAGES`, `lib/` or `stub/` where an app has them, and `BUILD_VERSION` if its recipe gives a version |
| `reports/lists/<tree>.tsv` | every file of a tree with its size, its SHA-256 and **where it comes from** |
| `reports/models.tsv` | which package each model gets of each app |
| `reports/trees.tsv` | every tree with its recipe, its version and its models |

The task runs again only if a file below `apps`, `devices`, `vendors` or `keys/public`, or a table of the models, has changed. A recipe reaches no other file.

## Where a recipe is

The apps of a model are in `apps` of its `model.toml` or of its family. For each of them the first recipe counts that is found in

1. `devices/<model>/app/<App>.layers`,
2. the same below the families of the model, the nearest one first: `vendors/<vendor>/<axis>/<family>/app/<App>.layers`. The chain is the key `extends` in their TOML files, `devices/<model>/model.toml` and `<family>/<family>.toml`,
3. `app.layers` beside the sources of the app, which is the same for all models.

`apps/packages.tsv` has the key of every package with the app and one model that stands for all that get it, or `-` for an app that no image has. Most models share a package. A model whose recipe gives a tree that is the same as no package is refused, with the files that differ: its app then needs a key of its own. The rows of the Projector follow from the models, see `modelTables`.

## The words of a recipe

One word with its arguments on a line. `#` begins a note. Names are relative to the root of the checkout, and names in the app are relative to its tree.

| line | meaning |
| --- | --- |
| `app NAME` | the name of the package, once |
| `base DIR [LIST]` | every file of the folder, or only those that the file LIST names |
| `module NAME` | a shared module of `apps/core` or `vendors/*/modules`, or one by its path |
| `library NAME` | a library of others, by its name in the bundle `apps` of [libs.versions.toml](../gradle/libs.versions.toml). The package gets it as a whole |
| `parts DIR` | a folder of optional parts: each folder in it is one, with `src/`, `res/`, `assets/` and `manifest/` of its own, and stays out without its line `feature` |
| `file SRC DEST` | one file. `{device}/wallcolor.conf` gives the words of the table `[wallcolor]` of the model with its families, one `key=value` a line |
| `menu SRC DEST` | the merged menu of the model, from its layer `menu.json` and those below it |
| `gen PROGRAM DATA DEST` | a source that is made and never committed. `updater-target` makes `Target.java` of the updater out of its `target.spec`, `hal-codes` the calls of an adapter out of its `calls.tsv` with the numbers of the firmware of the model |
| `feature NAME...` | take these optional parts, the folders of `parts` and those of a table: `<DIR>.features` beside a folder says which of its files belong to which part, and without its line a part stays out. Both may have a part of the same name, the shared half and the half of the adapter. A word `row:zoom.memory` in that table is a row of the menu that the part is there for |
| `skip PATTERN...` | never take these files from any folder |
| `drop PATTERN` | take these files of the lines above away again |
| `patch DIFF` | change one file by a unified diff, which has to fit exactly |
| `top DIR` | a last folder, what only this app or model has |
| `include FILE` | the lines of a fragment, for what several recipes share |
| `version CODE NAME` | the build version, if the manifest has none. Else the file `BUILD_VERSION` beside `app.layers` counts |

A pattern is a folder that ends in `/`, a name, or one with `*` and `?`. A pattern of `skip` without a slash means the last word of a name, in any folder. In the recipe of a family `{device}/NAME` is the file NAME of the nearest folder of the model that has it, and `{codename}` is the name of the model.

The order is always the same: all lines that give files, then `drop`, then `patch`, then `top`. Tests, notes and other files outside of `res/`, `assets/`, `src/` and the rest of the table above are never a part of a package.

## What is refused

Each message names the file and the line. Everything that is wrong in one app is named at once.

* A file that two lines give, a file or folder that is not there, a `drop`, a feature or a row of a list that means nothing.
* A file of `top` that stands in front of another one. A copy does not follow its origin, so the common part stays there, and what is different gets a file of its own or a `patch`.
* A patch that does not fit any more, because the shared file has changed. Look at the change, then make the diff again.
* A file of a module that somebody drops, patches away or stands in front of. A module is taken as a whole.
* A layer of a menu that repeats what it inherits, or two layers that say the same.
* A menu with a game menu in an app without the module `lumen-gamemenu`, and that module in an app whose menu has none.
* A menu that shows a row without the part behind it, and a part whose rows the menu does not show. The words `row:` in the tables of the features say which rows a part has.

## To do

**Add a file to an app.** Put it into the folder of the app, `apps/home/src/...` or `apps/home/res/...`. That is all. If the file is for one model only, put it into the folder that its recipe names with `top` or `{device}/`.

**Use a module in an app.** Add `module lumen-qr` to its recipe, or to the fragment that the recipe includes. If the module needs others (`depends` in its `module.conf`), the message names them. If its resources are used in Java, add its package to `R_EXTRA_PACKAGES` of the app.

**Make a part optional.** If several adapters serve it, give it a folder of its own in the folder that the recipe takes with `parts`, as `apps/LumenProjector/parts/zoom`, and write `feature zoom` into the recipes that have it. Nothing else says which files are its own. If it is a part of one adapter, name its files and its rows in `<DIR>.features` beside the folder, one feature and what belongs to it on a line, and `feature NAME` in the recipes of the models that have it. Its activities and permissions are in `manifest/NAME.xml`, a manifest with nothing but what the part adds, and the task puts them into the manifest of the app:

```
dark-scene  row:picture.db_page src/org/lumen/projector/parts/darkscene/*.java res/values*/strings_dblack.xml manifest/dark-scene.xml
```

**Make a module.** A folder `apps/core/<name>` with `module.conf`. What it needs in the manifest of an app is in its own `manifest/<name>.xml`: its activities, services, receivers and providers with their guards, the permissions it asks for, its queries. Every app that takes the module gets them, and no app writes them down again.

```
name=lumen-qr
package=org.lumen.qr
depends=lumen-ui
```

`src/` has only classes of that package (`packages=` names more of them). A module whose classes call a library of others says `libraries=gson`, and every app that takes the module gets it. Every resource, and every file below `res/` that is not in `values`, begins with `lumen_`, so that no two modules meet. `README*.md`, `test/`, `tools/`, `image/`, `share/` and tables outside of `assets/` stay out of the apps.

A module has the texts and the pictures of everybody who takes it, and an app gets the ones that something in it names: `R.string.lumen_x` in a class, `@string/lumen_x` in a resource or a manifest, `lumen_x` in a table of its assets. If a name is put
together while the app runs, write its beginning as one text in quotes, `"lumen_signal_" + key`: that names all of them. The classes and the assets of a module come as a whole.

**Add an app.** Its folder with `AndroidManifest.xml` and `app.layers`:

```
app       LumenClock
module    lumen-ui
top       apps/clock
skip      test/ README*.md app.layers
```

`-Papp=LumenClock` works at once. For the images add it to `apps` in the table `[device]` of the models or families that get it, write the tables with `./gradlew :image-plan:modelTables -PmodelTablesWrite=true`, and give it a key in `apps/packages.tsv`.

**Write the manifest of an app.** Only what belongs to the app itself: its package, its user, its `<application>` and the components that no module, part or adapter brings. Everything else comes out of the files `manifest/<name>.xml` of what the recipe takes, and the task joins them behind the own entries, in the order of their names:

* A class of a fragment has its full name. One that begins with a dot is a class in the package of the app, for the adapter that is only in one app.
* `${applicationId}` is the package of the app, for a provider that each app has for itself: `android:authorities="${applicationId}.alive"`.
* Two fragments may ask for the same permission or feature, and the app asks once. With other words, such as another `usesPermissionFlags`, it is refused, and so is a component or a permission of its own that is declared twice.
* What a component of the projector apps says about the unlock (`directBootAware`) it says itself, because some of these apps start before it.
* A fragment never takes anything away. If an app must not have a component of a module, the component belongs into the part or the adapter that uses it.

`./gradlew appReports` writes the finished manifest of every app of every model to `build/gradle/app-reports/manifests`, and beside them the finished menus and every recipe as it reads for each model.

**Let one model have another build.** Give it a recipe of its own in `devices/<model>/app/`, or data in its folder where the shared recipe says `{device}/`. Then give the package a key.

The rules are in `src/main/kotlin/org/lumen/imageplan/appsource`, and `appSourceTest` has a small case for each of them.
