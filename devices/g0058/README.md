# XGIMI Play 6 (G0058)

One image serves the Play 6 and its two sisters, the G0066 and the G0080. XGIMI builds one vendor partition for all of them, with a
folder of settings for each code, and the vendor's own service reads the folder of the projector. What was compared, and in which file, is in `stock/`, one table for each version.

| | G0058 Play 6 | G0066 Play 6e | G0080, sold as Play 6 with the word for speed |
|---|---|---|---|
| stock | v1.7.116, and v1.8.127 on the newer batch | v1.7.116, the same official file as the G0058 | v1.1.10, a line of its own |
| vendor interface | `play6-v1.7.116` | `play6-v1.7.116` | `play6-v1.1.67` |
| battery | yes | no: no page, no tile and no power saving in the menu | yes |
| amplifier tables, focus self test | its own | those of the G0058 | its own, read by the vendor |
| defaults of `custom_cur`, red, green and blue | 176, 231, 235 | 255, 255, 255 | those of the G0058 |
| Wi-Fi and Bluetooth | MediaTek. The newer batch has a module of AIC (USB 368b:8d90), which only v1.8.127 drives | MediaTek modules in its stock | MT7663 on the unit that was read |
| menu of the stock | `dayao` | the same file | `dayaospeed`: no other row that Lumen has |
| button held for the restore stick | 4 seconds | 6 seconds | 4 seconds |
| name on the restore stick | `XGIMI_DRAGONHEALTHY_XN03C.bin` | `XGIMI_DRAGONHEALTHY_XN03D.bin` | `XGIMI_DRAGONHEALTHY_XN03C01.bin` |
| Lumen OS Live | v1.7.116 was started, v1.8.127 not yet | not started yet | v1.1.10 was started by a tester on 30 December 2026 |
| installation for good | v1.7.116, installed and updated on one unit. v1.8.127 is closed | closed | closed until its restore stick was tried once |

The boot image has the same ramdisk everywhere. The three kernels have the same exports, and the functions that the start depends on are the same
instructions in them ([lumen_kexec](../../vendors/xgimi/kernel/lumen_kexec/README.md)). The rest of the G0080 is a build of its own: another library of the
vendor interface, which v1.1.67 of the Play 6 has too, and 6 of 33 kernel modules. The partition tables of the G0058 and the G0080 are the
same, sector for sector. The system of the stock is larger on the G0080 (`size_system`), the vendor smaller.

A pair of a code and a stock of a sister is refused in `model.toml`: its settings are missing there, or nobody has sold it so.

## What a pair needs before the installation for good

The installation writes a file on `cache`, the first bytes of the data, one sector of misc and the two tables of super, and the check asks for every size and place before the first write. What it cannot ask is whether the
projector then starts by itself, without the stock before it, and whether the restore stick brings it back if it does not. So a pair is opened by one word, `live` in place of `dry`, in `install` of `model.toml`, and only after this:

| pair | what is known | the trial that opens it |
|---|---|---|
| G0080 on v1.1.10 | its tables of super, partitions, ramdisk and fstab were read from a unit, and its table with the system on `cache` was started in a virtual machine with the first stage of the maker. The functions of the boot loader below are the same code as in v1.7.116, whose stick has brought a G0058 back (`boot_loader` in `stock/v1.1.10.tsv`). Lumen OS Live ran on a unit | first the stick: its owner puts his own v1.1.10 back with it once. Then he installs a trial build in which the pair is open, and starts it from cold three times |
| G0066 on v1.7.116 | the same official file as the G0058. No unit was read. The controller behind its buttons has an older program, and if that does not take the vendor's service, the projector switches off after a minute or two | Lumen OS Live for ten minutes with the five points below, then **Install Lumen OS permanently** up to the check and no further, and the problem report of it. Then the stick once |
| G0058 on v1.8.127 | ramdisk, fstab, vendor interface, partitions and the services that Lumen OS works with are those of v1.7.116 | the boot loader 01.01.260410 compared with 01.01.251125 as a whole, and none of the differences in the functions below. Then Lumen OS Live on a unit with the AIC chip: the remote, Wi-Fi, sound and a restart back. Then the stick once |

Whoever installs has the restore stick for exactly his code and his version ready before he presses Install.

**The functions of the boot loader that a way back hangs on.** File offsets in the MBOOT of v1.1.10. Those behind 0xb2a64 lie 0x14 further back in v1.7.116. A comparison that ends at some offset misses most of them:

