# The teaching models

A few models that nobody has, in the form of the real ones: `devices/<id>/model.toml` with their families in `vendors`. The tests about packaging run on them. They ask whether a tree, an archive or an image is what was reviewed, and for that any models will do. The tests about the real models take the real files, see [image-plan/README.md](../../../README.md).

**Nothing here is a fact about a device.** The ids, stocks and digests are made up. `g0082` and `g0171` are ids of real models too, and what the files say about them here is made up all the same.

## Who touches them

Somebody who adds or changes a **rule** about a model: a new word, a new kind of guard. Not somebody who adds a model, a stock, a decision or a package. If a test about packaging turns red because of a new model, it reads a real file that it should not.

`packages.tsv` says which package each of the models gets, in the form that `assembleApps` writes for the real ones. The packages themselves are neutral files, see `Bench` in `ProducerBindTest.kt`. `Miracast` has the version that a case of `PackInputsTest` counts from.
Where a package lies is said by the real table, [apps/places.tsv](../../../apps/places.tsv).

## The models

| id | stocks | which question it is there for |
|---|---|---|
| `g0082` | 3 | The model of a case that needs no other one: arm64, EROFS, the Projector in `app/`. |
| `g0171` | 3 | arm32, the Projector in `priv-app/`, only for Lumen Live. `v1.2.11` is open, the two others were only tried. |
| `twin000` | 2 | Another model with the stocks, apps and places of `g0171`, and open for everything: only the model itself tells the two apart, and evidence and exceptions of one are none for the other. |
| `eye000` | 3 | arm64 with LumenEyeGuard and both kinds of overlays, 17 apps. The records, layers and releases of `PackInputsTest` are about it. |
| `hb000` | 2 | Another vendor interface, and a Projector of its own. |
| `ext4000` | 2 | ext4 in place of EROFS, no line, no beta, and a test app that has a package of its own. |
| `other000` | 1 | Another maker: a stock of four numbers, none of the apps for the parts of xgimi, never published, no menu in its Projector. |
| `line000` | 1 | Another line with the recipe of `g0082`: the same apps by name and other packages of three of them. |
| `held000` | 1 | A held model: it has no layout, and every program refuses it. |
| `gone000` | 1 | A model that is only described. It has no image, and its code is still taken. |

Together they give each package a place. A model that is taken out has to leave that true.

A case that needs a model with a fault changes the text of one: `Here.planner(Here.teachingCheckout, "devices/g0082/model.toml" to { ... })`.
