# Continuous integration

| workflow | who starts it | where | what it does |
|---|---|---|---|
| [check](../.github/workflows/check.yml) | every pull request, every commit of `main` | runners of GitHub | the wrapper, the guards of the tree, the tables of every model, the tests, every package of every app |
| [thorough](../.github/workflows/thorough.yml) | every commit of `main`, every night, or a person with write access here | runners of GitHub | the same anew, without a kept answer, and the mutants and planted faults |
| [image](../.github/workflows/image.yml) | the owner, or a private repository by a call | the computers of the project, or your own | builds images: plan, common part, some jobs with about four images each, report. The button here makes checks alone |
| [release](../.github/workflows/release.yml) | the owner | runners of GitHub, which start each step on the computers of the project | the one button for a trial, a beta and a stable: build, signature, publication, a look at what users get, report. One press is enough. [Below](#a-release) |
| [stage](../.github/workflows/stage.yml) | only a call from the private repository of the project | the computer of the project that publishes | one stage of a release, after it has asked GitHub itself who has pressed the button |

Whoever only visits or forks this repository sees the buttons nowhere: GitHub shows them to people with write access. The buttons `image` and `release` open nothing for them either, only the owner's press counts ([below](#whose-press-counts)). A pull request runs only `check`. A merge waits for the checks `tree`, `images` and `host-tests`. The last one answers for every row of the workflow, so a new row needs no change in the settings of GitHub. Every action is pinned by its commit, and no workflow here may write, but for one job of `release` that puts the next tables on a branch. This repository has no runner of its own and must never get one: a pull request could run its code there.

**The computer with the keys is no runner either, and never becomes one.** No workflow and no other computer has a way to it. What needs a signature is laid into a folder. That computer looks into it by itself, asks GitHub whether the owner has pressed the button for exactly this, signs and brings the answers, see [Signatures](#signatures).

## What a pull request runs

A pull request asks the tests of the modules that its change touches, and makes the packages if it touches an app. Nobody keeps a list for that. A module says what it is made of and what its tests open in its recipe
and its build script, which are the inputs of its tasks too, and [Affected.kt](../build-logic/src/main/kotlin/org/lumen/gradle/Affected.kt) compares the change with them (`./gradlew affected -Psince=origin/main`). A file
that nobody has named, a file that is gone, and a change of the build itself ask everything. What was left out stands on the page of the run. What is asked takes the answer that `main` has left in the cache if its files, tools and options are the same.

| a change of | runs again |
|---|---|
| a document | the guards of the tree, and the few tests that name this document |
| a translation | the guards, and the resources and packages of the apps that have the text. No Java is compiled |
| one app | its packages, its tests, and the tests of others that read its files |
| a shared module, such as `lumen-hdmi` | the same for every app that has it |
| a table of the models | the checks of image-plan that read the real tables, and the scripts that do |
| `build-logic`, `image-plan/packaging-tasks` | everything that these plugins run, because they are an input of each of their tasks |

An Android base is never built there, and no image. The guards and a few checks look at the whole tree or at the computer itself and keep no answer. They take some seconds each.

No row asks what another one asks:

| row | |
|---|---|
| `tree` | the guards of the tree, and what the tables of every model and the sources of the apps have to hold (`guards :image-plan:check`) |
| `images` | the tests of the programs that plan, pack and check an image, and of the workflows that start them (`:image-plan-test:check`) |
| `modules-1` to `modules-3` | the tests of the modules, a third each (`moduleTests -Pshard=1/3`) |
| `apps` | the packages |

A machine of GitHub begins with nothing. So a row that takes every answer out of the cache still needs a minute: for the caches, the programs of Ubuntu and the plugins of the build.

Beside the rows a pull request has the job `store-modules`: it builds and tests the modules of Lumen Store, and asks the menus and the Store rules, when something that they read has changed (`./gradlew storeModules`). A merge does not wait for it, because lumen-modules follows such a change afterwards, [in this order](STRUCTURE.md#the-modules-of-the-store).

For this a task must not read what it has not declared. The build script of a module names every file that its tests open.

**`main` leaves nothing out**, because the run of the commit before may have been red or may still go on. It takes kept answers for the same inputs, and those are its own: only `main` writes the caches, and a pull request
cannot. `CheckWorkflowsTest` holds the workflow to all of this.

**[thorough](../.github/workflows/thorough.yml) believes no kept answer.** For every merge and every night it asks the newest commit of `main` everything anew without the cache of the build, and beside it what takes long: the mutants of the modules and the
planted faults of the scripts. Out of the caches of `check` it takes the libraries of others and nothing else, because the build compares each file of them with `gradle/verification-metadata.xml`. An answer that was kept by mistake is seen there at the latest. The images of a beta or a stable are only made of a commit for which `check` on `main` and `thorough` have ended well. The button of
a release waits for both in its first job, about 40 minutes behind a merge, and stops if one of them is red. Only for an older commit that has no such run somebody starts it: Actions, thorough, Run workflow, with the commit in the field `revision`. A trial goes nowhere and needs `check` alone.

**Libraries.** Maven Central refuses an address that asks for much with HTTP 429, and the machines of GitHub share theirs with others. So each group of libraries is asked for only where it is at home (`settings.gradle.kts`): those of Android at
Google, one plugin at the plugin portal of Gradle, all others in Google's copy of Maven Central and then there. A place that is busy is asked again for two minutes (`gradle.properties`), and what `main` has brought lies in the cache of both workflows.

## On the computers of the project

Actions, image (a check) or release (all that is signed), Run workflow, only in `Project-Lumen-OS/lumen-os` and only from `main`. `target` takes one word of the list, `models` several (`g0111 g0063 family-titan`). A model has one image for all of its stocks. The job `ask` checks the form on a runner of GitHub and names the commit. The job of `release` also asks GitHub what is out, so a version that is out already, or a model that is held back, is refused there before anything waits or starts. The title of the run has every field, the job behind it (`lumen` or `build`) the full commit, and exactly this commit is built, wherever `main` is by then. That job starts the form of the private repository `lumen-infra`, waits for its end and shows the same table here, without a log and without the names of the computers. Whoever cancels it here cancels it there. If a job over there fails, it starts the failed ones again, twice at most: so the images of a computer that has gone go to the others.

**No image is made on a runner of GitHub**, and none is an artifact here: whatever a run of a public repository leaves can be downloaded by everybody, and an image has the whole Android base in it. The bases are not public ([BASE.md](BASE.md)). The finished images stay on the computers of the project, a report has only their SHA-256.

What the owner sets up once:

| | |
|---|---|
| environments of this repository | `lumen-build` and `lumen-release`: only the branch `main`, administrators may not bypass, no required reviewer. With one GitHub stops there and asks a second time, and nothing else changes: nobody reads that answer. No other environment is used |
| secret `LUMEN_INFRA_TOKEN` | in both of them, the same token. Never a secret of the whole repository. A fine-grained token of the owner for `lumen-infra` alone, with **Actions: read and write** and nothing else, for 90 days |
| rule of `main` | a pull request, and the checks `tree`, `images` and `host-tests` of GitHub Actions. These are the names that `check` gives its jobs, and `CheckWorkflowsTest` holds the workflow to them |
| rule against a tag `main` | nobody may make a tag of that name. GitHub takes a tag before a branch of the same name, and the form of the private repository calls `image.yml@main`. A tag needs no pull request and no check, so with it anybody with write access here could start his own lines on the computers of the project |

Without the secret the job says so in one line and starts nothing. The forms of the private repository work without it.

### Whose press counts

One press of the owner is his approval of everything that the button does, and nobody is asked again. What fails a check goes nowhere. GitHub would let everybody with write access press, so three places ask it who it was, each for itself: the job that has the secret ([lumen.sh](../image-plan/ci/lumen.sh)), the gate before each stage, and the computer with the keys. The last two have the same judge, [PublicRun.kt](../image-plan/src/main/kotlin/org/lumen/imageplan/approval/PublicRun.kt), whose list `APPROVERS` has a login **and** a number for each person, because a login can be given up and taken by somebody else.

| somebody tries | what stops it |
|---|---|
| to press, or to start the run of the owner again | GitHub names both in the run, `actor` and `triggering_actor`, and both have to be the owner. `Re-run failed jobs` by himself is fine |
| to start his own run and to have the owner start it again | the same: `actor` stays the other one |
| a run by a push, a pull request, the clock or a workflow | it was not started by hand (`workflow_dispatch`), whomever GitHub names there. A workflow that presses has a name of its own |
| another branch, a fork, another workflow file, a changed form | the run has to be `release.yml` of this repository on `main`, and its commit on `main` too, so its file is the one that everybody sees |
| a tag with the name `main` | the rule against it, and the questions behind it: whoever asks for `main` names the branch in full, and [lumen.sh](../image-plan/ci/lumen.sh) hangs nothing out of a run that has called another `image.yml` than that of the branch |
| an old run once more | a run that has ended opens nothing. Its job has to be at work, in the attempt that the run is at, and not for more than 24 hours |
| other models or files under the number of a good run | the computer with the keys reads the models and the kind in the title of the run, and signs only the questions whose digest that very run has hung out. Every run has them there, also one that goes on with images from before. A stage compares the title with the form that the images were made for |
| a commit that is not good | `check` and, but for a trial, `thorough` have to be green for it, in runs whose own commit is on the branch `main`. The plan and the computer with the keys ask that themselves |
| to press twice for one version | the first run wins, and what is out is never replaced by other bytes. If two presses have one model in common, the second one leaves that model as it is, says so, and goes on with its others through the channels and the lists. If it has no other, it ends red and changes nothing |

What this does not prove:

* **who sat at the keyboard.** Every program that is logged in to GitHub as the owner can press.
* **that a computer which makes images is still ours.** It says itself which files a commit gives, and nobody compares that with a second computer before the signature. Somebody who has broken into one could have changed packages signed while a press is at work, for the models and the kind of that press.

## With computers of your own

You need a **private** repository of the same owner as your fork or this repository, because GitHub gives the runners of a form to a called workflow only then.

1. `./gradlew :image-plan:imageForms -PimageForms=<repository>/.github/workflows -PimageFormsWrite=true` writes the two forms there, and the list of the models into `image.yml` here. Change `Project-Lumen-OS/lumen-os` in them to your fork, and the label if yours has another name. Without the second property the task only compares, and the words of the list come from the files of the models. A form that is behind does no harm: the field `models` takes every word, and the plan refuses what the sources do not have.
2. Bring the Android bases to your runners. This repository does not give them out. Either every runner has them in its `LUMEN_CACHE` already, or your private repository has them in a release `build-inputs-1`, under the names of `inputs.lock`: [bases.sh](../image-plan/ci/bases.sh) takes them from there with the token of the run. An image on a base that you have built yourself is made with `./gradlew image -Pbase=…` ([SELFBUILD.md](../image-plan/SELFBUILD.md)), the workflow does not do that.
3. Give your runners the label `lumen-infra`, and one of them `lumen-infra-common`: it runs the jobs `plan`, `common` and `core`, which alone may write what all others take, the shared cache and the seed. If other people may start builds too, give that runner an account of its own. The runners need these variables:

| variable | |
|---|---|
| `JAVA_HOME` | JDK 21, needed |
| `LUMEN_IMAGE_RUNNER` | `r_1`, `r_2` and so on, one name for each computer, needed |
| `LUMEN_IMAGE_STATE` | a directory of this computer where running images hold their place, needed |
| `LUMEN_IMAGE_STORE`, `LUMEN_IMAGE_STORE_MIB` | a directory for the finished images, by their SHA-256, and its limit (40960): all models once are 26 GB. When it is full the images of checks go first, then those of a trial or a release that are older than three days or have a newer one of their model beside them. So a trial of all models and the beta of all fit on one day. One for all computers. Without it an image is made, compared and thrown away |
| `LUMEN_IMAGE_POOL` | a directory with one table for each computer, `runner seen slots memory-mib disk-mib free-disk-mib bases`, not older than 15 minutes. The plan counts the free places in it. Without it the computer of the plan is the only one |
| `LUMEN_HANDOVER` | the folder for the questions to the computer with the keys, needed for a trial, a beta or a stable. One for all computers. A model has about 340 MB in it with the answer, for a week |
| `LUMEN_CACHE` | where `fetchInputs` keeps what Git cannot hold, the bases too, needed |
| `LUMEN_BUILD_CACHE`, `LUMEN_SHARED_CACHE` | results of tasks on this computer, and for all of them, see [CACHE.md](../image-plan/CACHE.md) |
| `LUMEN_SEED` | a directory for all computers that `plan` writes and the later jobs read: the history of `main`, the downloads of Gradle and the compiled build scripts, see [seed.sh](../image-plan/ci/seed.sh). It keeps the newest four files of each kind, up to about 3 GB. A stage of a release never takes it, and has a folder of its own beside `LUMEN_RELEASES` |
| `LUMEN_GRADLE_HOME`, `LUMEN_WORKERS` | an unpacked Gradle in the place of the wrapper, tasks at a time (2) |
| `LUMEN_GRADLE_USER_HOME` | a Gradle home that stays. Only for somebody who builds alone: a job could leave something in it for the next one |

The one that publishes has the label `lumen-infra-publish` and three more:

| variable | |
|---|---|
| `LUMEN_RELEASES` | a directory for the work of the releases, on the disk of the image store. Each model needs 2 GB there until it is out, its files for the computer with the keys among them, so all 34 of them about 70 GB, and as much stays free as for the store (16 GB). `plan` refuses a release for which there is no room, before anything is made. Older images in the store give way to it, those of checks first, and what a press that has ended without a publication has left of the same models. Everything else goes when nobody has touched it for 30 days. Beside it, in the folder `programs`, the stages keep [what they have downloaded and compiled](../image-plan/CACHE.md#what-the-stages-of-a-release-keep), about 700 MB for each of the last two commits of their programs. The folder around both has to belong to the account of this runner alone, with the mode 700, or each stage begins with nothing |
| `LUMEN_CACHE` | a store of its own. The stages bring the programs for update packages into it, see [bases.sh](../image-plan/ci/bases.sh) |
| `LUMEN_PUBLISH_TOKEN_FILE` | a file of the mode 600 with a token that may write releases. **Without it nothing goes out**: every stage but `take` is refused. It is on this one computer and in no secret of GitHub. A fine-grained token of the owner for `lumen-os` and `lumen-installer`, with **Contents: read and write** and nothing else. The stage `take` never sees it: it asks GitHub with the token of its job, which can only read |

It also needs what `./gradlew doctor -Prelease=true` asks for.

The form has these fields:

| field | |
|---|---|
| `target` or `models` | one word of the list, or several in the text field. A family, a brand and `all` take the supported models, the report names every other one with its reason |
| `store` | only for the kind `store`: what goes into Lumen Store, see [below](#the-store) |
| `kind` | `check` is built and goes nowhere. `trial` is signed, for our own projectors alone, and tries the version that comes next ([RELEASE.md](RELEASE.md#a-trial)). `beta` and `stable` have their version inside, which needs a decision in `candidates` of the model |
| `delivery` | for a beta or a stable: `as_allowed`, `live` or `ota`. How a model goes out is written in [wave.tsv](../tools/release/wave.tsv), and another word here is refused. Lumen Live is a way of delivery and no kind |
| `version` | `auto`. A stable needs its number, and three numbers raise that of a beta. `trial2` is the second trial of a version |
| `revision` | a commit or tag **on `main`** of the public repository. Anything else is refused before its code runs. One from before the bases went into the private repository needs a runner that has them already. A trial, a beta or a stable needs one whose questions the computer with the keys can read (`open` in `Handover.kt`): an older one waits for its signature for ever |
| `repeat` | the number of an earlier run: only the images that it did not finish |
| `approval` | only in the private form: the number of the public run that has started it. Nobody types it |

## What the jobs do

`plan` checks the commit, the tables of every model and the form, asks for the room of a release, counts the computers and says which images are made and by which job. `common` makes the packages once. `image` makes the images of its job: it asks its computer for 12 GB of memory, and then the image is made in a tmpfs, or two or three at a time for 8 GB more each. A computer without that much gives 14 GB of disk and 3 GB of memory and makes one after the other there, and the job waits up to 30 minutes for them. So does every second attempt of a job. The disk is the slow part: an image writes 5.8 GB on its way, and the disk of a small computer takes that for some images and then falls to a tenth of its speed. It brings the bases out of the private repository if the store of the runner lacks them, takes the signed files of a trial, a beta or a stable, runs `images -Pmodels=…`, compares the packages with those of `common` and lays each image into the store as soon as it is made. `report` compares every result with the plan and gives one table: model, computer, minutes, SHA-256.

**What a commit needs is done once.** Only `plan` asks GitHub for sources, and only for what its computer does not have yet. It leaves the history in one file, and git proves each source by the commit when a later job unpacks it. A later job goes to GitHub only if that file is not there. `plan`, `common` and `core` keep every result of a task, so nobody compiles the build again. The images of one base and one version stand in one job, which reads the tree of the base once. The jobs take about as long as each other, and there are more jobs than computers if there are many images, so a slow computer takes fewer. If one goes away its jobs go to the others. Only the one with the label `lumen-infra-common` cannot be replaced: it has the seed and the store too.

Every job begins in an empty folder with an empty home. What it takes from an earlier job or run is a source that its commit proves, a library that is compared with its digest, or something that `plan` or `common` have made out of a commit of `main`. A stage of a release takes nothing of `plan` and `common` but the images and their tables. It goes on from what an earlier stage of the same commit has downloaded and compiled, if GitHub has the digest of it ([CACHE.md](../image-plan/CACHE.md#what-the-stages-of-a-release-keep)). For a build that takes nothing from anybody see [CACHE.md](../image-plan/CACHE.md#a-clean-build).

A job depends only on the commit, the plan and the artifacts before it. So **Re-run failed jobs** makes just what failed, for as long as GitHub keeps the artifacts (14 days). An image that fails or waits does not stop the others of its job, and the next attempt takes over those that are done. In the public run it does the same: the job finds the run over there that it has started, and goes on with it. For another commit use `repeat`.

For a beta or a stable `plan` also asks GitHub whether `check` of this commit ended well on `main` and `thorough` for it, and which versions of each model are out (`releaseKnown`). The version of an image has to be the next one, and its code above all of them. A version that was withdrawn keeps its number.

A beta has to have something new to say to the users of each of its models. The button asks [notes.toml](../changes/notes.toml) about it in its first minutes and names the models to press again with. Behind a release nothing is new for its models, and `guards` does not mind.

## Signatures

An image is packed with files that are signed already ([README of image-plan](../image-plan/README.md#signed-files)), so the signature comes before the image and not behind it. The job `image` of a trial, a beta or a stable works out which files need one, and lays them into `LUMEN_HANDOVER`. A model whose answer is there goes on. For the others the job ends with `waits for its signature`. A question is named by its content, so the same files are never asked twice. The stages of a release ask in the same way.

Then nobody has to do anything:

1. The run on the computers of the project makes one table of all its questions and lays it beside them. Its name is its digest, `asked-<SHA-256>`.
2. The job of the public run hangs this name out, as the name of an artifact.
3. The computer with the keys looks into the folder every minute. For a question it asks the public pages of GitHub, without a token, and signs only if
   * the run of the table is `release.yml` of this repository on `main`, its job for this commit or these images is at work, and it has hung out exactly this table,
   * the owner has pressed the button, and nobody else has started its run again ([above](#whose-press-counts)),
   * the commit of the images is on `main`, and `check` has ended well for it there, for a beta or a stable `thorough` too,
   * the question is one that this stage asks, about a model and a kind of version that the form has. A press for the Store asks two kinds of its own, and a press for images never asks them ([The Store](#the-store)).
4. The public job starts the waiting jobs again after 15 seconds, while that computer is still at work. The answer is mostly there when they need it.

**A runner waits six minutes at most.** A new question ends its job, because nobody can answer it before the public run has hung out its name. The next start finds the same question in the table of the run before, and only then the program that needs the answer waits and looks every five seconds ([Patience.kt](../release/src/main/kotlin/org/lumen/release/publish/Patience.kt)). Behind such a wait a step begins once more: whether the release is out, what the channels and the lists say and whether the word of a person still stands is asked directly before a change, and not some minutes earlier. The six minutes are for all questions of a job together. The table of an answer comes last and in one move, so nobody reads a half of it. Behind the six minutes the job ends with `waits` again, and the public job starts it after three minutes, and then less and less often. What a person starts by hand never waits.

A question that is refused gets the reason in the place of an answer, and the report shows it. One that no run of the button asks is left alone. The report also says when the computer with the keys has looked into the folder last, so nobody waits for one that is off.

A person can answer too, for a run that somebody has started in the private repository, or when the watch is off:

```sh
# on the computer with the keys, out of the archive that signerArchive makes (tools/sign)
java -jar lumen-signer/signer.jar lumen-handover:/ --work DIR --keys DIR --check     # what is asked, signs nothing
java -jar lumen-signer/signer.jar lumen-handover:/ --work DIR --keys DIR
```

`lumen-handover` is the key for this one folder. How it is made and how the watch is turned on stands in [tools/sign](../tools/sign/README.md#the-watch).

The answer is believed by nobody: the build holds each file to the unsigned one and to the public certificates, and only Lumen Home may have one file more, the key of the film database. That key is with the other ones and on no runner.

## A release

**release**, Run workflow, with the models, the kind and the way of delivery. That is all: the owner presses once, and nobody is asked again. The button builds the version that [wave.tsv](../tools/release/wave.tsv) has for each model. A family, a brand and `all` leave out what a person holds back there, and the report names it, see [RELEASE.md](RELEASE.md#the-next-releases). For a stable the same press is enough, once its version stands there.

| job | behind | what it does |
|---|---|---|
| `ask` | | reads the form, refuses a model that is held back and a version that is out already, names the commit, and waits until `check` and, but for a trial, `thorough` have ended well for it. If one is red the run ends here |
| `build` | `lumen-build` | makes the images. Then the stage `take`: update packages, notes, sums, and a try of the publication without publishing. Nothing goes out |
| `publish` | `lumen-release` | the stages `release` (files on GitHub, downloaded again), `ota` (the update channels, for a stable its beta channel first) and `live-catalogue` (the rows of these models in the lists of Lumen OS Live, made of what is out now; all other rows stay as they are), and at its end [the page of the wave](RELEASE.md#the-page-of-a-wave) |
| `offers` | | asks GitHub, the channels, the lists and the site as a user does ([releaseOffersCheck](RELEASE.md#what-users-really-get)) |
| `report` | | one table of all of it with what is left for a person. The artifact `after-release` has drafts of the announcements in Russian and English, and `after-release.patch`: the table of the next releases with the versions that the models allow, the changelog and the tables of the projectors. Nothing is sent |
| `next` | | puts this change on the branch `after-release-<run>`, and the page of the run has the link that makes a pull request of it. A person opens and merges it, because GitHub starts no `check` for one that a workflow has made, and `main` takes nothing without. It is the only job that may write into this repository. It starts no program of the checkout, and refuses a change of any other file |

A trial ends behind the images: it is signed for our own projectors and goes nowhere.

The report of the images ends with their word, `<run>.<40 signs of a digest>`: the run that made them, and a digest of the plan and of every image. The job `publish` has it in its name, so everybody sees which images go out. With this word in the field `images`, and the other fields as they were, a new run goes on with images that are there already.

**When something stops.** `Re-run failed jobs` in the run of `release` goes on where it was, when the owner presses it. Every step may be started again: what is made is not made again, a release that is out is left alone, a file that is there is not uploaded twice and never replaced by another one, a channel never goes back.

| what stops | what happens |
|---|---|
| a computer that makes images | GitHub gives its waiting jobs to the others. The job that was running there fails after some minutes and is started again elsewhere |
| the first computer | it alone has the common part, the store of the images and the publication. Nothing goes on without it. Jobs wait for it, the public run says so after a quarter of an hour, and it goes on by itself. A job of GitHub lasts six hours at most, then `Re-run failed jobs` |
| the computer with the keys | each start waits six minutes for it, and the run asks again for hours, with longer and longer breaks. After a quarter of an hour the page says that it has not answered |
| one model of many, because another press has published its version meanwhile | that version stays as it is, the report names it, and the others go on |
| a stage in the middle of a publication | it is tried three times. Its programs go on behind the last step that they have finished. Each release comes before its channel, so no installed system is offered a file that is not there |
| GitHub itself, at the start of a step | the public job looks a minute later whether the step has begun all the same, and starts it again only when it has not. After ten minutes it gives up, and `Re-run failed jobs` goes on |
| the public job is at the end of its time | it leaves the run over there at work. `Re-run failed jobs` finds it. If that has asked for a signature meanwhile, the new attempt hangs the question out first and then starts it again |

These stages are the steps of [tools/release](../tools/release/README.md), the same ones that a person can start by hand ([RELEASE.md](RELEASE.md)). Inside of a stage up to three models are on their way at the same time, and a group of [wave.tsv](../tools/release/wave.tsv) still goes out behind the one before it ([what goes side by side](../tools/release/README.md#several-models-at-a-time)).

A stage on the computer that publishes believes nothing that it is told. It asks the public API, and goes on only if

* the run is `release.yml` of this repository, started by hand on `main`, from a commit of `main`, and not ended,
* its job for exactly these images is at work, in the attempt that the run is at: `publish <word>`, whose digest is worked out anew, or for `take` also `build <commit>` if this very run has made the images,
* the owner has pressed the button, for the kind, the models, the delivery and the version that the images were made for, and nobody else has started its run again ([above](#whose-press-counts)). Nobody writes down which stage was started: one computer does one at a time, and a stage that is started again finds what is done,
* no person holds one of the models back in `wave.tsv`,
* the run that made the images is `image.yml` of the private repository on `main`, called `image.yml` of `main` here, and ended well,
* nothing that is out by now speaks against these versions, and this computer has `LUMEN_PUBLISH_TOKEN_FILE`.

The gate runs nothing that another account or a job of another kind has written. Only the first stage of a commit brings and compiles everything itself, in two or three minutes: its Gradle comes from the address in the wrapper, compared by its digest, and its programs are compiled out of the sources that the commit proves. The next stages of the very same commit go on from what it has left, and only if GitHub has the digest of it, which that stage has hung out before it did anything of the release ([CACHE.md](../image-plan/CACHE.md#what-the-stages-of-a-release-keep)). The gate compares its own copy of each image with the accepted one, and only that copy goes on.

### The Store

What Lumen Store brings beside the images goes the same way, by the same button: kind `store`, the models, and in the field `store` what goes out, such as `fan core`. The rest stays as it is. A word is the name of a module in [store.toml](../tools/release/store.toml), and `core` is Lumen Core, which never goes along by itself and never for `all`.

| job | what is different |
|---|---|
| `ask` | reads store.toml at the commit, and says at once whether the entries are for these models and newer than what is out, whether the commit of lumen-modules is on its `main` with green checks, and from which Lumen OS on each model can take the Core. The commit of lumen-modules is asked for every press, because its build makes the lists of every press |
| `build` | no image. The job `core` of image.yml makes the Lumen Core of each model and a table of their digests. Behind it the job `store` builds the packages of the modules out of [lumen-modules](https://github.com/Project-Lumen-OS/lumen-modules), and `storeDraft` there makes the next two lists out of those that are out. Then the stage `take`: one question to the computer with the keys for the packages of each key, their digests put into the lists, the lists read by the class of every Store that is out there, and one question for the lists |
| `publish` | the stage `release` alone: packages, then lists, on the release `store` of this repository, the signature of `v4` last |
| `offers` | waits until `api.lumen-os.net` has these lists, and asks for every package of the models |
| `report`, `next` | what is out from which Lumen OS on, the fields for the way back, and a branch with what is out now and the next version of Lumen Core |

**The server takes the lists by itself.** A program there looks at the release every few minutes, without a key and without an open port, checks signatures, serials and digests, and swaps the lists last (`store` in the private repository). The set `N` on the release is `v3-N.json` and `v4-N.json` with their signatures, and N is the serial of `v4`. Nothing there is ever replaced.

**What cannot happen by mistake.** [StoreChange.kt](../image-plan/src/main/kotlin/org/lumen/imageplan/storelist/StoreChange.kt) holds the new lists to those before them: what nobody has named stays byte for byte, serials only grow, a new package has the one form of an address and the key of its kind, a text has 400 signs at most, and no new Core comes into `v3`, whose Store installed one without asking. The job that builds asks it, the stage asks it, and the computer with the keys asks it again with lists that it has fetched itself. That one also reads store.toml and the entry of the module at the approved commit, and the name inside of each package. A list is made of the newest signed one of server and release, so a press that the server has not taken yet is not lost. A serial goes up by 1000 at most: a Store refuses every list below the highest one that it has seen.

**What code of other people reaches.** The build of lumen-modules runs what anybody has brought into that repository. It has no token, and a package of it gets the key of the modules at most: the stage asks for the platform key of a model only for a Lumen Core whose digest the job `core` has written down, and a question that stands in the report of that build is hung out nowhere. GitHub has that digest in the name of the job `store` before that one begins ([made.sh](../image-plan/ci/made.sh)). The classes of the older Stores run on the computer that publishes, and a tag needs no pull request, so only those run whose digests are in [readers.tsv](../apps/store/readers.tsv), in the commit whose programs the stage runs. Whoever changes such a class adds its row, and a test says which one. A merge into `main` alone starts no new class there: the stage `take` of a press for the Store stops at it until `stage.yml` of the private repository names a commit with the row, which the owner has looked at.

**Until the change behind a press is merged** no image of its projectors is planned if the press has brought a Lumen Core. Such an image could have another one under the same number, and Android would go on with the one of the Store.

**The way back** is the same press with the version `back`: each entry is for these models as it was before its present version, in lists with a higher serial. No package is built, and none is asked for: the server has every one that a signed list has named. It stops new installations, and whoever has the package keeps it. `core` alone is refused as long as a module in the list still needs it.

A press for the Store is always a new one: the word of images in the field `images` is not for it.

### The commit of the programs

All programs of a stage are those of **one commit** of `main`, which the owner has written into the form of the private repository. A change of `main` alone changes none of them. The tables of the models come from `main` itself, from the commit at which the button was pressed, for which `check` has ended well. So a new model or the next beta needs nothing there, and only a change of the programs does. The report of `take` says when `main` has newer ones, and so does this command:

```sh
git fetch origin && ./gradlew :image-plan:imageForms -PimageForms=<clone of lumen-infra>/.github/workflows
```

To take them over, in a branch of that clone, and then a pull request there that the owner merges:

```sh
./gradlew :image-plan:imageForms -PimageForms=<clone of lumen-infra>/.github/workflows -PimageFormsWrite=true -PimageFormsCommit=main
```

It takes only a commit of `main` for which `check` has ended well, and prints the address of the difference that the owner looks at. As long as forty zeros stand there no stage starts.

A stable follows a published beta of the same model, and its code is above every known one. Its version comes into `wave.tsv` and into `candidates` of the model by a pull request, and then the press with the kind `stable` is enough. The update channel for everybody opens only after a real update over the air ([RELEASE.md](RELEASE.md#from-a-beta-to-a-stable)), and `take` asks that before anything goes out, because everybody on the beta channel is offered the version first. The `model.toml` of a model has the rest: `starts` in `[release]` says which stocks Lumen Live may start, `install` what may be written for good, `decision` whether it takes part in a Beta, and `install_flow` in `[device]` by which way it goes out.

## Without GitHub

```sh
./gradlew :image-plan-test:test --tests 'org.lumen.ci.*'
./gradlew :image-plan:imageRehearsal '-PimageForm={"models":"g0111"}' [-PimageReal=yes] [-PimageReleaseToo=yes]
```

The first line presses both buttons and runs the gate of every stage with neutral files, also when somebody else has pressed, without a signature and with a computer that goes off in the middle. The steps behind the gate have tests of their own, `./gradlew :release:check`. `imageRehearsal` reads the workflows and the forms themselves and runs their jobs, conditions and bash lines on this computer, each in a checkout of its own. Without `-PimageReal=yes` everything is neutral and no image is made. With it the jobs make a real one, without network unless `LUMEN_OFFLINE=no` is set, so give them what this computer has already: `ANDROID_HOME`, `LUMEN_CACHE` with the inputs and `LUMEN_GRADLE_USER_HOME`. The neutral one needs the last of them too, for the libraries of the build. The gate of a stage takes no home of anybody, so with a beta or a stable it also needs `LUMEN_OFFLINE=no`. Not the same as on GitHub: the choice of the runner, its limits, the steps that ask Git or GitHub, the press itself, and `hosted.sh`. With `-PimageReleaseToo=yes` the form goes to the button `release` and through all of its jobs. A real beta ends there where it needs its signature, and the stages of a release are rehearsed with neutral files alone.
