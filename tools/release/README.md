# From a signed image to a release

The build ([image-plan](../../image-plan/README.md)) ends with an image, and the project [release](../../release/build.gradle.kts) makes a release of it: tasks of the group `release`, one kit for every
model. People start them as in [docs/RELEASE.md](../../docs/RELEASE.md#from-the-signed-images-to-the-publication), the workflow `release` through `releaseStage` ([docs/CI.md](../../docs/CI.md#a-release)). This
folder has only the table of the next betas, [wave.tsv](wave.tsv), and what the button may bring into Lumen Store beside the images, [store.toml](store.toml).

The private keys lie on a computer of their own, outside of every repository. No task here reads one: a step asks for a signature, and proves the answer with the public certificates in `keys/public` and
`devices/*/certs` ([tools/sign](../sign/README.md)). GitHub is asked over HTTPS, no program `gh` is needed, and nothing is written there without a token in `GH_TOKEN`.

What differs between two models is data out of `devices/<code>/model.toml` and its families: the tag, the names of the files, the channels, the certificate. No code of a release names a model.

## The steps

`releaseRun` takes the signed images of one build computer through these steps, as far as each model gets, and goes on from there when it is started again.

| step | what happens |
|---|---|
| `image` | the signed image with its receipt `summary.tsv` is asked whether it may go out: its signers, the [policy of the images](../../image-plan/policy/README.md), the boot gate, the update certificates. `./gradlew checkImage -Pmodel=CODE -Pimage=FILE` asks the same alone |
| `notes` | `notes.md` for the release page and the text of the updater, out of [changes/notes.toml](../../changes/notes.toml) |
| `unsigned` | the payload of the update, not signed yet |
| `digests` | waits for the signature of its two digests |
| `finish` | the package, whose payload is applied once and has to give the image byte for byte, and the file of each channel |
| `kit` | the folder with all that goes out: links to the large files, `BUILD_INFO.txt`, `SHA256SUMS`, the notes |
| `sums` | waits for the signature of `SHA256SUMS` and of the channel files |
| `verify` | the whole kit is asked again: sums, signatures, the channel files, `trial.sh`, the signature inside of the package. The certificate of every other model has to refuse |
| `dry` | what the publication would do. It asks GitHub and Lumen Store, and changes nothing |
| `go` | waits for a person: `releaseGo` names the tag and the commit of one model |
| `release` | the pre-release on the commit of the image. Its files are downloaded again and compared |
| `channel` | the channel files, by which installed systems hear of it. The files of before stay in `live_before` of the kit |
| `stable` | only for a version without a mark, see [Stable](#stable) |
| `clean` | the large files that nobody needs any more go |

A release of Lumen OS Live alone has no `unsigned`, `digests`, `finish` and `channel`. Its kit has `system_dsu.img`, which is the image behind an AVB footer with a key that is thrown away, and `trial.sh`.

```sh
./gradlew releaseCheck -Ptags=tags.txt      # the table against the models and the releases, and what a model.toml still lacks
./gradlew releaseRun -Pwork=DIR -Pimages=image-plan/build/images
java -jar lumen-signer/signer.jar HOST:DIR/handover --work W --keys K    # on the computer with the keys, then releaseRun again
./gradlew releaseGo -Pwork=DIR -Pmodel=g0111 -Ptag=TAG -Pcommit=COMMIT
GH_TOKEN=... ./gradlew releasePublish -Pwork=DIR
GH_TOKEN=... ./gradlew liveCatalogue -Pwork=DIR2 -Phandover=DIR -Preally=true      # after each group, because people with Lumen OS Live see a beta only through it
```

### Several models at a time

Up to three models are on their way at the same time (`LANES` in [Queue.kt](../../release/src/main/kotlin/org/lumen/release/publish/Queue.kt)). Each has a folder and logs of its own, and the lines of the queue name their model. One that stops or waits holds none of the others, and stands in the report as before. Not everything goes side by side:

* **The order of the groups.** `release`, `channel` and `stable` of a group begin when all models of the groups before it have come as far as they get. Inside of a group the models that are uploaded at the same time have no order.
* **The channels.** `channel` and `stable` are done for one model after the other. The release of a model always comes before its channel, and the lists of Lumen OS Live come last, as a stage or a call of their own.
* **`unsigned`** is done for one model after the other too. `delta_generator` takes every core by itself: one payload takes 30 s, two at once 57 s.
* **The disk.** `-PfreeGib` is what all of them together leave free. A model that finds no room only because of the others waits for them.
* **Lumen Store** gets one question at a time, with the same pause before each.

A lane sends one request after the other, so GitHub sees three at a time at most. It lets an account write some [80 times in a minute and 500 times in an hour](https://docs.github.com/en/rest/using-the-rest-api/rate-limits-for-the-rest-api#about-secondary-rate-limits). The release of a model takes 7 of them and its channels 8, the page of a wave one, at most four, so a wave of all models stays below that, but not by much. Whoever wants more lanes counts this first.

Five rules stop a publication, in the dry run and again before every upload:

* **The source.** The commit of the image is on `main` of this repository, because the tag is put on it.
* **The channels.** No channel goes back, and nobody writes over a file that he has not seen: a new file needs a higher `version_code` and the same `trial_only`. Only a plain 404 means that there is none yet.
* **Lumen Store.** It serves every app of `devices/_image/bare_apps.tsv` for the model, at least in the version of the table. Bring those entries out before the release.
* **What is out stays.** A file of a release that is there whole is never replaced by other bytes. Two runs that have made the same version do not mix: the first one wins.
* **The word of a person.** Without `go` for this tag and this commit nothing is published. For the button the press of the owner is that word.

A beta never writes a stable channel, and nothing here moves the mark Latest.

## The page of a wave

Behind the lists of Lumen OS Live the button writes one page about everything that came out together ([docs/RELEASE.md](../../docs/RELEASE.md#the-page-of-a-wave)). [Waves.kt](../../release/src/main/kotlin/org/lumen/release/publish/Waves.kt) finds its number and writes it, [WavePage.kt](../../release/src/main/kotlin/org/lumen/release/notes/WavePage.kt) has its text:

* **Its releases** are those that its last line names, `<!-- wave: x50-1.0.10-beta41 ... -->`, and those of this press. One that is not out any more is left out.
* **What is new** stands in `changes/notes.toml` and `wave.tsv` at the commit of each tag. Presses have different commits, so a note is the same one by its `id`, and has the words of the newest release. Never give the `id` of a note to another one.
* **Nothing goes up blindly.** A person may start `wavePage` or `releaseWithdraw` while a stage writes the page. So each of them looks right before it writes whether the page is still the one that it has read, reads its own text back, and asks everything once more if one of the two is another one. GitHub has no lock, so the moment between that look and the writing is left. The report of the run says if a release is on no page, and `wavePage` puts it there. A page above 120000 characters is refused, because GitHub takes 125000.
* **It stops no release.** Whatever goes wrong with it is a line in the report of the stage. A run with older tables that do not know a model of the page leaves the page alone.

`wave-12` is a pre-release, never Latest, and a tag without dots, so neither `releasePrune` nor what counts the next version takes it for one.

## The table of the next betas

`wave.tsv` has one row for each model that gets a beta: the last one and its day, the next version, and its way. `ota` is a release with updates, `live` one of Lumen OS Live alone, also for a model that could take updates: there is no channel file, and the catalogue offers no install for good. The image must not offer it either, and `checkImage` refuses one that does. The word `press` in the last column means that the next press of the button may take the row, `open` that a person holds the model back.

`next` is the next beta of the same x.y.z, the first beta of a higher one, or the x.y.z itself: a stable with a build of its own. That one goes the way of a beta, so whoever follows the betas gets it first, and the step `stable` at the end makes it the stable.

Nobody types the versions, and nobody opens a row before a release: behind a wave the button moves the table on with `releaseAfter`, together with `changes` and the files of the models. `./gradlew releaseNext` does the same for the table alone, and `-Pdecision=press` opens what was held back ([docs/RELEASE.md](../../docs/RELEASE.md#the-next-releases)).

## What Lumen Store brings

Modules and Lumen Core have versions of their own and go out by the same button ([docs/CI.md](../../docs/CI.md#the-store)). The steps behind it are tasks here too:

| task | what happens |
|---|---|
| `storeAsk`, `storePlan` | the form is read, and everything that can be known before a build is asked |
| `storeBuild` | the packages, and the next lists by `storeDraft` of lumen-modules. All of it goes into the store of the images by its SHA-256 |
| `releaseStage` | the stages `take` and `release` of a press for the Store: judge, signatures, upload |
| `releaseOffersCheck -Psources=store` | what a projector gets of it now |
| `storeAfter` | the tables with what is out, and the next version of Lumen Core in the sources |

After a change of these steps a person can walk the whole way with the real packages and lists and with keys that live as long as the test, see `StoreWalkTest`.

## A bad beta

```sh
./gradlew releaseWithdraw -Pmodel=CODE -PimageVersion=V -Pbefore=DIR/CODE/kit/live_before      # shows it. With GH_TOKEN and -Preally=TAG it is done
```

The channel files of before come back, then the release becomes a draft, and the page of its wave is made without it. A beta that was the first one of its channel has none of before and needs `-Pfirst=true`, one of Lumen OS Live alone has `-Pbefore=-`. Then `liveCatalogue` follows, and the repaired beta gets the next number.

## Stable

Moving a build from beta to stable is a decision about this model and this build. `releaseStable` shows what it would do, and `-Preally=TAG` does it:

* The file of the stable channel is that of the beta channel with another word in `channel`, signed again. Refused are a build that the beta channel does not offer, a `version_code` below the stable that is out, and a model whose stable channel is still closed ([docs/RELEASE.md](../../docs/RELEASE.md#from-a-beta-to-a-stable)).
* The release becomes a normal one with `make_latest=false`. The lists of Lumen OS Live, the table of the models and the site take it as the stable then.
* The release marked Latest gets the same file if it has one of this name: images of the Z9X up to 1.0.7 read it there. Nothing newer reads that mark.

| line | channels |
|---|---|
| X50 | `update-<wire>-beta.json` for the installer and `update-<wire>-test.json` with the packages, stable `update-<wire>-nogms.json`, on the tag `x50` |
| HB | `update-hb-test.json` for both, stable `update-hb-nogms.json`, on the tag `z9x-hb` |
| Z9X | `update-public-beta.json` for both, stable `update-public-nogms.json`, on the tag `z9x` |

## An update that holds only what is new

A whole package is the whole system. A delta holds the blocks that differ from one older build. It is made when the package is finished, and before the kit:

```sh
./gradlew releaseRun -Pwork=DIR -Pimages=IMAGES -Pmodels=CODE -Puntil=finish
./gradlew releaseDelta -Pwork=DIR -Pmodel=CODE      # from the build that the channel offers now. -Pfrom=FOLDER has the published image of another one with SHA256SUMS and SHA256SUMS.sig
```

It waits for its signature like the package, and is applied to the old image to prove that the new one comes out. The channel file names it in `incremental`, with the build that it starts from. An updater takes it only on that build, and after any failure the whole package of the same file (DeltaRule of `apps/core/lumen-updater`). Older updaters read only `packages`.

## Names

    title  Lumen OS <version> · <Model> (<codes>)          e.g. Lumen OS 1.1.0-beta4 · Z9X (G0082)
           Lumen OS <version> · <Model> (<codes>) · Live   a release of Lumen OS Live alone
    tag    <slug>-<version>                                the tag of `[catalog]`, e.g. z9x-hb-1.0.10-beta24
    channel releases: Lumen OS updates · <Model> (<codes>)
    the page of a wave: Lumen OS · wave <number> · <day>   on the tag wave-<number>, without a code, because the site finds a model by it

A new slug is the name of the model in lowercase letters and digits, never its bare code. If another model has or had it, `-<code>` follows. Published tags never change, because they are in addresses, names of files, the lists and the site. When a slug changes, the old one stays in `tags_before` of `[catalog]`: every reader of published tags takes both, and only new releases take the new one. Never cut a slug off a tag, ask `ReleaseTags`.

`name` and `slug` are in `[facts]` of `devices/<code>/model.toml`. The tags, the files and the channels follow from them by the rules in `vendors/xgimi/xgimi.toml`, and a model says only what is different ([devices/README.md](../../devices/README.md)).

## What stays on GitHub

`releasePrune` keeps the Latest release, every release whose tag is no version (the channels, `index` and the pages of the waves), every release that a live file or a link in `-Ptexts` names, and for each line the newest stable, the current beta and the one before it. The installer keeps its two newest versions. All else goes, drafts too, also the page of a wave that is one: then its number is free again. On the page of an older wave the links to releases that have gone answer with 404.

```sh
./gradlew releasePrune -Ptexts=<public repository>,<site>/content '-Pbut=*/test/*,*/releases.json,*/catalog-v2.json,*/restore.json'      # shows what stays and what goes
```

Save what goes first: every file and the release.json, and INDEX.tsv with `repo tag asset size sha256`. The same with `GH_TOKEN` and `-Parchive=INDEX.tsv` deletes a release with its tag, and only one whose files INDEX.tsv has with the size and the digest of GitHub.

After a release `./gradlew releaseOffersCheck` asks what users really get ([docs/RELEASE.md](../../docs/RELEASE.md#what-users-really-get)), and `./gradlew modelsTable` writes the tables of the projectors in the READMEs and in the guides. `./gradlew :release:releaseKnown -Pto=FILE` writes every version that is out or was. The plan of the images counts by it.
