# lumen-hdmi-report

"Send EDID and CEC logs for analysis" of the CEC tools (`cec-tools`) and EDID info
(`edid-info`) modules of [lumen-modules](https://github.com/Project-Lumen-OS/lumen-modules): on the user's press only, an HDMI report with its own code (`LH-XXXXXX`, apart from
the problem reports' `LR-`) goes to Lumen's report server, after a screen that lists exactly what goes.

What is sent (`HdmiReport`, body keys `HdmiReport.KEYS`, nothing else; the server refuses any other key):

| key | value | from |
|---|---|---|
| `v` | 1 | |
| `model` | the projector's model code | Core `info` |
| `lumen` | the Lumen OS version | Core `info` |
| `stock` | the version of the projector's own firmware | Core `info` (`stock`, a Core that has it) |
| `unit` | 4 hex digits of a slow hash of the serial (lumen-privacy `UnitId`), never the serial | Core `info` (`unit`) |
| `edid` | per HDMI input: port, file name, the EDID bytes (whole EDIDs only: 128 to 512 bytes, the header) | Core `edid.read` |
| `cec` | the devices on the bus and the messages of the last 10 minutes (`timed` false: the Core gives no times, all it keeps, at most 300) | Core `cec.devices`, `cec.history` |
| `note` | the user's description as typed (optional, 1000 characters) | the screen or the page |

Never: the serial (nor the serial hash Core gives the Store), the install id, network addresses, the device name the
user gave, accounts, other logs. A source has no EDID a projector can read: which device sits on which input comes
from CEC (its physical address and port).

The body goes as gzip JSON, at most 32 KiB packed and 96 KiB unpacked. The server answers `201 {"code":"LH-XXXXXX","token":"...","link":"https://t.me/...","expires":"<UTC>"}`,
or refuses: `400` a key, type or range that is not in the table, `411` no length, `413` too big, `415` no gzip JSON, `429` too many (4 an hour and 10 a day from one address),
`507` full. It keeps the report, the time and the digest of the token for 90 days, never the address, and nobody can read a report over the network.

- `HdmiReport` (plain Java): the report of Core's answers at one moment; `json()` is the body, `lines()` the screen
  before the press, both from the same fields.
- `Upload` (plain Java): the one POST (gzip JSON) to `https://stats.lumen-os.net/lumen/v1/hdmi`
  (`docs/privacy/endpoints.tsv`), refused before any connection while "No contact with Lumen servers" is on
  (lumen-privacy `NoContact`, `LumenServers`). The server answers the code, a status token (a secret only this answer
  carries; the server keeps its SHA-256) and the Telegram bot link that carries it: the bot tells the status only to
  the chat that opened that link first.
- `ReportApi` (plain Java, lumen-module-web `WebAccess.Api`): the page's `GET /api/hdmi-report/preview` (reads Core,
  keeps that report 15 minutes, answers the lines, the exact body and the texts in the projector's language; sends
  nothing) and `POST /api/hdmi-report/send` {"id", "note"} (sends exactly that report, once). `chain()` puts it before
  a module's own Api (EDID info's stays read only).
- `android/ReportScreen` (a module subclasses it in its own package for its menu row), `android/HdmiReports` (Core,
  texts by name, the send behind the switch, the page's Api).
- `share/lumen-report.js`: the page's button and its what-is-sent view, taken by each module's recipe into
  `assets/web/js/`.

Strings: `res/values*/lumen_hdmi_report_strings.xml` (18 languages). Tests: `./gradlew :lumen-hdmi-report:check` (the body's keys
are exactly the list, nothing of Core's other answers reaches it, the caps, the screen lists every value, the switch
stops the send before any connection, the page's preview and send).
