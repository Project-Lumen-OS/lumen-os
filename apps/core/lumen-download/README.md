# lumen-download: the one download of large files

`org.lumen.download` fetches one file over several HTTP range connections at once. Plain Java, no Android and no app
code, so every app that downloads a big file from GitHub releases uses this one copy:

| app | what it downloads | its wrapper |
|---|---|---|
| the updater (apps/core/lumen-updater) | the OTA zip of a manifest | `PackageDownload`: waits for the network, retries, sha256 of the manifest |
| Lumen Installer (its own repository) | the trial image, an app update of the signed list | `core/Engine.fetch`: retries, then its own sha256 step against SHA256SUMS and the list |
| Lumen Store (apps/store) | a module, an app or Lumen Core of its catalog | `StoreNet.download`: one try, the next press goes on, then `Access.check` against the signed catalog |

A stop waits for nobody: `run` comes back at once, also while a name server or a server says nothing, and nothing of it writes to the files
afterwards. `HttpRequest.whileWanted` does the same for one small request. Home and About take only `HttpRequest.request`.

Each app names the module in its recipe (`module lumen-download`) and passes its own `HttpRequest.Opener`
(its HTTPS-only `Http` with its User-Agent). Checking the finished file stays with the app.

Every redirect is followed here, by hand, in `HttpRequest.request` (the one request of the size probe, each range,
a small file, the About catalog, Home's photos): `request` turns the JDK's automatic redirects off on every connection
whatever the opener asked for, at most five hops, and each next address goes through `Opener.allowed` and then
`Opener.open` before any connection is made to it,
so what the opener refuses (a "no contact" switch that went on, another scheme or host) is never contacted. A header
that is a credential goes in the `first` argument of the longer `request`: it is sent to the first address only, never to a
hop. The same
`Opener.allowed` is asked before EVERY connection `request` opens, the first address, each range and each retry
included (`Refused` ends the download at once instead of retrying), so a switch turned on after the size probe
resolved the CDN link stops the ranges too.

## Why no library

What is ours of HTTP is `HttpRequest`, 150 lines over Android's own `HttpURLConnection`: every address is judged before it is connected, and a stop comes at once. The ranges, the
file that goes on after a power cut, the ETag and the sha256 would stay ours with any library. OkHttp brings its three jars whole, because nothing is shrunk here: 2.9 MB in each of the
apps that download, for those 150 lines.

## How it works

Providers in Russia shape GitHub per connection (on 5 GHz Wi-Fi the one-connection download ran at
1.1 MB/s while a second curl beside it got 2.5 MB/s). `ParallelDownload` starts with 4 connections and adds one per
4 s window while the total speed grows by 10 %, up to 8 (`ConnectionScaler`). A window right after a change, a window
in which a connection failed and a window without data decide nothing. A connection that runs out of work takes the
back half of the largest range left (`Segments`), so all of them stay busy to the last byte.

The last ranges are too small to halve (under 4 MB). A connection without work takes over the whole unread rest of the
range that would end last, once that range's own connection has had it for 2 s, is less than half as fast and would need
more than 2 s more. So one slow connection cannot keep the end of the file alone, which costs minutes. The slow one ends at
its last written byte, and nothing is fetched twice.

The data goes to `<file>.part`, the missing ranges to `<file>.part.state` (the caller's key, the sha256 of the file it
expects, the size, the ETag, one `pos end` line per range), written after an fsync of the data every 2 s and at every
stop, so a network loss, a pause or a restart continues each range where it stopped. A state file of another key or
size is ignored. The file appears under its own name only when every byte is in. It gets that name before
the state file goes, so a power cut between the two costs nothing. A shorter file under the final name (what the former download of Lumen Installer
left) continues as one missing range. `ParallelDownload.have` counts the bytes on disk,
`discard` removes the file with its partial download.

A server that ignores Range gets one plain connection from the first byte (no resume). A cut connection tries again
after a growing pause while the others go on; a round fails only when no data came for 60 s, or on 404 / 410
(`HttpError`, the file is gone). The speed the screens show comes from the last 10 s (`Rate`).

## GitHub releases

- The stable URL `github.com/<owner>/<repo>/releases/download/<tag>/<name>` redirects to a signed CDN link
  (release-assets.githubusercontent.com, Fastly in front) whose `jwt` lives about 1 h. The link is resolved at the start
  of every round and again by one connection for all when the CDN refuses it (any 4xx on a range): a long download
  outlives its first link.
- The CDN serves a cached file whatever `sig`, `jwt` or `se` say (spoiled values still answer 206 with `x-cache: HIT`),
  only another asset path gets 403.
- The probe asks `Range: bytes=0-0`. A client that drops Range on the redirect gets 200: the probe then asks the CDN
  link itself before it gives up on ranges.
- Every range request carries `If-Range` with the ETag when the ETag is strong (a weak `W/` validator never matches,
  RFC 9110), so a file that changed on the server answers 200 and the download starts over instead of mixing two files.

## Tests

- `./gradlew :lumen-download:check`: DownloadTest against a server that behaves as the releases of GitHub do
  (redirect to a link that expires, Range with ETag and If-Range, a throttle per connection, one crawling connection
  at the end, cut connections, a server without Range, a file that changes on the server, a file that is whole already, 404).
  The module compiles with the JDK alone. `test/support` has that server (`ReleaseServer`) and the one that redirects
  (`RedirectMock`) for the tests of the apps.
- Measured on 2026-11-24 against a real release of GitHub with 1.1 MB/s for each connection: one connection 1.15 MB/s, the parallel
  download 8.1 MB/s on average over a whole update.
