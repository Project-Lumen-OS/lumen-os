# support/: developer tools of the Lumen OS tree

Tools for the people who work on Lumen OS, never part of a release image. They build with the same recipes and
keys as the product apps, but no release recipe ships them.

| folder | what |
|---|---|
| `apps/LumenInfo` | "Signal Info" (`org.lumen.info`): what a projector receives, plays and outputs, as a TV screen and an overlay. In the HB test images only (README there). |

An app here is found by its APK name through `apps/app_dirs.tsv`, assembled by `tools/devices/assemble_app.py` and
built by `./gradlew apk`/`apks` like any other app; Gradle has it as `:support:<Folder>`. The tree guards and
checks that read every app (strings, theme, glyphs, HAL code tables, signal and overlay rules) read `support/apps` as
well.