| what it does | where |
|---|---|
| reads the order in misc (`get_boot_mode_from_mtd0`) | 0x23718 |
| goes through the restore stick (`do_custar`) | 0xaa518 and on |
| starts, or goes to standby (`If_Boot_To_PM`) | 0xae16c |
| takes the name of the file on the stick out of `system.ini` (`UpdateBinName`) | 0xcbe34 |
| refuses a file that is older than the projector (`check_time_difference`), unless `/factory.txt` lies on the stick (`bin_time_check_func2`) | 0xccd14, 0xcce54 |

The two images differ in 14 places of the code: the dates and version texts, the largest value of a wake-up mode (0xb2a64, 0xb52f8) and the size of a table of the environment (0xcd02c to 0xcdb38). None of them is in these functions.

**Three first starts that do not complete bring the stock back.** The installation leaves a note in misc, and the installed system counts its starts there from its first moment on (`lumen_ota.sh early`). The fourth one puts the
table of the stock back and empties the data, which are none for it. That works when init runs. A system that dies before that has never counted, and then the stick is the way back. Read and tested on a computer, not tried on a unit.

**A cut between the two copies of the table** leaves the first one of the stock and the second one of Lumen OS. The stock starts from the first one. The next installation takes that and writes the second copy anew.

**Two things that the check asks since 30 December 2026.** The stock loads its update by itself and writes the order for it into misc (`update_package`). The boot loader follows it at the next restart, whatever word stands
before it, and the update would be written over Lumen OS. So the check refuses until it is done. And the updater of the stock writes the first table of super alone (AOSP Android 11, `UpdatePartitionTable(super, metadata, 0)`), so a projector that
got its stock over the air should have the older table in the second place. The installation puts the running one there first.

## Google services

The image has none, and the user can add them to the installed system in Settings > About (`ro.lumen.gapps.place=data`, [the reader](../../release/ota/image/README.md), "In a file"). They are an ext4 in one file on the data and not
a partition: the kernel of the stock has no erofs (`CONFIG_EROFS_FS` is not set), `cache` cannot be mounted while Lumen OS runs from it, and a partition in super would mean to write the one table that starts. Nor are they a
folder: Android switches case folding on for its data, and the kernels of v1.7.116 and v1.1.10 take no folder of such a file system for an overlay (`ovl_dentry_weird` asks for the flags 0x60003, and `ext4_lookup` sets two of them on
every name there). The list is the smaller one, because little memory is left for apps here.

Seen in a virtual machine with a kernel 5.15 of Google and the programs of the check image: the refusal of the folder, the file made with `mke2fs`, read and laid over the system, and let go at a shutdown.

