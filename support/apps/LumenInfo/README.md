# LumenInfo ("Signal Info", org.lumen.info)

A developer app for the Z9X HB: what the projector receives, plays and outputs (video, HDR, audio, the HDMI inputs
with their built-in EDID, the device on the ARC / eARC port, system), as a TV screen and as an always-on-top overlay.
Owner rule: never in a release image.

## Where it ships

Only in the HB test images: `devices/g0130/build.conf` derives the image flag `info` for every variant but the public
ones (`derive=... info:!pub|otatest`), and the `lumen,info` rows of `devices/g0130/image/steps.tsv` install
`/system/priv-app/LumenInfo/LumenInfo.apk` with `privapp-permissions-lumeninfo.xml`. The APK name and the package
stay as they are on the units (`apps/app_dirs.tsv` maps the APK name to this folder).

The app runs as the system uid (`android:sharedUserId="android.uid.system"`): the HB vendor policy lets only
system_app reach the `xgimi.hardware.gmpf` services and the EDID files, so a working build is signed with the HB
platform key.

## Build

- the HB build (its platform key, on the Mac): `./gradlew apk -Pmodel=g0130 -Papp=LumenInfo -Plumen.keys=release`
- a compile check with the public test key: `./gradlew :support:LumenInfo:assemble`
- the recipe `app.layers` takes the theme module `apps/core/lumen-ui` and this folder.

## Data and HAL

It talks to the HB gmpf HAL only through the getters of its call plan (`core/Hb.java` PLAN): every row must be in
`devices/g0130/research/allowed.tsv` or `allowed_lumeninfo.tsv` (read-only getters the owner allowed) and in the HB
code table. The code constants `hal/HalCodes.java` are generated from `devices/g0130/hal/codes.tsv`
(`vendors/xgimi/tools/hal/gen_codes.py`).

## Tests

`test/run.sh` (suite `lumeninfo_run`): the EDID decoder, the dump parsers, the HB facts, the HAL call plan against
the allow lists, static checks of `src/`. `tools/devices/test/hb_gmpf_hash_test.sh` holds its gmpf hash rule equal to
the projector app's.
