# lumen-privacy

What of a projector may leave it, and where to. Shared by every Lumen client that talks to a server.

- `UnitId`: the only value of the serial that leaves a projector: 4 hex digits (16 bits) of scrypt (RFC 7914,
  N = 2^15, r = 8, p = 1, salt `LUMEN-UNIT-V1`) of the serial (trimmed, upper case). Why not the serial or a plain hash
  of it: `docs/privacy/UNIT_ID.md`. `Scrypt` is the plain-Java scrypt (RFC 7914 vectors in the tests; the server uses
  Python's `hashlib.scrypt` and pins the same unit vector).
- `LumenServers`: Lumen's own servers (`lumen-os.net` and every name below it, the `Project-Lumen-OS` files on
  GitHub) and the address of the statistics and report server (`STATS`, the one place every client takes it from;
  `isLumenName` = an https name under a Lumen domain, the only addresses a client takes from data such as a signed
  catalog). `NoContact`: the switch "No contact with Lumen servers", `Settings.Global lumen_no_contact = 1`;
  every client asks `NoContact.allows(context, url)` before it calls a Lumen server, an unreadable setting counts as on.
- `Choice`: the statistics choice made in Lumen OS Live before a system's first start (`/metadata/lumen_choice` from
  the stock side, misc + 48 KiB from the permanent install), applied by the vendor image's `lumen_carry.sh choice` as
  `persist.lumen.choice.stats`, the default of the statistics switch until the user sets it.

Every endpoint of every Lumen app, with its payload and the switch that controls it: `docs/privacy/endpoints.tsv`
(the guard `./gradlew :kt:guardNetEndpoints` fails on an endpoint in the code that the list lacks).

Tests: `./gradlew :lumen-privacy:check` (JUnit 5 + Truth) and `:lumen-privacy:pitest`.
