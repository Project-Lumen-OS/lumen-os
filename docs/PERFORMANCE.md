# What runs on a projector, and how fast it is

Lumen OS has to be fast on 1.3 GB of memory and four slow cores. So nothing runs without work, nothing asks again and again where somebody could tell it, and a change that costs time or memory is measured on a projector before it goes out.

## What runs after a start

| process | on | why it is there | what it does at rest |
|---|---|---|---|
| `org.lumen.projector` (`org.lumen.x50.projector` on the MT9681 models) | all | the menu, the keys, the light, the sound output and Lumen Core. Persistent: Android starts it with the system and again after a crash | hears the vendor's events. Asks once a second what the reader of the vendor's pipe says (eye protection, two properties) while the screen is on or off. On Z9X, RS 20 and T10 it reads one number of shared memory twice a second while the screen is on, which says that the vendor changed the sound |
| `org.lumen.tvinput` | all | the HDMI inputs. Persistent, because a source that is switched on has to come on screen at once | nothing |
| `org.lumen.x50.eyeguard` | MT9681 | covers the picture when the vendor's own drawer of the eye protection is gone. Persistent | three properties once a second |
| `org.lumen.home` | all | the home screen, kept by Android as the launcher | nothing. The clock has its own minute |
| the keyboard | all | Android keeps the chosen input method | nothing |
| `org.lumen.miracast` | all with Wi-Fi Direct, while its switch is on | a phone has to find the projector | asks the Wi-Fi once a minute to be found. That search takes the radio off the channel of the router for a moment, see below |
| `org.lumen.updater`, `org.lumen.store`, `org.lumen.dsuinstall` | all | their receivers of the start plan the daily jobs and end | gone |
| `lumen_logkeep` with two `awk` for each of its two logs, `logcat` and `dmesg` | all | the log of the last six starts for a problem report | two short programs every two seconds, which bring the log to the disk |
| `lumen_nui_fifo`, `lumen_nui_hold` | XGIMI | the vendor's service waits for ever in the pipe of a reader that is not there | asleep in the pipe |

The services of init are in one checked list, [image-plan/policy/services.tsv](../image-plan/policy/services.tsv): which of them last, what each is for, and that all other ones end. `./gradlew :image-plan:modelRules` refuses a service of ours without a row. What an image leaves out
of Android is in [platform/image/debloat.tsv](../platform/image/debloat.tsv), with the reason of each row. `MemoryGuard` switches six apps of Android off that no projector uses.

## Rules for new code

- **Listen, do not ask.** The vendor has events (`VendorEvents`, `TvEvents`, focus events), Android has callbacks and jobs, init has `on property`. A loop needs a sentence beside it that says why nobody can tell it.
- A loop that has to be there stops with the screen, asks nothing over Binder, and in a script starts no program: `[ ]`, `read`, `case` and `${x#y}` are in the shell, `ls`, `cut`, `tail` and `grep` are a new process each.
- What stands still behind something that moves is drawn once, into a layer of its own (`View.LAYER_TYPE_HARDWARE`). A window draws its background again for every step of a focus, and a gradient with a dither over half
  the screen is the most expensive picture there is: it alone made the menu of the Play 6 stutter. An endless animation stops when its view is not seen: ask `onVisibilityAggregated`, not the focus of the window.
- Work at a start goes behind the first frame (`FirstFrame` of Lumen Home) or into a `ModuleStep` of the projector app, never into `Application.onCreate` of a persistent app.
- A module of the Store starts when somebody needs it, not with the system.

## Measuring

`tools/kt/kt measure` asks a projector over adb. It only reads: no setting, no key, no app that it starts, no call to the vendor. Every command it may send stands in `Adb.kt`.

```sh
K=tools/kt/kt; P=ADDRESS:5555
$K measure $P before start               # some minutes after a start, later the log has forgotten it
$K measure $P before memory
$K measure $P before rest                # a minute without a key
$K measure $P before menu                # open the menu five times with the gear, then this
$K measure $P before frames              # walk through the app in front for 20 s. An app can be named, and a time
$K measure $P before video               # while a video plays in an app
$K measure show before
$K measure compare before after
```

