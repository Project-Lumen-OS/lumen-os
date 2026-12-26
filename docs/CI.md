# Continuous integration

| workflow | who starts it | where | what it does |
|---|---|---|---|
| [check](../.github/workflows/check.yml) | every pull request, every commit of `main` | runners of GitHub | the wrapper and the guards of the tree, every check of `image-plan` that needs no input, the host tests with their mutants, every package of every app |
| [image](../.github/workflows/image.yml) | a person with write access here, or a private repository by a call | the computers of the project, or your own | builds images: plan, common part, some jobs with about four images each, report |
| [release](../.github/workflows/release.yml) | a person with write access here | runners of GitHub, which start each stage on the computer of the project that publishes | take, release, ota, live-catalogue, each behind an approval of the owner. **Not connected yet**: the form of the private repository names no commit, and no computer has the token that publishes |
| [stage](../.github/workflows/stage.yml) | only a call from the private repository of the project | the computers of the project | one stage of a release, after it has asked GitHub about the approval itself |

Whoever only visits or forks this repository sees the buttons nowhere: GitHub shows them to people with write access. A pull request runs only `check`, and `main` reads no cache. A merge waits for the checks `tree`, `images` and `host-tests`. The last one answers for every row of the workflow, so a new row needs no change in the settings of GitHub. Every action is pinned by its commit, and no workflow here may write. This repository has no runner of its own and must never get one: a pull request could run its code there.

