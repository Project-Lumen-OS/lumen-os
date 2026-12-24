# Continuous integration

| workflow | who starts it | where | what it does |
|---|---|---|---|
| [check](../.github/workflows/check.yml) | every pull request, every commit of `main` | runners of GitHub | the wrapper and the guards of the tree, every check of `image-plan` that needs no input, the host tests with their mutants |
| [image](../.github/workflows/image.yml) | a person with write access, here or in his fork, or a private repository by a call | runners of GitHub, the computers of the project, or your own | builds images: plan, common part, one job for each image, report |
| [release](../.github/workflows/release.yml) | a person with write access here | runners of GitHub, which start each stage on the computers of the project | sign, release, ota, live-catalogue, each behind an approval of the owner. **Nothing is connected yet**, every stage ends with that refusal |
| [stage](../.github/workflows/stage.yml) | only a call from the private repository of the project | the computers of the project | one stage of a release, after it has asked GitHub about the approval itself |

Whoever only visits or forks this repository sees the buttons nowhere: GitHub shows them to people with write access. A pull request runs only `check`, without a cache that `main` would read. Every action is pinned by its commit, and no workflow here may write. This repository has no runner of its own and must never get one: a pull request could run its code there.

## Build an image in your fork

Actions, image, Run workflow, `where` = `github`. `target` takes one word of the list, `models` several (`g0111 g0063 family-titan`), `stock` one exact version or `all`. The report names what was refused and why. The images are the artifacts `bytes-<model>-<stock>` for 7 days, unsigned and with the version 0.0.0.

A runner of GitHub has 4 cores, 16 GB of memory and promises 14 GB of disk. One image alone wants 14 GB, so [hosted.sh](../image-plan/ci/hosted.sh) first takes away the SDKs that nobody needs here. One image fits on a runner at a time, four run beside each other. All supported images in one start are possible but slow, use computers of your own for that.

## On the computers of the project

The same button with `where` = `lumen`, only in `Project-Lumen-OS/lumen-os` and only from `main`. The job `ask` checks the form on a runner of GitHub and names the commit. Then GitHub asks the owner for his approval in the environment `lumen-build`: the title of the run has every field, the job `lumen` the full commit, and exactly this commit is built, wherever `main` is by then. The job `lumen` starts the form of the private repository `lumen-infra`, waits for its end and shows the same table here, without a log and without the names of the computers. Whoever cancels it here cancels it there. A beta or a stable is built only this way.

What the owner sets up once:

| | |
|---|---|
| environments of this repository | `lumen-build`, and for the stages of a release `lumen-sign`, `lumen-release`, `lumen-ota`, `lumen-live-catalogue`: the owner as required reviewer, only the branch `main`, administrators may not bypass |
| secret `LUMEN_INFRA_TOKEN` | in `lumen-build`, and later in the environment of each stage that is connected. Never a secret of the whole repository. A fine-grained token of the owner for `lumen-infra` alone, with **Actions: read and write** and nothing else, for 90 days |

Without the secret the job says so in one line and starts nothing. `where` = `github` and the forms of the private repository work without it. Without a reviewer GitHub would let everybody with write access through, so the job also asks whether somebody has approved it, and else does not start anything.

## With computers of your own

You need a **private** repository of the same owner as your fork or this repository, because GitHub gives the runners of a form to a called workflow only then.

1. `./gradlew :image-plan:imageForms -PimageForms=<repository>/.github/workflows -PimageFormsWrite=true` writes the two forms there, and the list of the models into `image.yml` here. Change `Project-Lumen-OS/lumen-os` in them to your fork, and the label if yours has another name. Without the second property the task only compares, and the words of the list come from [registry.toml](../image-plan/registry.toml). A form that is behind does no harm: the field `models` takes every word, and the plan refuses what the sources do not have.
2. Give your runners the label `lumen-infra`, and one of them `lumen-infra-common`: it runs the job `common`, which alone may write into the shared cache. If other people may start builds too, give that runner an account of its own. The runners need these variables:

| variable | |
|---|---|
| `JAVA_HOME` | JDK 21, needed |
| `LUMEN_IMAGE_RUNNER` | `r_1`, `r_2` and so on, one name for each computer, needed |
| `LUMEN_IMAGE_STATE` | a directory of this computer where running images hold their place, needed |
| `LUMEN_IMAGE_STORE`, `LUMEN_IMAGE_STORE_MIB` | a directory for the finished images, by their SHA-256, and its limit (40960). One for all computers |
| `LUMEN_IMAGE_POOL` | a directory with one table for each computer, `runner seen slots memory-mib disk-mib free-disk-mib bases`, not older than 15 minutes. The plan counts the free places in it. Without it the computer of the plan is the only one |
| `LUMEN_IMAGE_RELEASES` | the list of the known releases, needed for a beta or a stable: `tag model stock kind version code state` |
| `LUMEN_CACHE` | where `fetchInputs` keeps what Git cannot hold |
| `LUMEN_BUILD_CACHE`, `LUMEN_SHARED_CACHE` | results of tasks on this computer, and for all of them, see [CACHE.md](../image-plan/CACHE.md) |
| `LUMEN_SEED` | a directory with the downloads of Gradle. `common` writes it, and every job begins with them in an empty Gradle home. A stage of a release never takes it |
| `LUMEN_GRADLE_HOME`, `LUMEN_WORKERS` | an unpacked Gradle in the place of the wrapper, tasks at a time (2) |
| `LUMEN_GRADLE_USER_HOME` | a Gradle home that stays. Only for somebody who builds alone: a job could leave something in it for the next one |

