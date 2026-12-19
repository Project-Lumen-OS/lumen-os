# tools/release: one release kit for every model

A beta of any model is the same pipeline; what differs is data, read from the registry (`devices/README.md`) by
`model.py`: the tag prefix, the asset names, trial or updates, the channel files, the key folder, the certificate and a
sibling model's certificate that must refuse. No script here names a model, and no release gets a copied kit any more
(the per-release kit copies of x50beta*, rs30pub*, g0170 and the X50 / TITAN payload, manifest and kit
scripts of beta-1201b are replaced by this folder; a kit folder now holds only that release's files and logs). No
script here calls a path that is not in the tree: `tools/arch/dead_paths.sh` (a guard of every CI lane) fails on such a
caller.

The build host is the `host` of the model's build table (`devices/<code>/model.toml` or its family file: build-host,
`build-host`, for every model but the Z9X since 2026-12-06; `IMAGE_HOST` overrides it for one run). build-host has
no sudo: the compose runs rootless there (tools/build/README.md "Rootless"), with the sudo path's bytes on the same
host. Across hosts an erofs image can still differ in the numbers of its shared xattrs (mkfs.erofs 1.7.1 numbers them
in the order the host's file system lists a folder; owners, modes, labels and contents are the same), so a byte
compare of two builds runs both on one host.

| step | host | command |
|---|---|---|
| facts | any | `python3 tools/release/model.py CODENAME VERSION` (shell: `eval "$(...)"`) |
| name | any | `python3 tools/release/naming.py CODENAME VERSION`: TITLE and TAG of the release (model.py passes them on) |
| tables | Mac | `python3 tools/release/models_table.py` after every release or catalog change: the supported projectors tables of the README sources, the install overview and the Installer README, from the live catalog and release list (`--check` only reports) |
| apps + platform set | Mac | `./gradlew apks -Pmodel=CODE -Plumen.keys=release -Plumen.apksOut=build/CODE/stage` (+ the base's signing: `tools/devices/sign_device.py CODE base-import <base export>` then `all` for the models whose non-platform APKs keep the base build's keys; the Z9X, every APK on its release keys: `tools/sign/apex_sign.py run <base export tar> <apex dir>`, `tools/sign/sign_tar.py <tar> <signed tar> --apex-dir <apex dir>`, then `sign_tar.py --base-signed build/g0082/stage --base-dir <base export> <signed tar>`) |
| stage + compose | Mac, build host | `python3 tools/build/build.py files CODENAME` lists every staged input (family files included); `build.py compose VERSION --stage-only`, then `--image-only` on the build host |
| digests | build host | `bash tools/release/ota.sh unsigned CODENAME VERSION IMAGE OUT` (models with updates): make_ota.py unsigned (`--device` with an ota table, else the model's `SUPER_GROUP`), then `sign_payload.py --check-only` recomputes `payload.hash` / `metadata.hash` without a key; the Mac signs them with `sign.sh CODENAME VERSION DIR --digests`. The device's scanner (`build-logic/image/check_public.py`, run first) reads the bound lists of the build host's `~/lumen-stock` (or `$LUMEN_STOCK`): the base list of the recipe's base pin (`--make-base`) and a stock list of every source of the family's `image/stock.tsv` (`--make-stock`); without them every RS and X50 image is refused, so make them once per host (seconds; commands in the scanner's header) |
| finish | build host | `bash tools/release/ota.sh finish CODENAME VERSION IMAGE OUT CHANGELOG.json`: the package, its signature (own certificate yes, sibling no), ota_extractor byte for byte (without an ota table also `check_release_assets.py`), the file of every updater channel unsigned (`make_manifest.py --unsigned`) |
| kit | build host | `bash tools/release/ota.sh kit CODENAME VERSION IMAGE OUT KIT NOTES CHANGELOG.json`: hard links, SHA256SUMS, notes, one file per channel of `CHANNEL_LIST` (an installer file in the shape of the live one; the first one of a model, 404 on the live URL, is made from the registry and the image, whose blobs set is in `blobs_allow.txt` or in the allow list the repo's recipe installs, when the image carries the recipe's `blobs.conf`, list and reader byte for byte, `LIVE_BETA` = a file or URL to copy from instead) |
| delta | build host, Mac | `python3 tools/release/delta.py` (below): the update from the build the channel names now, beside the full package |
| sign | Mac | `./gradlew signRelease -Pmodel=CODE -Pversion=V -Pkit=KIT` (`tools/release/sign.sh`; `./gradlew release` = sign + verify + a GitHub draft): SHA256SUMS, the two channel manifests, the payload digests; only small files cross the line, keys never leave the Mac |
| verify | any | `bash tools/release/verify.sh CODENAME VERSION DIR`: sums, signatures (sibling refuses), trial.sh, manifests, payload |
| source | build host | BEFORE the images are built: the export of the image's source commit to the public repository gives commit P (`docs/repo/README.md` "Source commit"); every build of the wave runs with `LUMEN_SOURCE_COMMIT=P` (props.py writes `ro.lumen.source_commit=P` next to `ro.lumen.build_id`, the build's BUILD_INFO.txt gets `source_commit=P`); `bash tools/release/source_gate.sh KIT` (publish.sh runs it first): P on the public main, nothing held back, the public BUILD_INFO.txt (test `tools/devices/test/source_commit_test.sh`) |
| publish | build host | `gh auth token \| ssh build-host 'export GH_TOKEN=$(cat); bash <tree>/tools/release/publish.sh CODENAME VERSION KIT'`: the source gate, pre-release on the source commit P (make_latest=false), upload with BUILD_INFO.txt, download back + verify, the beta channel files (never the stable one), Latest unchanged; `--dry-run` first (no token) |
| stable | Mac | only after the chosen wording for this model and build: `tools/kt/kt promote plan CODENAME TAG`, then `tools/kt/kt promote run CODENAME TAG --approved "<his words>"` (below, "Stable") |
| channel guard | any | `python3 tools/release/channel_guard.py NEW.json... --live-dir DIR` or `--live-base URL` [`--save-live DIR`] [`--pairs`] [`--put REPO TAG`]: an empty set or an orphan `.sig` is refused (`--pairs`: also a `.json` without its `.sig`; the publish workflow uses it); the live state alone decides, whatever made the kit file (no marker): only an exact 404 of the exact URL with no redirect is "not live yet" (a redirect that ends in 404, any other error or a timeout stops the publish); a live file needs a higher `version_code` and the same `trial_only` (a JSON boolean, compared by type and value), the very same bytes are a no-op (nothing uploaded); `--put` reads the live state of every file, `.sig` included, and judges all before the first write, repeats the whole check before every attempt (a retry too), uploads create-only what was not live (a file that appeared since the check is never replaced) and replaces what was live (publish.sh runs it in the preflight with `--save-live` and right before the channel upload with `--put`; the publish workflow the same; test `test/channel_guard_test.py`) |
| store gate | build host | `python3 tools/release/store_gate.py CODENAME` (publish.sh runs it in its preflight): a bare image goes out only while Lumen Store serves every app of `devices/_image/bare_apps.tsv` for the model, in `store/v3` as a preinstalled app where v3 names the model (the units that carry it in /system take a Store copy first) and in `store/v4` as an app the Store installs, each at least its `min_version_code`, both catalogs signed by the module key; prepare and deploy those entries before the release |
| catalog | Mac + build host | `tools/devices/installer_catalog.py` with `--out-dir --live` from a tree that holds every live row's data, signed on the Mac, verified on the build host |
| prune | Mac | after a wave: `python3 tools/release/prune.py --refs <public repo> <site>/content --exclude '*/test/*' '*/releases.json' '*/catalog-v2.json' '*/restore.json'` prints what the retention rule keeps and deletes (a dry run); archive the DELETE set (every file + the release JSON, INDEX.tsv with size and sha256), then `prune.py apply --archive INDEX.tsv` with the same arguments, then `prune.py check` (test `test/prune_test.py`) |