Tried on a G0058 with v1.7.116 on 30 December 2026: 212 MB loaded and written in less than a minute, super and misc the same bytes before and after, the add-on laid over the system in 540 ms of the 4000 that it may take, a start in 38 s, a sign-in to Google Play and an app
installed from it. At rest Google services keep about 105 MB of the memory for ever (`gms.persistent` and the service of the remote), the other processes go when the memory is needed. In the minutes after the first sign-in Google Play renews itself and the apps of the image, and the projector was
hardly to be used: what was done about it is in [PERFORMANCE.md](../../docs/PERFORMANCE.md#what-was-found-on-the-play-6). Not tried yet: a removal, a damaged file, an update with Google services on.

## The first start on a code that nobody has started

Lumen OS Live starts the trial by a jump and writes to no partition of the stock but its data and `cache`. Any restart brings the stock back.
A start that hangs mostly ends by itself, because the hardware watchdog restarts the projector within about a minute. If the picture stays black for three minutes, pull out the power adapter, wait 30 seconds, plug it in and press the
power button once, which has ended such a start on a G0080. After a good trial the installation for good can be opened (above). What to look at:

1. The light, its colours, the fans and the focus. The projector must not switch off within two minutes: the vendor's service then has not taken the watchdog.
2. Wi-Fi and Bluetooth, the remote of the projector, and on v1.8.127 which chip the unit has.
3. Sound of the speaker at a low volume, a film from the network, HDMI.
4. On the G0066: no battery in the menu, white and the colours of the user against the picture of its stock, and whether the light still goes down when somebody steps in front of the lens. On the others: the battery and its charge.
5. Sleep and wake, then a restart back to the stock.

The image calls itself "XGIMI Play 6" on all three, over Bluetooth and in the network, until the user gives it another name.

## A restart

The boot loader switches the projector off after a restart that it does not know as a wanted one. Read in the kernel and in MBOOT of v1.7.116:

- At a restart the kernel writes `boot-` and the reason to the begin of misc (`recovery_sys_notify_reboot`). Without a reason, or with one that begins with `shell`, it writes `boot-poweron`.
- MBOOT compares the whole word with its own list: `boot-poweron`, `boot-recovery`, `boot-bootloader`, `boot-panic` and a few more. `boot-poweron`, a panic and
  `boot-userrequested,recovery` set `force_onetime_direct`. Without that, and with `factory_poweron_mode=secondary` as in the environment of the unit that was read, it goes to standby (`If_Boot_To_PM`).

So `reboot,lumen-ota-rollback` puts the version before back and then leaves the projector dark until somebody presses the button. `ro.lumen.restart_word=shell` in
`image/product_prop.txt` puts the word in front of every reason of Lumen OS. Restarts without a reason came up again on a G0058. That one with the word does too was read and not tried yet.
A restart without the kernel's word (the watchdog, `sysrq b`) can end in standby as well. An init that ends itself because servicemanager or another critical service dies again and again
asks for `bootloader`, and MBOOT then waits in fastboot.

## Not known

* Whether the factory reset of an installed Lumen OS works (`image/lumen_reset.rc`). Nobody has run it on a projector. One action at the shutdown takes the order for the recovery out of misc. If it did not run, or too late, the recovery
  of the stock would empty `cache`, where the installed system lies, and then only the stick is left. It is tried on the G0058 of the owner before another pair is opened.
* Whether an installed Lumen OS starts on a G0080 from cold. Everything that was compared says yes.
* Whether the restore stick works on a G0066 and a G0080. The names are those that their stock looks for, and nobody here has tried it. The one with v1.8.127 has not been tried either.
* How a unit with the AIC chip runs under Lumen OS: Wi-Fi behind the jump and from cold, Bluetooth and with it the remote.
* How many projectors have an older second table.
* A G0066 on v1.8.127: XGIMI has no file of it for this code.

## What a picture mode changes

Somebody who tries Movie, TV, Sport, AI or an untouched Custom on the home screen can expect next to no difference, although every choice arrives: the vendor's table has nearly the same values for them.
Office and Performance are different. They change the lamp itself, so another tint or brightness is to be expected on the home screen too.

- **The call.** For a choice the settings app of v1.7.116 sends one call to the picture, `setPictureMode` with the number in `hal/picture_modes.tsv`, and Lumen OS sends the same. The colours, the
  lamp and the motion compensation follow in the vendor. For AI both send the scene 16 after it ([lumen-aipq](../../vendors/xgimi/modules/lumen-aipq/README.md)).
- **The values.** They stand in the picture table on the partition `xgimiconfig` (`G0058/pq/xgimipq.db`), and v1.1.10 and v1.7.116 have the same rows:

  | mode | brightness, contrast, saturation, sharpness | noise reduction | motion | local contrast | colour table | lamp |
  |---|---|---|---|---|---|---|
  | Movie 1, the AI scene 16, Custom 3 as it is delivered | 50, 50, 50, 50 | 2 | 2 | 2 | 6 | the usual currents |
  | TV 7 | 50, 50, 50, 50 | 2 | 2 | 2 | 2 | the usual currents |
  | Sport 9 | 50, 50, 50, 50 | 0 | 1 | 1 | 2 | the usual currents |
  | Office 25 | 50, 50, 40, 30 | 0 | 0 | 0 | 2 | all three colours a little higher: 241, 239, 240 for red, green and blue where the usual ones are 216, 224, 219 |
  | Performance 5 | 50, 50, 50, 50 | 2 | 2 | 2 | 6 | more green, much less blue: 226, 244, 124 |

  So Movie, the AI scene and a Custom that nobody has changed are one picture, TV differs from them only in the colour table, and only Office and Performance change the light itself. It is no
  speciality of this model: in the same table of the Z9X (G0082) and of the X50 Ultra (`G0111/pq/xgimipq.db` of v1.2.54) Movie, TV, Sport, AI, Custom, Office and Performance have the same four fifties.
- **The place.** In the libraries of the vendor all of it but the lamp goes to the display that shows a video (`MI_DISP_SetPictureParam`), and apps and menus are drawn on a layer of their own (`MI_OSD`).
  The logs of Lumen OS on this model fit that: on the home screen the vendor writes `didn't connect to any video!` with every choice, and over HDMI the size of the input instead.

The currents of the lamp are from a log of Lumen OS on the home screen. That the other values do nothing there, and that they act on a film in an app, is read from the libraries and was not tried. How much of
it an eye sees nobody has compared yet. `PQCfg` in the log has the values of the table after every choice.

`MI_DISP_SetPictureParam … pParams is NULL` comes with every choice in the logs of Lumen OS, on the home screen and over HDMI. Whether a value is lost with it is not known. The logs of the stock that were
read have no choice of a mode, so they say nothing about it.
