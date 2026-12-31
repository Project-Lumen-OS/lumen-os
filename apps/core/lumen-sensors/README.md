# lumen-sensors

The developer overlays of every Lumen projector,
built once on the signal panel's overlay look (apps/core/lumen-signal: SignalPlace, SignalLook, PanelToggle).
It has no launcher entry.

## Sensor card

- Opened from All settings, the For developers page (lumen-menu `FeatureId.SENSORS_PANEL`, a module screen)
  and by the intent `org.lumen.projector.action.SENSORS_PANEL` (SensorReceiver). Same three states as the signal
  panel: the small card top left (keys stay with the film), the full sheet on the right (BACK closes), hidden.
- Holding OK on the card opens the full sheet, holding it again or BACK folds it back, a short OK goes on to the film
  unchanged; holding BACK hides the small card anywhere, and over the home screen any BACK does (lumen-signal `OkHold` /
  `CardHold`, the same rules and the same hint line as the signal card).
- The signal panel and the card never show together: opening one closes the other, so the vendor thread sees at most
  one overlay's reads (SignalBudget of lumen-signal: 2 calls a second, none while hidden).
- Rows only where the model reads them (`devices/<c>/sensors.tsv`, in the app as `assets/lumen_sensors/items.tsv`):

| row | Z9X | HB | MT9681 projectors | Play 6 | JMGO N5S Ultra Max |
|---|---|---|---|---|---|
| temperature inside | IGmpf 438 | TEMPERATURE 6 | TEMPERATURE 6 | IGmpf 438 | no |
| light source temperature | 439 sensor 5 | no | TEMPERATURE 7 sensor 5 | no | IIO 530, the hottest of four thermistors (`hal/heat.tsv`) |
| DMD temperature, full sheet | 439 sensor 2 | no (the vendor has TEMPERATURE 7 and a DMD entry, Lumen's HB client does not offer the call yet) | TEMPERATURE 7 sensor 2 | no | no (the stock asks the light engine) |
| distance to the wall | 279, once a minute, full sheet | waits for the HB MOTION gate | no getter | no | no |
| accelerometer, gyroscope | 584, every 10 s, full sheet | waits for the HB MOTION gate | no getter | no | no |
| processor temperature, load, memory | kernel files | kernel files | kernel files | kernel files | kernel files |

- The DMD temperature is the vendor's own: `getTemperatureFromSensor(n)` returns entry n of the sensor list the vendor
  builds from `tempCtrlCfg/tempCtrlCfg_PID/tempctrl_pid.json` (libxgimi `Msrv_Temperature_Control_Pid::GetTemperatureFromSensor`),
  and entry 2 is `"DMD"` on every MT9681 model and the Z9X HB (on an X50 36 C, the red laser 35 C).
  The DLP controller itself is never asked (no TI Read DMD Temperature, no I2C).
- Nobody reads more than the table of the model has: the card, and Lumen Core's capability `sensors`, both through
  `SensorPanel.items`. Never IGmpf 194, IGmpf 275 or IGmpf2 252 (forbidden in
  `vendors/xgimi/hal-tables/gmpf-hidl/banned.tsv`). Fans are not read: the shared gmpf clients have no fan
  getter (Z9X 435 / 437 would be a new client method with its wire golden).

## Diagnostics

`DiagPanel` shows the projector app's own diagnostic lines (HAL state, versions) in the same full sheet, OK reads them
again. Opened from the same group (`FeatureId.SETTINGS_DIAGNOSTICS`, the device adapter supplies the text).

## Pieces

| file | role |
|---|---|
| `SensorItem`, `SensorItems` | the values and the model's table |
| `SensorReader` | the per-model part: the app's adapter over its own HAL client |
| `SensorItem.every` | card items only on the small card, the distance once a minute; the calls are counted by `SignalBudget` of lumen-signal |
| `SystemLoad` | the processor, the memory, the network and what waits for them, from kernel files: one look for the card and for the capability `system` of Lumen Core |
| `SensorSheet` | what to draw, rows without a value are not there |
| `SensorPanel`, `SensorWindow`, `SensorReceiver` | controller, overlay window, the intent |
| `DiagPanel` | the diagnostics sheet |

Readers: `GmpfSensorReader` of `vendors/xgimi/hal/gmpf-base` (Z9X, RS 20, HB and Play 6), `Mt9681SensorReader` of
`vendors/xgimi/hal/mt9681-aidl` and `JmgoSensorReader` of `vendors/jmgo/hal/jmgo-hidl`. Tests: `./gradlew :lumen-sensors:check` for the module, and what a
reader sends in the tests of its HAL adapter (`HidlSensorsTest`, `AidlSensorsTest`, `Play6SensorsTest`, `Mt9681SensorsTest`, `JmgoSensorsTest`).
