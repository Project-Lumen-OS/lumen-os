# The interfaces to XGIMI's hardware

| folder | who has it |
| --- | --- |
| `gmpf-base` | every projector with the gmpf interface: Z9X, RS 20, T10, Z9X HB, Play 6. The eye protection, the focus motor, the setup, the vendor side of the equalizer, all over the clients of `../modules/lumen-gmpf` |
| `gmpf` | Z9X, RS 20, T10 and Z9X HB: one menu, one session with the vendor, one standby |
| `gmpf-parts` | what single models of `gmpf` have over one of the shared parts of the app: the stored lens positions |
| `hidl` | the HIDL transport of the Z9X, the RS 20, the T10 and the Play 6, and what their clients send alike |
| `hidl-gmpf` | Z9X, RS 20 and T10: clients, codes, what only their stock has |
| `aidl-gmpf` | Z9X HB: the same over AIDL |
| `play6-hidl` | Play 6 |
| `mt9681-aidl` | every projector with the MT9681 chip: X50, TITAN, RS30, MIRA, AURA, Dangbei S9 ([README](mt9681-aidl/README.md)). It takes nothing of gmpf |

What only some models of `gmpf` have, such as the rotation of the picture, is a feature of `gmpf.features` and a `GmpfPart`. The model or its family takes it in `app/LumenProjector.parts` and names it in the class
`Parts` beside that file; the shared code asks `Parts.ALL`. A menu with the row and an app without the part, or the other way round, is refused. A part that
needs one of `apps/LumenProjector/parts`, such as the stored lens positions, is a folder in `gmpf-parts`, which the recipe takes with the same word `feature`.

## A new call to the vendor

**Z9X, RS 20 and T10.** Nobody writes a number. It follows from the name of the call and the firmware (`../hal-tables/gmpf-hidl/codes.tsv`):

1. A line in `hidl-gmpf/calls.tsv`, whose head explains the columns: the call by its name, its arguments, which values may go out, and the firmwares that have it if not all do.
2. The operation in `GmpfOp` of `../modules/lumen-gmpf`, if it is a call of the shared client. It finds its code by the name of the stock method.
3. `./gradlew generateHalCodes` writes `HalCodes` with the numbers of the Z9X. The packages of the other models get theirs while they are put together (`gen hal-codes`), by `hal_firmwares` of the model.
4. A method in `GmpfClient` or `Gmpf2Client`. For a row of the menu: its name in `HidlStock`, and one `GmpfRow` in `HidlRows` with its words, its getter and what a press sends. What the Z9X HB has too goes into `GmpfSettings` or `Gmpf2Settings`, the tables of the first and the second interface. `GmpfRules` shows a switch and a number by itself, and a list needs its `GmpfTables.Table` and a line there.
5. `./gradlew :lumen-gmpf:check :hidl-gmpf:check :image-plan:appRules`. The first two compare with recorded sessions and say where the new one is.

**Z9X HB and Play 6.** The same with `calls.tsv` of their adapter.

**A new firmware.** `kt hal-codes` reads its library and adds a column to `../hal-tables/gmpf-hidl` or `../hal-tables/gmpf-aidl`. It says which calls are new, gone or have other arguments. Then `hal_firmwares` of the model names it, and `appRules` says whether every call of the app is there.

**MT9681.** See [its README](mt9681-aidl/README.md#a-new-call).

No call goes out that nobody has read in the stock of the projector.

## Where a class belongs

A class that two of these need and that names nothing of XGIMI belongs into a part of [apps/LumenProjector](../../../apps/LumenProjector/README.md). Which folders an app gets is in the recipes, `../app/LumenProjector.common` for all of them.