The form has these fields:

| field | |
|---|---|
| `target` or `models` | one word of the list, or several in the text field. A family, a brand and `all` take the supported pairs, the report names every other one with its reason |
| `stock` | `all`, or one version that every chosen model has |
| `kind` | `check` is built and goes nowhere. `beta` and `stable` have their version inside, which needs a decision in `candidates` of the model |
| `delivery` | for a beta or a stable: `as_allowed`, `computer`, `live` or `ota`. Lumen Live is a way of delivery and no kind |
| `version` | `auto`. A stable needs its number, and three numbers raise that of a beta |
| `revision` | a commit or tag **on `main`** of the public repository. Anything else is refused before its code runs |
| `repeat` | the number of an earlier run: only the images that it did not finish |

## What the jobs do

`plan` checks the commit, the tables of every model and the form, counts the computers and says which images are made. `common` runs `fetchInputs` and `apps` once and fills the build cache. On GitHub it also builds the container of [tools/container](../tools/container) and hands it on, which takes 18 minutes and is kept until its definition changes. `image` asks its computer for 14 GB of disk and 3 GB of memory, waits up to 30 minutes for them, runs `image -Pmodel=… -Pstock=…`, compares the packages with those of `common` and puts the image into the store. `report` compares every result with the plan and gives one table: pair, computer, minutes, tasks made and taken from the cache, SHA-256.

A job depends only on the commit, the plan and the artifacts before it. So **Re-run failed jobs** makes just what failed, for as long as GitHub keeps the artifacts (14 days). For another commit use `repeat`.

## A release

The report of a beta or a stable ends with one word, `<run>.<40 signs of a digest>`: the run that made the images, and a digest of the plan and of every image. `release` takes it, and the title of its run shows it. So the owner sees at every stage which images he approves, in the environments `lumen-sign`, `lumen-release`, `lumen-ota` and `lumen-live-catalogue`. `from` goes on at a later stage, when the ones before it are done for the same images.

A stage on the computers of the project believes nothing that it is told. It asks the public API, and goes on only if

* the run is `release.yml` of this repository, started by hand on `main`, from a commit of `main`, not cancelled and not repeated,
* its title is about exactly these images, whose digest is worked out anew,
* the environment of this stage was approved by somebody in `APPROVERS` of [Approval.kt](../image-plan/ci/src/org/lumen/tracks/imagerun/Approval.kt), by his login and his number,
* the approval is not older than 24 hours and was not used before,
* the run that made the images is `image.yml` of the private repository on `main`, called `image.yml` of `main` here, and ended well.

All these rules are those of **one commit** of `main`, which the owner has written into the form of the private repository. A change of `main` alone changes none of them, and images from an older commit are judged by them too. A stage goes on only from earlier stages that were judged by the same commit. It takes nothing that another job has written: its Gradle comes from the address in the wrapper, compared by its digest, and without a cache. Then `sign` copies each image into a folder of its own and compares that copy with the accepted one, and there it ends today: `not connected yet, it needs its own acceptance`.

Releases of one model go out in the order of their images, and an older one that comes later is refused. A publication with an unknown end stops the queue of its model until a person has looked: `:image-plan:imageQueueClose -PimageModel=<model> -PimageTicket=<number> -PimageLooked=nothing-published`. What waits behind it goes out then.

A stable follows a published beta of the same pair, its code is above every known one, and `stable-admitted.tsv` has to name the pair. `live-starts.tsv` says which stocks Lumen Live may start, `revisions.tsv` what may be written for good. The registry says of each model whether it takes part in a Beta and by which way it goes out (`beta`, `boundary` and `flow` in `registry.toml`).

## Without GitHub

```sh
./gradlew :image-plan:imageRunTest
./gradlew :image-plan:imageRehearsal '-PimageForm={"models":"g0111","stock":"v1.3.38"}' [-PimageReal=yes] [-PimageReleaseToo=yes]
```

`imageRunTest` presses both buttons and runs every stage with neutral files, also with wrong approvals. `imageRehearsal` reads the workflows and the forms themselves and runs their jobs, conditions and bash lines on this computer, each in a checkout of its own. Without `-PimageReal=yes` everything is neutral and no image is made. With it the jobs make a real one, without network unless `LUMEN_OFFLINE=no` is set, so give them what this computer has already: `ANDROID_HOME`, `LUMEN_CACHE` with the inputs and `LUMEN_GRADLE_USER_HOME`. Not the same as on GitHub: the choice of the runner, its limits, the steps that ask Git or GitHub, the approval itself, and `hosted.sh`.
