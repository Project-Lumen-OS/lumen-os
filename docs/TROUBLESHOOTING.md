# When something does not work

`./gradlew doctor` comes first: it names what this computer lacks and how to get it. A message of Gradle that is longer than your screen has its reason behind `What went wrong`.

| message | why, and what helps |
|---|---|
| `Cannot find a Java installation on your machine` with a 21 behind it | There is no JDK 21 here, and Gradle looks for one wherever Java usually lies. Install it, or use the container ([ENVIRONMENT.md](ENVIRONMENT.md#the-jdk)) |
| `its author is neither an address of GitHub that nobody reads ...` | The guard of a push. Your commit has an address that is not public yet: the message has the two commands, and [ENVIRONMENT.md](ENVIRONMENT.md#a-push) the reason |
| `Could not create parent directory for lock file /cache/gradle/...` | In the container. `~/.cache/lumen` was not there, and Docker made it for root. `sudo chown "$(id -u):$(id -g)" ~/.cache/lumen`, and the next time `mkdir -p ~/.cache/lumen` before the first start |
| `Received status code 429 from server: Too Many Requests` | Maven Central refuses an address that asks for much, and an office or a cloud shares one. The build asks Google's copy of Maven Central first, so this is rare. Wait and start the same command again: what has come already is not asked for again |
| `the project does not give this file out` | You have asked for an image without a base of your own. Build one ([BASE.md](BASE.md)) and add `-Pbase=<directory>`. The Play 6 (`g0058`) stands only on ours. The packages need no base: `./gradlew apps` |
| `6 of 6 inputs are missing`, `answers 404`, `no complete file after 5 attempts` | The message names each file with its address and SHA-256. Download it with a browser and give the directory: `./gradlew fetchInputs -PlumenInputs=<directory>`. A download that broke off goes on where it stopped |
| `Google gives out the Android SDK only to somebody who has accepted its licence` | Read the licence. If you accept it, start the command that the message shows, or give an SDK that you have: `-PandroidSdk=<directory>` or `ANDROID_HOME` |
| `warn  mkfs.erofs is another one than in erofs-utils 1.9.1-1` | Your image can have other bytes than ours, and it works all the same. The container has the right program. A release refuses this |
| `miss  ... GiB free for an image` | An image wants 14 GB while it is made. The trees of a build that failed can lie in `image-plan/build`: take that folder away. It has only built things |
| `SKIP lumen-remote-keys: needs the libraries that draw text for Java` | No error. This computer cannot ask this test, and the line says what to install. The container has everything |
| `No tests found for given includes: [*XTest](--tests filter)` | The class is in another task: `test` has those of `test/java`, `robolectricTest` those of `test/robolectric` ([TESTING.md](TESTING.md#modules-with-junit)) |
| lines with `FAILED`, `REFUSED` or `BLOCKED` in a build that ends with `BUILD SUCCESSFUL` | No error. The checks of `image-plan` plant faults and ask whether they are found. What counts is the end of the build |
| `BLOCKED: this computer cannot pack the image` | The rest of the line has the reason, most often the free disk or a program. `./gradlew doctor` says how to get it |
| `Starting a Gradle Daemon, 1 incompatible and 2 stopped Daemons could not be reused` | No error. In the container the helper of the last command is gone with its container |
| `Configuration cache entry discarded with 14 problems`, `Deprecated Gradle features were used` | No error. The checks work, Gradle only plans them again the next time |

An error that is not here: open an [issue](https://github.com/Project-Lumen-OS/lumen-os/issues) with the command, the message, `git rev-parse HEAD` and the output of `./gradlew doctor`. Look through a log before you send it: it can have your user name in a path.
