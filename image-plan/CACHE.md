# What is kept between builds, inside of image-plan

[docs/CACHE.md](../docs/CACHE.md) has what a developer needs. This page is for whoever changes a task here.

## Tests

They are the task `test` of `:image-plan-test`, with the inputs that its build script names: the tables, the sources that a rehearsal copies, the programs. The same question again is `UP-TO-DATE`, or `FROM-CACHE` in another checkout. A test gets only the few variables of the caller that the build script passes on.

An image is not in the cache of Gradle: it has some gigabytes, and a system tree has links that a snapshot would follow. Its task compares the digests of everything that decides an image instead, and does nothing if all are the same and the image is there. Only the compiled code of the Play 6 (`imageCode`) is kept for the same packages.

The programs of image-plan outside of `packaging-tasks` are compiled by its type `KotlinJar` (`packaging-tasks/src/main/kotlin/org/lumen/gradle/suite`): sources, libraries, friends and the JAR. Its key has the raw bytes of all of them and the names of the friends. A source that is linked or lies below a linked directory, a library with another digest than its pin and an argument that is no property are refused. A JAR is made again if it was edited in place or if the compiler was given options by a variable.

## The task check

`:image-plan:check` asks the tables of the checkout: `modelTables`, `modelRules`, `appRules`, `isolation` and `matrixCheck`. It needs no input from outside and makes no image. `appRules` and `matrixCheck` name every file that they read and keep their answer. The other three go through the whole checkout after the words of the models, so nobody could name their files, and they are asked each time, for a second or two.

## Tasks that always run

A task whose answer could be wrong the next time says so with its reason (`doNotTrackState`, `@UntrackedTask`), and Gradle keeps nothing of it. A `JavaExec` alone does not listen to that word, a `WorkerExec` does. There are three kinds: it reads what lies outside of the checkout (a base, a published image, a finished Android build), it speaks to a person who asks for the tables as they are now, or it makes an image or something for all of them, whose order has the commit, the minute and the places of this computer in it.

## Nothing old goes to a projector

What goes to a projector must not be an older file that happens to lie in the right place. So everything between the base and the finished image happens inside of one task, `SystemImage`: it takes the earlier image and what an earlier build has left of its work away before it begins, and the new image gets to its place in one move behind the last check. There is no step that somebody could leave out with `-x`, and none whose earlier result Gradle could keep.

What all images share is made by tasks of its own: the packages, the tree of a base, the order. Their files can be of an earlier build, and that does no harm. The stage compares each package with `apps.tsv` and each file of the base with its record, and the check compares the image with the order of this build. `ImageTasksTest` leaves each of them out once.

## Configuration cache

The root build has it on, and every task here works with it, those of an image too. It saves the planning of the second and later runs, some four seconds each time. The workflows switch it off, because every job begins with a clean checkout.

Gradle writes a task down with everything that its actions hold, and a build with a problem there fails. So an action here takes its values out of local ones: with a function or a value of its script it would hold the whole script, and with the project or another task what cannot be written down. A program is started by a `WorkerExec`, whose `clear` deletes without the project. What became of each image is in the build service `ImageNotes`, for the last lines of the build and for the workflow.

A value that was worked out while the build was configured is kept with it. So what a task reads from the disk is asked when Gradle works out its key, by a getter and not by a provider in a field. What Git says about the checkout is a `ValueSource` (`CheckoutCommit`): the configuration is good until another commit is there, or the first file of it was changed.

## The caches of the workflows

[ci/shared.init.gradle.kts](ci/shared.init.gradle.kts) is given to every call of a workflow by [ci/step.sh](ci/step.sh), and to nothing else.