Every scenario adds to the same folder, so a folder is one look at one image. Both looks have to be made in the same way: the same projector, the same apps installed, the same time after the start (two minutes for `memory` and `rest`), nobody who copies the
screen. `compare` calls a value worse when it moved by a tenth and by more than two looks at the same image differ. Its exit code is 1 then, also for a value behind its limit.

| scenario | what it says | limit |
|---|---|---|
| `start` | when the first app process, the system, the end of the boot animation and the first picture of Lumen Home came, in seconds since the kernel began | Home after 45 s (30 s was measured on an RS30). 30 s from `odsign` to the first process: more means that the base does not fit the kernel and Android compiled itself anew. One start of `system_server` |
| `memory` | what an app can still get, how full the compressed memory is, how long something waited for memory, the processes with their share, how many apps wait and how many were closed since the start | 500 MB free, 60 % of the compressed memory, 5 % of a minute. They come from a slow Z9X that had 227 MB and 78 % |
| `rest` | the processor, the processes that begin in a minute, the changes between threads, the pages that come back out of the compressed memory, and the largest users | none yet |
| `menu` | from the gear to the first picture of the menu | none yet |
| `frames` | late frames and how long half, nine of ten and 99 of 100 took | none yet |
| `video` | the pictures of the video that were seen, the longest gap, and the rate at which Android gives them to the panel | the rate of the film |

Where the limit says "none yet", nobody has the number of the stock. The same commands work on the stock system of a projector with adb, all but `menu`. An HDMI input goes past Android: its signal, the rate of the panel and what the frame interpolation does
are in the menu, Signal info. The processor time of one function is asked with `simpleperf`, which every image has: `adb shell simpleperf record -p PID --duration 10`.

### How many apps wait in the memory

Android keeps 32, the overlays of the models with a 4K panel say 10 and that of the Play 6 says 8 (`config_customizedMaxCachedProcesses`). A new number for a family needs this comparison on one of its projectors: a start, two minutes, twelve apps one after the
other, back into the first three, a film for 15 minutes, Home. `memory`, `rest` and `frames org.lumen.home` before and after, once with each number. The smaller number is right if with the larger one a limit of `memory` breaks, or pages come back
while nobody does anything, or Home loses frames, and with the smaller one not. It is wrong if the first three apps begin anew while there is memory enough.

### What was found on the Play 6

Measured on 29 December 2026 on 1.0.11-beta1 installed for good, four Cortex-A73 of 1.3 GHz, a Mali-G52 with one core, 1.3 GB.

| | before | after | what it was |
|---|---|---|---|
| a frame of the quick menu while the focus moves, median and nine of ten | 66.5 and 76.1 ms | 12.2 and 14.0 ms | the scrim, a dithered gradient, was painted with every frame (`MenuView.scrim`) |
| frames of it that came too late | 67 of 419 | 0 of 486 | |
| cold start to the end of the start picture | 29.9 s | 26.2 and 25.8 s | SurfaceFlinger prepared 99 shaders for 8 s, and the system waited 3.4 s for the display (`service.sf.prime_shader_cache`, only on this model) |
| System UI compiled at the first start on empty data | 15.2 s, 41.5 s of processor time | 1 s | the base asks for all of its code (`dalvik.vm.systemuicompilerfilter`, every model). The whole first start was not measured again |
| the closed keyboard | 1.5 % of a core, for ever | nothing | its circle behind the microphone went on. By tests, not measured again |
| the log of one start through the writer of `lumen_logkeep` | 7.2 s of processor time | 4.0 s | it read the head of each line character by character. The two files are the same |

Not the cause: compiled apps. Home, Files and Settings start as fast without their compiled code as with it (330 to 510 ms, and the medians differ less than one start from the next), so the other models, whose images have none, lose nothing by that. Memory at rest is not short (520 MB free), and nothing
of ours is busy at rest but the log with 1 to 2 % of a core. The vendor's `gmpf_main` takes a third of a core for its sensors.

With Google services, on 30 December 2026:

