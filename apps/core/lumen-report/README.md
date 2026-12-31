# lumen-report

Problem reports of every Lumen projector, built
once: reports on every model, sent automatically to our own server, with an off switch for the user.

## What the user sees

- **General > Send a problem report**, the shared menu row (lumen-menu `FeatureId.SETTINGS_REPORT`, a module screen:
  the menu opens it itself, no device adapter is involved; `devices/_menu/base.menu.json` has `settings.report` for every model).
- The screen (`ReportActivity`) is the shared
  two-pane page of lumen-ui (`org.lumen.ui.page.TwoPane`): on the left where the user is, what a report does and the
  code of the last report (manual or automatic, the newer one), a privacy line at the bottom; on the right the actions
  **Send report** (the focus starts here), **What happened?** (one line of the user, optional, at most 200 letters: the line `what happened` of
  summary.txt), **What is in a report** (a page: what a report holds and what is never sent, Back) and **Close**. Sending shows a moving bar with Cancel,
  then the code `LR-XXXXXX` in large even digits to read out; a refused report says why with **Try again**; without
  a connection the report waits in the queue (the offline screen) and its code shows as the last report once it went
  out. BACK goes back to the start from every screen (a running report is stopped), and leaves from the start.
  Which screen, which actions and the first focus are `ReportView` (host tested); the page follows the light / dark
  theme live (lumen-ui ThemeFade). Icons: Lucide line icons (ISC), `res/drawable/lumen_report_ic_*`.
- Texts: `res/values*/lumen_strings_report.xml`, 17 languages (+ pt-BR), written per language.

## Automatic reports

