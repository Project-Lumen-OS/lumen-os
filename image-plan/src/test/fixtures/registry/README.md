# The teaching tables

These are the tables of the registry in small, in the form of the real ones. The suites about packaging run on them. They ask whether a tree, an archive or an image is what was reviewed, and for that any pairs will do. The suites about the real models take the real tables: `planCases`, `planRegistry`, `matrixCheck`, `matrixTest`, `projectorDataTest`, `selfBuildTest` and the others that [image-plan/README.md](../../../../README.md) names.

**Nothing here is a fact about a device.** The ids, stocks and digests are made up. Only `g0082` and `g0171` are ids of real models, because `DeviceProof` knows the two devices of the owner by these names. What the tables say about them here is made up all the same.

## Who touches them

Somebody who adds or changes a **rule** of the registry or of a table: a new field, a new kind of guard, another form of a row. Not somebody who adds a model, a stock, a verdict or a package. If a suite about packaging turns red because of a new model, it reads a real table that it should not.

`packages.tsv` says which package each of the models gets, in the form that `assembleApps` writes for the real ones. The packages themselves are neutral files, see `Bench` in `ProducerBindTest.kt`.

## The models

| id | stocks | which question it is there for |
|---|---|---|
| `g0082` | 3 | The pair of a case that needs no other one is `v6.15.58`: arm64, EROFS, the Projector in `app/`, owner and label in the recipe. `v6.15.62` has the same apps at the same places, so only the pair itself tells the two apart. `v6.15.19` was only tried: `DeviceProof` refuses it. |
| `g0171` | 3 | arm32, the Projector in `priv-app/`, only for Lumen Live. `v1.2.11` is open, the two others were only tried. |
| `twin000` | 2 | Another model with the stocks, apps and places of `g0171`, and without its boundary: evidence and exceptions of one are none for the other. |
| `eye000` | 3 | The recipe with includes, on arm64: LumenEyeGuard, both kinds of overlays, 17 apps. The records, layers and releases of `packInputsTest` are about it. `v1.0.3` has a verdict behind a switch. |
| `hb000` | 2 | A recipe that names neither owner nor label of a package, and an app that only a test image has. |
| `ext4000` | 2 | ext4 in place of EROFS, no line, no device list, and a test app that has a package of its own. |
| `other000` | 1 | Another maker: a stock of four numbers, the included recipe for everybody but xgimi, never published, no menu in its Projector. |
| `line000` | 1 | Another line with the recipe of `g0082`: the same apps by name and other packages of three of them. |
| `held000` | 1 | A held model: it has no layout, and every program refuses it. |

Together they give each package a place. A model that is taken out has to leave that true.

## The digests

No program is told that these tables are not the real ones, and a build takes none of them. `Planner.unreviewed` reads the first four without asking for their review. For the suites that go through the programs of a build, `teachingModule` in `TeachingModule.kt` makes a module out of this directory, and the JVM of the suite answers the digest of each table with the reviewed one.

Digests that have to be right:

* In `app-operations.tsv` the last column says where an app goes. For `place` it is the SHA-256 of `{sys}/<path>`, `0644`, `0`, `0` and `{LABEL}` with tabs between them, for `install` that of `0644` and `{sys}/<path>`:
  `printf '{sys}/%s\t0644\t0\t0\t{LABEL}' app/LumenTvInput/LumenTvInput.apk | sha256sum`
  A row `same` has the SHA-256 of `{mn}/system/<path>` as its input and the input of the app as its result.
* `Miracast` has the version that a case of `packInputsTest` counts from.
