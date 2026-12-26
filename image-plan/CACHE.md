# What is kept between builds, inside of image-plan

[docs/CACHE.md](../docs/CACHE.md) has what a developer needs. This page is for whoever changes a task or a suite here.

`planRegistry` makes the five tables of the registry in `build/reports/registry` and compares them with the reviewed digests in `Reviewed.kt`. No time, no user and no name of a computer enters them, so they come from a cache in every checkout. That they are there never makes another check unnecessary.

## Suites

A suite that is a function of its inputs has the type `SuiteRun` (`packaging-tasks/src/main/kotlin/org/lumen/gradle/suite`). A good end leaves `build/suites/<suite>/answer.txt`. The same question again is `UP-TO-DATE`, or `FROM-CACHE` in another checkout with `--build-cache`.

* The key has the raw bytes of the class path, of every declared file and of the JDK, the arguments, the options, the umask and the variables that a suite gets: those that its registration sets, and of the inherited ones only the few in `SuiteRun.PASSED`, such as `PATH`. Another terminal or another run of a workflow asks nothing again. Size and time of a file do not count, a place of the checkout does not either.
* The suite gets a copy of its declared files in `build/suites/<suite>/module` instead of the module. A file that nobody has declared is not there: a `NoSuchFileException` below that directory means that the registration needs one more `inputs.file` or `inputs.dir`. Pass arguments with `takes`, or with the lambda of `packagingCheck` and `adapterCheck`, and a place as a file of Java or Gradle, never inside of a text.
* A suite that starts programs of the host whose versions decide its answer takes `computer`, the list of the installed packages, as `imageRunTest` does. Its module is the whole checkout, with the few folders that it declares.
* A place outside of the module is given to `host`, and its bytes are in the key. If the suite asks the host itself (a program, a file system), the registration says `asksHost.set(true)` and no answer is kept, as for `paxErofsTest` and `paxExt4Test`. Every other place in an argument, an option or a variable is refused before the suite starts.
* A suite about packaging declares the [teaching tables](src/test/fixtures/registry/README.md) and none of the real ones, so its answer stays when a row of `registry.toml`, `revisions.tsv` or `app-operations.tsv` is another one. `Reviewed.kt` lies in `plan.jar`, which is on the class path of all suites: the renewed digests at the end of such a change run each of them once more.
* A gate always runs. `checkAll` with `-PcheckAllStrict=true` and whoever names suites with `requireGates` ignore what is kept. A failure leaves no answer, and an input that changes while the suite runs is a failure.
* Suites are independent processes and go at the same time, up to `--max-workers`. Each needs between 0.3 and 1.5 GB, those with nested builds the most. The two longest ones come first, see `longest` in `ci/local.gradle.kts`.

These stay as they were and run on every request: the JUnit lane `planTest` (it compares the events of this run with its XML), everything in `ci/local.gradle.kts` (observations) and `imageTasksTest` (it starts programs of the host).

An image and the steps before it are not in the cache of Gradle: they have some gigabytes, and a system tree has links that a snapshot would follow. `imageNeed` compares the digests of everything that decides an image instead and leaves out all steps if it is there. Only the compiled code of the Play 6 (`imageCode`) is kept for the same packages.

All modules outside of `packaging-tasks`, and its checks too, are compiled by its type `KotlinJar`, in the same directory as `SuiteRun`: sources, libraries, friends and the JAR. Its key has the raw bytes of all of them and the names of the friends. A source that is linked or lies below a linked directory, a library with another digest than its pin and an argument that is no property are refused. A JAR is made again if it was edited in place, if one of its `producers` was left out with `-x` or if the compiler was given options by a variable.

## The task check

`:image-plan:check --build-cache` is what a developer runs: `planRegistry`, `planCases` (the cases of the lane `planTest` without JUnit), every `SuiteRun` that starts no nested build and no program of the host, the checks of the typed tasks, `ciContracts`, `isolatedReaders`, `suiteBook` and `matrixCheck`. It needs no input from outside and makes no image. `paxErofsTest` (20 s) and `paxExt4Test` (58 s) are not in it: they start the [packers of the host](../docs/ENVIRONMENT.md#the-programs), keep no answer, and would turn a warm run of 10 s into one of a minute and a half. `checkAll` asks them. A new suite of that type belongs to it without a word. A warm run asks again only what keeps no answer. `ciFast`, the gate of a pull request and of `main`, asks the same set, `sourceChecks` in `gradle/source-checks.gradle.kts`, and the two checks on control trees, which need a new `treeRun` each time. Those two are the only thing that it can refuse behind a green `check`.

## The task checkAll

`:image-plan:checkAll` asks every suite and gate whose isolated inputs this run was given, those of `check` among them, and takes a kept answer for the same bytes. It names all others at the end, see [TESTING.md](../docs/TESTING.md#the-checks-of-image-plan). With `-PcheckAllStrict=true` nothing is taken from an earlier run and nothing may be left out. It does not work with the configuration cache. It is the only complete run: whoever has not all of its inputs reads there what is open.

## Configuration cache

The root build has it on. It works for `check`, for the packages, for `reviewDraft`, `matrixStage` and `signOrder`, for every task of the type `KotlinJar` and every suite of the type `SuiteRun`, and saves the configuration of the second and later runs (`planRegistry matrixCheck`: 7 s, then 3 s). `gradle/configuration-cache.gradle.kts` has the names. None of them has a reference to a script or to the project, and a task that has to know something about all others, as `suiteBook` and `isolatedReaders`, asks it while they are configured. Every other task says that it cannot: then Gradle keeps no configuration of that build and goes on. Where a guarantee is about one build, as that a producer dropped with `-x` never allows reuse, the tasks ask the build service `BuildWitness` and not the state of each other. The steps of an image leave what the next ones need in the build service `ImageNotes`, also that they came to a good end. The workflows switch it off, because every job begins with a clean checkout. What stops the others:

* `imageTasksTest` copies a part of the checkout in an action of its script.
* The JUnit lanes compare the events of their own `Test` task, `requireGates` and `ciFast` the state of the gates, and `packwire`, `paxreceipt` and `paxhandover` ask other tasks whether they ran in this build or were only up to date, and which files they declare. These are guarantees about one build. They would need build services instead of tasks as their witnesses. No action of a task hears from a build service that another one was up to date or came from the cache, so another witness would also change what is asked. With them no `image` and no `images` keeps its configuration: 14 problems for each model, all of them here.
* `checkAll` asks the task graph and the end of every other task.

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
