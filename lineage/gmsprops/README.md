# The Google sign-in helper

Lumen OS is not certified by Google. Without this helper Google can refuse the sign-in on a projector that has the Google add-on, or ask the owner to register the device first.

**What it does, plainly:** four processes of Google (DroidGuard, the Play Store, Google Play services and its persistent process) read the identity of another device, a Pixel 6a, in the place of the projector's own. It is a port of the idea of PlayIntegrityFix. Every other app sees the projector as it is. It changes nothing about the state of the boot, the keys or signatures, and it cannot pass a check that asks the hardware.

It works only while Google services are there: `sys.lumen.gapps` is `mounted:<n>` or `builtin`. An image without the add-on starts nothing of it. `setprop persist.sys.lumen.gms_compat 0` as root turns it off for good.

Google can refuse the identity on any day. Then `gms_props.conf` needs a newer one with a higher `serial`. The way without this helper is to register the projector at <https://www.google.com/android/uncertified>.

| file | place in the image | what |
|---|---|---|
| `src/gmsprops_hook.c`, `gmsprops_conf.c` | `lib/liblumen_gmsprops.so`, and `lib64/` on a base with 64 bit | the library that Android loads before one of these processes |
| `src/gmsprops_init.c`, `gmsprops_checkin.c`, `gmsprops_conf.c` | `bin/lumen_gmsprops` | sets the property `wrap.<process>`, and asks Google for one check-in when the answer about the device needs it |
| `devices/_image/gmsprops/lumen_gmsprops.rc` | `etc/init/` | when it runs |
| `devices/_image/gmsprops/gms_props.conf` | `etc/lumen/` | the identity |

## Build

`./gradlew :image-plan:gmsProps` compiles both files for both processors with the NDK r27c of `android-sdk.lock` and compares them with `devices/_image/gmsprops/gmsprops.sha256`. `image` does it by itself. The rows are in `image-plan/layer/parts/`: `every_image.tsv`, and the program itself in `arm32_layer.tsv` and `arm64_layer.tsv`.

After a change of the sources the task says the new SHA-256. Put them into that file in the same commit, and make the reviews anew ([how](../../image-plan/README.md#how-a-review-works)).

## Tests

`./gradlew suite-gmsprops` needs a C compiler and Python 3, `./gradlew suite-gmsprops-mutate` breaks the code on purpose. What Google answers can only be seen on a projector: `lumen_gmsprops status` as root, and the log with the tag `LumenGmsProps`.
