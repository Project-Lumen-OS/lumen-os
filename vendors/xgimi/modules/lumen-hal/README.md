# lumen-hal

The one raw Binder path from a Lumen app to XGIMI's stable AIDL vendor services (`xgimi.hardware.gmpf.I*Manager/default`,
format aidl): `AidlTransport` and the paced call log `HalLog`.

- An app subclasses `AidlTransport<GmpfCall>` once (its `Gmpf`). Two top-level enums of the app go with it:
  `GmpfIface implements AidlTransport.Service` names the interfaces, `GmpfCall implements AidlTransport.Method` is its
  allow list and the only type `call()` accepts. `./gradlew generateHalCodes` makes it of `calls.tsv` beside the sources of the
  app, and the rules of the packages hold every call to the firmwares of the models (`../../hal-tables/gmpf-aidl`).
  Every value a setter may carry is fixed in the subclass or in the column `values`.
- Guard: getInterfaceVersion and getInterfaceHash must be the app's before the first call on an interface; a mismatch
  closes it for the process. The hashes come from a `HashRule`: a base hash on every firmware, and extra hashes each
  only on its own stock firmware (`ro.vendor.build.version.incremental`; X50 v1.2.54 ecadd76e, whose code table is
  v1.2.64's without seven appended methods). The rule of a model is made of `hal_firmwares` in its
  `model.toml`: name a further firmware there only when `kt hal-codes` has read it, and `./gradlew :image-plan:appRules` then compares it with the list. `checkService` only, never `getService`; calls on the main thread are refused; every
  call gets a paced INFO line under the app's tag.
- A call that only some firmwares have names them: `GmpfCall.firmware()`, a constant of `GmpfFirmware`. On any other one its code is another
  call or none, so the transport refuses it.
- `./gradlew :image-plan:appRules` checks the app with this transport on the sources and `dexRules` on
  the dex (one transact site, here; the allow list in the app).

Consumers: LumenEyeGuard (8 calls), LumenProjector (the menu) and the HB projector app (aidl-gmpf `AidlWire`: the HB rules as the family hooks `replyError` (ReplyException for a delivered failure), `closesOnFailedGuard`,
`watchesDeath` / `vendorDied`, the stable parcelables of its calls through `proxyCall` with `Out` / `In`, the callbacks
it registers at every connect through `sendCallback`). LumenEyeGuard has a `replyError` of its own too, so that its boot handshake tells a call that has arrived
from one that was lost.

Tests: `./gradlew :lumen-hal:check`, with `:lumen-hal:pitCheck` for the hash rules, the models and the log.
