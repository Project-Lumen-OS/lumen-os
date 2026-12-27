# lumen-gmpf

The client of XGIMI's gmpf vendor HAL for every gmpf projector: the Z9X, the RS 20 and the T10 (HIDL IGmpf / IGmpf2),
the Z9X HB (stable AIDL services) and the Play 6 (HIDL, its IGmpf2 behind an identity guard). One body, the device
differences as data:

| layer | where | what |
|---|---|---|
| clients | app `hal/GmpfClient`, `hal/Gmpf2Client` (Play 6: `Play6Gmpf`, `Play6Gmpf2`) | the public API the app calls; extend the shared bodies and add the device's own calls (keystone point structs, HDMI and output timing structs, the boot and connect handshake, the game menu names) |
| shared bodies | `org.lumen.projector.hal.GmpfBase`, `Gmpf2Base` | every call that all of them make: argument checks, gates, read budgets, reply checks |
| call layer | `org.lumen.hal.gmpf` | `GmpfOp` (every operation, by stock method), `GmpfCodes` (a device's code table, made of its list of calls by the names of the stock methods), `GmpfWire` (the transport contract), `GmpfRules` / `GmpfGate` (the device rules), `ZoomGuard` |
| device data | app `hal/OpCodes`, `HidlRules`, `HidlWire` / `HbCodes`, `HbRules`, `AidlWire` / `Play6Codes`, `Play6Rules`, `Play6Gmpf2Wire`, `Gmpf2Vendor` | the code of each operation (generated `HalCodes` / allow-list `GmpfCall`), the feature gates, the wire layout; the Play 6 IGmpf2 guard and the code table of each accepted vendor build |

A call that only some firmwares have names them in `calls.tsv` of the adapter, as those of the T10: the levels of its dynamic black, the light of its HDR screen, its serial port and the
stored positions of its lens. On another one its constant is null, and `GmpfCodes` does not have the operation.

An operation without a row in the device table is not on that projector: the call throws (`GmpfRules.absent`) and
nothing is sent. Value types the callers see (`HdmiSignal`, `OutputTimingInfo`, `ReplyException`,
`NuiNotReadyException`, `FocusEventSink`) are top-level types of the hal package. `AspectRatio` and `PictureReset` have the values of every stock, and `GmpfRules` says
which of them a projector takes. On HIDL a call is a `HidlCode` of the
generated `HalCodes`: nothing else can be handed to the transport, and it refuses an argument that is not one of the column `values` of
`calls.tsv`. Before the first call the client compares the library of the vendor with the one that its numbers are from (`StockLibrary`, `HalCodes.LIBRARY`): that of
another firmware that we have read gets no call at all, as an unknown interface hash on AIDL. A library that nobody has read yet goes on, and the diagnostics name its checksum.
`../../hal-tables/gmpf-hidl/banned.tsv` names the calls that no list may have. `./gradlew :image-plan:appRules` holds the lists to the stock.
The boot handshake is the session `handshake` of `Play6WireTest`.

`./gradlew :lumen-gmpf:check` holds the clients of the Z9X, the Z9X HB and the Play 6 to recorded sessions. They run over stand-ins for android.os
(`test/wire/stubs`) that write down every word to the vendor. `WireTest` and `Play6WireTest` call every public member with a fixed set of arguments and
patterns of answers, then they play sessions of the app: zoom, game option, sensor budgets, struct replies, calls that fail, the callbacks. The Play 6
does it once for each IGmpf2 vendor table, with the boot handshake and the identity guard before; `P6Api` maps each member as it was named when the
session was recorded onto the shared one. Every transaction (interface, code, flags, argument words) and every result has to be that of
`test/wire/golden/<codename>.txt`, recorded from the clients of the three. Only the text of an exception may change.
`HidlTableTest` holds the transport to the values of the table.
`PictureOptionsTest` plays Same contrast and DBLE everywhere and the two options for 3D over a vendor that keeps its settings, against
`<codename>.contrast.txt`, word for word. The sessions of the last run are in `build/gradle/lumen-gmpf/wire`: after a change of the calls that is
meant, copy the new one over the recorded one.

The HDMI relink itself is in `apps/core/lumen-hdmi`, for every model. Here are the calls that its host in the gmpf apps
(`source/GmpfRelinkHost`) makes, `getSignalStatus` and `edidVersions()`.
