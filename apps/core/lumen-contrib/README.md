# lumen-contrib

The contribution client of Lumen Installer (later also the in-trial installer and the Lumen system): asks the
contribution base what this unit can still contribute for its model and stock firmware (`GET /v1/pair`), sends one
signed event (`POST /v1/earn`: stock system info sent, trial ran, install done) and turns the answer into one card
(`Card`: nothing, "send the system info", a claim code, a Spark already taken, "installed before"), and asks what
this sender earned before (`POST /v1/mine`, `Mine`, by its key). `Shown.decide` picks what the card shows
and whether the report button leads, from the base's answers and the answers the app kept.

- The body is fixed text (`ContribBody`): context line `LUMEN-CONTRIB-V1`, then kind, model, firmware, the sender's
  key, ref, time, nonce. Nothing of the serial leaves the unit (2026-12-15): the key is SHA-256 of
  `LUMEN-SPARK-V1|` + the app's random report install id (`ContribBody.idHash`), the same key the report server makes
  from a dump's `X-Lumen-Install` (`tools/stats/server/report_check.py` `spark_hash`). A plain hash of a serial is
  turned back into it by trying the serials of a model, so the serial is not used at all; a reinstall of the app is a
  new sender.
- Signed with an Android Keystore EC P-256 key (`KeystoreSigner`, alias `lumen-contrib`, signing only, never exported).
- Best effort: 10 s timeouts, answers capped at 4 KB, every failure (offline, refused, a strange answer) is "no card".
  Nothing here may block or change the install path.
- The base is `https://spark.lumen-os.net`. What a person gets is a Spark (RU "Вспышка", 2026-11-21), never a
  word that means writing firmware in Lumen Installer: the test run fails if one appears in this module.
- Tests: `sh apps/core/lumen-contrib/test/run.sh` (host, on a builder).