`KIT` layout: the assets of `model.py ASSETS` (images as hard links into the build output), `notes.md`, and for a model
with updates `channel/update-<channel>.json` for every channel of `CHANNEL_LIST` (each signed by `sign.sh`).

Three kinds of release (`model.py KIND`, from the registry's `ota_engine`): `ota` (update_engine updates: image, full
package, deltas, channel files), `trial` (Lumen OS Live only: `system_dsu.img` + `trial.sh`) and `computer` (updates
over the USB cable, `recovery-block`, the Play 6: the image, its SHA256SUMS signed with the model's key and the computer
installer zip of that image, no channel file). A computer release on the build host: `ota.sh kit CODENAME VERSION IMAGE
OUT KIT NOTES` (image link, SHA256SUMS, notes), `sign.sh` on the Mac, then `ota.sh installer CODENAME VERSION IMAGE OUT
KIT` (`release/ota/pack_installer.sh` from the public export's `installer/`, `INSTALLER_DIR`), `verify.sh` (the zip
must pair with the image) and `publish.sh`. The Play 6 image of a version is its recipe's release variant
(`build.py plan g0058 1.0.10-beta5 --release`: adb needs authorisation, USB debugging off, what
`release/image/release_image.sh` made of the tested tN images of play6-1.0.10-beta1 .. 1.0.10).