`ReportBoot` (BOOT_COMPLETED; DROPBOX_ENTRY_ADDED of a watched tag through a receiver registered in the running
process, `ReportBoot.listen`, because Android skips manifest receivers for that broadcast: "Background execution not
allowed") and a 6 hour job start `ReportService` SCAN: `AutoReports` reads the DropBox entries since the last look and
the boot reason of this start (`IncidentScan`):

| kind | what |
|---|---|
| crash | system_server_crash / native_crash, system_app_crash / native_crash of an image app (org.lumen.*, com.android.* without Play Store and Chrome, LineageOS) |
| anr | system_server_anr, system_app_anr of an image app |
| boot | system_server_watchdog, SYSTEM_RESTART (framework restart), SYSTEM_LAST_KMSG with a kernel panic, sys.boot.reason panic / watchdog |

Never: data_app_* (apps the user installed), tombstones of other apps, history from before the first look (the first
scan after an install only remembers the time). Two records name the wrong one and are left out (`IncidentScan`): Android books the crash of a program
without an app on system_server (scrcpy, everything that app_process starts, an app that it had forgotten already), and a key press that no window takes on
the app that was in front, although that one has nothing to do and the app that was just started is late or has crashed. `AutoPolicy`: only while the image has a server, the switch is on
and the first-run setup ended (the statistics rule); one report per incident (kind + process) a day, at most 4 a
day, at most 5 incidents in one report. The same General > Help switch stops usage statistics and automatic reports. Queued automatic reports are dropped
unsent; manually requested reports still work, subject to the separate No contact switch.

## Unexpected stops (a freeze, then the plug)

A projector that froze and was unplugged leaves no crash record, and every start behind a plug reads a bare `reboot`. So the projector app keeps a sign of life of each start (`AliveWatch`, file
`files/report_alive`, one line, written atomically with fsync):

- **UP** with a fresh time while the picture is on: at the process start, screen on, the end of a standby, the
  screensaver starting or ending, and a beat every 10 minutes while the screen is on. It names the activity in
  front, the input (HDMI when `org.lumen.tvinput/.PassthroughActivity` is in front, else an app) and the screensaver.
- **CLEAN** on every normal way out, written before the broadcast returns: `ACTION_SHUTDOWN` and `ACTION_REBOOT`
  (every Lumen restart, power off and update restart goes through PowerManager; nothing is written after them),
  `SCREEN_OFF` (sleep, STR, the deadline of a standby), the lamp-only standby of Z9X, HB and Play 6
  (`org.lumen.projector.action.STANDBY_CHANGED` true), and the standby screen of Z9X and HB in front (an update
  restart shows it from the boot on, before this process listens).

At the first look of a start (`Alive.bootCheck`, at the process start: the provider `AliveStart` runs before
anything else in the process, also when it came back in the same start) an UP record of another start (kernel boot
id) and no orderly reason in `sys.boot.reason.last` (else `sys.boot.reason`: `reboot,<why>`, `shutdown,<why>`,
shutdown, bootloader, recovery, fastboot; not the hardware reasons longkey, undervoltage, powerloss, thermal, and
not `reboot,<x>` that bootstat made of an unknown bootloader reason x) add a record to `files/report_stop`. The sign of life is
rewritten for this start right away, so there is at most one per start. The newest five wait there for a report.

**A pulled plug is no fault.** Two of three reports about a start were about one (136 of 213, 26 November to 26 December 2026). The kernel keeps its log in
memory (pstore), and it outlives every warm start, so `lumen_logkeep.sh` (`lk_end`) looks at the next start how the one before it ended and writes a word for each kept
start into `/data/misc/lumen_logs/ends.txt`, which `StartEnd` reads:

| word | what the script found | what happens |
|---|---|---|
| `kept` | the log of the kernel is there | a report: the power was never gone |
| `power` | it is gone, or broken in many places as after a moment without power | counted: `power cuts` in the summary of the next report |
| `asleep` | no such log, and the last thing in the kept log of the kernel is `PM: suspend entry` | counted. The MT9681 sleeps some milliseconds after the screen goes off, so the record can still say UP |
| `silent` | no such log, but the kept log of Android ended a minute or more before that of the kernel | a report: it froze, and then somebody pulled the plug |
| `unknown` | there is none, this projector keeps none, and neither of the two before fits | the clock decides, see below |

Whether a projector keeps such a log is known from the first one that was seen. A new installation has seen none, so there the script asks the kernel: `/proc/consoles` names
`ramoops` (`pstore` on older kernels) where its log goes into that memory. A restart that somebody asked for and that leaves no log takes this word back (`lk_keeps`).

The second witness is the clock. A projector without power forgets it, and Android sets it to the time at which the image was made (`SystemClockTime.initializeIfRequired`).
When a start finds the end of the one before with that clock (`Alive.clockOfImage`) and the script has no word about it, or there is no `ends.txt`, the power was gone. On the Z9X HB
122 of 139 of these reports had it, the other 17 had the right time and an intact log of the kernel. A time that comes from the image is no date, and the report says so.

A boot reason that names a panic or a watchdog is always a fault. The record names the start by its boot id, so a report about it takes the log of that very start
(`BootLogs.ended`), also when the projector started and ended once more before anybody looked.

The next scan reads the records (also while the switch is off, then they are dropped) and adds the incident `boot unexpected_stop` with the time of the last sign of
life, also when the clock went back after the power cut. **What a report is about stays on the disk until the report lies in the queue** (`AutoReports.scan`): the
records, the time of the last look at DropBox and the start whose boot reason was read. A projector that has frozen can do it again while the report is made, and
then the next start makes it. That one waits only 30 s for the log helper, so a projector that freezes every few minutes gets its report out too. After three
reports in a row that did not get to their end, all that they were about is given up. The report (kind `boot`) holds `unexpected_stop.txt` in
plain English (last sign of life, time after that start, app in front, input, screensaver, boot reasons),
the end of the kept log of that start with what the kernel had in memory (`boots/start-N/pstore`), `previous_boot/` (logcat -L filtered the automatic way,
pstore console, /proc/last_kmsg; only when no other start lies between) and the SYSTEM_BOOT and SYSTEM_LAST_KMSG records since even
without a panic. The usual limits hold (one a day, consent). A report about a panic that only the boot reason tells of has the same logs, and every report
about a restart the crashes of native programs of the image, SurfaceFlinger above all (`Tombstone`: the stacks, never the memory, the open files or
the end of the log that Android writes behind them).

Never reported: a pulled plug, standby of any kind then the plug, an update restart, the user's restart or power off, an init
reboot (`adb reboot`, the boot gates), a damaged or missing record. Known gaps: a freeze while already in standby
is not reported (by design), and a freeze that was ended with the plug looks like the plug alone when Android and the kernel froze in the same moment, when
only the picture froze and Android went on writing its log, or when nothing kept their logs (`persist.lumen.logkeep=off`). Without a log in memory
that holds only where the projector forgets its clock: one with the right time after the plug is reported.

## What a report holds, what is removed

Manual (`ReportCollector`, at most 5 MB): summary.txt (kind, model code, versions, build, slot, trial or installed,
uptime, boot reason, Lumen apps, memory, storage, displays, thermal state, network TYPE), props.txt (`PropFilter`:
build, boot, display, Lumen and model keys, never serial, MAC, Wi-Fi, account, address or secret keys), logcat of the
whole buffer (main, system, events) of the system and image apps (`LogcatFilter`), the crash buffer, the kernel log of
this start (dmesg), the previous start (pstore), update logs, DropBox records of 7 days, exit reasons,
hdmi.txt (`HdmiDump`: dumpsys hdmi_control with the last 250 CEC messages, the power status, System Audio and ARC;
the CEC journal of the system log (`CecJournal`): every CEC message the framework sent or received since the system log
buffer begins, a soundbar's power status questions every 2 s counted as one line per unchanged question and answer
between two other messages; then the HDMI / ARC / System Audio lines of dumpsys audio) and power.txt (`PowerDump`: dumpsys power without the
wake lock and uid lists, which name apps).
boots/ (`BootLogs`, the persistent log of the last starts, below): this start and the one before with their boot
and their last part (log 8 + 40 MiB and 8 + 24 MiB of text), the important lines, kernel log and dumpsys snapshots
of every kept start, pstore of a hard stop, info.txt per start and budget.txt; gzipped entries, about 15 MB at most.
Automatic (at most 1 MB): summary.txt with the incidents, props.txt, the newest logcat lines that fit and the crash
buffer of the system and image apps only, the DropBox records of those incidents of the last day.
Every line passes `Scrubber`: e-mail, IP and MAC addresses, Wi-Fi names (also the saved ones and URL-encoded),
names of paired, connected and found devices, the projector's own name, account and user names, phone numbers, serials and device ids
(android_id, gsf_id, gaia_id), tokens, passwords, cookies, mDNS host names. The install id of reports is random
(not the serial, not the statistics id). While the statistics are on, a report of either kind also says the unit of the projector (`ReportSender.unit`, 4 hex
digits of a slow hash of the serial, [UNIT_ID.md](../../../docs/privacy/UNIT_ID.md)), so the server can count the projector that it hears only by its
reports. With the switch off, or on a projector whose model code is not known, it is left out.

A name goes as a whole or not at all. It may hold blanks, commas, quotes and brackets, so a value behind the key of a name ends only where the next key
begins (`Scrubber.nameEnd`, and `name_end` in the script, which would else cut a name in half before the app sees it). The names that the system has
stored come from the log helper (`names.txt`, `KnownNames`): Android tells an app without a system permission no saved network, and nobody a paired
device while Bluetooth is off. The apps of Lumen write no name of a device into the log.

## The log helper (always the full system log, never a dialog)

The report app is not the system uid on every model (Z9X: an app uid), and Android 13+ gives such an app only its own
log lines unless the user answers a log access dialog. Reports never ask: every image carries the
root oneshot `image/lumen_report.{rc,sh}` (`/system/etc/init`, `/system/etc/lumen`, asked of every model by
`./gradlew :image-plan:modelRules`). `RootLogs`
sets `sys.lumen.report.req` to a fresh token ([0-9a-z-], at most 24), the helper writes `/dev/lumen_report`
(tmpfs; folder 0750, files 0640, owner root, group = the uid of the report app from packages.list, `HOSTS`):
`token`, `times.txt` (when each step began, written as it goes and there before the `token`), `names.txt` (the names of the saved networks, the own hotspot and the paired devices, for the `Scrubber` alone), `logcat.txt` (main, system, events, the last 6 MiB), `crash.txt`, `kernel.txt` (dmesg, 1 MiB),
`hdmi_control.txt`, `audio.txt`, `power.txt` (dumpsys, 5 s and 256 KiB each), every line scrubbed in the helper
(e-mail and MAC addresses, Wi-Fi names, passwords, keys, tokens, authorization headers, secret URL parameters, account
names), answers `sys.lumen.report.done` = `<token> ok|busy|none|refused` (busy: less than 10 s after the last one;
refused: `ro.lumen.report.url=off`; none: no report app), and removes the files when the app set
`sys.lumen.report.ack` to the token, at the latest after 60 s. The app takes the files only when `token` matches,
passes the logs through `LogcatFilter` and `Scrubber` as before and the dumps through `HdmiDump` and `PowerDump` (the
whole audio dump lists the apps that played sound and stays out). Without an answer in 90 s the app runs logcat itself
(often its own lines only; summary.txt says which source it was; a run the time limit stops keeps what it read) and
hdmi.txt names both parts not readable. When the helper answers while the app read its own log, its files replace the
app's ("answered late" in summary.txt). An automatic report waits only 30 s while the screen is off: it is made in a job, Android holds a wake lock for that, and a projector that
somebody has switched off is to sleep. It waits no longer either when the one before did not get to its end (`RootLogs.SHORT_TIMEOUT_MS`). The line `log helper:` of summary.txt says how long each step took, and which one was not done when the app stopped waiting.

The root helpers that keep a log of their own give it to every report as it is (`ReportCollector.HELPER_LOGS`, 64 KiB
at most): `helpers/lumen_edid.txt` = `/dev/lumen_edid/log.txt`, the EDID bridge of Core's `hdmi_audio` (`vendors/xgimi/image/lumen_edid.sh`, root:system 0640, 32 KiB at most, every request with its model, every refusal and
failure with its reason); `helpers/lumen_hdmirx.txt` = `/dev/lumen_hdmirx/ports.txt`, what each port of the HDMI receiver saw each time that a source
sent nothing in this start, the last 20 (`apps/core/lumen-signal/image/lumen_hdmirx.sh`). Images without the bridge have no such file and the report no such entry.

