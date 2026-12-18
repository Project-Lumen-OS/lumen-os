# apps/updater: the one updater app (org.lumen.updater, "Lumen OS update")

Every model's updater is this app: the shared module `apps/core/lumen-updater` (the whole app: screens, checks,
download, install, statistics) plus three pieces of model data. Every model ships it as one APK,
`/system/app/LumenUpdater/LumenUpdater.apk` (the names the first builds had are rows of `apps/app_aliases.tsv`); the
package `org.lumen.updater`, its signer and the OTA wire ids never change, so an installed unit keeps the app's data
and grants across the update that moves the APK.

## What a model gives

| piece | where | what |
|---|---|---|
| manifest | `apps/updater/AndroidManifest.xml` (update_engine, A/B models) or the model's own file (`devices/g0058/apps/updater/AndroidManifest.xml`: system uid and RECOVERY for the Play 6's recovery install) | the `file ... AndroidManifest.xml` line of the recipe |
| target spec | `apps/updater/target.spec` (every model whose image names its OTA facts in `ro.lumen.ota.*`) or `devices/<code>/apps/updater/target.spec` (Z9X, Play 6) | the facts of `Target.SPEC` (UpdateTarget): property prefix, wire id, version scheme, channel rule, manifest files, guide, download folder, install kind, install checks |
| version | the recipe's `version CODE NAME` line | only for an APK whose manifest has no version (`LumenUpdater` 8 1.0.7) |

The recipes (`apps/updater/LumenUpdater.layers` with its byte copies in the HB line's `app/` and
`vendors/<vendor>/lines/x50/app/`, decision O7; the Z9X's and the Play 6's own `devices/<code>/app/LumenUpdater.layers`
next to their target data) name `include apps/updater/app.modules` (the shared modules, `R_EXTRA_PACKAGES`, the skip
list), their manifest and one `gen` line:

    gen       apps/updater/tools/UpdaterTarget.java <spec> src/org/lumen/updater/Target.java

`tools/devices/assemble_app.py` runs the program (`java apps/updater/tools/UpdaterTarget.java SPEC --root <gsi>`,
one JDK file, the JDK of the APK build) and puts its output into the assembled tree. `Target.java` is never kept in
the tree; the gates read the assembled tree as before (`tools/release/gate.py`, `tools/play6/z9x_gate.sh`), and
`./gradlew updaterTargets` writes every model's `Target.java` to `build/gradle/updater-targets/<code>/` for a look.

## The target spec

One line per fact, `WORD VALUE...`; `#` lines are comments of the data file and never reach the source. The order of
the builder lines is the order of the calls in `Target.java`.

| word | Java |
|---|---|
| `doc TEXT` | one line of the class comment (first, before every other word); `<`, `>`, `&` are escaped |
| `note TEXT` | one `//` line before the next builder line |
| `channel_tag TAG` | `static final String CHANNEL = UpdateTarget.DOWNLOADS + "TAG/"`; manifest files are then relative to it |
| `props PREFIX` | `.props("PREFIX")` |
| `device ID` / `device_from PROPERTY` | `.device("ID")` (the wire id, frozen) / `.deviceFrom("PROPERTY")` |
| `versions legacy\|o1` | `.versions(VersionScheme.LEGACY\|O1)` |
| `channels fixed\|pair` | `.channels(ChannelRule.FIXED\|PAIR)` |
| `default_manifest FILE` | `.defaultManifest(CHANNEL + "FILE")`, without a channel tag `UpdateTarget.DOWNLOADS + "FILE"` |
| `beta STABLE BETA` | `.beta("STABLE", CHANNEL + "BETA")` |
| `fallback_file FILE` | `.fallbackFile("FILE")` |
| `guide PATH` | `.guide(UpdateTarget.PROJECT_URL + "/blob/main/PATH")` |
| `dir app_data\|cache` | `.dir(OtaDir.APP_DATA\|CACHE)` |
| `install update_engine\|recovery` | `.install(InstallKind.UPDATE_ENGINE\|RECOVERY)` |
| `checks NAME` / `checks_from PROPERTY NAME` | `.checks(InstallChecks.NAME)` / `.checksFrom("PROPERTY", InstallChecks.NAME)` |
| `dsu_handover true\|false`, `hide_without_device true\|false` | `.dsuHandover(..)`, `.hideWithoutDevice(..)` |
| `compressed_snapshots ota.conf` | `.compressedSnapshots(...)`: the `wire_id` of every `devices/*/ota.conf` with `vabc=yes`, sorted |

A new model with updates over `ro.lumen.ota.*` needs no spec: its recipe copy takes `apps/updater/target.spec`,
and its `devices/<code>/ota.conf` adds its wire id to the compressed-snapshot list when its vendor says `vabc=yes`.

## Tests

`apps/updater/test/<kind>/run.sh` assembles one model's updater and runs the host tests of its target:
`neutral` (the HB and X50 family target: channels, beta, install checks, the boot gate, the compressed-snapshot list
against `ota.conf`, the recipe copies), `fixed` (the Z9X: the fixed channel tag with its beta file, the guide links)
and `recovery` (the Play 6: its own channel, no beta). The shared code has its own suite
(`apps/core/lumen-updater/test/run.sh`, with the facts of every recipe's target, `TargetFactsTest`) and mutants
(`apps/core/lumen-updater/test/mutate.py`, also on the specs and on `tools/UpdaterTarget.java`). Suites
`lumenupdater_ota`, `updater_fixed`, `updater_recovery` of `tools/arch/suites.sh`.

## History

`CHANGES.md` is the updater's changelog since 1.0 (published under `docs/dev/changes/`). Until 2026-12-02 the three
builds had their own folders, each with a hand-written `Target.java`; the specs reproduce those files byte for byte.
Until 2026-12-11 they also had three APK names (`apps/app_aliases.tsv`).
