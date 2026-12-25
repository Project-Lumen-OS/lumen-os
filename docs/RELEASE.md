# From an image to a release

`./gradlew image` ends with an image that is not signed. A projector does not take it. Between it and a release are more stages, and only the maintainers have the keys for them.

The packages are signed before the image is packed, not behind it: `signOrder` says which files need a signature, the computer with the keys gives them back, and `image -PsignedFiles=<directory>` proves that they are the same files and packs them.

| stage | what it does | state |
|---|---|---|
| image | the packages, the system layer and the base become one image, and the checks ask it ([BUILD.md](BUILD.md)) | works. Our bases are not public, everybody else needs one of his own |
| review | a person looks at every path that the image changes. A release differs in nothing from what was reviewed | works |
| sign | packages and APEX modules get the keys of their model. The build orders the files and proves what comes back ([README of image-plan](../image-plan/README.md#signed-files)) | works, in one way for every model. The computer with the keys runs [tools/sign](../tools/sign/README.md) |
| release | the files, the sums and the notes on GitHub | not in Gradle yet, `tools/release` |
| ota | the update package, its signature and the file that installed systems ask for an update | not in Gradle yet, `release/ota` |
| live-catalogue | Lumen OS Live offers the version for the stocks that it may start | not in Gradle yet, the new workflow only rehearses it |

The workflow `release.yml` has these stages in this order. Each one needs somebody who lets it go, and today each one ends with `not connected yet`. [tools/release/README.md](../tools/release/README.md) describes the scripts that do the work until then. `tools/release/wave.py` runs those of the stages
release and ota for all models that get a beta, and stops where a signature or a person is needed.

## Checking build, beta, stable

| | version | who gets it |
|---|---|---|
| checking build | 0.0.0 | whoever has built it. It can differ from the reviewed state, and the build says in what |
| beta | `1.0.12-beta3` | people who have chosen Beta |
| stable | `1.0.12` | everybody. It follows a beta of the same model and stock that was used on projectors |

**Lumen OS Live is a way to deliver a beta or a stable, no kind of its own.** It starts Lumen OS and leaves the system of the manufacturer as it is. Whether a model can be installed for good is another question. The owner answers all of them for each model by itself, in the table `[release]` of `devices/<model>/model.toml`:

| key | what it says | table in `image-plan` that is made of it |
|---|---|---|
| `candidates` | which version of which stock was released for a build | `registry.toml` |
| `starts` | the stocks that Lumen OS Live may start | `ci/live-starts.tsv` |
| `install` | the stocks on which Lumen OS may be installed for good | `revisions.tsv`, and `InstallModels.java` of the installer |

Two more tables in `image-plan` are about what went out:

| table | what it says |
|---|---|
| `ci/stable-admitted.tsv` | the pairs of model and stock that may become stable |
| `published/codes.tsv` | the version code that each package went out with. A lower one is refused, because Android takes none. After Lumen Store has delivered a package an equal one is refused too, see [ADDING_A_MODEL.md](../image-plan/ADDING_A_MODEL.md) |

## Version codes

An installed system compares numbers, not names. A version `x.y.z` gives

    x*1000000 + y*10000 + z*100 + n        n = 1 to 49 for a beta, 51 to 98 for a release candidate, 99 for the release

So `1.0.10-beta5` is 1001005 and `1.0.10` is 1001099. One version has room for 49 betas, and the build refuses a fiftieth: raise `z` then. Two models differ. The Z9X began with small numbers, and everything up to `1.0.11-beta1` keeps them. The Play 6 has `x*10000 + y*100 + z`, and a beta has the number of its release. `versionCode` in `registry.toml` names the rule of a recipe. Examples are in [version_codes.tsv](../image-plan/contracts/version_codes.tsv), and the test of every program that makes or compares a code reads them.

## What went out

[CHANGELOG.md](../CHANGELOG.md) has the changes of each version. What the next one brings stands in [CHANGELOG-next.md](../CHANGELOG-next.md) and [changes](../changes/README.md): whoever changes what users see adds a file there. What a release says to its users is written in [changes/notes.toml](../changes/notes.toml). The images are on the [releases page](https://github.com/Project-Lumen-OS/lumen-os/releases), with `SHA256SUMS` and its signature. The public certificates are in `keys/public` and `devices/<model>/certs`.
