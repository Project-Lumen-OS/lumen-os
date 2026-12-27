# What is kept between builds

A build does again only what a change touches. Nobody has to switch this on or to clean before a build.

| what | where | what it saves |
|---|---|---|
| results in this checkout | `build/`, `image-plan/build/` | a task whose inputs are the same does not run again |
| the build cache of Gradle | `~/.gradle/caches/build-cache-1` | the same results in another checkout or on another branch |
| the configuration | `.gradle/configuration-cache` | the planning, some seconds at each start. For the same tasks with the last four choices of `-Pmodel`, `-Papp` and so on |
| libraries of the apps and of the tests, Gradle itself | `~/.gradle/caches/modules-2`, `~/.gradle/wrapper` | the download |
| the files of `inputs.lock`, the Android SDK | `~/.cache/lumen`, or `LUMEN_CACHE` | the download |

In the container all of them lie in the directory that is mounted as `/cache`.

A result is found by the SHA-256 of everything that went into it: sources, tools, options. So an old result cannot come back for a changed file, and a computer of somebody else would find the same key. The answers of tests are kept in the same way ([tests of the scripts of a projector](TESTING.md#scripts-of-a-projector-and-our-c-programs)). On GitHub only `main` writes a cache. The workflow `thorough` takes only libraries from one, whose digests the build compares, and the gate of a release nothing ([CI.md](CI.md#what-a-pull-request-runs)).

## See that it works

```sh
./gradlew app -Papp=LumenKeyboard --console=plain
```

Behind each task stands what happened to it: nothing if it ran, `UP-TO-DATE` if its result is still here, `FROM-CACHE` if it came from the build cache. The last lines count them: `64 actionable tasks: 2 executed, 5 from cache, 57 up-to-date`.

## Ask again

```sh
./gradlew :lumen-signal:test --rerun            # this task again, whatever is kept
./gradlew check --rerun-tasks                   # all of them
./gradlew check --no-build-cache                # take and leave nothing in the build cache
```

If you think that a kept result is wrong, compare it with a build under `--rerun-tasks` and open an issue: a task then reads something that it has not declared.

`build/`, `image-plan/build/` and both caches can be deleted at any time, with one exception: the Android bases in `~/.cache/lumen/inputs` do not come back by themselves. Whoever may read our private repository gets them again with `gh release download build-inputs-1 -R <that repository> -D bases` and the line in the text of that release. The next build is as slow as the first one, and downloads again what was in `~/.gradle` or `~/.cache/lumen`. `~/.cache/lumen/inputs` also keeps the files of an older `inputs.lock`, some gigabytes each time a base changes: delete them if the disk is short.

An image is not in a cache, it has a gigabyte. It is left as it is while every file and program behind it is the same, and every line of the tables that is about its model ([BUILD.md](BUILD.md#images)).

The caches of the workflows and of several computers together are described in [image-plan/CACHE.md](../image-plan/CACHE.md).
