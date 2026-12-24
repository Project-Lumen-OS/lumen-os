# Usage statistics

How many projectors run which Lumen OS version. Two sources:

1. **GitHub download counts** (no device involved): `python3 tools/stats/github_downloads.py` (per asset),
   `--summary` (per release: installs, updates, checks), `--json` (rows for charts). Reads the public
   releases through `gh api`; the token stays in gh.
2. **Usage ping** from the updater (`apps/core/lumen-stats`, shared by every model):
   at most once a day, at the normal update check and only after the first-run setup, one HTTPS POST to each of
   `Ping.URLS` in turn until one answers (a fallback server goes after the first): install id (random UUID),
   serial (ro.serialno, else Build.getSerial), codename, XGIMI model, version, version code, build id, channel,
   and on the first send after a version change the previous version and the method (ota_full, ota_delta, usb,
   installer; "first" for a new install id). One switch, owned by the updater (Store.statsOn, default
   `Stats.DEFAULT_ON`), shown in the updater, the setup wizard's Done step and the projector settings
   (Diagnostics); the other two use the updater's StateProvider calls "stats" / "stats_set" (signature permission
   org.lumen.updater.permission.OTA_STATE). Privacy text: README "Privacy" (`README.md`, `README.ru.md`).

## Server (`server/`)

`lumen_stats.py`: Python standard library + python3-maxminddb, SQLite, on 127.0.0.1:8095 behind nginx, at
`https://stats.lumen-os.net/lumen/v1/` (our own server, TLS there, no Cloudflare: Russian networks freeze Cloudflare
connections after about 20 KB). Every client takes this address from one place (lumen-privacy `LumenServers.STATS`);
every Lumen server is a name under lumen-os.net. Builds shipped before that still use an older test address: a host in
front forwards each of its requests here unchanged, with the sender's address in a header the server believes only
from that host, so those installs keep counting. The forward has no end date: some of those builds know no other
address and a unit that is off or has statistics off sends nothing, so a quiet old address proves nothing. The
maintainer alone decides when the forward ends. Stores per install and day: HMAC of the install id and of
the serial (secret salt; `SERIAL_RAW = True` would keep the serial itself), model, XGIMI model, version, version
code, build, channel, country; and update events (from, to, method). The country comes from the client
address through DB-IP Lite Country, no city (CC BY 4.0, attribution "IP Geolocation by DB-IP", https://db-ip.com, refreshed
monthly by the lumen-stats-geoip timer); the address is never stored, the rate limit (20 per hour per address)
lives in memory, nginx keeps no access log for `/lumen/v1/`. `GET /lumen/v1/stats`: installs and projectors for 7
and 30 days by version, model and country, per day for 90 days, update events per day, from-to pairs, reset
projectors. Test: `python3 tools/stats/server/test_lumen_stats.py`. How our own
server is installed is not in this repository.

## Problem reports (`server/lumen_reports.py`)

The upload end of the projectors' problem reports (`apps/core/lumen-report`), served by `lumen_stats.py` on the same
port: `POST /lumen/v1/report` with the report zip (at most 5 MiB; a report with the kept log of the last starts goes
in parts to `/lumen/v1/report/part`, at most 64 MiB) answers `201 {"code":"LR-XXXXXX"}`. No HTTP read
path: reports are read over ssh (`lumen_reports.py list | show CODE | cat CODE | rm CODE | prune`). Stored in the state directory for 30 days, at most 8 GiB, with the HMAC of the
report install id, kind, model, version, size and sha256, never the address. Limits in memory: 6 an hour and 20 a
day per address, 10 a day per projector, 300 a day in all. Kind `test` is checked and not stored (the deploy health
check). Tests: `python3 tools/stats/server/test_lumen_reports.py`, mutants `mutate_lumen_reports.py`.

HDMI reports of the CEC tools and EDID info modules (`apps/core/lumen-hdmi-report`, "Send EDID and CEC logs for
analysis"): `POST /lumen/v1/hdmi` with the report as gzip JSON (at most 32 KiB packed, 96 KiB unpacked) answers
`201 {"code":"LH-XXXXXX","token":...,"link":...}`. `lumen_hdmi.py` refuses the whole report for any key or value that
is not the projector's (the EDIDs 128 to 512 bytes in whole blocks with the header, at most 16; at most 16 CEC devices
and 300 messages; the description at most 1000 characters). Its own store (`<state>/hdmi`, 90 days, at most 512 MiB):
the report, the received time, the SHA-256 of the status token and, once the bot asked, the HMAC of the chat that brought
the token first; never the address. Limits: 4 an hour and 10 a day per address, 500 a day in all. Read over ssh only
(`lumen_hdmi.py list | show CODE | edid CODE N | seen CODE | rm CODE | prune`);
the bot asks the status over a local Unix socket (`lumen_stats.py --hdmi-socket PATH`). Tests:
`python3 tools/stats/server/test_lumen_hdmi.py`, mutants `mutate_lumen_hdmi.py`.

Write only from the internet: nginx names every route (ping POST, stats GET, report POST, report/part POST) and
answers 404 for anything else under `/lumen/`. The limits count the peer's own address; on the older test address only a
Cloudflare edge gets in, and the forwarded sender address counts there. Dumps in parts: an upload is the pair (install id, upload id), both random
secrets of the sender, so nobody can add to or ask about another sender's upload; at most 3 open uploads per sender
(an IPv6 sender by its /64), 12 parts handled at once, idle uploads make room under pressure, the open uploads'
missing bytes count against the 3 GiB disk floor. The store is the service's state directory (0700, files 0600,
outside any web root); zips are listed, never unpacked on the server.

## Tables for charts

```
python3 tools/stats/refresh.py
```

writes `build/stats/dash/{github,totals,active,models,countries,daily,updates,pairs}.json` and adds the counts of GitHub to
`tools/stats/data/github_history.json`. GitHub keeps no history, so one count per call gives the curve.

## Page on the server

`server/web/index.html` (Russian, nothing from other servers): projectors for 7 and 30 days by version, model and country, per
day, updates per day, from which version to which, downloads per release. nginx serves it to the server itself only, with a
password, and keeps no access log. Whoever runs a server opens it through an SSH tunnel. `server/github_fetch.py` asks GitHub
for the counts once an hour, without a token.
