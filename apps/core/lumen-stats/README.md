# lumen-stats

The one statistics client of every Lumen projector. `Ping` is the protocol (plain Java: the body, when to send, the
channel of a version), `Models` the table of the models (made by the task `modelTables`), `Device` the reads of the running system (the name of its model code, the
serial, a DSU trial run, version and build), `StatsClient.maybeSend` the send with a host's `StatsState`.

The updater sends through `StatsClient`, and on a projector without one the job of the projector app (`StatsJob`), each with a
delivery state of its own but the same `StatisticsConsent` choice as automatic problem reports. The last step of the first setup asks for it
(`StatisticsConsent.offered` is what the question shows: a refusal from before as off, and only a press is an answer), and the switch in All settings >
General > Help changes it later. Both write `Settings.Global` through that accessor. A previous opt-out is carried forward; otherwise a new system starts with
the choice made before install, or on when there is no such choice. The user's choice, each app's import of its own
old opt-out and the migrated default are separate keys, so a late migration write never undoes a choice. Without a
choice of the user, statistics and automatic reports are on only while every fact behind the default holds, read again
at every send (a stored default alone is never consent): the image's list (`ro.lumen.stats.apps`, written by every
image recipe from `apps/core/lumen-privacy/image/stats_apps_prop.txt` or a line's own file of that name) is fully a comma list of package ids, every listed app is installed and has
imported its old opt-out, and no app found one. A missing, empty or malformed list, a listed app that is missing or has
not checked yet, or a refusal anywhere means off; the wait
ends as off after two boots or a day of uptime (details in `StatisticsConsent`). An opt-out also resets the delivery ids
on the next use in each app, even if consent was restored in the meantime. The separate No contact switch still blocks all
requests to Lumen servers.

Nothing is sent before the setup is finished, from a trial in Lumen OS Live (but for its events) or while the switch is off. The end of the setup
starts the job of the updater or of the projector app anew (`setup_over`), because the one of that start may have run while the setup was open. Where nobody hears the end, that run asks again by itself. The job has a
network as its condition and no deadline, so a projector that gets one hours later is told then. The updater sends in its mode Off too.

## The ping

One `POST` with JSON of at most 2 KB to `ping` below `LumenServers.STATS` (`https://stats.lumen-os.net/lumen/v1/`): once after each start,
once a day on a projector that only sleeps, and right after an update (`Ping.due`). `Ping.body` makes it, and `PingTest` holds its form.
The server has the same body as a sample in its own tests, so a new field goes to the server first.

| field | what it says |
|---|---|
| `v` | 4, the version of this form |
| `id` | the random id of this installation, a UUID |
| `unit` | 4 hex digits of a slow hash of the serial, empty for none ([UNIT_ID.md](../../../docs/privacy/UNIT_ID.md)). The serial itself never leaves the projector |
| `model`, `xgimi_model` | the name that the model has always had in the statistics (`Models`), and the model code of the maker |
| `version`, `version_code`, `build` | the installed Lumen OS |
| `channel` | `beta` for a version with `-beta`, `-rc` or `-trial`, else `stable` |
| `trial` | whether this is a trial in Lumen OS Live |
| `prev_version`, `prev_version_code`, `method` | the version before and how the new one came: `ota_full`, `ota_delta`, `usb`, `installer`, or `first` for a new installation. Empty, 0 and empty when nothing has changed |
| `event` | empty, or `live_prepare`, `live_install` and `live_installed`: Lumen OS Live is about to start, an installation for good begins, and it is written. The screens before say that they are sent, and only No contact stops them |

| answer | |
|---|---|
| `204` | taken |
| `400`, `413` | a field with a value that the server does not know, or more than 2 KB |
| `429` | more than 20 pings in an hour from one address |

Everything but a 2xx counts as not sent, and is tried again after five minutes at the earliest. What the server keeps of a ping and for how long is in
[PAGE_EN.md](../../../docs/privacy/PAGE_EN.md): keyed hashes in place of the two ids, the country and never the address, for 400 days.

Tests: `./gradlew :lumen-stats:check`.
