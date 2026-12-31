# JMGO N5S Ultra (KD21CN)

Lumen OS Live only, as on its sister, the [N5S Ultra Max](../kd11cn/README.md) (KD11CN): no installation and no updates. Its stock system has been read, and it speaks to its hardware as that of the sister does. **Lumen OS started on one for the first time on 29.12.2026**, and [what was seen there](#the-first-start-29122026) is little: [the first tests](#the-first-tests-in-this-order) are still to be done. The two share the line `vendors/jmgo/lines/n5s`, and what stands here is only what this model has of its own.

## What was read, and where

This is about the stock, before the first start of Lumen. Nothing was changed on the unit, no call was sent to its hardware, and its light stayed off.

| source | what it gave |
| --- | --- |
| one unit on 1.1.31.16 (Android 14, userdebug), as the user of `adb shell` | properties, services, devices, the state of the programs, and the SHA-256 of 4804 files of its system. The 49 that are not those of 1.1.31.18 were read whole |
| the official package of 1.1.31.18 for all units | six partitions as images, the boot image among them |
| the stock 1.1.52.6 of a KD11CN, and the boot image of its 1.1.31.25 | what to compare with |

A unit does not show its partitions, its `build.prop` files and the light nodes (but the currents) to that user. The facts are in [`stock.tsv`](stock.tsv), [`stock/v1.1.31.16.tsv`](stock/v1.1.31.16.tsv) and [`stock/v1.1.31.18.tsv`](stock/v1.1.31.18.tsv), each with its place.

## What is proven

| question | answer |
| --- | --- |
| Its name | N5S Ultra: `ro.device.alias`, and the name it has over Bluetooth |
| Do the calls of the vendor's service have the same numbers? | Yes, for every call that Lumen may send. The proxy library is the same file as on the KD11CN. In hippo 233 of 235 methods send the same number with the same types, the two others are a test pattern. The vendor's table of numbers and nodes has the same node for each of its 92 numbers |
| Does the TV service of the chip take the same settings? | Yes. Its client libraries are the same files. The library of hippo that turns a function into a setting was played on a computer beside that of the KD11CN, with every function and 33 values each: the settings of `vendors/jmgo/hal-tables/tvapi/keys.tsv` are the same |
| The order of the calls | The light at sleep and wake (205, 208), the way the picture is turned (204, 202, 261) and the steps of the brightness are the same in hippo 9.5.0.6560, 9.5.0.6579 and that of the KD11CN |
| The light levels | [`hal/light.tsv`](hal/light.tsv), from its own hippo. The unit had `R431G441B437C0`, which is between the darkest and the brightest level |
| The temperatures of the lasers and the lens | The same thermistors at the same converter (`1c020a00.saradc` is there on the unit), and the same limits: dimmed at 58 degrees, off at 58.5. So `hal/heat.tsv` of the line is right for it |
| The volume | The library that sends the level to the audio HAL, `libaudiopolicymanagercustom.so`, and the volume curves are the same files as on the KD11CN, and its HAL takes the same keys: one table in the line, `audio/chip_volume.tsv`. On the unit the mixer stands at 0 dB for the music with the volume at 4 of 100 (`dumpsys media.audio_flinger`, stock 1.1.31.16) |
| Its menu | [`menu.json`](menu.json). The settings app has a page for each row of the light, the projection and the picture that the line gives |
| The display | One mode, 3840x2160 with 60 Hz, drawn at 1920x1080. Its composer has the same library as the KD11CN, whose first image did not start because of it, so it needs the same property (`platform/image/composer3_prefreeze_prop.txt`), and the line gives it |
| The codec and sound files that its image takes from the projector | All nine are the same as on the KD11CN: one list in the line |
| Its HDMI sockets | Two. The TV input service of the chip (`tv_input.mt5877.so`, the same file as on the KD11CN) calls them device 5 and 6 and lists both once more, as 16 and 17, for a second window. The stock makes inputs of 5 and 6 alone. It says "cable connected" of all four with nothing plugged in: only the 5 V of the HDMI service tells |
| The kernel | 5.15.192, `CONFIG_USERFAULTFD=y`: the Android base `arm64`, as on the KD11CN. No module of Lumen loads into it |
| The remote | JMGO Controller, 0525:0001 over Bluetooth. Its 20 key layouts are those of the line |
| Is 1.1.31.18 another system? | Not in anything that Lumen uses. 49 of 4804 files differ, among them hippo, whose calls, settings of this model and libraries are the same |

## Where it is not the KD11CN

| | KD21CN | KD11CN 1.1.52.6 |
| --- | --- | --- |
| light levels | red and green are other ones at the levels 1 to 7 | `devices/kd11cn/hal/light.tsv` |
| dynamic black | hippo lowers the laser currents by the brightness of the picture (`DynamicBlackPolicy`) | a switch in the light engine (`DynamicBlackByDlpPolicy`) |
| HDR | three strengths of the tone mapping | they come with the size and the gain of the screen |
| keystone | `KEYSTONE_COMPATIBLE_ID` 264 | 520 |
| `SCREEN_FREQ_VAL_DEFAULT` | 60 | 120 |
| the kernel's driver of the overlap | `CONFIG_MCU_SLAVE_OVERLAP` | `CONFIG_OVERLAP_BASE`, `CONFIG_CLOCK_GENERATOR` (1.1.31.25) |
| fan | 43, 51 and 50 degrees as its aims while it is cool. The limits are the same, [but for the DMD](../kd11cn/README.md#the-guard-over-the-heat) | 48, 52 and 50 |
| white field of the factory | the light must not go off in it: its settings say that the power would jump (`FACTORY_WHITE_MODE_DLP_ENABLE`). Only the test menu of the factory uses it, and Lumen has no such picture | goes off |

So a value of the KD11CN is not one of the KD21CN because the two are sisters.

## The first start, 29.12.2026

Lumen OS Live 1.0.10-beta1 on stock 1.1.31.16, read over adb while it ran. It came up to Lumen Home, with a picture, and its remote was paired and steered it. The causes below were seen on this unit. **None of the repairs has run on a projector yet.**

| seen | cause | repair |
| --- | --- | --- |
| The first setup stayed at "Search again" and "Skip" while the remote worked | Proven: the bridge that the setup asks for the remote is missing in the projector app of this image | In the app since 29.12.2026, and a test holds the finished app of every model to it |
| The bar of the volume moved, the sound stayed as loud | Proven: Lumen never sent `spk_volume` to the audio HAL. Sent by hand (`AudioSystem.setParameters`, `spk_volume=10`), the HAL took it: "mi_device_set: set volume: device speaker, volume index 10" | `StockVolume` with the table `audio/chip_volume.tsv` of the line |
| HDMI 1 and HDMI 2 were in the list twice, all as connected | The TV input HAL names device 5, 6, 16 and 17 as HDMI, port 1 and 2 twice, and calls all four connected, sockets with nothing in them too | The HDMI app gives a port one input, the lowest device, the only one that Android tells whether something is plugged in |

Not read there: the fans, the temperatures, the light, and a sleep. So nothing in the next list but the start itself, its picture and the remote is answered by it.

## The light and a sleep

Measured under Lumen OS Live 1.0.10-beta1 on the same unit on 31.12.2026, over adb with root, and read in the kernel of the stock: the driver `drivers/jmgo/projectorx` in the boot images of the KD21CN 1.1.31.18
and of the KD11CN 1.1.31.25, which has the same code in both, and the device tree of both (entries 94 and 182 of their `dtbo`, `init_flags` 8). The boot image of 1.1.31.16, which the unit runs, cannot be read by its shell.

| what happens | measured | in the driver |
| --- | --- | --- |
| The kernel goes to sleep | light and lasers off | `jmgo_projector_suspend` switches the lasers off and marks the light engine as not there |
| **The kernel wakes, whoever woke it** | the lasers are on and there is no picture (`lsr_enable` 1, `enable` 0): a white wall. They were lit at the wake and once more 0.6 to 1 s later | `jmgo_projector_resume` switches the lasers on, and with `init_flags` 8 it starts nothing: it only notes that the light engine has to start. Where the second time comes from is not read |
| The light engine starts | 205 = 1 came back after 2.6 and 2.7 s, both times one second behind a wake | inside the next write of `enable` (205), **whatever its value**. That write gives the lasers its value first, then it starts the light engine, then it gives the value to the chip |
| Until then | `source`, `freeze` and `low_latency` cannot be read, and the log says "dlp is in initializing status, skip actuator enable setting" | the reads fail, which the vendor's service passes on as -1. The actuator (208), the brightness and the keystone tables are skipped, and who sends the actuator hears that it was taken |
| The light engine does not come up | not seen | the note that it has to start is gone before the start, so no later write tries again until the next sleep of the kernel. The write fails, and **the lasers stay as it set them**: after a 205 = 1 that is a white wall. A read of `enable` asks the chip itself |
| 205 = 0 once more, when it reads 0 already | the lasers go off | see above |
| `lsr_enable` (215) | not tried | the lasers alone, and nothing starts |
| `power_wakeup_flag` | 1 after five sleeps, 0 after one that an alarm of the clock had ended after 4 s | the kernel writes 1 right before and right after it sleeps, whoever ends the sleep, and nothing else does. A sleep that is given up on its way leaves the 0 of the stock or of Lumen. While it is 0 the kernel drops every key |
| Who wakes Android | after each of the six the vendor's driver sent a press of the power key, also after the one that the clock had ended | not read |

So the stock's own wake (208 = 1, then 205 = 1, a second after it) lights a white wall for as long as the light engine starts, and its 208 is skipped. Lumen did the same until 1.0.10-beta1, and when something woke the kernel and not Android,
nobody switched the lasers off: the wall stayed white. What Lumen does now (`DlpPower`, `DlpLight` of [jmgo-shark](../../vendors/jmgo/modules/jmgo-shark/README.md)):

1. While the display is off it looks every 50 ms whether the kernel has stopped, switches the lasers off after each stop (215 = 0), and reads them for two seconds more. A stop under 200 ms cannot be told from a busy thread, so without one they are read once a second. A sleeping kernel is not woken for it.
2. A second after a wake, as the stock, it sends 205 = 0, which starts the light engine in the dark. When `freeze` can be read come 208 = 1 and 205 = 1. Then light and lasers are both read, and sent again if one of them is not on. A light engine that does not answer for fifteen seconds gets its light once all the same.
   Whenever 205 does not read on after that, the lasers go off again, and there is no more light until the engine answers. The wall can be white for as long as that one call takes.
3. A wake whose flag reads 0 goes back to sleep after 100 ms, as in the stock (`JmgoPowerManager`). Each sleep writes the 0, as there.
4. A kernel that something keeps awake for ten seconds after a sleep, or after a wake that nobody asked for, takes its keys again. The stock has no such thing. On this unit Android's HDMI service kept the kernel awake for more than a minute, and with the flag at 0 no key could have woken the projector.

**None of the four has run on a projector yet.**

**An alarm of Android in the night still lights the projector, and it stays on.** The clock ends the sleep, the vendor's driver sends its press of the power key, and by the two kernels that were read the flag is 1 then, as after the remote. Step 3 catches only a sleep that was given up, and so does the stock.
The one alarm that was tried had a 0, and `suspend_stats` counted five sleeps and one that was given up, so it was probably that one. Another sign is needed. `eWakeupSource` in the kernel log was 8 after the five and 0 after the clock, but an app has no right to read that log.
`mtk-pm.ko` has `/sys/mtk_pm/wakeup_reason/name` and `id`, and nobody has read yet what they say after the remote and after the clock.

## What nobody knows yet

By weight, the heaviest first:

1. **Heat at the higher levels.** Lumen has [a guard over it](../kd11cn/README.md#the-guard-over-the-heat) since 31.12.2026, with the numbers of the stock, and it opens all ten levels. It is checked by tests, and no projector has run it yet.
   Measured on that day without it: both fans at about 1450 turns a minute all the time, also after a sleep, and the lasers at 27 to 31 degrees at level 3. Nobody knows how warm they get at level 10, or whether the pin of the iris says 1.
2. **No eye protection.** The lasers stay as bright as they are when somebody stands in front of the lens.
3. **The light after a sleep.** Its faults are found and repaired ([above](#the-light-and-a-sleep)), and the repair waits for its first projector. Not repaired: an alarm of Android in the night turns the projector on, and nothing turns it off again.
4. **The remote.** It worked at the first start. Without it only the keys on the projector are left. A remote that was used with the stock meanwhile has to be paired again: hold Settings and Menu.
5. **The picture.** The composer is the one that kept the KD11CN from starting until its beta 3. The same repair is in the image of this model, and its first start had a picture.
6. **The rows of the light and the picture.** Their calls are proven by reading, and nobody has reported yet what they do on this model.

An image of Lumen OS Live needs an unlocked boot loader ([KD11CN](../kd11cn/README.md#stock-facts-dump-of-a-unit-on-11526-android-14-userdebug-slot-a)). To unlock it erases the projector.

Not needed for a start, and off with its reason in the menu: focus, zoom, lens shift, iris, stand, keystone, 3D, HDMI, eye protection. **Lumen has no eye protection on this projector.** The stock has one of its own (`com.jmgo.aieyeprotector` and the distance sensor), and it does not run under Lumen.

## The first tests, in this order

Stop at the first answer that is not the expected one: restart the projector, and it is back in its stock. Nobody stands in front of the lens, and the projector stands free with its vents open.

1. **In the stock, only reading.** Set the light to level 5 in its settings. Note `cat /sys/class/jmgo_dlp/brightness` and `cat /sys/class/jmgo_fan/tachometer` after 10 and 20 minutes with a picture.
   Then put it to sleep and press Home on the remote, and a volume key: does it wake?
2. **The first start of Lumen**, somebody beside it, 5 minutes and no more. Wanted: a picture, and the fan turns (the tachometer, and the ear). Read the temperatures in Settings, Diagnostics each minute. A laser over 50 degrees, or a fan that stands still: pull the plug.
3. **Back to the stock** by a restart. Its settings, its light and its picture are as before.
4. **Twenty minutes with a picture**, the same reading as in step 1. Only if fan and temperatures are like those of the stock is there a step 5.
5. **Sleep and wake** with the power key: the light goes off, and comes back about four seconds after the wake. The wall is never white in between. Both fans have to turn again: the tachometer as before the sleep. In standby an arrow key must not wake the projector.
6. **The remote**: arrows, OK, back, home, volume, the settings key, the microphone. Then a restart into the stock, use the remote there, and start Lumen once more. If it does not answer within a minute, hold Settings and Menu
   until the light of the remote blinks: "Remote connected" has to come within fifteen seconds. If not, `adb logcat -s LumenRemote` has the line `advert` that says what the remote sends.
7. **The light level**, one step down and back, then the guard: Settings, Diagnostics has to show six temperatures, two fans that turn and `1023 iris open: 1`, and the slider goes to 10. Then level 6, 8 and 10, ten minutes each, with the diagnostics open
   every two minutes. A laser stays under 54 degrees, and the log of `LumenJmgoGuard` stays empty. Over 58.5 without a warning within half a minute: pull the plug.
8. **The picture rows**, first read against the settings of the stock, then contrast by ten and back.
9. **The projection** (table, ceiling, rear), sound, Bluetooth, casting.

Motors, the iris, the keystone, 3D and the white balance are not part of any test before somebody has written down their limits.