A part of the app that has something to say in every report writes it itself (`ReportTexts`): `heat.txt`, what the guard over the heat of the projector has said, whether the
app hears it, and the last times that the projector turned itself off for it. The logs of Android are often gone by then.

settings.txt of a manual report (`SettingsDump`): the rows of Settings.Global, Secure and System whose key names HDMI,
CEC, ARC, eARC, sound or volume, the "CEC settings:" block of the helper's dumpsys hdmi_control (every HdmiCecConfig
value with its default) and the report app's own shared preferences files about CEC, sound, HDMI and power (night
guard, output choice, one-time steps), as key=value lines. The CEC journal leaves out HdmiCecConfig's read lines
("Getting CEC setting value", "Reading ... shared preference", most of a journal) and keeps a written value.

## A power-off that takes too long

Init unmounts `/data` at the end of a power-off. If somebody still uses it, init tries for 6 s, writes some seconds of debug output and tries once more: 12 s in place of 4 on X50,
TITAN and T10 (18 of 25 power-offs in the reports up to 26 December 2026). Nobody knows yet who that is: the debug output pushes its own answer out of the 16 KB that the kernel keeps.
So init starts `lumen_halt.sh` (service `lumen_halt`, `shutdown critical`) by itself. 2.4 s after vold has ended it writes the programs, mounts and loop devices that hold `/data`
(tag `lumen-halt`, in `pstore/logcat_pmsg.txt` of the next report) and sends those programs the KILL that init sends some seconds later. A usual power-off is over before that and
says nothing. The last line tells whether that was the cause: `/data is free` behind `ended NAME`, or `the kernel itself keeps it`.

