# What the build needs

A computer with Linux amd64, 8 GB of memory and 25 GB of free disk. One command says what is missing on yours and how to get it:

```sh
./gradlew doctor
```

`./gradlew check` needs only a JDK 21, git and Python 3. Everything below is for the packages and the images.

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

The guides say `./gradlew <task>`, in the container it is `lumen <task>`. `/work` is the clone and `/cache` keeps everything that is downloaded. A directory of your computer that the build has to see needs a `-v` of its own. The list of the programs is `tools/container/programs.tsv`. The rows with `tests` there are only for the [tests that are scripts](TESTING.md#tests-that-are-scripts), those with `release` for a [release](RELEASE.md).

The programs that pack an image decide its bytes. With another version of them you still get an image, but it can differ from ours, and `doctor` says so. For a release this is an error, and so is everything else that only a release needs: `./gradlew doctor -Prelease=true`.

## The files

Some files are too large for Git or come out of an Android build, and two are libraries for the [fixes of the base](../tools/base_patch/README.md). They are listed in [`inputs.lock`](../inputs.lock) with size, SHA-256, address, licence and purpose. Those without an address are the three Android bases, the compiler of one of them and the [OTA tools](RELEASE.md#the-ota-tools) of a release: **the project does not give them out**. The packages need none of them, an image needs [a base of your own](#the-android-base).

```sh
./gradlew inputs          # which of them are here
./gradlew fetchInputs     # download everything that is given out, 23 MB
./gradlew fetchInputs -Pinputs=framework-headers     # only this one
```

A download that broke off goes on where it stopped. A file is used only if its size and SHA-256 are right.

They are kept in `~/.cache/lumen/inputs`, each under its SHA-256. The variable `LUMEN_CACHE` names another place instead of `~/.cache/lumen`. After `fetchInputs` the table `build/gradle/inputs/fetchInputs.tsv` has the complete path of every file.

## Without network

**The files of `inputs.lock`:** download them with a browser, put them into one directory under the names in the column `file`, and give it to the build. Nothing is downloaded then.

```sh
./gradlew fetchInputs -PlumenInputs=/path/to/the/files
```

**Everything else** that the build downloads is Gradle itself (services.gradle.org) and the libraries of the tests (Maven Central, the Maven repositories of Google and Gradle). Both stay in `~/.gradle`, in the container in `/cache/gradle`. After one run with network `--offline` is enough:

```sh
./gradlew check --offline
```

For a computer that never had a network, make a directory with the libraries on another one, after a `./gradlew check` there, and copy it:

```sh
LUMEN_MAVEN=/path/to/libraries python3 tools/gradle/mirror.py fill     # where the network is
LUMEN_MAVEN=/path/to/libraries ./gradlew check --offline               # where it is not
```

Every library is compared with `gradle/verification-metadata.xml`, wherever it comes from.

## The Android SDK

Platform 34, the build tools 36.0.0 and the NDK r27c, in the versions of `android-sdk.lock`. An SDK that you have already is taken from `ANDROID_HOME` or `-PandroidSdk=<directory>`. Otherwise the build can fetch the three archives from Google, 755 MB. Google gives them only to somebody who has accepted the [licence](https://developer.android.com/studio/terms). Read it, and if you accept it, say so yourself:

```sh
./gradlew sdk -PacceptAndroidSdkLicence=android-sdk-license
```

The container does not see an SDK of your computer. Give it one with `-v <directory>:/sdk:ro` in the command of Docker and `-PandroidSdk=/sdk` behind the task, or let `sdk` fetch one into `/cache`.

The NDK r27c compiles the [sign-in helper](../lineage/gmsprops/README.md) of the images, no package needs it. One that you have elsewhere: `-PimageNdk=<directory>`.

`-PwithNdk=true` adds the NDK r29. Only [LumenAirPlay of the Store](BUILD.md#lumenairplay) needs it. It is 750 MB to download and 2.4 GB on the disk, and the same licence is for it:

```sh
./gradlew sdk -PwithNdk=true -PacceptAndroidSdkLicence=android-sdk-license
```

An NDK that you have already is taken from the directory `ndk/29.0.14206865` of your SDK, from `-PandroidNdk=<directory>` or from `ANDROID_NDK_HOME`. It has to be this version.

## The Android base

An image is an Android base with our packages and settings on top. We do not give our three bases out. Everything that they were made from is public, so you can build one: Docker, 250 GB of disk and some hours, see [BASE.md](BASE.md). [SELFBUILD.md](../image-plan/SELFBUILD.md) says how an image gets on it, and which one cannot.
