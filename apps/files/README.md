# Files (org.lumen.files)

The file manager of every Lumen model, in place of the one of the maker. Its own tile on Home (LEANBACK_LAUNCHER), and Home's USB
card opens it at that drive.

## What it does

- Places strip: projector storage, every USB drive and SD card (they come and go live, a removed drive drops its
  clipboard and its screen), Network (saved SMB servers, servers found on the network, DLNA media servers).
- Kind views over every drive: Videos, Music, Photos, Apps (.apk), Archives. Search by name: from a folder it looks
  in that folder and below, from a kind view or Network it looks across every drive.
- Rows: name, kind icon, size, date. Order by name, date or size, with folders first.
- Hold OK (or MENU) for actions: Open, Open with, Select, Select all, Copy, Move, Rename, Delete (with a confirm
  window), New folder, Unpack (zip, tar, tar.gz), Details (APK details show the label, package and version, and
  whether it is installed).
- Copy and move run with a progress bar and Cancel. A cancelled copy leaves no half files. Free space is checked
  first. A move on the same drive is a rename. A folder cannot go into itself. A name clash gets a free name
  ("name (2).ext"), so nothing is overwritten.
- Open: videos and music in Lumen Play (`com.xgimiru.player`) when it is installed, otherwise in the built-in player.
  Photos open in the built-in viewer. Anything else opens Files' own "Open with" list.
- Open with: Files' own list in the side panel, never the system chooser. It was written because the IntentResolver
  sheet of Android 14 QPR3 took no focus from a remote; since the system fix (`lineage/patches/intentresolver`)
  the sheet works, and Files keeps its own list on purpose: it remembers a default per kind and
  type, which the system sheet does not. Every app that opens the type, Lumen Play first, the TV placeholder app
  (`com.android.tv.frameworkpackagestubs`, "None") left out like the system chooser leaves out lower priorities.
  Picking an app asks "Just once" (first, so OK twice opens it) or "Always" for videos, music, photos or that file
  type (`model/OpenWith`, stored in Files only by `open/Defaults`). An app kept with Always opens those files on OK,
  comes first in the list marked "Always", and the list's last row stops using it. A removed app is forgotten.
- APK: handed to the system package installer (`ACTION_INSTALL_PACKAGE` as a trusted source). Its confirm window,
  restyled by `LumenPackageInstallerOverlay`, asks the user. Files never installs by itself. An APK on a network share
  is copied to the app cache first, then handed over.
- SMB 2/3 client (moved from Home): NTLMv2, signing, share list. Passwords are sealed with an AndroidKeyStore AES-GCM
  key (`lumen_files_net_pw`). Whoever saves a server hears whether the disk has it with its password (`NetServers.Kept`), and the user hears of it
  when not. A password that the keystore cannot open at the moment stays sealed as it is.
- Servers saved in Home's old panel move here once (`ServersMove` calls Home's `ServersHandOff`, which only answers Files signed with Home's key).
  Home forgets them, and its key, only after Files has the whole list on its disk with every password, and only the list that Files names. No
  answer, a broken list and a password that Home cannot read are no end: Files asks again at its next start. What is here already, was changed
  here or deleted here stays as the user has it.
- DLNA: SSDP search for MediaServer / ContentDirectory, Browse in pages, http resources only. XML is parsed with no
  DTD and no entity expansion.
- No NFS: Android has no client for it without root, so it would need one in user space first.

## Layout

| package | what |
|---|---|
| `model` | plain Java with no Android, tested on the host: `Kind`/`Kinds`, `OpenWith`, `Names`, `Sorter`, `Search`, `Selection`, `Place`/`Places`, `Sizes`, `Nav`, `Fs` + `LocalFs`, `Transfer`, `Clip`, `Archive`, `Walk`, `Upnp`/`Didl`/`Xml` |
| `data` | Android side of the stores: `Volumes` (StorageManager, live), `LocalFiles`, `SmbFs`/`SmbFinder`, `DlnaFs`/`DlnaFinder`, `ServersMove` |
| `net` | the SMB 2/3 client and `NetServers` (saved servers), `NetFilesProvider` (streams a share's file to a player) |
| `open` | `Opener` (which app opens what, the apps of a type), `Defaults` (the app kept with Always), `ApkInstall`, `ApkFacts` (what the file of an app says of itself), `LocalProvider` (read-only content addresses), `PlayerActivity` with `FilmView` (the film, whose player has a thread of its own: the sound service of a projector can hang), `PhotoActivity` |
| `ui` | the screen, see below; `Ui` is the Lumen look over `org.lumen.ui`, `Box` everything that takes the focus |

`FilesActivity` has the life cycle, puts the parts of the screen together and leads from one place to the next. What a part shows it takes
from `Browser`, the only owner of where the user is and what lies there.

| class of `ui` | what |
|---|---|
| `Browser` | the drives, the way in (`Nav`), the rows and their order, the picked rows, the rows that wait for "paste here". It closes a server that nobody needs any more |
| `Errand` | work that may wait for a server or count for minutes: a place that is read, the search for media servers, a login, the size of a folder. Each on a thread of its own, and whoever goes away does not hear its answer |
| `PlacesStrip`, `PathLine`, `FileList`, `BottomLine` | the four parts of the screen from the top. `FileList` keeps the focus while its rows are made anew |
| `FileRows`, `Pills`, `Words` | how a row and a button look, and what Files says of a file, a place and an error |
| `FilesKeys` | the remote: a held OK, the arrows between the strip and the list and inside a window |
| `OpenFile` | what OK does with a file, "Open with", an app of a network folder |
| `RowMenu`, `Sheet` | the panel of a held OK and the details; `Sheet` is the panel itself |
| `FileChanges`, `Jobs` | new folder, rename, delete, paste, unpack with their questions; the long ones with a card and Cancel. The card is `Ask` of lumen-ui |
| `Network`, `NetworkPage` | the servers that are saved or found, their rows, their panel and their form |

The look comes from `apps/core/lumen-ui`: palette (dark and Sand light, following the system theme), Inter, the
focus ring, design px of a 1920x1080 screen. Icons come from `apps/core/lumen-icons`. Strings are English plus
the 17 Lumen locales (`res/values-<locale>/strings.xml`); a text another place shows too is an alias of
`apps/core/lumen-common-strings`.

The SMB client is ours on purpose. smbj with what it needs is 9.1 MB of jars (8.3 MB of it Bouncy Castle, for MD4, AES-CCM and AES-CMAC), jcifs-ng 0.8 MB and Bouncy Castle
as well, and nothing is shrunk here. Ours is 2,000 lines, reads only, and `SmbLoopTest` holds it to a server of every dialect.

## Images

`apps` in the table `[device]` of every model lists LumenFiles. Each image recipe signs it with the model's platform key and places it
at `/system/priv-app/LumenFiles/LumenFiles.apk`. That is a priv-app with no privileged permission, so it needs no
permissions file.

## Tests

- `./gradlew :files:check`: model rules (`ModelTest`), the SMB client (`SmbTest`, `SmbLoopTest`), and walks with the remote through every page
  (`FilesWalkTest`): `test/recorded` has under each key what it changed on the screen, opened and said. When a change is meant, copy the new
  text from `build/gradle/files/recorded` over it.
