# From an image to a release

`./gradlew image` ends with an image that is not signed. A projector does not take it. Between it and a release are more stages, and only the maintainers have the keys for them.

The packages are signed before the image is packed, not behind it: `signOrder` says which files need a signature, the computer with the keys gives them back, and `image -PsignedFiles=<directory>` proves that they are the same files and packs them.

| stage | what it does | state |
|---|---|---|
| image | the packages, the system layer and the base become one image, and the checks ask it ([BUILD.md](BUILD.md)) | works. Our bases are not public, everybody else needs one of his own |
| review | a person looks at every path that the image changes. A release differs in nothing from what was reviewed | works |
| sign | packages and APEX modules get the keys of their model. The build orders the files and proves what comes back ([README of image-plan](../image-plan/README.md#signed-files)) | works, in one way for every model. The computer with the keys runs [tools/sign](../tools/sign/README.md) |
| ota | the update package, its signature and the file that installed systems ask for an update | works, [below](#from-the-signed-images-to-the-publication) |
| release | the files, the sums and the notes on GitHub, then the channels by which installed systems hear of them, and for a stable its stable channel | works, below |
| live-catalogue | Lumen OS Live offers the version for the stocks that it may start | works, `liveCatalogue` below |

The way of a release is the button `release` on GitHub ([CI.md](CI.md#a-release)): one press of the owner builds, asks for the signatures, publishes and looks at what users get. It waits for a green `check` on `main` and, for a beta or a stable, a green `thorough` of the commit, and without them nothing goes out. The tasks below are the same steps on one computer, for whoever has to look into one of them or repairs something.

## From the signed images to the publication

One computer takes the signed images of all models that get a beta through these steps. It goes as far as each model gets, with up to three of them on their way at the same time, and goes on from there when it is started again. Every step is described in [tools/release/README.md](../tools/release/README.md).

```sh
./gradlew doctor -Prelease=true                                  # what this computer lacks for a release
./gradlew releaseCheck                                           # the table of the next betas against the models
./gradlew releaseRun -Pwork=<dir> -Pimages=image-plan/build/images     # update packages, notes, sums, a dry run. Publishes nothing
./gradlew releaseStatus -Pwork=<dir>                             # how far each model is and what it waits for
./gradlew releaseGo -Pwork=<dir> -Pmodel=g0111 -Ptag=<tag> -Pcommit=<commit>    # a person lets one model go
GH_TOKEN=... ./gradlew releasePublish -Pwork=<dir>               # what has its go, and nothing else
GH_TOKEN=... ./gradlew liveCatalogue -Pwork=<dir> -Phandover=<dir> -Preally=true      # the lists of Lumen OS Live. Without -Preally it only shows, with -Pmodels the rows of all other models stay
./gradlew releaseOffersCheck -Pmodels=g0111 -Pwait=20            # what users of this model really get now, red if it is not this release
```

`-Pmodels=g0111,g0063` narrows most of them. `releaseAgain` forgets a step, and `releaseWithdraw` takes a bad beta back.

### What the computer with the keys is asked

It is no part of a build and no runner, and nobody can call it. Whoever needs a signature lays the files into one folder, `-Phandover=<dir>` or `LUMEN_HANDOVER`, and ends. For a run of the button that computer finds the question by itself, asks GitHub whether the owner has pressed it, and answers, and the next start waits some minutes for that if it has to ([CI.md](CI.md#signatures)). For everything else a person starts `signer.jar` there. It opens the connection, shows what is asked, signs it and brings the answers ([tools/sign](../tools/sign/README.md)). The same command as before then goes on, after it has held each signature to the public certificates. There are five questions:

| question | who asks | what is signed |
|---|---|---|
| files | the image of a beta or a stable, before it is packed | packages and modules, and Lumen Home gets the key of the film database |
| digests | `releaseRun`, `trialUpdate`, `wayBack` | the update package |
| sums | `releaseRun`, `trialUpdate`, `wayBack` | `SHA256SUMS` and the channel files, for a stick its one file |
| stable | `releaseStable` | the file of a stable channel |
| catalogue | `liveCatalogue` | the three lists |

### What users really get

The releases on GitHub are the one place that says which versions of a model are out. Nobody writes a second table of them. What people are offered follows from them by the rules in the class `Released`, and the lists of Lumen OS Live are made of it:

| a user asks | he gets | who writes it |
|---|---|---|
| GitHub | the release with its image and the signed sums | `releasePublish` |
| the updater of an installed system | what the channel files name: the stable one, and with the switch Beta the newer of both | `releasePublish`, `releaseStable`, `releaseWithdraw` |
| Lumen OS Live | the version that the channels name, on the stocks that `[release]` of the model opens, and an installation for good where it says `live`. A model without updates gets its newest release. Live is no channel of its own | `liveCatalogue` |
| the site | the newest stable and beta of GitHub, and the stocks from the lists of Lumen OS Live | the site itself, within a day |

If a publication breaks off between the release and its channel, everybody stays at the version that the channel names, Lumen OS Live too. The same call of `releasePublish` goes on from there. A version that was taken back is offered nowhere. A model whose releases do not fit together keeps its rows in the lists, `liveCatalogue` says `STAYS` with the reason, and the other models do not wait for it.

`releaseOffers` asks all four places as a user does, for every model and for every version of a program that is still in use: the three lists of Lumen OS Live, the updater with and without Beta, the oldest apps, and older systems that ask for their channel at another place (`channels_before` in `[catalog]`). It needs no key and no token, and changes nothing. Without a token GitHub answers sixty questions in an hour to one address, which is enough for five times. `releaseOffersCheck` is the same and red if an answer is another one than the rules give. It is the last step of a release and can be started on any day.

```sh
./gradlew releaseOffers -Pto=offers.tsv                          # everything as a table
./gradlew releaseOffersCheck -Pmodels=g0111,g0063 -Psources=ota,live -Pwait=20 -Preport=offers.md
```

An answer is `right`, `wrong`, or `late`: a stock that came after the release is named by the next one, and the site may take a day.

### The page of a wave

Everything that has come out together has one page for people: the pre-release `wave-<number>` among [the releases](https://github.com/Project-Lumen-OS/lumen-os/releases). In Russian and then in English it says what is new for all of its projectors, what is new for some of them, which ones have their first beta, and it has a table with the version, the image and the guide of each. It has no files of its own, and no program reads it. The releases of the models stay where they are and as they are.

GitHub puts its list in the order of the commits and then of the tags, so releases of models can stand above the page. Whoever gives people a link takes the one of the page, or the one that finds all of them: [releases?q=wave](https://github.com/Project-Lumen-OS/lumen-os/releases?q=wave&expanded=true).

The button writes it at the end of the stage `live-catalogue`, when everything else is out. Nobody types its number, GitHub knows it:

* A press whose releases are on a page already, such as one that was started again, makes that page again.
* Else they go on the newest page, if that is younger than three days and has no other version of these models. So several presses fill one page, and a model that is late joins it.
* Else they begin the next page.

The page is made anew each time, out of what is out and of the notes of the commit that each release was made from. So a text that somebody types into it is lost with the next press. Its last line, which the browser does not show, has the tags of its releases: without that line the page stays as it is, and the next press begins another one. `releaseWithdraw` takes a release off its page, and a page with no other release becomes a draft.

If the page cannot be written, the stage and the report of the run say so, and the run stays green: users have everything by then. A person looks at the page or writes it himself, with the models of the wave:

```sh
./gradlew wavePage -Pmodels=g0111,g0063                          # shows the page with the newest releases of these models, and the number that it gets. Needs no token
GH_TOKEN=... ./gradlew wavePage -Pmodels=g0111,g0063 -Preally=wave-12
```

A press for Lumen Store and a trial have no page.

### From a beta to a stable

Moving a build from beta to stable is a decision about this model and this build. The files stay where they are, and a beta keeps its name.

```sh
./gradlew releaseStable -Pmodel=g0111 -PimageVersion=1.0.12-beta3 -Pwork=<new dir> -Phandover=<dir>                    # shows what it would do
GH_TOKEN=... ./gradlew releaseStable -Pmodel=g0111 -PimageVersion=1.0.12-beta3 -Pwork=<dir> -Phandover=<dir> -Preally=<tag>
```

The stable channel of a model with a table `[ota]` opens only after a real update over the air on this projector. Nobody has to write one down: `releaseStable` asks the public numbers of the statistics server, where a projector counts that has come from one version to the next this way, and says what it has found. The dry run of a stable asks the same before anything goes out. Who has watched an update himself can add a row to `devices/<model>/install/OTA_RESULTS.tsv`, test `T7`. It has five cells with a tab between them: the test, `pass` or `fail`, the day as `2026-11-03`, the build and a note. The last row comes before the numbers, so a `fail` closes the channel until somebody has seen a good update.

It takes only what the beta channel of the model offers now, and nothing below the stable that is out. The release becomes a normal one, the stable channel gets the file of the beta channel with another word in `channel`, and `liveCatalogue` follows. A version without a mark, `1.0.12`, goes out through `releaseRun` like a beta, and `releasePublish` makes it the stable at the end.

### The OTA tools

An update package is made and proven by two programs of Android, `delta_generator` and `ota_extractor`. They are the input `ota-tools` of `inputs.lock`. The project does not give the file out, it lies in the release `build-inputs-1` of the private repository beside the bases. Whoever has it, says once where:

```sh
./gradlew fetchInputs -Pinputs=ota-tools -PlumenInputs=<directory with the file>
```

The steps of a release take the two programs from there, unless the variables `DELTA_GENERATOR` and `OTA_EXTRACTOR` name others. Without them no package is finished and none is accepted. They come out of the sources of the `arm64` base ([BASE.md](BASE.md)), and the second command packs them and prints the row for `inputs.lock`:

```sh
./gradlew buildBase -Pbase=arm64 -PbaseTargets=delta_generator,ota_extractor -PbaseSources=/big/android -PbaseOut=/big/ota-tools
./gradlew otaTools -PbaseOut=/big/ota-tools
```

## The next releases

[wave.tsv](../tools/release/wave.tsv) has a row for each model that gets a release: what is out, what comes next, and whether the next press of the button may take it. Nobody types the versions, and nobody opens a row before a release.

Behind a wave the button makes the change itself, on a branch with a ready link to its pull request. It is what `./gradlew releaseAfter modelsTable` makes: each row whose version is out moves on to the version that comes next, by the same rule that a trial has, and gets the word `press`, the file of the model allows the same version, the files of `changes` that everybody was told go into `CHANGELOG-next.md`, without their notes, and the READMEs get their tables of the projectors. If only a part of the models is out, what is new for the others stays. When it is merged, the button takes the next versions.

**To hold a model back**, write `open` in the last column of its row. Then no beta and no stable of it is built, a family and `all` leave it out, and it stays so until a person opens it again:

```sh
./gradlew releaseNext -Pdecision=press -Pmodels=g0111              # the row and the file of the model allow its next version again. Without -Pmodels all of them, also those that are held back
./gradlew releaseCheck guardNotes
```

A model gets its first row by hand, because that is a decision of its own, and so does a stable: its version, such as `1.0.12`, takes the place of the next beta in the row and in `candidates`.

## Checking build, trial, beta, stable

| | version | who gets it |
|---|---|---|
| checking build | 0.0.0 | whoever has built it. It can differ from the reviewed state, and the build says in what |
| trial | `1.0.12-beta3-trial1` | our own projectors, from a USB stick or with Lumen OS Live, before that beta goes out. Nobody has to decide about it, and it never goes out |
| beta | `1.0.12-beta3` | people who have chosen Beta |
| stable | `1.0.12` | everybody. It follows a beta of the same model that was used on projectors |

**Lumen OS Live is a way to deliver a beta or a stable, no kind of its own.** It starts Lumen OS and leaves the system of the manufacturer as it is. Whether a model can be installed for good is another question. The owner answers all of them for each model by itself, in the table `[release]` of `devices/<model>/model.toml`:

| key | what it says |
|---|---|
| `candidates` | which version of the model may be built, and the word of its row in `wave.tsv` |
| `starts` | the stocks that Lumen OS Live may start |
| `install` | the stocks on which Lumen OS may be installed for good. `InstallModels.java` of the installer is made of it |

One more table in `image-plan` is about what went out:

| table | what it says |
|---|---|
| `published/codes.tsv` | the version code that each package went out with. A lower one is refused, because Android takes none. After Lumen Store has delivered a package an equal one is refused too, see [below](#another-version-of-an-app) |

### A trial

A build for one of our own projectors takes no number of a beta. Its name is that of the version that comes next with `-trial1` behind it, then `-trial2` and so on up to 99. No step of a release knows such a name, and `candidates` can have none. Its image is signed like that of a beta and is asked the same, but for the review: it says in what it is different.

```sh
./gradlew signOrder -Pmodel=g0082 -PimageVersion=1.1.0-beta21-trial1                         # then signedFiles and image, as for a beta. Or the button release with the kind trial, up to the image
./gradlew trialUpdate -Pmodel=g0082 -Pimage=image-plan/build/images/g0082/system.img -Pwork=<new dir> -Phandover=<dir>
./gradlew wayBack -Pmodel=g0082 -PimageVersion=1.1.0-beta21-trial1 -Pwork=<another new dir> -Phandover=<dir>
./gradlew trialLive -Pmodel=g0171 -Pimage=image-plan/build/images/g0171/system.img -Pwork=<new dir>       # beside the stock, with Lumen OS Live
```

`trialUpdate` and `wayBack` leave the folder `lumen-os` in their work folder. It goes onto a USB stick as it is, and the update screen has "Install from a USB stick". Each waits twice for the computer with the keys, and the same command goes on. `trialLive` needs no signature. It leaves the image with the script that starts it from a computer, and a restart brings the stock back. A model without updates over the air has only this way.

`wayBack` is made before anybody installs the trial. It takes the image that everybody has of the release before, byte for byte, and only its package is new, because Android refuses one that is older than the running system. Apps and settings stay. So the projector is back on the published version and not on a copy of it.

The number of a trial is the one below the version that it tries, here 1010020, and both sticks offer 1010021. So an updater of any age takes the trial over 1.1.0-beta20, the next trial and the way back over the trial, and 1.1.0-beta21 itself over all of them. `trialUpdate` asks GitHub whether the version is the next one: after a trial of a later one the projector would miss those between them.

## A projector with one half

The Play 6 (`ota_engine = 'two-areas'`) has no update_engine. The package of its update is the system image itself, compressed, `system.img` in `lumen-os-play6-<version>-nogms-full-ota.zip`, and its image
writes it ([lumen-areas](../apps/core/lumen-areas/README.md)). Nothing in that package waits for a signature, so its queue has no `unsigned` and no `digests`: the signed file of the channel names the
digest of the package and that of the image. There is no package for the difference. `trialUpdate` and `wayBack` make a stick for it like for any other model.

Its stock cannot start a trial, so its row in the list of Lumen OS Live has `start`, out of the table `[start]` of its model.toml: the kernel module, its parameters, and the kernels that it was tried with. The
module lies on the release `build-inputs-1`. `liveCatalogue` reads it there, and as long as it does not answer with the size and the digest of `[start]`, the rows of this model stay as they are.

The row goes into the list of the newest apps alone. The apps 1.0.15 to 1.0.17 read that list too and do not know the word: they show the projector with its build and refuse the start before they download
anything. So the app that knows it goes out before the list, and owners of a Play 6 update the app first.

## Version codes

An installed system compares numbers, not names. A version `x.y.z` gives

    x*1000000 + y*10000 + z*100 + n        n = 1 to 49 for a beta, 51 to 98 for a release candidate, 99 for the release

So `1.0.10-beta5` is 1001005 and `1.0.10` is 1001099. One version has room for 49 betas, and the build refuses a fiftieth: raise `z` then. The Z9X and the Play 6 began with small numbers: everything of the Z9X up to `1.0.11-beta1` keeps them, and the releases of the Play 6 up to `1.0.10`. A trial has the number below that of the version that it tries. `version_code` in `[image]` names the rule of a recipe. Examples are in [version_codes.tsv](../image-plan/contracts/version_codes.tsv), and the test of every program that makes or compares a code reads them.

### Another version of an app

Change the app and its version where they are: in its manifest, in the `version` line of its recipe or in `BUILD_VERSION` beside it. No table has a digest of a source or of a package. `matrixCheck` says whether the version is lower than the one that went out.

`published/codes.tsv` stays as it is until a release has the new version. If Lumen Store delivers the package, its row gets the version, a name such as `lumen-store-100` with the serial of the
catalog, and the word `store`, and the same commit raises the version in the sources: Android goes on running the copy of the Store until an image brings a higher one. Behind a press for the Store the button makes this change itself (`storeAfter`), and until it is merged the button plans no image of these models.

### A module or Lumen Core for the Store

The button `release` with the kind `store` brings it out ([CI.md](CI.md#the-store)). Before that, by pull requests:

1. The module, in lumen-modules, with its version and the text for the Store in its `CHANGELOG.md`.
2. Here in [store.toml](../tools/release/store.toml) the commit of lumen-modules that has it, and a table for a module that is new.
3. For Lumen Core its version, where `storeAsk` says it, and what changes for its users in [changes.toml](../apps/LumenProjector/store/changes.toml). The version has to be higher than the one in the images that are out, because the Store offers no other.

`./gradlew :release:storeImages` says from which release on each model can take the Core of the tree.

What a press has laid on the release `store` stays there. If a press ends because a package is there with other bytes, its version has to be raised.

## What went out

[CHANGELOG.md](../CHANGELOG.md) has the changes of each version. What the next one brings stands in [CHANGELOG-next.md](../CHANGELOG-next.md) and [changes](../changes/README.md): whoever changes what users see adds a file there. What a release says to its users is written in [changes/notes.toml](../changes/notes.toml). The images are on the [releases page](https://github.com/Project-Lumen-OS/lumen-os/releases), with `SHA256SUMS` and its signature. The public certificates are in `keys/public` and `devices/<model>/certs`.