**The computer with the keys is no runner either, and never becomes one.** No workflow and no other computer has a way to it. What needs a signature is laid into a folder, a person starts a program over there, and that program takes the questions and brings the answers, see [Signatures](#signatures).

## What a pull request runs

Every row of `check` runs for every pull request, and Gradle decides what there is to do in it: a task whose files, tools and options are those of `main` takes the answer that `main` has left in the cache. There is no list of folders that somebody would have to keep.

| a change of | runs again |
|---|---|
| a document | the guards of the tree, and the few tests that name this document |
| a translation | the guards, and the resources and packages of the apps that have the text. No Java is compiled |
| one app | its packages, its tests and mutants, and the tests of others that read its files |
| a shared module, such as `lumen-hdmi` | the same for every app that has it |
| a table of the models | the checks of image-plan that read the real tables, and the scripts that do |
| `build-logic`, `image-plan/packaging-tasks` | everything that these plugins run, because they are an input of each of their tasks |

An Android base is never built there, and no image. The guards and a few checks look at the whole tree or at the computer itself and keep no answer. They take some seconds each.

Beside the rows a pull request has the job `store-modules`: whether a change of Lumen Core or of a shared module breaks a module of Lumen Store ([TESTING.md](TESTING.md)). A merge does not wait for it, because the modules follow such a change afterwards.

For this a task must not read what it has not declared. The suites of image-plan get a copy with the declared files alone, so a file that nobody has declared is not there. The build script of a module names every file that its tests open.

**`main` believes no kept answer.** It restores no results of tasks, and its Gradle gets `--rerun-tasks`. So whatever is pushed to `main` is asked everything, also when the next push comes while its run is still going, and an answer that was kept by mistake is seen there at the latest. Only `main` writes the caches. `ciContracts` holds the workflow to all of this. The images of a beta or a stable are only made of a commit whose `check` on `main` has ended well.

## On the computers of the project

Actions, image, Run workflow, only in `Project-Lumen-OS/lumen-os` and only from `main`. `target` takes one word of the list, `models` several (`g0111 g0063 family-titan`). A model has one image for all of its stocks. The job `ask` checks the form on a runner of GitHub and names the commit. Then GitHub asks the owner for his approval in the environment `lumen-build`: the title of the run has every field, the job `lumen` the full commit, and exactly this commit is built, wherever `main` is by then. The job `lumen` starts the form of the private repository `lumen-infra`, waits for its end and shows the same table here, without a log and without the names of the computers. Whoever cancels it here cancels it there.

**No image is made on a runner of GitHub**, and none is an artifact here: whatever a run of a public repository leaves can be downloaded by everybody, and an image has the whole Android base in it. The bases are not public ([BASE.md](BASE.md)). The finished images stay on the computers of the project, a report has only their SHA-256.

What the owner sets up once:

| | |
|---|---|
| environments of this repository | `lumen-build`, and for the stages of a release `lumen-take`, `lumen-release`, `lumen-ota`, `lumen-live-catalogue`: the owner as required reviewer, only the branch `main`, administrators may not bypass |
| secret `LUMEN_INFRA_TOKEN` | in `lumen-build`, and later in the environment of each stage that is connected. Never a secret of the whole repository. A fine-grained token of the owner for `lumen-infra` alone, with **Actions: read and write** and nothing else, for 90 days |

Without the secret the job says so in one line and starts nothing. The forms of the private repository work without it. Without a reviewer GitHub would let everybody with write access through, so the job also asks whether somebody has approved it, and else does not start anything.

## With computers of your own

You need a **private** repository of the same owner as your fork or this repository, because GitHub gives the runners of a form to a called workflow only then.

1. `./gradlew :image-plan:imageForms -PimageForms=<repository>/.github/workflows -PimageFormsWrite=true` writes the two forms there, and the list of the models into `image.yml` here. Change `Project-Lumen-OS/lumen-os` in them to your fork, and the label if yours has another name. Without the second property the task only compares, and the words of the list come from [registry.toml](../image-plan/registry.toml). A form that is behind does no harm: the field `models` takes every word, and the plan refuses what the sources do not have.
2. Bring the Android bases to your runners. This repository does not give them out. Either every runner has them in its `LUMEN_CACHE` already, or your private repository has them in a release `build-inputs-1`, under the names of `inputs.lock`: [bases.sh](../image-plan/ci/bases.sh) takes them from there with the token of the run. An image on a base that you have built yourself is made with `./gradlew image -Pbase=…` ([SELFBUILD.md](../image-plan/SELFBUILD.md)), the workflow does not do that.
3. Give your runners the label `lumen-infra`, and one of them `lumen-infra-common`: it runs the jobs `plan` and `common`, which alone may write what all others take, the shared cache and the seed. If other people may start builds too, give that runner an account of its own. The runners need these variables:

| variable | |
|---|---|
| `JAVA_HOME` | JDK 21, needed |
| `LUMEN_IMAGE_RUNNER` | `r_1`, `r_2` and so on, one name for each computer, needed |
| `LUMEN_IMAGE_STATE` | a directory of this computer where running images hold their place, needed |
| `LUMEN_IMAGE_STORE`, `LUMEN_IMAGE_STORE_MIB` | a directory for the finished images, by their SHA-256, and its limit (40960). One for all computers. Without it an image is made, compared and thrown away |
| `LUMEN_IMAGE_POOL` | a directory with one table for each computer, `runner seen slots memory-mib disk-mib free-disk-mib bases`, not older than 15 minutes. The plan counts the free places in it. Without it the computer of the plan is the only one |
| `LUMEN_HANDOVER` | the folder for the questions to the computer with the keys, needed for a beta or a stable. One for all computers |
| `LUMEN_CACHE` | where `fetchInputs` keeps what Git cannot hold, the bases too, needed |
| `LUMEN_BUILD_CACHE`, `LUMEN_SHARED_CACHE` | results of tasks on this computer, and for all of them, see [CACHE.md](../image-plan/CACHE.md) |
| `LUMEN_SEED` | a directory for all computers that `plan` writes and the later jobs read: the history of `main`, the downloads of Gradle and the compiled build scripts, see [seed.sh](../image-plan/ci/seed.sh). It keeps the newest four files of each kind, up to about 3 GB. A stage of a release never takes it |
| `LUMEN_GRADLE_HOME`, `LUMEN_WORKERS` | an unpacked Gradle in the place of the wrapper, tasks at a time (2) |
| `LUMEN_GRADLE_USER_HOME` | a Gradle home that stays. Only for somebody who builds alone: a job could leave something in it for the next one |

The one that publishes has the label `lumen-infra-publish` and two more:

| variable | |
|---|---|
| `LUMEN_RELEASES` | a directory for the work of the releases, with room for five times each image |
| `LUMEN_PUBLISH_TOKEN_FILE` | a file of the mode 600 with a token that may write releases. **Without it nothing goes out**: every stage but `take` is refused before it uses its approval. It is on this one computer and in no secret of GitHub |

It also needs what `./gradlew doctor -Prelease=true` asks for.

The form has these fields:

| field | |
|---|---|
| `target` or `models` | one word of the list, or several in the text field. A family, a brand and `all` take the supported models, the report names every other one with its reason |
| `kind` | `check` is built and goes nowhere. `trial` is signed, for our own projectors alone, and tries the version that comes next ([RELEASE.md](RELEASE.md#a-trial)). `beta` and `stable` have their version inside, which needs a decision in `candidates` of the model |
| `delivery` | for a beta or a stable: `as_allowed`, `live` or `ota`. Lumen Live is a way of delivery and no kind |
| `version` | `auto`. A stable needs its number, and three numbers raise that of a beta. `trial2` is the second trial of a version |
| `revision` | a commit or tag **on `main`** of the public repository. Anything else is refused before its code runs. One from before the bases went into the private repository needs a runner that has them already |
| `repeat` | the number of an earlier run: only the images that it did not finish |

## What the jobs do

`plan` checks the commit, the tables of every model and the form, counts the computers and says which images are made and by which job. `common` makes the packages once. `image` makes the images of its job: it asks its computer for 12 GB of memory, and then the image is made in a tmpfs, or two or three at a time for 8 GB more each. A computer without that much gives 14 GB of disk and 3 GB of memory and makes one after the other there, and the job waits up to 30 minutes for them. So does every second attempt of a job. The disk is the slow part: an image writes 5.8 GB on its way, and the disk of a small computer takes that for some images and then falls to a tenth of its speed. It brings the bases out of the private repository if the store of the runner lacks them, takes the signed files of a trial, a beta or a stable, runs `images -Pmodels=…`, compares the packages with those of `common` and lays each image into the store as soon as it is made. `report` compares every result with the plan and gives one table: model, computer, minutes, SHA-256.

**What a commit needs is done once.** Only `plan` asks GitHub for sources, and only for what its computer does not have yet. It leaves the history in one file, and git proves each source by the commit when a later job unpacks it. A later job goes to GitHub only if that file is not there. `plan` and `common` keep every result of a task, so nobody compiles the build again. The images of one base and one version stand in one job, which reads the tree of the base once. The jobs take about as long as each other, and there are more jobs than computers if there are many images, so a slow computer takes fewer. If one goes away its jobs go to the others. Only the one with the label `lumen-infra-common` cannot be replaced: it has the seed and the store too.

Every job begins in an empty folder with an empty home. What it takes from an earlier job or run is a source that its commit proves, a library that is compared with its digest, or something that `plan` or `common` have made out of a commit of `main`. For a build that takes nothing from anybody see [CACHE.md](../image-plan/CACHE.md#a-clean-build).

A job depends only on the commit, the plan and the artifacts before it. So **Re-run failed jobs** makes just what failed, for as long as GitHub keeps the artifacts (14 days). An image that fails or waits does not stop the others of its job, and the next attempt takes over those that are done. For another commit use `repeat`.

For a beta or a stable `plan` also asks GitHub whether `check` of this commit ended well on `main`, and which versions of each model are out (`releaseKnown`). The version of an image has to be the next one, and its code above all of them. A version that was withdrawn keeps its number.

## Signatures

An image is packed with files that are signed already ([README of image-plan](../image-plan/README.md#signed-files)), so the signature comes before the image and not behind it. The job `image` of a beta or a stable works out which files need one, and lays them into `LUMEN_HANDOVER`. A model whose answer is there goes on. For the others the job ends with `waits for its signature`, and the report names every image that does.

```sh
# on the computer with the keys, out of the archive that signerArchive makes (tools/sign)
java -jar lumen-signer/signer.jar HOST:HANDOVER --work DIR --keys DIR --check     # what is asked, signs nothing
java -jar lumen-signer/signer.jar HOST:HANDOVER --work DIR --keys DIR
```

Then **Re-run failed jobs** of the same run finds the answers. A question is named by its content, so the same files are never asked twice. No job waits on a runner meanwhile.

The answer is believed by nobody: the build holds each file to the unsigned one and to the public certificates, and only Lumen Home may have one file more, the key of the film database. That key is with the other ones and on no runner.

## A release

The report of a beta or a stable ends with one word, `<run>.<40 signs of a digest>`: the run that made the images, and a digest of the plan and of every image. `release` takes it, and the title of its run shows it. So the owner sees at every stage which images he approves, in the environments `lumen-take`, `lumen-release`, `lumen-ota` and `lumen-live-catalogue`. `from` goes on at a later stage, when the ones before it are done for the same images.

| stage | what it does | what it may wait for |
|---|---|---|
| `take` | copies the images out of the store, makes the update packages, notes and sums, and tries the publication without publishing | the signature of the update packages, then that of the sums |
| `release` | puts the files of each model on GitHub and downloads them again | |
| `ota` | offers them to installed systems. A stable goes to its beta channel first and then to the stable one | the signature of the stable channel |
| `live-catalogue` | makes the lists of Lumen OS Live out of what is out now | their signature |

These are the steps of [tools/release](../tools/release/README.md), the same ones that a person starts by hand ([RELEASE.md](RELEASE.md)). A stage that only waits for a signature gives its approval back and ends. Start `signer.jar` there, and then the form `stage` of the private repository with the same number, or `release` again: it goes on where it was.

A stage on the computer that publishes believes nothing that it is told. It asks the public API, and goes on only if

* the run is `release.yml` of this repository, started by hand on `main`, from a commit of `main`, not cancelled and not repeated,
* its title is about exactly these images, whose digest is worked out anew,
* the environment of this stage was approved by somebody in `APPROVERS` of [Approval.kt](../image-plan/ci/src/org/lumen/ci/imagerun/Approval.kt), by his login and his number,
* the approval is not older than 24 hours and was not used before,
* the run that made the images is `image.yml` of the private repository on `main`, called `image.yml` of `main` here, and ended well,
* nothing that is out by now speaks against these versions, and this computer has `LUMEN_PUBLISH_TOKEN_FILE`.

All these rules are those of **one commit** of `main`, which the owner has written into the form of the private repository. A change of `main` alone changes none of them, and images from an older commit are judged by them too. A stage goes on only from earlier stages that were judged by the same commit. The gate takes nothing that another job has written: its Gradle comes from the address in the wrapper, compared by its digest, and without a cache. It compares its own copy of each image with the accepted one, and only that copy goes on.

A stable follows a published beta of the same model, its code is above every known one, and `stable-admitted.tsv` has to name the model. `live-starts.tsv` says which stocks Lumen Live may start, `revisions.tsv` what may be written for good. The registry says of each model whether it takes part in a Beta and by which way it goes out (`decision` and `flow` in `registry.toml`).

## Without GitHub

```sh
./gradlew :image-plan:imageRunTest
./gradlew :image-plan:imageRehearsal '-PimageForm={"models":"g0111"}' [-PimageReal=yes] [-PimageReleaseToo=yes]
```

`imageRunTest` presses both buttons and runs the gate of every stage with neutral files, also with wrong approvals and without a signature. The steps behind the gate have tests of their own, `./gradlew :release:check`. `imageRehearsal` reads the workflows and the forms themselves and runs their jobs, conditions and bash lines on this computer, each in a checkout of its own. Without `-PimageReal=yes` everything is neutral and no image is made. With it the jobs make a real one, without network unless `LUMEN_OFFLINE=no` is set, so give them what this computer has already: `ANDROID_HOME`, `LUMEN_CACHE` with the inputs and `LUMEN_GRADLE_USER_HOME`. Not the same as on GitHub: the choice of the runner, its limits, the steps that ask Git or GitHub, the approval itself, and `hosted.sh`. A real beta ends there where it needs its signature, and the stages of a release are rehearsed with neutral files alone.
