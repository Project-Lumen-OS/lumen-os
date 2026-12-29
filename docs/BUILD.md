# Apps and images

The computer has to be ready: `./gradlew doctor` ends with `Everything is there for the packages`, and where the Android bases are, `for the packages and the images` ([ENVIRONMENT.md](ENVIRONMENT.md)). `./gradlew tasks --group lumen` lists the commands.

## Apps

```sh
./gradlew apps                            # every package of all images
./gradlew app -Papp=LumenHome             # all packages of one app
./gradlew app -Papp=Projector-g0111       # one package, by its key in image-plan/apps/packages.tsv
```

The packages are in `image-plan/build/apps/packages`, and `apps.tsv` beside them has the name, version, models, size and SHA-256 of each. All of them the first time take four minutes on 14 cores, one app after a change some seconds.

Most apps have one package for all models. The Projector has one for each, and an app whose hardware differs has a few. `image-plan/build/app-sources/reports/models.tsv` says which model gets which.

LumenHome shows posters only with a key of the film database TMDB, which everybody gets there for himself: `-PtmdbKeyFile=<file>`. Without it the build says so, and everything else works.

**To try an app** you have to sign it, because Android installs nothing unsigned. In the repository lies the test key that Android publishes for everybody:

```sh
KEYS=apps/sdk/testkeys
$ANDROID_HOME/build-tools/36.0.0/apksigner sign --key $KEYS/platform.pk8 --cert $KEYS/platform.x509.pem \
    --out keyboard.apk image-plan/build/apps/packages/Keyboard.apk
```

An emulator of Android TV 14 takes such a package. A projector with Lumen OS does not: its apps have the key of their release.

### LumenAirPlay

The AirPlay receiver comes from the Store, no image has it. It has code for the processor, and it is built like every other app:

```sh
./gradlew app -Papp=LumenAirPlay
```

The package is `image-plan/build/apps/store/AirPlay.apk`. `./gradlew storeApps` makes it too. The first time the build brings what no other app needs, and compares each file with its SHA-256:

* the sources of the four projects that the receiver is made of, 72 MB from GitHub: the rows `airplay-*` of `inputs.lock`, which `apps/airplay/NOTICE` names too,
* the NDK r29 of `android-sdk.lock`, 750 MB from Google and 2.4 GB on the disk, into `~/.cache/lumen/android-sdk`. That is under the [licence of the SDK](ENVIRONMENT.md#the-android-sdk), so somebody has to have accepted it on this computer. An NDK of this version that is there already is taken.

After that the libraries are compiled only when their sources change, one minute on four cores, and they come out of the build cache otherwise. The same sources give the same bytes on every computer. `./gradlew doctor` says what will be fetched.

A new version of one of the four projects is a new row in `inputs.lock` and the same address, size and SHA-256 in `apps/airplay/NOTICE` and its copy in `assets/licenses`. `./gradlew :airplay:check` compares them.

### LumenSpeech

The [speech recognition](../apps/speech/README.md) comes from the Store too: `./gradlew app -Papp=LumenSpeech`, and the package is `image-plan/build/apps/store/Speech.apk`. Its library is not compiled here. The build
brings the one that the project sherpa-onnx gives out, 36 MB, the row `speech-sherpa-onnx` of `inputs.lock`, compares its SHA-256 and asks it the same questions as code of our own. It needs no NDK.

## Images

An image needs an Android base, and the project does not give its own ones out. Build one ([BASE.md](BASE.md)) and add `-Pbase=<directory>` to every command here ([SELFBUILD.md](../image-plan/SELFBUILD.md)). Without it the build looks for the recorded base, and only the computers of the project have that. The Play 6 (`g0058`) needs the recorded one.

```sh
./gradlew image -Pmodel=g0111                        # one image for all stock firmwares of the model
./gradlew images -Pmodels=g0111,g0063 --continue     # several, one after the other
./gradlew images -Pfamily=titan
./gradlew images -Pbrand=xgimi
./gradlew images -Pall
```

`./gradlew models` prints the models, with their stocks and families in `devices/<model>/model.toml`. `image` does everything that comes before it: it fetches what is missing of `inputs.lock` and given out, builds the packages of the model and puts packages, system layer and Android base together.

In `image-plan/build/images/<model>` lie then:

| file | what |
|---|---|
| `system.img` | the image, EROFS, or ext4 for the Play 6 |
| `summary.tsv` | what it was made from, with the SHA-256 of every package, and what was asked of it |
| `differences.tsv` | the paths in which it differs from the state that a person has reviewed |

The first image takes three minutes on 20 cores and 14 GB of free disk while it is made. 3 GB of that stay. The same command without a change ends after ten seconds with `is unchanged`. A failed build leaves no image there, not even an older one.

**The image is not signed.** No projector starts it, and there is no command here that installs it. How the signatures get into one is in [image-plan/README.md](../image-plan/README.md#signed-files), and what comes after it in [RELEASE.md](RELEASE.md).

### Checking build and release

Without another word an image has the version 0.0.0. Such a checking build may differ from the reviewed state, and says in what. A [trial](RELEASE.md#a-trial) for our own projectors may too, and has the version that it tries with `-trial1` behind it. A release has a version (`-PimageVersion=1.0.12`) and refuses the same thing. It also wants a commit without a changed file, a recorded base, the exact versions of the programs and an entry in the file of the model. [image-plan/README.md](../image-plan/README.md#what-a-release-asks-more) has the list.

### The same image twice

One commit gives one image, on every computer that has the programs of the container. So two images can be compared by their SHA-256. If they are different:

```sh
diff a/summary.tsv b/summary.tsv                     # the packages, the tables, the programs
diff a/apps.tsv b/apps.tsv                           # the packages alone, from image-plan/build/apps/packages
```

The build time in the image is the time of the commit. `-PbuildId=<yyyyMMddHHmm>` gives another one, to compare the images of two commits.
