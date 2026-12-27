# What is kept between builds, inside of image-plan

[docs/CACHE.md](../docs/CACHE.md) has what a developer needs. This page is for whoever changes a task here.

`planRegistry` makes the five tables of the registry in `build/reports/registry` and compares them with the reviewed digests in `Reviewed.kt`. No time, no user and no name of a computer enters them, so they come from a cache in every checkout. That they are there never makes another check unnecessary.

## Tests

They are the task `test` of `:image-plan-test`, with the inputs that its build script names: the tables, the sources that a rehearsal copies, the programs. The same question again is `UP-TO-DATE`, or `FROM-CACHE` in another checkout. A test gets only the few variables of the caller that the build script passes on.

An image and the steps before it are not in the cache of Gradle: they have some gigabytes, and a system tree has links that a snapshot would follow. `imageNeed` compares the digests of everything that decides an image instead and leaves out all steps if it is there. Only the compiled code of the Play 6 (`imageCode`) is kept for the same packages.

The programs of image-plan outside of `packaging-tasks` are compiled by its type `KotlinJar` (`packaging-tasks/src/main/kotlin/org/lumen/gradle/suite`): sources, libraries, friends and the JAR. Its key has the raw bytes of all of them and the names of the friends. A source that is linked or lies below a linked directory, a library with another digest than its pin and an argument that is no property are refused. A JAR is made again if it was edited in place, if one of its `producers` was left out with `-x` or if the compiler was given options by a variable.

## The task check

`:image-plan:check` asks the tables of the checkout: `planRegistry`, `modelTables`, `modelRules`, `appRules`, `isolation` and `matrixCheck`. It needs no input from outside and makes no image. `planRegistry`, `appRules` and `matrixCheck` name every file that they read and keep their answer. The other three go through the whole checkout after the words of the models, so nobody could name their files, and they are asked each time, for a second or two.

## Tasks that always run

A task whose answer could be wrong the next time says so with its reason (`doNotTrackState`, `@UntrackedTask`), and Gradle keeps nothing of it. There are three kinds: it reads what lies outside of the checkout (a base, a published image, a finished Android build), it speaks to a person who asks for the tables as they are now, or it is a step of an image, whose order has the commit, the minute and the places of this computer in it.

## What became of a step of an image

What goes to a projector must not be an older file that happens to lie in the right place. No step asks Gradle what became of another one: a task that keeps a hold of another task cannot be written into the configuration cache, and Gradle tells everybody else about the end of a task only some time later. So each step leaves its own words at the build service [BuildWitness](packaging-tasks/src/main/kotlin/org/lumen/gradle/suite/BuildWitness.kt), the last of them as its last action, with the SHA-256 of every file that it hands on. They end with the build. The next step asks for them, and compares the bytes that it has read with those digests:

| what became of the step | what it has left | the next one |
|---|---|---|
| it ran | that it has begun and ended, and its files | goes on, with these bytes and no others |
| it failed | that it has begun, or all of its words if only an action behind the last of them failed | Gradle does not start it, also with `--continue` |
| Gradle has kept its earlier result, because it is up to date or in the build cache | only that Gradle has asked for its key | refuses: nobody has looked at these files in this build |
| it was left out with `-x`, is switched off or was passed over | nothing | refuses, and names it |

`witnessed(files)` as the last line of a registration gives a task these words, and `goesBy(step)` lets another one ask for them. `BuildWitnessTest` lets Gradle end a task in each of these ways, with a new and with a kept configuration, `ImageTasksTest` leaves out every step of an image once.

## Configuration cache

The root build has it on, and every task here works with it, those of an image too. It saves the planning of the second and later runs, some four seconds each time. The workflows switch it off, because every job begins with a clean checkout.

Gradle writes a task down with everything that its actions hold, and a build with a problem there fails. So an action here takes its values out of local ones: with a function or a value of its script it would hold the whole script, and with the project or another task what cannot be written down. A program is started by a `WorkerExec`, whose `clear` deletes without the project. What the steps of an image tell each other beside their files is in the build service `ImageNotes`.

A value that was worked out while the build was configured is kept with it. So what a task reads from the disk is asked when Gradle works out its key, by a getter and not by a provider in a field, see `treeShape` in `pax-stream.gradle.kts`. What Git says about the checkout is a `ValueSource` (`CheckoutCommit`): the configuration is good until another commit is there, or the first file of it was changed.

## The caches of the workflows

[ci/shared.init.gradle.kts](ci/shared.init.gradle.kts) is given to every call of a workflow by [ci/step.sh](ci/step.sh), and to nothing else.

* `LUMEN_BUILD_CACHE` is the usual directory cache of Gradle for one computer.
* `LUMEN_SHARED_CACHE` is one directory for several computers, also on a network file system. An entry begins with the SHA-256 of its rest, is written beside its place and moved there in one step, and is never written again. A damaged entry is no entry. There is no server, no port and no lock.
* Only the jobs `plan` and `common` write there, with `LUMEN_SHARED_CACHE_PUSH=yes`, and they build only commits of `main`. The digest finds damage, it does not stop somebody who may write into the directory. So on the computers of the project the two have a runner and an account for themselves, and the directory belongs to that account. All other jobs only read it, and no pull request ever runs on a computer that sees it. The word stands for the whole job: what its first call compiles is up to date for the second one, which would not store it any more.
* No job uses the Gradle home of another one, because a script in it would run in every later build. Each one begins with an empty home and gets three parts of it out of files that `plan` has written, see [ci/seed.sh](ci/seed.sh): the distribution, the libraries, and the build scripts of this commit as Gradle has compiled them. A stage of a release gets neither those files nor a cache: whatever `plan` writes would run there with other rights.
* `--offline` switches a shared cache off, that is how Gradle works.
* On another computer `check` took 137 s without a cache and 33 s with the shared one.

On runners of GitHub a pull request and `main` read the cache of `main`, and only `main` writes it. The workflow `thorough` asks everything anew without it, every night and before a beta or a stable ([CI.md](../docs/CI.md#what-a-pull-request-runs)).

## A clean build

`./gradlew images -Pmodels=... --rerun-tasks --no-build-cache` in a new clone with an empty `GRADLE_USER_HOME` and an empty `LUMEN_CACHE` takes nothing from any earlier build: Gradle comes from its address and is compared with `distributionSha256Sum`, the libraries with `gradle/verification-metadata.xml`, the bases with `inputs.lock`. The images have the same bytes as those of the workflow, because the build id follows from the commit. In the workflow a computer whose settings name no `LUMEN_SEED` and no `LUMEN_SHARED_CACHE` works like that.
