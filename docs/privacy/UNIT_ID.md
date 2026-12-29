# The unit: what of a projector's serial leaves it

Lumen OS counts projectors, not installs: a reset, a reinstall and every Lumen OS Live trial make a new random
install id on the same projector, so the install id alone overcounts. So it counts by a hash of the serial, without an IP address and without a city. This file says which hash, why it is so short, and what it costs in counting.

## The construction

On the projector (apps/core/lumen-privacy `UnitId`, the one implementation every Lumen client uses):

```
s    = serial, trimmed, upper case          ("" for none: empty, "unknown", 0123456789ABCDEF, fewer than 3 distinct characters)
d    = scrypt(password = s, salt = "LUMEN-UNIT-V1", N = 2^15, r = 8, p = 1, dkLen = 32)     (RFC 7914)
unit = the first 2 bytes of d as 4 lower-case hex digits                                   (16 bits)
```

Test vectors (PrivacyTest here, and the tests of the server):

| serial | unit |
|---|---|
| `TESTSN000001` | `7175` |
| `TESTSN000002` | `74d7` |
| `AB12S3456YCD` (and ` ab12s3456ycd\n`) | `3751` |

Anyone can check them: `python3 -c 'import hashlib; print(hashlib.scrypt(b"AB12S3456YCD", salt=b"LUMEN-UNIT-V1",
n=32768, r=8, p=1, maxmem=64<<20, dklen=32)[:2].hex())'` prints `3751`.

The unit is sent only with what the statistics switch and the problem reports switch allow (docs/privacy/endpoints.tsv). A problem report has it
while the statistics are on, also one that the user sends himself: a projector whose pings do not arrive is counted by its reports. The server
does not keep it with the report. "No contact with Lumen servers" stops all of it. The serial itself never leaves the projector.

The server does not store the unit either: every row keeps
`HMAC-SHA256(server secret, "unit:" + XGIMI model + ":" + unit)`, cut to 32 hex digits. A copy of the database without
the server's secret does not even give the 16-bit units back.

## Why not the serial, or a plain hash of it

XGIMI serials are 12 characters of A-Z0-9, but not random: two letters are fixed, others follow the model and the
production run. The candidates of one model are far fewer than 36^12; we do not know the exact count, so the design
assumes up to about 10^8 to 10^9 candidates per model.

- A plain hash (SHA-256 of a salt and the serial, salt public because it is in the open source): a GPU tries about
  10^10 SHA-256 a second, so the whole candidate set of a model takes seconds. A hash of 48 bits or more is then the
  serial itself, only written differently.
- scrypt with N = 2^15 costs 32 MiB and 66 ms per guess on one core of a desktop processor of 2021,
  longer on a projector. 10^8 guesses cost about 6.6 * 10^6 core seconds, 76 core days: slow, but within reach of
  rented machines. Slowness alone is not enough.
- 16 bits make enumeration useless: 65,536 buckets per model, so even after trying every candidate a bucket still
  stands for (candidates / 65,536) serials, about 1,500 for 10^8 candidates. The unit names no single projector, and a
  known serial that falls into a unit's bucket is no proof that it is that projector.

## What 16 bits cost in counting

Two projectors of the same model with the same unit count as one. With n projectors of a model:

- expected pairs that share a unit: n(n-1)/2 / 65,536
- expected projectors lost to merging: n - 65,536 * (1 - (1 - 1/65,536)^n), about n^2 / 131,072 while n is small

| projectors of one model | pairs sharing a unit | chance of at least one | projectors lost |
|---|---|---|---|
| 160 (the largest model in the statistics, 42 days, 373 projectors in all) | 0.19 | 18 % | 0.2 (0.12 %) |
| 1,000 | 7.6 | almost certain | 7.6 (0.8 %) |
| 2,000 | 30.5 | certain | 30 (1.5 %) |
| 10,000 | 763 | certain | 725 (7.3 %) |

Counts are per model, so the whole fleet can be far larger than one row. Up to a few thousand projectors per model the
loss is a few percent at most, and the statistics only need trends (versions, updates, models), not an exact census.

## Why not 48 bits

SHA-256 with a constant salt, cut to about 48 bits, would have under 0.1 % collisions at 100,000 units.
That fixes counting and breaks privacy: 48 bits are unique per serial, the salt and the method are public, and
the serial space is small, so the value is turned back into the serial by trying all candidates (seconds with
SHA-256, days with scrypt). We chose a value that cannot identify a projector even after a full enumeration and accept
the counting loss in the table above. If the fleet ever grows past several thousand projectors of one model, the fix
is a second, independent 16-bit unit (another salt) sent only in aggregate, not a longer one.

## Older clients

Statistics clients v1 to v3 and Lumen Installer before the unit sent the serial (or its SHA-256). The server turns such
a serial into the unit at once (the same scrypt, `unit_of`), re-keys that projector's earlier rows (relink) and stores
nothing of the serial. A projector that never pings again with an old client keeps its old rows under the old key
until they age out.
