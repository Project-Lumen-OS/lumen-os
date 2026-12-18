# lumen-stats

The one statistics client of every Lumen projector. `Ping` is the protocol (plain Java: the body, when to send, the
channel of a version), `Models` the device registry table (`python3 tools/stats/gen_models.py --write`, checked by
`test/run.sh`), `Device` the reads of the running system (model from the registry by `ro.boot.xgimi.modelname`, the
serial, a DSU trial run, version and build), `StatsClient.maybeSend` the send with a host's `StatsState`.

The projector job and the updater both send through `StatsClient`, with separate delivery state but the same
`StatisticsConsent` choice as automatic problem reports. The existing switch in All settings > General > Help writes
`Settings.Global` through that accessor. A previous opt-out is carried forward; otherwise a new system starts with
the choice made before install, or on when there is no such choice. The user's choice, each app's import of its own
old opt-out and the migrated default are separate keys, so a late migration write never undoes a choice. Without a
choice of the user, statistics and automatic reports are on only while every fact behind the default holds, read again
at every send (a stored default alone is never consent): the image's list (`ro.lumen.stats.apps`, written by every
image recipe from `apps/core/lumen-privacy/image/stats_apps_prop.txt` or a line's own file of that name, `build.py
check` refuses an image without it) is fully a comma list of package ids, every listed app is installed and has
imported its old opt-out, and no app found one. A missing, empty or malformed list, a listed app that is missing or has
not checked yet, or a refusal anywhere means off; the wait
ends as off after two boots or a day of uptime (details in `StatisticsConsent`). An opt-out also resets the delivery ids
on the next use in each app, even if consent was restored in the meantime. The separate No contact switch still blocks all
requests to Lumen servers. The updater still holds its first send until the one-time notice is answered.

The ping includes a random install id, model, build, version and update information. The unit bucket is derived by
a slow KDF and truncated; the serial itself never leaves the device. Nothing is sent before setup or while off.
Tests: `sh apps/core/lumen-stats/test/run.sh`.
