# Privacy (draft for lumen-os.net/privacy; not published)

Lumen OS is a free hobby project. Nothing in it is paid, and it does not sell or share data. This page lists
everything Lumen OS, Lumen OS Live and Lumen Installer send over the network, and the switches that stop it. The same
list, address by address, is published in the source as `docs/privacy/endpoints.tsv`; a check in our build refuses
any new address in Lumen code that is not on it.

## One switch for all of it

Settings > General > Help > **No contact with Lumen servers**. While it is on, no Lumen app contacts a Lumen server:
no statistics, no problem reports, no Store, no update checks, no catalog downloads. Your projector keeps working; you
update it by hand when you choose (or with the USB stick). If the setting cannot be read, Lumen treats it as on.

## What we collect, and only if you allow it

**Statistics** (on by default in the installed system, asked in the last step of the first setup, off in one press). After a start, once a day and after an update: a
random install id, your projector's model, the Lumen OS version and build, whether it is a trial, the version you
updated from. Lumen OS Live sends three messages of its own, and its screens say so before: when you restart into it, when an installation
for good begins, and when it is done. They have the model, the version and the unit (below), and only "No contact with Lumen servers" stops them.

**The unit instead of your serial number.** To count projectors rather than reinstalls we send a "unit": 4 hex digits
made from the serial with a deliberately slow hash (scrypt) and cut to 16 bits. 65,536 values for all projectors of a
model means a unit can never be traced back to one serial, not even by trying every possible serial. Your serial
number itself never leaves the projector. The details and the math: `docs/privacy/UNIT_ID.md`.

**Problem reports** (only automatic ones need your switch; you can also send one yourself). Logs of the projector with
the serial number, MAC and IP addresses, names of networks and devices, account names and tokens removed on the projector before sending. A pulled
plug makes no report, the projector only counts it. Every report has a random id of this projector, made for the reports alone. While statistics are on, it
also has the unit (above), automatic or sent by you, so that a projector is counted by it too. With statistics off it does not. The unit is not kept with the report. Kept 30 days.

**HDMI reports** (only when you press "Send EDID and CEC logs for analysis" in CEC tools or EDID info, never by
themselves). Before anything goes, a screen lists every value that will be sent: the model, the Lumen OS and stock
firmware versions, the unit, the EDID of each HDMI input, the HDMI-CEC devices on the bus and their messages of the last
10 minutes, and your own description if you write one. No serial number, no network data, no other logs. You get a
code (LH-XXXXXX) and a link to our Telegram bot: only the chat that opens that link first can see the report's status.
Kept 90 days.

**What the server keeps.** Our server stores a keyed hash of the install id and of the model and unit, the model,
version, build and country, one row for each day, for 400 days. Of a report with a unit it stores for as long that this projector was heard on that
day, without the report. The country is looked up offline from the connection's
address; the address itself is not stored and no city is derived. Over the network the server gives out only sums, never
a row about one projector and never a report: only the developer can read those, on the server itself. The server is
ours and is located in Russia, simply because that is what the project can afford; its author is not Russian and the project is not tied to any company.

## Never

No serial number, MAC address, IP address, account, location, list of your apps, what you watch, microphone or camera
data. No advertising ids. Nothing is sold or shared.

## Other services some features use

These are not our servers, so "No contact with Lumen servers" does not cover them; each stops with its feature:

- time zone from the network on first start, weather place: ipwho.is, ipapi.co or ip-api.com (they see your IP address)
- weather card on Home: Open-Meteo (the place's coordinates, rounded)
- trending films and series on Home: TMDB (language and region), and Google or Cloudflare DNS when TMDB's name does
  not resolve
- Gallery screensaver: Wikimedia Commons, and Unsplash in builds with a key
- the assistant's natural voice: Google Gemini, only with your own key, and only the reply text
- Google services: the MindTheGapps package from its official release, only if you turn them on in Lumen OS Live, on the Play 6 in the
  settings of the installed Lumen OS

## On the local network

Lumen opens a port on your network only for a feature that needs one and only while it is on: network control (for
Home Assistant, off until you turn it on), the AirPlay and Miracast receivers. The defaults of each are listed in
[endpoints.tsv](endpoints.tsv), under "Local network sockets".

## Your choice

Lumen OS is used at your own risk. Staying on the stock XGIMI system, offline, is a perfectly fine choice too.
Questions: the Lumen OS Discord or GitHub.
