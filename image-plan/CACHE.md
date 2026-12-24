# What is kept between builds, inside of image-plan

[docs/CACHE.md](../docs/CACHE.md) has what a developer needs. This page is for whoever changes a task or a suite here.

`planRegistry` makes the five tables of the registry in `build/reports/registry` and compares them with the reviewed digests in `Reviewed.kt`. No time, no user and no name of a computer enters them, so they come from a cache in every checkout. That they are there never makes another check unnecessary.

## Suites

A suite that is a function of its inputs has the type `SuiteRun` (`packaging-tasks/src/main/kotlin/org/lumen/gradle/suite`). A good end leaves `build/suites/<suite>/answer.txt`. The same question again is `UP-TO-DATE`, or `FROM-CACHE` in another checkout with `--build-cache`.

* The key has the raw bytes of the class path, of every declared file and of the JDK, the arguments, the options and the inherited environment with its umask. Size and time of a file do not count, a place of the checkout does not either.
* The suite gets a copy of its declared files in `build/suites/<suite>/module` instead of the module. A file that nobody has declared is not there: a `NoSuchFileException` below that directory means that the registration needs one more `inputs.file` or `inputs.dir`. Pass arguments with `takes`, or with the lambda of `packagingCheck` and `adapterCheck`, and a place as a file of Java or Gradle, never inside of a text.
* A place outside of the module is given to `host`, and its bytes are in the key. If the suite asks the host itself (a program, a file system), the registration says `asksHost.set(true)` and no answer is kept, as for `paxErofsTest` and `paxExt4Test`. Every other place in an argument, an option or a variable is refused before the suite starts.
* Every suite compares the names of its cases with its rows in `ci/suite-cases.tsv` at its end, also when only some of them ran. A case that is gone or new is a failure that names the row, and so is a suite without a row. A row of no suite, or no list at all, stops the build. `suiteBook` names a suite whose start class does not compare at all. The rows of a suite are an input of that suite alone. `*` stands for more cases that follow from the registry.
* A suite about packaging declares the [teaching tables](src/test/fixtures/registry/README.md) and none of the real ones, so its answer stays when a row of `registry.toml`, `revisions.tsv`, `app-labels.tsv` or `app-operations.tsv` is another one. `Reviewed.kt` lies in `plan.jar`, which is on the class path of all suites: the renewed digests at the end of such a change run each of them once more.
* A gate always runs. `ciFast`, `ciPublicClone`, `standaloneBuild` and `checkAll` with `-PcheckAllStrict=true` ignore what is kept. A failure leaves no answer, and an input that changes while the suite runs is a failure.
* Suites are independent processes and go at the same time, up to `--max-workers`. Each needs between 0.3 and 1.5 GB, those with nested builds the most. The two longest ones come first, see `longest` in `ci/local.gradle.kts`.

These stay as they were and run on every request: the JUnit lane `planTest` (it compares the events of this run with its XML), everything in `ci/local.gradle.kts` (observations), `imageTasksTest` (it starts programs of the host) and `imageRunTest` (it starts the steps of the workflow).

An image and the steps before it are not in the cache of Gradle: they have some gigabytes, and a system tree has links that a snapshot would follow. `imageNeed` compares the digests of everything that decides an image instead and leaves out all steps if it is there. Only the compiled code of the Play 6 (`imageCode`) is kept for the same packages.

All modules outside of `packaging-tasks` are compiled by its type `KotlinJar`, in the same directory as `SuiteRun`: sources, libraries, friends and the JAR. Its key has the raw bytes of all of them and the names of the friends. A source that is linked or lies below a linked directory, a library with another digest than its pin and an argument that is no property are refused. A JAR is made again if it was edited in place, if one of its `producers` was left out with `-x` or if the compiler was given options by a variable.

## The task check