## The persistent log of the last starts

The logcat ring of these images holds about a minute next to the vendor's log flood and the previous start's log is
not readable, so `image/lumen_logkeep.sh` (service `lumen_logkeep` of `lumen_report.rc`, from post-fs-data on,
restarted by init) keeps the log of this start and the 5 before it in `/data/misc/lumen_logs/bNNNNNN/`: logcat main,
system, events, crash and radio (`log.N`), its important lines (`imp.N`: crash buffer, errors, system life cycle,
power, HDMI-CEC, sound, input, updates, Lumen tags), `dmesg -w` (`kernel.N`), dumpsys hdmi_control, audio, power
and input with the 40 largest processes 1 minute after boot completed and then every 15 minutes (30 on a low-RAM unit) (`snap.N`), the stacks of
system_server at the moment when an app of the image did not answer (`anr.N`, at most 3 a start: Android writes only those of the app
in the first ten minutes of a start, where most of these freezes are), pstore of a hard stop (read at the next start) and info.txt (boot id, build, the next start's boot reason). Every line is
scrubbed when written (the helper's rules); after the first 3 minutes of a start a tag that is not important keeps at
most 600 lines a minute, the rest is one counted line. Chunks of 4 MiB (1 MiB for the other streams) are gzipped once
finished; the open one is synced every 2 s, so a power cut loses about the last 2 seconds (emulator: kill -9 of the
keeper and an immediate reboot without sync lost 1.3 s). Budget (`budget.txt`): 10 % of free /data plus what the logs
hold, at most 5 GiB; Lumen OS Live 5 % and at most 1 GiB; half the ceiling on a low-RAM unit (under 2.5 GiB or
`ro.config.low_ram`); never below 1 GiB free on /data. Over it go first the middle chunks of older starts' logs, then
of this start's log, then the other streams' middles of older starts, whole older starts, the other streams' middles
of this start; the first 2 and the last 2 chunks of this start stay. `persist.lumen.logkeep=off` switches it off.
Memory: `/system/bin/awk` of the images (one-true-awk 20231124; 20240311 on Android 15) leaks on every regular
expression match (its `set_gototab` appends instead of inserting, about 1 KB a line for a writer that matches every
line: 566 MB after 12 h on a Z9X before this was found). So each stream is one logcat / `dmesg -w` read by a relay awk
that matches nothing, feeding a writer awk that ends after 10,000 lines and hands its state (chunk numbers and sizes,
the minute, the tag counts) to the next one: the files are the ones a single writer would write. The writer parses
with substr/index and runs a scrub rule's expression only when an `index()` test finds what the rule needs. A guard
checks the resident memory of every relay and writer every round: over 32 MiB (16 MiB on a low-RAM unit) it logs one
`lumen-logkeep` line and starts that stream again after its last kept line. The service has a low priority for the processor and the disk
(`priority 10`, `ioprio be 7`): a start of the projector comes first.
A report request also gets the kept files: hard links in `/data/misc/lumen_logs/export` (0750, group = the report app)
listed in `persist.txt`; the app (`BootLogs`) picks the chunks per start, filters (`LogcatFilter`) and scrubs
(`Scrubber`) every line again, and the helper waits up to 10 minutes for its ack. A report over 5 MB goes in parts
(`ReportUploader.parts`, `PartUpload`, upload id = the start of the zip's sha256, so a try from the queue resumes it).
Tests: `KeptLogTest`, and `AwkMemoryTest` for the writers' memory under one-true-awk 20231124, built from source.

## Where it goes

`ReportUrl`: our statistics server, by default
`https://stats.lumen-os.net/lumen/v1/report` (lumen-privacy `LumenServers.STATS`) straight to our server.
`ro.lumen.report.url` may list several https addresses (spaces or commas between them, `off` switches reports off);
`ReportUploader.uploadAny` tries them in that order; `persist.lumen.report.url` overrides the list on one unit for
tests. Lumen Installer's signed catalog list counts only with its names under a Lumen domain (`ReportUrl.ours`).

Networks in Russia freeze every connection to a Cloudflare address after about 20 KB (measured on two
Russian networks and from a projector: 20 KB goes through, 32 KB and more never, plain http too; the server's own
address took 1 MB in half a second). A report is bigger, which is why the default address reaches the server without
Cloudflare. One upload is cut after 30 seconds plus 16 KB a second
(`ReportUploader.deadlineMs`; the sockets are closed hard, a polite close waits behind the stuck writer): a frozen
connection fails fast and the next address gets its turn. The next address is also tried after a server failure or
an answer that is not our server's (3xx, 404, 405); 400, 411, 413, 415 and 429 end it (they judge the report or the
sender, the same everywhere).
Large zips (Lumen Installer's stock system info, about 100 MB) go with `PartUpload`: four parts on their way at once,
each on its own connection, 512 KiB each until one gets no answer, then 12 KiB for good (`choked()`, kept by the caller
with the upload id), every part sent again up to six times. The server keeps the byte ranges it has in any order and
answers a state query (`X-Lumen-Query: 1`), so an upload that stopped goes on where it stopped, also after a restart.
Lumen Installer has copies of `Scrubber`, `KnownNames`, `PropFilter`, `ReportUploader`, `PartUpload` and what they need: these files stay in the
language of Java 8 and ask Android 10 for nothing newer.
The queue (`ReportQueue`, files/report_queue) keeps at
most 6 reports and 8 MB (automatic ones leave first), retries after 1, 5, 15 minutes, 1, 3, 6, 12 hours, drops a
report after 7 days or 12 tries; a refusal of the server (400, 413, 415) drops it at once.

## Host app wiring (every projector app)

Recipe: `module lumen-report` (before `module lumen-menu`, which depends on it). Manifest (see any projector app):
permissions INTERNET, READ_LOGS, DUMP, PACKAGE_USAGE_STATS, ACCESS_WIFI_STATE, ACCESS_NETWORK_STATE,
RECEIVE_BOOT_COMPLETED; the activity `org.lumen.report.ReportActivity`, the service `org.lumen.report.ReportService`
(BIND_JOB_SERVICE), the receiver `org.lumen.report.ReportBoot` (BOOT_COMPLETED; its DROPBOX_ENTRY_ADDED filter is
never served by Android, the run-time receiver of `ReportBoot.listen` does that work, the host app is persistent) and
the provider `org.lumen.report.AliveStart` (authority `<package>.alive`, not exported, not direct boot aware:
it starts the unexpected-stop watch at every process start). REAL_GET_TASKS names the activity in front. READ_LOGS and
DUMP are signature|privileged: platform-signed apps get them, a priv-app on an enforcing image also needs them in the list
that the build of the image makes of the manifests. The system log itself
comes from the log helper (above), so no app ever shows Android's log access dialog.

## Tests

- `./gradlew :lumen-report:check`: redaction, the texts about HDMI, the settings and power, incidents, consent and limits, the
  queue, the addresses, the zip, the way in parts, the switch No contact in every request, the log helper's token, answer and
  file rules (RootLogs), the unexpected stop: a freeze against every normal way out over several simulated starts, and against the plug.
- `./gradlew :lumen-report-image:check`: the helper on a made-up projector (tokens, refusals, scrub, caps, modes, cleanup) and the log of the last starts. What the module needs in the manifest of an app it brings itself (`manifest/lumen-report.xml`), and
  `./gradlew :image-plan:appRules` asks whether the helper serves the app.

## Where the reports go

To the server of the project, where the statistics are too, and to nobody else. Nobody can read them over the network, only the maintainer on the server itself.
It keeps each report for 30 days and all of them in at most 8 GiB, the system info of Lumen Installer for 90 days in at most 6 GiB. With a report it stores its
size, digest, time, kind, model, version and a keyed hash of the install id, never the address that it came from. The property `ro.lumen.report.url` points an
image at another server, which has to speak this:

| request | body | answer |
|---|---|---|
| `POST <address>` | the zip, at most 5 MiB, `Content-Type: application/zip` | `201 {"code":"LR-XXXXXX","expires":"<UTC>"}` |
| `POST <address>/part` | one part, at most 1 MiB, `application/octet-stream`, in any order. All parts together at most 64 MiB, 200 MiB for a dump | `202 {"have":N,"got":M}` while some are missing (N bytes from the start are whole, M in all), then `201` as above, and `200` with the same code for a part that comes later. `409 {"have":N}`: go on from N |
| the same with `X-Lumen-Query: 1` | nothing | the state: `202`, `200`, or `404` for an upload that the server does not have. It keeps an unfinished one for a day |

| header | |
|---|---|
| `X-Lumen-Report` | 1 |
| `X-Lumen-Install` | the random id for reports, 16 to 64 hex digits |
| `X-Lumen-Version`, `X-Lumen-Model` | the version, and the model code in lower case, `unknown` for none |
| `X-Lumen-Kind` | `manual`, `crash`, `anr`, `boot` or `dump`. `test` is checked and not kept |
| `X-Lumen-Unit` | the unit ([UNIT_ID.md](../../../docs/privacy/UNIT_ID.md)): of a dump, and of a report while the statistics are on. It is for the count of the projectors and is not kept with the report |
| `X-Lumen-Upload`, `X-Lumen-Offset`, `X-Lumen-Total`, `X-Lumen-Sha256` | of a part: the upload (32 hex digits), where the part begins, the size and the digest of the whole zip |

It refuses with `400` a header or a part that does not fit, `411` no length, `413` too big, `415` no zip, `429` too many (6 an hour and 20 a day from one address, 10 a day
from one projector and 3 of them dumps, `Retry-After` says when), `503` busy and `507` full. `UploadTest` and `PartUploadTest` hold the headers, the tests of the server have them as samples.

## CEC journal

system_server prints a CEC message (HdmiLogger `[S]:` / `[R]:`, tag HDMI, `<Name> SD:OP:params`, OSD names and vendor
commands hidden by the framework) only when `log.tag.HDMI` allows DEBUG, read once when system_server loads the class.
`image/lumen_report.rc` sets `log.tag.HDMI D` at early-init in every image. The message text is built either way, so
the cost is the log line: one per message, about 60 a minute with a soundbar that asks the power status every 2 s
(58 messages a minute in one dump). The 250 entries of dumpsys hdmi_control reach back about
4 minutes there; the system log buffer (256 KiB compressed, Android 14 logd ignores size props) about 36 minutes with
these lines added (40 without them).
