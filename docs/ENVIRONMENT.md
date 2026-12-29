# What the build needs

A computer with Linux amd64, 8 GB of memory and 25 GB of free disk. One command says what is missing on yours and how to get it:

```sh
./gradlew doctor
```

`./gradlew check` needs only a JDK 21 and git, and so does a push. The packages and the images need the rest of this page. Nothing here depends on a file of one of the maintainers.

## The JDK

A complete JDK 21 of any vendor. Gradle finds it by itself (`gradle/gradle-daemon-jvm.properties`), also if `JAVA_HOME` or the `java` of your computer is another version: that one only starts the wrapper. Gradle 9.8 runs on Java 17 to 27, and the programs of the Android SDK want 17 or later. We stay with 21, because the packages of a release are compiled with it: with the version that the [container](#the-programs) has. `doctor` says when yours is older than that.

## A push

```sh
git config core.hooksPath .githooks
git config user.email <your name on GitHub>@users.noreply.github.com
```

The first line starts a guard before each push. It looks at everything that the push would bring for keys, firmware and private data. The second one keeps your address out of the commits, which everybody can read. The guard takes this address, and any other one that has a commit in the repository already. `./gradlew doctor` says whether both are right.

A maintainer can have two lists of his own on his computer, `~/.config/lumen/personal_patterns` and `~/.config/lumen/key_hashes`: names and keys that the guard shall find too, and that the repository cannot name without giving them away. Without them the guard works the same.

## The programs

Either install them on Ubuntu 26.04 with `bash tools/container/install.sh image inputs sdk check`, or use the container. It has the same programs in exactly the versions that the published images were made with:

```sh
docker build -t lumen-build tools/container
mkdir -p ~/.cache/lumen
docker run --rm --init -u "$(id -u):$(id -g)" -v "$PWD:/work" -v "$HOME/.cache/lumen:/cache" lumen-build ./gradlew doctor
```

Put any other command in the place of `./gradlew doctor`. This makes it short, for as long as the terminal is open:

```sh
lumen() { docker run --rm --init -u "$(id -u):$(id -g)" -v "$PWD:/work" -v "$HOME/.cache/lumen:/cache" lumen-build ./gradlew "$@"; }
lumen doctor
```

The guides say `./gradlew <task>`, in the container it is `lumen <task>`. `/work` is the clone and `/cache` keeps everything that is downloaded. A directory of your computer that the build has to see needs a `-v` of its own. The list of the programs is `tools/container/programs.tsv`. The rows with `tests` are only for the [tests of the scripts of a projector](TESTING.md#scripts-of-a-projector-and-our-c-programs), those with `release` for a [release](RELEASE.md).

The programs that pack an image decide its bytes. With another version of them you still get an image, but it can differ from ours, and `doctor` says so. The version alone does not say it: Ubuntu builds each of them twice, once for every amd64 and once for newer processors (amd64v3), and a computer that is set to the second gets other bytes. `install.sh` takes the first one, out of the archive as it was on the day of the container, and compares each file with the table. For a release this is an error, and so is everything else that only a release needs: `./gradlew doctor -Prelease=true`.

## The files

Some files are too large for Git or come out of an Android build. They are listed in [`inputs.lock`](../inputs.lock) with size, SHA-256, address, licence and purpose. Those without an address are the three Android bases, the compiler of one of them and the [OTA tools](RELEASE.md#the-ota-tools) of a release: **the project does not give them out**. The packages need none of them, an image needs [a base of your own](#the-android-base).

```sh
./gradlew inputs          # which of them are here
./gradlew fetchInputs     # download everything that is given out, 20 MB, but for what only LumenAirPlay (airplay-*) and LumenSpeech (speech-*) are made of, which their builds bring
./gradlew fetchInputs -Pinputs=framework-headers     # only this one
```

A download that broke off goes on where it stopped. A file is used only if its size and SHA-256 are right.

They are kept in `~/.cache/lumen/inputs`, each under its SHA-256. The variable `LUMEN_CACHE` names another place instead of `~/.cache/lumen`. After `fetchInputs` the table `build/gradle/inputs/fetchInputs.tsv` has the complete path of every file.

## Without network

**The files of `inputs.lock`:** download them with a browser, put them into one directory under the names in the column `file`, and give it to the build. Nothing is downloaded then.

```sh
./gradlew fetchInputs -PlumenInputs=/path/to/the/files
```

**Everything else** that the build downloads is Gradle itself (services.gradle.org) and the libraries of the apps, of the programs of the build and of the tests (Maven Central, the Maven repositories of Google and Gradle). Both stay in `~/.gradle`, in the container in `/cache/gradle`. After one run with network `--offline` is enough:

```sh
./gradlew check --offline
```

A computer that never had a network takes both from another one. Copy `~/.gradle/wrapper` and `~/.gradle/caches/modules-2` after a `./gradlew check` there to the same places, and add `--offline`. A copy that many
computers read, and none of them writes, is a directory with `modules-2` in it that the variable `GRADLE_RO_DEP_CACHE` names.

Every library is compared with `gradle/verification-metadata.xml`, wherever it comes from.

## The Android SDK

Platform 34 and the build tools 36.0.0, in the versions of `android-sdk.lock`. An SDK that you have already is taken from `ANDROID_HOME` or `-PandroidSdk=<directory>`. Otherwise the build can fetch both archives from Google, 121 MB. Google gives them only to somebody who has accepted the [licence](https://developer.android.com/studio/terms). Read it, and if you accept it, say so yourself:

```sh
./gradlew sdk -PacceptAndroidSdkLicence=android-sdk-license
```

The container does not see an SDK of your computer. Give it one with `-v <directory>:/sdk:ro` in the command of Docker and `-PandroidSdk=/sdk` behind the task, or let `sdk` fetch one into `/cache`.

Whoever has accepted the licence for an SDK before, with this command or with `sdkmanager` of Google, is not asked again: both write it down in the directory `licenses` of the SDK.

Two things are compiled for the processor, each with an NDK of its own, and the first build that has to do that brings its NDK by itself. The build cache keeps the result.

| NDK | for | download | another place |
|---|---|---|---|
| r27c, 27.2.12479018 | the [sign-in helper](../lineage/gmsprops/README.md) of the images | 633 MB | `-PimageNdk=<directory>` |
| r29, 29.0.14206865 | [LumenAirPlay of the Store](BUILD.md#lumenairplay) | 747 MB, 2.4 GB on the disk | `-PandroidNdk=<directory>` |

One that is there already is taken from the directory `ndk/<version>` of the SDK or of `~/.cache/lumen/android-sdk`, or from `ANDROID_NDK_HOME` if that is this version. For a computer that will have no network later, `./gradlew sdk -PwithNdk=true` brings both now.

## The Android base

An image is an Android base with our packages and settings on top. We do not give our three bases out. Everything that they were made from is public, so you can build one: Docker, 250 GB of disk and some hours, see [BASE.md](BASE.md). [SELFBUILD.md](../image-plan/SELFBUILD.md) says how an image gets on it, and which one cannot.
