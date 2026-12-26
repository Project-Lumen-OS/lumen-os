# What is kept between builds, inside of image-plan

[docs/CACHE.md](../docs/CACHE.md) has what a developer needs. This page is for whoever changes a task here.

`planRegistry` makes the five tables of the registry in `build/reports/registry` and compares them with the reviewed digests in `Reviewed.kt`. No time, no user and no name of a computer enters them, so they come from a cache in every checkout. That they are there never makes another check unnecessary.

## Tests

They are the task `test` of `:image-plan-test`, with the inputs that its build script names: the tables, the sources that a rehearsal copies, the programs. The same question again is `UP-TO-DATE`, or `FROM-CACHE` in another checkout. A test gets only the few variables of the caller that the build script passes on.

An image and the steps before it are not in the cache of Gradle: they have some gigabytes, and a system tree has links that a snapshot would follow. `imageNeed` compares the digests of everything that decides an image instead and leaves out all steps if it is there. Only the compiled code of the Play 6 (`imageCode`) is kept for the same packages.

The programs of image-plan outside of `packaging-tasks` are compiled by its type `KotlinJar` (`packaging-tasks/src/main/kotlin/org/lumen/gradle/suite`): sources, libraries, friends and the JAR. Its key has the raw bytes of all of them and the names of the friends. A source that is linked or lies below a linked directory, a library with another digest than its pin and an argument that is no property are refused. A JAR is made again if it was edited in place, if one of its `producers` was left out with `-x` or if the compiler was given options by a variable.

## The task check

`:image-plan:check` asks the tables of the checkout: `planRegistry`, `modelTables`, `modelRules`, `appRules`, `isolation` and `matrixCheck`. It needs no input from outside and makes no image. Each of them keeps its answer.

## Configuration cache

The root build has it on. It works for `check`, for the packages, for `reviewDraft`, `matrixStage` and `signOrder` and for every task of the type `KotlinJar`, and saves the configuration of the second and later runs (`planRegistry matrixCheck`: 7 s, then 3 s). `gradle/configuration-cache.gradle.kts` has the names. None of them has a reference to a script or to the project. Every other task says that it cannot: then Gradle keeps no configuration of that build and goes on. Where a guarantee is about one build, as that a producer dropped with `-x` never allows reuse, the tasks ask the build service `BuildWitness` and not the state of each other. The steps of an image leave what the next ones need in the build service `ImageNotes`, also that they came to a good end. The workflows switch it off, because every job begins with a clean checkout. What stops the others:

* `packwire`, `paxreceipt` and `paxhandover` ask other tasks whether they ran in this build or were only up to date, and which files they declare. These are guarantees about one build. They would need build services instead of tasks as their witnesses. No action of a task hears from a build service that another one was up to date or came from the cache, so another witness would also change what is asked. With them no `image` and no `images` keeps its configuration: 14 problems for each model, all of them here.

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