The channels are model data (`model.py`): the Lumen Installer's beta channel (catalog `beta_manifest`) and the
updater's staging channel (ota `stage_channel`). The X50 line has two files (`<wire>-beta` in the Installer shape,
`<wire>-test` with the packages); the HB has one (`hb-test`: the Installer's beta choice and the updater's Beta
switch read the same file, so it carries the packages); the Z9X has no ota table: its one file `public-beta` on the
tag `z9x` is written by make_manifest.py without `--device`, its full update takes the build table's
`var.SUPER_GROUP`, its key is `<keys_dir>/ota.pk8` and its certificate the Installer's. `test/model_test.py` pins
these facts (`test/model_mutate.sh`: every mutant killed) and `test/sign_proof.sh` re-signs the live files of every
model byte for byte.

Proof of this kit against what the copied kits published (2026-11-21): `test/sign_proof.sh` (Mac) re-signs the live
SHA256SUMS and channel manifests of X50 Ultra beta12, Ultra Max beta12, TITAN Noir beta4, Noir Pro beta5, Noir Max
beta5 and RS30 Ultra beta1 byte for byte (10 of 10 signatures), and `publish.sh --dry-run` on build-host downloaded
back and verified the live TITAN Noir Max beta5, RS30 Ultra beta1 and X50 Ultra beta12 (sums, signatures with the
sibling refusing, trial.sh, both channel manifests; the payload signature check runs where `delta_generator` is on
PATH, llm has none).

## Stable

Every model has its own stable channel beside its beta (2026-12-10: no model is the only one with a stable,
and moving a build from beta to stable is his call, for any model). A model with updates: its updater's stable file
on its channel tag (`model.py` STABLE_CHANNEL / STABLE_FILES, from the catalog's `stable_manifest`; Z9X
`update-public-nogms.json` on `z9x`, HB `update-hb-nogms.json` on `z9x-hb`, X50 line `update-<wire>-nogms.json` on
`x50`). Every model: its newest normal (not pre-) release is its stable in the Lumen Installer's catalog
(`installer_catalog.py`), the models table and the site. `publish.sh` never writes a stable channel (it refuses a kit
that holds one) and never moves Latest.

`tools/kt/kt promote` turns a published beta into the model's stable, run by the lead on the Mac after the maintainer's
word, never by CI or a kit:

    tools/kt/kt promote plan CODENAME TAG                         the checks and what would change, nothing written
    tools/kt/kt promote run CODENAME TAG --approved "<his words>"  the stable file, the release flag, a record

For a model with updates it writes the stable file from the manifest the beta updater channel offers for TAG (only
`channel` changes), signed with the model's OTA key and verified with its certificate; it refuses a build the beta
channel does not offer, a lower version_code than the live stable file (channel_guard's rule) and, with an ota table,
a stable channel whose T7 gate is closed (`ota_conf.channel_open`). A copy of the stable file on the release marked
Latest (the Z9X images up to 1.0.7 read `releases/latest/download/update-public-nogms.json`) gets the same bytes.
Then TAG becomes a normal release with `make_latest=false`; Latest must be unchanged at the end. The record
`promote-TAG/promoted.txt` keeps his words, the sha256 of the files and every step; a rerun skips what is done. After
it: the catalog (`installer_catalog.py`), the site run and `models_table.py`, as after a publish. `z9x-1.0.10` stays
the Z9X's stable until he promotes a newer Z9X build.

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
| build | build host | `delta.py build CODENAME --source SRC --like FULL_DIR --new NEW.img --out DIR`: make_ota unsigned with --old (same timestamp and super group as the full package in FULL_DIR), then APPLY_OK: update_engine's apply code on the host turns SRC's image into NEW byte for byte |
| sign | Mac | copy DIR/{ota.json,payload.hash,metadata.hash,source.json} to the Mac, `delta.py sign CODENAME DIR`, payload.sig + metadata.sig back (refused by every other model's certificate) |
| finish | build host | `delta.py finish CODENAME DIR --old SRC/<image> --new NEW.img`: the signed `...-from-<old>-ota.zip` + `-payload_metadata.bin`, applied again from the zip |
| entry | build host | `delta.py entry CODENAME DIR --manifest <the updater channel json> --base-url https://github.com/<repo>/releases/download/<TAG>/`: the `incremental` entry, then the Mac signs the manifest as usual |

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
`installer_catalog.py`, `prune.py`, `models_table.py`, the stats tables of `tools/stats/gen_models.py`), only new
releases take the new one. A kit finds a line's previous build with `naming.py --line CODENAME` (tag names on stdin) and
the version of a tag with `naming.py --of-tag TAG`, never by cutting the slug off the tag.

Where the registry keeps it: `devices/<code>/model.toml` `[device] name` (the maker first, no CJK) and the `[catalog]`
tag; a model whose build table names them too (`var.NAME`, `var.TAGP`: the image's About and build id) keeps both as
`[facts] name` and `slug`, every table referring to them (`tag = { fact = 'slug', suffix = '-{version}' }`). Pages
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
