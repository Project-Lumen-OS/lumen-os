# The interfaces to XGIMI's hardware

| folder | who has it |
| --- | --- |
| `gmpf-base` | every projector with the gmpf interface: Z9X, RS 20, Z9X HB, Play 6. The eye protection, the focus motor, the equalizer, the setup, all over the clients of `../modules/lumen-gmpf` |
| `gmpf` | Z9X, RS 20 and Z9X HB: one menu, one session with the vendor, one standby |
| `hidl` | the HIDL transport of the Z9X, the RS 20 and the Play 6 |
| `hidl-gmpf` | Z9X and RS 20: clients, codes, what only their stock has |
| `aidl-gmpf` | Z9X HB: the same over AIDL |
| `play6-hidl` | Play 6 |
| `mt9681-aidl` | every projector with the MT9681 chip: X50, TITAN, RS30, MIRA. It takes nothing of gmpf |

A class that two of these need and that names nothing of XGIMI belongs into a part of [apps/LumenProjector](../../../apps/LumenProjector/README.md). Which folders an app gets is in the recipes, `../app/LumenProjector.common` for all of them.
