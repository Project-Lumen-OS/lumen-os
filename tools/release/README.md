# tools/release: one release kit for every model

**State.** The build ([image-plan](../../image-plan/README.md)) ends with an image, and the programs here make a release of it. The tasks of the
group `release` start them ([docs/RELEASE.md](../../docs/RELEASE.md#from-the-signed-images-to-the-publication)), and so do the stages of the workflow `release`
(`stage.py`, [docs/CI.md](../../docs/CI.md#a-release)). They are the same programs as in the table below. The private keys lie on a computer of their own, outside of
every repository, in one directory, `{keys}` in the descriptors. No program here reads one: `signature.py` asks for a signature and proves it. These parts belong to a release:

| what | where |
|---|---|
| the keys of a model and the signing of the files that the build orders | `tools/sign/`, `tools/devices/gen_device_keys.sh`, the public certificates in `keys/public`, `devices/*/certs` and `tools/play6/certs` |
| update packages, their payload, manifests and checks | `release/ota/` without `image/`, `licences.py` and `check_publish.py` |
| the kit, the names, the channels, the publication, what stays online | `tools/release/` |
| the catalog of the installer | `tools/devices/installer_catalog.py`, `installer_msgs_lang.py`, `trial_check.py`. They need a table of the separate Lumen Installer that is not here |
| what these need beside it | `tools/lumen/apkinfo.py`, `nogms_remove.txt`, `tools/erofs_kcheck.py`, `tools/devices/image_plan.py` |

The build orders the signatures and puts the signed files into an image: `./gradlew signOrder` and `./gradlew image -PsignedFiles=<directory>`, see
[image-plan](../../image-plan/README.md#signed-files). It reads which files need which key out of the finished tree.

A beta of any model is the same pipeline; what differs is data, read from the registry (`devices/README.md`) by
`model.py`: the tag prefix, the asset names, trial or updates, the channel files, the key folder, the certificate and a
sibling model's certificate that must refuse. No script here names a model, and a kit folder
holds only the files and logs of its release. No
script here calls a path that is not in the tree: `tools/arch/dead_paths.sh` (a guard of every CI lane) fails on such a
caller.

The build host is the `host` of the model's build table (`devices/<code>/model.toml` or its family file: an SSH
name, `build-host` in the descriptors, and `IMAGE_HOST` gives another one for one run).

| step | host | command |
|---|---|---|
| facts | any | `python3 tools/release/model.py CODENAME VERSION` (shell: `eval "$(...)"`) |
| name | any | `python3 tools/release/naming.py CODENAME VERSION`: TITLE and TAG of the release (model.py passes them on) |
| tables | signing computer | `python3 tools/release/models_table.py` after every release or catalog change: the supported projectors tables of the README sources, the install overview and the Installer README, from the live catalog and release list (`--check` only reports) |
| order | build host | `./gradlew signOrder -Pmodel=CODE -PimageVersion=V`: the packages, and the files that need a signature ([image-plan](../../image-plan/README.md#signed-files)) |
| signed files | build host | `python3 tools/release/signature.py files CODE V image-plan/build/sign-order HANDOVER --to DIR`: lays the order into the hand-over folder, and once it is answered the signed files into DIR |
| signatures | signing computer | `sign_job.py HOST:HANDOVER --work DIR --keys DIR` out of the archive of `pack_signer.sh` ([tools/sign](../sign/README.md)): the answer to every question of this table. It is the one way for every model |
| image | build host | `./gradlew image -Pmodel=CODE -PimageVersion=V -PsignedFiles=DIR` with what came back. Without it the image is unsigned, and none has the version of a release. What follows takes the signed image with its receipt `summary.tsv` beside it |
| finished image | build host | `python3 -B release/ota/check_finished.py --model CODE IMAGE`: the receipt, the signers, the [policy of the images](../../image-plan/policy/README.md) (adb, keys, the version code, foreign apps, files of the manufacturer), the film database key, the boot gate, the lists of the privileged packages, the update certificates. The tools of `release/ota` ask it by themselves (`scanner` in the `[ota]` tables), `ota.sh` asks it for the others, the computer release of the Play 6 (ext4) among them |
| digests | build host | `bash tools/release/ota.sh unsigned CODENAME VERSION IMAGE OUT` (models with updates): make_ota.py unsigned (`--device` with an ota table, else the model's `SUPER_GROUP`), then `sign_payload.py --check-only` recomputes `payload.hash` / `metadata.hash` without a key. Then `signature.py digests CODENAME VERSION OUT HANDOVER` until their signatures are there |
| finish | build host | `bash tools/release/ota.sh finish CODENAME VERSION IMAGE OUT CHANGELOG.json`: the package, its signature (own certificate yes, sibling no), ota_extractor byte for byte (without an ota table also `check_release_assets.py`), the file of every updater channel unsigned (`make_manifest.py --unsigned`). Red without the [OTA tools](../../docs/RELEASE.md#the-ota-tools), which prove the package |
| kit | build host | `bash tools/release/ota.sh kit CODENAME VERSION IMAGE OUT KIT NOTES CHANGELOG.json`: hard links, SHA256SUMS, notes, one file per channel of `CHANNEL_LIST` (an installer file in the shape of the live one; the first one of a model, 404 on the live URL, is made from the registry and the image, whose blobs set is in `blobs_allow.txt` or in the allow list the repo's recipe installs, when the image carries the recipe's `blobs.conf`, list and reader byte for byte, `LIVE_BETA` = a file or URL to copy from instead) |
| kit of Lumen OS Live | build host | `bash tools/release/ota.sh kit CODENAME VERSION IMAGE OUT KIT NOTES`: `system_dsu.img`, which is the image with an AVB hashtree footer under a key that is thrown away, `trial.sh` out of `vendors/<vendor>/trial.sh.in`, SHA256SUMS of both, notes |
| build record | build host | `build_info.py`, run by `ota.sh kit`: BUILD_INFO.txt out of the receipt and the image |
| delta | both | `python3 tools/release/delta.py` (below): the update from the build the channel names now, beside the full package |
| sums | build host | `signature.py sums CODENAME VERSION KIT HANDOVER`: SHA256SUMS and the channel files, each held to the model's certificate and refused by those of all others |
| verify | any | `bash tools/release/verify.sh CODENAME VERSION DIR`: sums, signatures (sibling refuses), trial.sh, manifests, and the payload of an update package, which needs the OTA tools |
| source | build host | BEFORE the images are built: P, the commit they are built from, is on `main` of this repository; every build of the release runs with `LUMEN_SOURCE_COMMIT=P` (the build writes `ro.lumen.source_commit=P` next to `ro.lumen.build_id`, and BUILD_INFO.txt of the kit gets `source_commit=P`); `bash tools/release/source_gate.sh KIT` (publish.sh runs it first): P on the public main, nothing held back, the public BUILD_INFO.txt (test `tools/devices/test/source_commit_test.sh`) |
| withdraw | build host | `bash tools/release/withdraw.sh CODENAME VERSION KIT/live_before [--first] [--really TAG]` ([a wave of betas](#a-wave-of-betas)) |
| publish | build host | `bash tools/release/publish.sh CODENAME VERSION KIT` with `GH_TOKEN` of an account that may write releases, and nothing else: the source gate, pre-release on the source commit P (make_latest=false), upload with BUILD_INFO.txt, download back + verify, the beta channel files (never the stable one), Latest unchanged; `--dry-run` first (no token). `--only release` and `--only channel` are its two halves, for the two stages of the workflow |
| stable | build host | `python3 tools/release/stable.py CODENAME VERSION DIR HANDOVER [--really TAG]` (below, "Stable") |
| channel guard | any | `python3 tools/release/channel_guard.py NEW.json... --live-dir DIR` or `--live-base URL` [`--save-live DIR`] [`--pairs`] [`--put REPO TAG`]: an empty set or an orphan `.sig` is refused (`--pairs`: also a `.json` without its `.sig`; the publish workflow uses it); the live state alone decides, whatever made the kit file (no marker): only an exact 404 of the exact URL with no redirect is "not live yet" (a redirect that ends in 404, any other error or a timeout stops the publish); a live file needs a higher `version_code` and the same `trial_only` (a JSON boolean, compared by type and value), the very same bytes are a no-op (nothing uploaded); `--put` reads the live state of every file, `.sig` included, and judges all before the first write, repeats the whole check before every attempt (a retry too), uploads create-only what was not live (a file that appeared since the check is never replaced) and replaces what was live (publish.sh runs it in the preflight with `--save-live` and right before the channel upload with `--put`; the publish workflow the same; test `test/channel_guard_test.py`) |
| store gate | build host | `python3 tools/release/store_gate.py CODENAME` (publish.sh runs it in its preflight): a bare image goes out only while Lumen Store serves every app of `devices/_image/bare_apps.tsv` for the model, in `store/v3` as a preinstalled app where v3 names the model (the units that carry it in /system take a Store copy first) and in `store/v4` as an app the Store installs, each at least its `min_version_code`, both catalogs signed by the module key; prepare and deploy those entries before the release |
| catalog | build host | `python3 tools/release/catalogue.py DIR HANDOVER [--really]`: the lists of `tools/devices/installer_catalog.py` out of what is out now, their signature, and the upload, which is read back. From a tree that holds every live row's data |
| what is out | any | `python3 tools/release/known.py FILE`: every version of every model on GitHub, withdrawn ones too. The plan of the images counts by it |
| prune | signing computer | after a release: `python3 tools/release/prune.py --refs <public repo> <site>/content --exclude '*/test/*' '*/releases.json' '*/catalog-v2.json' '*/restore.json'` prints what the retention rule keeps and deletes (a dry run); archive the DELETE set (every file + the release JSON, INDEX.tsv with size and sha256), then `prune.py apply --archive INDEX.tsv` with the same arguments, then `prune.py check` (test `test/prune_test.py`) |

`KIT` layout: the assets of `model.py ASSETS` (images as hard links into the build output), `notes.md`, and for a model
with updates `channel/update-<channel>.json` for every channel of `CHANNEL_LIST` (each with its signature).

Three kinds of release (`model.py KIND`, from the registry's `ota_engine` and, for a beta of Lumen OS Live alone, from `wave.tsv`): `ota` (update_engine updates: image, full
package, deltas, channel files), `trial` (Lumen OS Live only: `system_dsu.img` + `trial.sh`) and `computer` (updates
over the USB cable, `recovery-block`, the Play 6: the image, its SHA256SUMS signed with the model's key and the computer
installer zip of that image, no channel file). A computer release on the build host: `ota.sh kit CODENAME VERSION IMAGE
OUT KIT NOTES` (image link, SHA256SUMS, notes), `signature.py sums`, then `ota.sh installer CODENAME VERSION IMAGE OUT
KIT` (`release/ota/pack_installer.sh` from the public export's `installer/`, `INSTALLER_DIR`), `verify.sh` (the zip
must pair with the image) and `publish.sh`. In a Play 6 image of a version adb needs
authorisation and USB debugging is off.

The channels are model data (`model.py`): the Lumen Installer's beta channel (catalog `beta_manifest`) and the
updater's staging channel (ota `stage_channel`). The X50 line has two files (`<wire>-beta` in the Installer shape,
`<wire>-test` with the packages); the HB has one (`hb-test`: the Installer's beta choice and the updater's Beta
switch read the same file, so it carries the packages); the Z9X has no ota table: its one file `public-beta` on the
tag `z9x` is written by make_manifest.py without `--device`, its full update takes the build table's
`var.SUPER_GROUP`, and its certificate is the Installer's. `test/model_test.py` pins these facts.

`test/sign_proof.sh` (signing computer) asks for the signatures of the live SHA256SUMS and channel manifests again and compares them byte for byte.

## A wave of betas

`wave.tsv` has one row for each model that gets a beta: the last one and its day, the next version, and its way. `ota` is a release with
updates, `live` one of Lumen OS Live alone, also for a model of the registry that could take updates: `model.py` answers `KIND=trial` for
that version, the title says Live, the kit has `system_dsu.img` and `trial.sh`, there is no channel file, and the catalog offers no install
for good. The image must not offer it either: `check_finished.py` refuses one whose installer is not turned off, because that installer copies
the running system and needs no channel file. The word `open` in its last column means that nobody has decided yet.

`wave.py` takes the signed images of one build computer through all the steps of the table above, as far as each model gets, and goes on from
there when it is started again. It waits for the signing computer (`--handover`, else `LUMEN_HANDOVER`, else `DIR/handover`) and for a person: `wave.py go` names the
tag and the commit of one model after its dry run, and without it nothing is published.

```sh
./gradlew releaseCheck -Ptags=tags.txt                       # the table against the registry and the releases
python3 -B tools/release/wave.py candidates                  # the lines `candidates` for each devices/<model>/model.toml
./gradlew releaseRun -Pwork=DIR -Pimages=image-plan/build/images
python3 tools/sign/sign_job.py HOST:DIR/handover --work W --keys K    # on the signing computer, then the queue again
./gradlew releaseGo -Pwork=DIR -Pmodel=g0111 -Ptag=TAG -Pcommit=COMMIT
GH_TOKEN=... ./gradlew releasePublish -Pwork=DIR
```

After each group of models `./gradlew liveCatalogue` follows, because people with Lumen OS Live see a beta only through it.

`next` in `wave.tsv` is the next beta of the same x.y.z, the first beta of a higher one, or the x.y.z itself: a stable with a build of its own. That one goes the way of a
beta, so whoever follows the betas gets it first, and the step `stable` at the end makes it the stable.

**The notes** come out of one source, [changes/notes.toml](../../changes/notes.toml): a sentence or two for each change in Russian and English, since which day it is in the
system, for which models, and which files of [changes](../../changes/README.md) it tells about. `notes.py write` makes `notes.md` and the text
of the updater out of it, and `notes.py check` finds a file of `changes` that nobody has thought of.

**A bad beta** is taken back with `withdraw.sh CODENAME VERSION KIT/live_before`: the channel files of before, then the release as a draft.
It is a dry run until `--really TAG`. Then the catalog follows, and the repaired beta gets the next number.

## Stable

Every model has its own stable channel beside its beta, and moving a build from beta to stable is a decision about this model and this build.
`stable.py CODENAME VERSION DIR HANDOVER` shows what it would do, and `--really TAG` does it:

* A model with updates: its updater's stable file on its channel tag (`model.py` STABLE_CHANNEL / STABLE_FILES, from the catalog's
  `stable_manifest`; Z9X `update-public-nogms.json` on `z9x`, HB `update-hb-nogms.json` on `z9x-hb`, X50 line `update-<wire>-nogms.json` on
  `x50`) is written from the manifest that the beta channel offers for this build. Only `channel` changes. It is signed with the OTA key of the
  model and verified with its certificate. Refused are a build that the beta channel does not offer, a `version_code` below the live stable file,
  and a model whose stable channel is closed (`ota_conf.channel_open`).
* Every model: the release becomes a normal one (not a pre-release) with `make_latest=false`, and is then its stable in the catalog of the Lumen
  Installer (`catalogue.py`), in the models table and on the site.
* A copy of the stable file on the release marked Latest gets the same bytes, if that release has a file of this name: Z9X images up to 1.0.7 read
  `releases/latest/download/update-public-nogms.json`.

`publish.sh` never writes a stable channel (it refuses a kit that holds one) and never moves Latest.

The Latest flag is no model's and nothing new reads it: Lumen OS images read their model's channel tag, the
Installer reads its catalog, the site the catalog and the release list (`releases/latest` of the lumen-installer
repository is the Lumen OS Live app's own, a different repository). `check_release.py` notes a Latest without the
legacy Z9X file and checks the copy when it is there.

## Deltas (incremental updates)

A full package is the whole system (Z9X ~770 MB); a delta holds only the blocks that changed since the build a unit runs.
`delta.py` makes one per release from the build its channel file names right before the publish (the last published
build of that channel), for every model with update_engine updates: the model's OTA tools come from its registry entry
(`ota_tools`, else `release/ota`), nothing is named per model. Files stay on GitHub only: the source is the published
system.img of the source release (its signed SHA256SUMS), the delta zip and metadata are assets of the new release.

| step | host | command |
|---|---|---|
| source | build host | `delta.py source CODENAME --channel <live updater channel URL> --out SRC`: downloads and checks the source image (signature of SHA256SUMS, sha256, its build_id and version_code = the channel's) |
| build | build host | `delta.py build CODENAME --source SRC --like FULL_DIR --new NEW.img --out DIR`: make_ota unsigned with --old (same timestamp and super group as the full package in FULL_DIR), then APPLY_OK: update_engine's apply code (`delta_generator` of the OTA tools) turns SRC's image into NEW byte for byte |
| ask | build host | `delta.py ask CODENAME DIR HANDOVER` until payload.sig and metadata.sig are in DIR (refused by every other model's certificate) |
| finish | build host | `delta.py finish CODENAME DIR --old SRC/<image> --new NEW.img`: the signed `...-from-<old>-ota.zip` + `-payload_metadata.bin`, applied again from the zip |
| entry | build host | `delta.py entry CODENAME DIR --manifest <the updater channel json> --base-url https://github.com/<repo>/releases/download/<TAG>/`: the `incremental` entry, then the manifest needs its signature as usual |

Put the two delta files into KIT: `publish.sh` uploads and downloads back every `*-from-*` file, `verify.sh` checks
the entries. The manifest entry (`incremental`, read only by updaters that fall back to the full package) carries
`from_build_id`, `from_version`, `from_version_code`, `from_sha256`, url, size, sha256, payload range, metadata and
payload_properties; older updaters read only `packages` and keep taking the full one. The updater takes a delta only
when its build_id and version_code are the source's, never from a USB stick, and after any failure of the delta (its
sha256, metadata, a 404, update_engine's error) it offers the full package of the same manifest
(apps/core/lumen-updater DeltaRule). The Z9X runs the same steps on its `update-public-beta.json`.

## Naming

One scheme for every release, computed by `naming.py` from the registry (name, models, ota_engine, catalog.conf):

    title  Lumen OS <version> · <Model> (<codes>)          e.g. Lumen OS 1.1.0-beta4 · Z9X (G0082)
           Lumen OS <version> · <Model> (<codes>) · Live   a model with Lumen OS Live only
    tag    <slug>-<version>                                the catalog.conf tag, e.g. z9x-hb-1.0.10-beta24
    channel releases: Lumen OS updates · <Model> (<codes>)

A new model's slug is its name in lowercase letters and digits (`naming.py --slug "XGIMI RS 20 Pro"` gives rs20pro,
a slug any model has or had gets `-<code>`), never the bare model code. Published tags never change: they are in
download URLs, asset names, the Installer catalog and the site. When a slug changes (2026-12-08: the RS30, MIRA and AURA
lines tagged by code or by a name another model shares now take their name's slug), the old pattern stays in the
model's `catalog.conf` `tags_before`; every reader of published tags takes both (`naming.of_tag`, `naming.line`,
`installer_catalog.py`, `prune.py`, `models_table.py`, the stats tables of the task `modelTables`), only new
releases take the new one. A kit finds a line's previous build with `naming.py --line CODENAME` (tag names on stdin) and
the version of a tag with `naming.py --of-tag TAG`, never by cutting the slug off the tag.

Where the registry keeps it: `name` (the maker first, no CJK) and `slug` in the table `[facts]` of
`devices/<code>/model.toml`. The tags, the names of the files and the update channels are made of them by the rules in
`vendors/xgimi/xgimi.toml`; a model says only what is different ([devices/README.md](../../devices/README.md)). Pages
show a model as `<Name> (<codes>)` (`naming.title`, `naming.brand_label`: the stats server's `labels` the admin
panel shows). Test: `test/naming_test.py` (class Registry guards all of it).

## Retention

Old builds do not stay on GitHub. `prune.py` keeps the Latest release, every release whose tag is not a version (the
update channels, the Installer's `index`), every release a live file names (the signed Installer catalogs, every
update-*.json with its full and delta packages, a `{version}` template resolved through its channel file) or a
`--refs` tree links (the public README and docs, the site's sources), and per release line the newest stable, the
current beta and the one before it (the build the current delta starts from); the Installer keeps its two newest
versions. Everything else goes, drafts included. `apply` deletes a release with its tag only when INDEX.tsv proves its
release.json and every file archived with GitHub's size and sha256, and it computes the plan again from the live
state first.