| | what was measured | what was done |
|---|---|---|
| Kinopoisk is compiled when it is installed | 32 s on four processors with 276 MB, 67 s on one with the same memory. While another app was open more than 50 s, 21 of them without any progress of somebody who waited for memory | `pm.dexopt.install=verify` on this model: 4 s and 95 MB. The compiling comes when the projector is idle, after five minutes of its screensaver |
| four cold starts of Kinopoisk, only checked and compiled | 1.4 to 2.9 s and 0.6 to 1.9 s to the first picture, 8.2 and 4.9 s of processor time in the first six seconds | so it is compiled later and not never |
| the same of YouTube | 1.3 to 1.9 s and 1.2 to 1.3 s, 3.6 and 2.1 s of processor time | |
| a frame of Home while the focus moves, median and nine of ten | 61 to 65 ms and 69 to 73 ms, the same with the Google processes stopped. 36 ms of it are the GPU | the art behind the shelf was painted with every frame. It lies in a layer now (`BackdropView`), and so do the fields of the search page and of the first setup |

Whether another model prepares its shaders for so long says `adb logcat -d | grep "Shader cache generated"` right after a start, and `WaitForDisplay took to complete` beside it. In the logs of a Z9X, an X50 Ultra and a Z9X HB the display was there after 32 to 100 ms.

### The Z9X beside the RS30 Pro Flagship

The Z9X feels slower in Lumen OS Live. Nobody has measured the two side by side yet. What their files say:

| | Z9X | RS30 Pro Flagship | what it can mean |
|---|---|---|---|
| Android | 64 bit with a second half of 32 bit | 32 bit | two `zygote`, larger processes, and an image a third larger to read |
| keystone | the vendor's composer draws every frame of Android once more, in 3840x2160 with smoothed edges (`lumen_trapezoid.rc`, as the stock) | no such property | every late frame of ours costs more there |
| clusters of the image | 4 KiB | 64 KiB | more and smaller reads from the disk |
| memory that ART keeps free | 512 KiB to 8 MiB, of the vendor | 2 to 16 MiB, of the model file | the garbage collector runs more often |
| `lmkd` | 10 % of swap free, thrashing 30 | 22 % and 60 | other apps are closed at another moment |

At a first start of Lumen OS Live 27 s passed on the one and 30 s on the other between the list of the packages and the ready system, 4 s at a later start: both compiled System UI there. To be measured on a Z9X, before and after this change, in the same way as on an RS30: `start`, `memory`, `menu` and `frames` of the menu and of Home, each once with the keystone set and once without it, and
the image once in clusters of 64 KiB.

## The size of an image

| part, in MB of the finished image | 64 bit | 32 bit |
|---|---|---|
| WebView, for the apps with web pages. The 64 bit one has both halves | 185 | 72 |
| the modules of Android (APEX) | 189 | 176 |
| the native libraries. The 64 bit ones are there twice | 142 | 80 |
| the framework with its compiled code | 122 | 108 |
| fonts, 43 of them Chinese, Japanese and Korean | 63 | 67 |
| programs | 35 | 29 |
| Android's settings, its system UI and the settings of LineageOS | 34 | 35 |
| all apps of Lumen | 15 | 16 |
| the rest | 24 | 26 |

The packer decides about more than any file: in clusters of 64 KiB an image is an eighth smaller than in those of 4 KiB (841 to 739 MB for a Z9X, 620 to 549 MB for an RS30). Linux reads them from 5.13 on, and every kernel that we have an EROFS image for is a 5.15. The stock
systems use 4 KiB, so nobody has seen the other size on these projectors yet. What is known: the kernel of the RS30 Pro Flagship, started in an emulator, read all files and links of its image as they were packed. How fast it does that on the projector is not known. In the emulator the larger clusters took 9 s instead of 13 with one processor, and 14 instead of 9 with four.

That model alone is packed so (`cluster` in its `model.toml`), because it only starts as Lumen OS Live, which leaves nothing behind. Compare its `start`, `memory` and `frames` with the image before. If nothing is worse, the line goes into `vendors/xgimi` for all.