`:image-plan:check --build-cache` is what a developer runs: `planRegistry`, `planCases` (the cases of the lane `planTest` without JUnit), every `SuiteRun` that starts no nested build and no program of the host, the checks of the typed tasks, `ciContracts`, `isolatedReaders`, `suiteBook` and `matrixCheck`. It needs no input from outside and makes no image. `paxErofsTest` (20 s) and `paxExt4Test` (58 s) are not in it: they start the [packers of the host](../docs/ENVIRONMENT.md#the-programs), keep no answer, and would turn a warm run of 10 s into one of a minute and a half. `checkAll` asks them. A new suite of that type belongs to it without a word. A warm run asks again only what keeps no answer. The gates of a pull request ask the same set, `sourceChecks` in `gradle/source-checks.gradle.kts`, but every suite of it anew and with the two checks on control trees, which need a new `treeRun` each time. Those two are the only thing that `ciPublicClone` can refuse behind a green `check`. `suiteBook` and `isolatedReaders` cannot use the configuration cache, so the whole of `check` keeps none.

## The task checkAll

`:image-plan:checkAll` asks every suite and gate whose isolated inputs this run was given, those of `check` among them, and takes a kept answer for the same bytes. It names all others at the end, see [TESTING.md](../docs/TESTING.md#the-checks-of-image-plan). With `-PcheckAllStrict=true` nothing is taken from an earlier run and nothing may be left out. It does not work with the configuration cache. It is the only complete run: whoever has not all of its inputs reads there what is open.

## Configuration cache

The root build has it on. It works for `planRegistry`, `ciContracts`, every task of the type `KotlinJar` and every suite of the type `SuiteRun`, and saves the configuration of the second and later runs (`planRegistry matrixCheck`: 7 s, then 3 s). Neither type has a reference to a script or to the project. Every other task says that it cannot, see `gradle/configuration-cache.gradle.kts`: then Gradle keeps no configuration of that build and goes on. Where a guarantee is about one build, as that a producer dropped with `-x` never allows reuse, the tasks ask the build service `BuildWitness` and not the state of each other. The workflows switch it off, because every job begins with a clean checkout. What stops the others:

* `imageTasksTest` and `imageRunTest` copy the whole checkout in an action of their script.
* The JUnit lanes compare the events of their own `Test` task, `requireGates` the state of the gates, and `packwire`, `paxreceipt`, `paxhandover` and the steps of an image ask other tasks whether they ran in this build. These are guarantees about one build. They would need build services instead of tasks as their witnesses.
* `isolatedReaders`, `suiteBook` and `checkAll` ask the task graph or all tasks of the build.

## The caches of the workflows

[ci/shared.init.gradle.kts](ci/shared.init.gradle.kts) is given to every call of a workflow by [ci/step.sh](ci/step.sh), and to nothing else.

* `LUMEN_BUILD_CACHE` is the usual directory cache of Gradle for one computer.
* `LUMEN_SHARED_CACHE` is one directory for several computers, also on a network file system. An entry begins with the SHA-256 of its rest, is written beside its place and moved there in one step, and is never written again. A damaged entry is no entry. There is no server, no port and no lock.
* Only the job `common` writes there, with `LUMEN_SHARED_CACHE_PUSH=yes`, and it builds only commits of `main`. The digest finds damage, it does not stop somebody who may write into the directory. So on the computers of the project `common` has a runner and an account for itself, and the directory belongs to that account. All other jobs only read it, and no pull request ever runs on a computer that sees it.
* No job uses the Gradle home of another one, because a script in it would run in every later build. Each one begins with an empty home and gets the distribution and the libraries out of one file that `common` has written, see [ci/seed.sh](ci/seed.sh). A stage of a release gets neither that file nor a cache: whatever `common` writes would run there with other rights.
* `--offline` switches a shared cache off, that is how Gradle works.
* On another computer `check` took 137 s without a cache and 33 s with the shared one. A suite has the variables of its process in its key, so inside of the workflows, where every run has other ones, only compilers and tables come out of it.

On runners of GitHub a pull request reads the cache of `main`, and only `main` writes it, from a build that has read none.