* `LUMEN_BUILD_CACHE` is the usual directory cache of Gradle for one computer.
* `LUMEN_SHARED_CACHE` is one directory for several computers, also on a network file system. An entry begins with the SHA-256 of its rest, is written beside its place and moved there in one step, and is never written again. A damaged entry is no entry. There is no server, no port and no lock.
* Only the jobs `plan`, `common` and `core` write there, with `LUMEN_SHARED_CACHE_PUSH=yes`, and they build only commits of `main`. The digest finds damage, it does not stop somebody who may write into the directory. So on the computers of the project the two have a runner and an account for themselves, and the directory belongs to that account. All other jobs only read it, and no pull request ever runs on a computer that sees it. The word stands for the whole job: what its first call compiles is up to date for the second one, which would not store it any more.
* No job uses the Gradle home of another one, because a script in it would run in every later build. Each one begins with an empty home and gets three parts of it out of files that `plan` has written, see [ci/seed.sh](ci/seed.sh): the distribution, the libraries, and the build scripts of this commit as Gradle has compiled them. A stage of a release gets neither those files nor one of these caches: whatever `plan` writes would run there with other rights. It has [its own](#what-the-stages-of-a-release-keep).
* `--offline` switches a shared cache off, that is how Gradle works.
* On another computer `check` took 137 s without a cache and 33 s with the shared one.

On runners of GitHub a pull request and `main` read the cache of `main`, and only `main` writes it. The workflow `thorough` asks everything anew without it, every night and before a beta or a stable ([CI.md](../docs/CI.md#what-a-pull-request-runs)).

## What the stages of a release keep

A release has some eight stages, and all of them run the programs of one commit, on one computer, under an account of their own. The first one brings and compiles everything itself. For the next ones it lies in the folder `programs/<commit>` beside `LUMEN_RELEASES`, which `own` in [ci/seed.sh](ci/seed.sh) finds and makes.

* **What is there:** the history of `main`, and two archives: the downloads of Gradle, and the compiled build scripts with the results of the tasks. A home is never kept. Each stage has a new one that goes with its job, gets these parts of it, and writes the results of its own tasks nowhere else. Gradle itself was compared with `distributionSha256Sum` when the first stage downloaded it, and the libraries are compared by every build.
* **When.** Behind a gate that has opened: everything before has ended well then, and nothing of the release has begun. A stage whose gate stays shut leaves nothing.
* **GitHub has the word of it.** The folder proves nothing: a stage of an older commit or a run of another branch of the private repository has the same account and could write there. So the stage that keeps the two archives hangs out their word, the SHA-256 of their digests, as the name of the artifact `programs-<word>`, before it does anything of the release. A later stage works the word out of the files and asks GitHub whether a run of `stage.yml` on `main`, by the rules of the same commit, has hung it out ([ci/before.sh](ci/before.sh)). It is compared again right before anything is unpacked. Nobody changes an artifact of a run that is not his own.
* **Everything that runs there is of that commit.** Else a program could change what its own run hangs out. The commit has the list of the classes of older Stores too, see [The Store](../docs/CI.md#the-store).
* **Without a word**, with a byte that has changed, with a file that is not there or without an answer of GitHub a stage takes neither archive. It does everything itself as the first one, and behind its gate it writes both anew and hangs out their word. So damage costs one stage its time and does not stay. GitHub keeps an artifact for 90 days at most, and after that the next stage does the same.
* **The place.** Its name is the commit of the checkout, as git says it, and no variable. A checkout that differs from its commit has no such folder. The folder around it, `programs` and the folder of the commit have to belong to the account, have the mode 700 and be no link, and none may be on the way, so no other account changes a file between its comparison and its use. Else the stage says so and goes on like a first one.
* **A stage that is killed** can leave a draft and no half of a file: a file gets its name in one step when all of it is on the disk. The locks of Gradle would not be enough for that. They keep two processes apart, and say nothing about a home whose process was killed while it wrote. So nobody goes on with such a home.
* **Why not the folder `.git`.** A checkout believes the name under which an object lies there. `git fetch` out of a file works the digest of every object out anew (`index-pack`) and then asks whether one is missing, so the commit proves the sources as if they came from GitHub. What `main` is today is asked there every time, and only the new commits come from there.
* **The end.** The two commits that were used last keep their folders, about 700 MB each.

On a computer like the one that publishes a stage had its sources after 3 s and not after 94, and its first call of Gradle, which also asks GitHub what is out, took 32 s and not 139 or more.

## A clean build

`./gradlew images -Pmodels=... --rerun-tasks --no-build-cache` in a new clone with an empty `GRADLE_USER_HOME` and an empty `LUMEN_CACHE` takes nothing from any earlier build: Gradle comes from its address and is compared with `distributionSha256Sum`, the libraries with `gradle/verification-metadata.xml`, the bases with `inputs.lock`. The images have the same bytes as those of the workflow, because the build id follows from the commit. In the workflow a computer whose settings name no `LUMEN_SEED` and no `LUMEN_SHARED_CACHE` works like that.
