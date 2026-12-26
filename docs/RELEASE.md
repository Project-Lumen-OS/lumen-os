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

There are two doors to the same programs: the tasks below on one computer, and the buttons `image` and `release` on GitHub ([CI.md](CI.md)). The second one is not connected yet.

## From the signed images to the publication

One computer takes the signed images of all models that get a beta through these steps. It goes as far as each model gets, and goes on from there when it is started again. The programs behind the tasks and every step are described in [tools/release/README.md](../tools/release/README.md).

```sh
./gradlew doctor -Prelease=true                                  # what this computer lacks for a release
./gradlew releaseCheck                                           # the table of the next betas against the registry
./gradlew releaseRun -Pwork=<dir> -Pimages=image-plan/build/images     # update packages, notes, sums, a dry run. Publishes nothing
./gradlew releaseStatus -Pwork=<dir>                             # how far each model is and what it waits for
./gradlew releaseGo -Pwork=<dir> -Pmodel=g0111 -Ptag=<tag> -Pcommit=<commit>    # a person lets one model go
GH_TOKEN=... ./gradlew releasePublish -Pwork=<dir>               # what has its go, and nothing else
GH_TOKEN=... ./gradlew liveCatalogue -Pwork=<dir> -Phandover=<dir> -Preally=true      # the lists of Lumen OS Live. Without -Preally it only shows
```

`-Pmodels=g0111,g0063` narrows most of them. `releaseAgain` forgets a step, and `releaseWithdraw` takes a bad beta back.

### What the computer with the keys is asked

It is no part of a build and no runner, and nobody can call it. Whoever needs a signature lays the files into one folder, `-Phandover=<dir>` or `LUMEN_HANDOVER`, and ends. A person starts `signer.jar` on that computer. It opens the connection, shows what is asked, signs it and brings the answers ([tools/sign](../tools/sign/README.md)). The same command as before then goes on, after it has held each signature to the public certificates. There are five questions:

| question | who asks | what is signed |
|---|---|---|
| files | the image of a beta or a stable, before it is packed | packages and modules, and Lumen Home gets the key of the film database |
| digests | `releaseRun` | the update package |
| sums | `releaseRun` | `SHA256SUMS` and the channel files |
| stable | `releaseStable` | the file of a stable channel |
| catalogue | `liveCatalogue` | the three lists |

### From a beta to a stable

Moving a build from beta to stable is a decision about this model and this build. The files stay where they are, and a beta keeps its name.

```sh
./gradlew releaseStable -Pmodel=g0111 -PimageVersion=1.0.12-beta3 -Pwork=<new dir> -Phandover=<dir>                    # shows what it would do
GH_TOKEN=... ./gradlew releaseStable -Pmodel=g0111 -PimageVersion=1.0.12-beta3 -Pwork=<dir> -Phandover=<dir> -Preally=<tag>
```

The first stable of a model with a table `[ota]` needs one more thing: `devices/<model>/install/OTA_RESULTS.tsv` with a row that somebody took a real update over the air on this projector, test `T7`. A row has five cells with a tab between them: the test, `pass` or `fail`, the day as `2026-11-03`, the build and a note. Without it the stable channel is closed.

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

## Checking build, beta, stable

| | version | who gets it |
|---|---|---|
| checking build | 0.0.0 | whoever has built it. It can differ from the reviewed state, and the build says in what |
| beta | `1.0.12-beta3` | people who have chosen Beta |
| stable | `1.0.12` | everybody. It follows a beta of the same model that was used on projectors |

**Lumen OS Live is a way to deliver a beta or a stable, no kind of its own.** It starts Lumen OS and leaves the system of the manufacturer as it is. Whether a model can be installed for good is another question. The owner answers all of them for each model by itself, in the table `[release]` of `devices/<model>/model.toml`:

| key | what it says | table in `image-plan` that is made of it |
|---|---|---|
| `candidates` | which version of the model was released for a build | `registry.toml` |
| `starts` | the stocks that Lumen OS Live may start | `ci/live-starts.tsv` |
| `install` | the stocks on which Lumen OS may be installed for good | `revisions.tsv`, and `InstallModels.java` of the installer |

Two more tables in `image-plan` are about what went out:

| table | what it says |
|---|---|
| `ci/stable-admitted.tsv` | the models that may become stable |
| `published/codes.tsv` | the version code that each package went out with. A lower one is refused, because Android takes none. After Lumen Store has delivered a package an equal one is refused too, see [below](#another-version-of-an-app) |

## Version codes

An installed system compares numbers, not names. A version `x.y.z` gives

    x*1000000 + y*10000 + z*100 + n        n = 1 to 49 for a beta, 51 to 98 for a release candidate, 99 for the release

So `1.0.10-beta5` is 1001005 and `1.0.10` is 1001099. One version has room for 49 betas, and the build refuses a fiftieth: raise `z` then. Two models differ. The Z9X began with small numbers, and everything up to `1.0.11-beta1` keeps them. The Play 6 has `x*10000 + y*100 + z`, and a beta has the number of its release. `versionCode` in `registry.toml` names the rule of a recipe. Examples are in [version_codes.tsv](../image-plan/contracts/version_codes.tsv), and the test of every program that makes or compares a code reads them.

### Another version of an app

Change the app and its version where they are: in its manifest, in the `version` line of its recipe or in `BUILD_VERSION` beside it. No table has a digest of a source or of a package. `matrixCheck` says whether the version is lower than the one that went out.

`published/codes.tsv` stays as it is until a release has the new version. If Lumen Store delivers the package, its row gets the version, a name such as `lumen-store-100` with the serial of the
catalog, and the word `store`, and the same commit raises the version in the sources: Android goes on running the copy of the Store until an image brings a higher one.

## What went out

[CHANGELOG.md](../CHANGELOG.md) has the changes of each version. What the next one brings stands in [CHANGELOG-next.md](../CHANGELOG-next.md) and [changes](../changes/README.md): whoever changes what users see adds a file there. What a release says to its users is written in [changes/notes.toml](../changes/notes.toml). The images are on the [releases page](https://github.com/Project-Lumen-OS/lumen-os/releases), with `SHA256SUMS` and its signature. The public certificates are in `keys/public` and `devices/<model>/certs`.
