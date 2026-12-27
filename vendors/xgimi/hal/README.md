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

**Z9X, RS 20 and T10.** Nobody writes the numbers of the RS 20 and the T10, they follow from the names of the calls:

1. A row in `devices/g0082/hal/codes.tsv`, whose head explains the columns: the number of the Z9X, the arguments, and which values may go out. A call that one firmware alone has is a line `own` in `hal/codes.from` of its table (`../hal-tables/gmpf-hidl-*`).
2. The operation in `GmpfOp` of `../modules/lumen-gmpf`, and its constant in `OpCodes` of `hidl-gmpf`.
3. `./gradlew generateHalCodes` writes `HalCodes` and the tables of the other firmwares.
4. A method in `GmpfClient` or `Gmpf2Client`. For a row of the menu: a field of `Snapshot`, its value in `HidlRows.read` and `GmpfRules.state`, the press in `HidlRows.set`, its name in `HidlStock`. What the Z9X HB has too goes into the `Gmpf...Rows`.
5. A line in `../hal-tables/gmpf-hidl/needs.tsv`: on a firmware without the call the row is off.
6. `./gradlew :lumen-gmpf:check :hidl-gmpf:check :image-plan:appRules`. The first two compare with recorded sessions and say where the new one is.

**Z9X HB and Play 6.** The same with the table in `devices/g0130/hal` or `devices/g0058/hal`, and `HbCodes` or `Play6Codes`.

**MT9681.** See [its README](mt9681-aidl/README.md#a-new-call).

No call goes out that nobody has read in the stock of the projector.

## Where a class belongs

A class that two of these need and that names nothing of XGIMI belongs into a part of [apps/LumenProjector](../../../apps/LumenProjector/README.md). Which folders an app gets is in the recipes, `../app/LumenProjector.common` for all of them.
