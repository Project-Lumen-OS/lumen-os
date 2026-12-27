# Lumen Home (org.lumen.home)

The start page of every Lumen model, with the search, the screensavers and the child lock. It is the HOME of the projector and starts before the
user is unlocked, so whatever fails here must never take the page down (`App`, `SafeModeView`).

| package | what |
|---|---|
| `home` | the process (`App`), the start page (`HomeActivity`), how an app is opened (`Launch.app` asks the child lock first, `PlayGate`), the settings that only Home has (`Prefs`) |
| `home.screen` | the parts of the start page, see below |
| `home.model` | the rules in plain Java: which rows there are, where they go, where the focus goes, the layout of the user and the looks, when the hero turns |
| `home.data` | where the cards come from: the apps (`AppList`, for the pages and the search alike), Continue watching of Android, the inputs, the drives; the stored layout, the last screen, the backup, and the way of older settings to their new places (`InputNames`, `ServersHandOff`), which leave the old one only when the new one is on the disk |
| `home.img`, `home.tmdb`, `home.watch`, `home.weather` | pictures and their cache, films to watch, the app that plays a film, the weather |
| `home.ui` | the views. They show what they are told and decide nothing |
| `home.search`, `home.sky`, `home.photos` | the search, the living sky, the photo screensavers and the Gallery |
| `parental` | the child lock |

## The start page

`HomeActivity` has the life cycle, puts the parts together and leads from one page or window to the other. Two objects own what everything else
only shows: `HomeContent` the data and the layout on screen, `model/FocusMap` the page and the focus. After a change of either, `paint` draws the
focus of every element anew.

| class of `home.screen` | what |
|---|---|
| `HomeContent` | loads fresh data and builds the screen when it differs, stores a changed layout, keeps the last screen for the next start |
| `Relayout` | a new layout: the old screen fades out, the new one is built once |
| `FirstFrame` | the start: the saved screen in the first frame, the times in the log |
| `Hero` | what to watch: its pages, its art, when it turns by itself |
| `Rows`, `AppsPage`, `Tiles` | the rows under the hero, the page All apps with its folders, and the tiles of both with their pictures |
| `AppMove` | an app that is moved with the arrows |
| `HomeKeys` | the remote: which layer takes a key, a held OK, a release that belongs to another window |
| `TileMenus`, `CustomizeMenu`, `BackupMenu` | what the side panel offers |
| `ClockAndWeather`, `NetworkMark`, `UpdateNotice` | the corner and the big clock |
| `Events` | what Home hears of while it is on screen, and which part it is for |

## Tests

`./gradlew :home:check` has the rules, the views and walks with the remote through every page (`HomeWalkTest`): `test/recorded` has under each key
what it changed on the screen, started, said and sounded like. When a change is meant, copy the new text from `build/gradle/home/recorded` over it.
On a projector `adb shell dumpsys activity org.lumen.home/.HomeActivity` prints the same lines (`HomeActivity.dump`).
