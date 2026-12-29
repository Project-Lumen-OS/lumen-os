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
| Lumen OS Live | v1.7.116 was started | not started yet | not started yet |
| installation for good | v1.7.116 | closed until it was started once | closed until it was started once |

The boot image has the same ramdisk everywhere. The three kernels have the same exports, and the functions that the start depends on are the same
instructions in them ([lumen_kexec](../../vendors/xgimi/kernel/lumen_kexec/README.md)). The rest of the G0080 is a build of its own: another library of the
vendor interface, which v1.1.67 of the Play 6 has too, and 6 of 33 kernel modules. The partition tables of the G0058 and the G0080 are the
same, sector for sector. The system of the stock is larger on the G0080 (`size_system`), the vendor smaller.

A pair of a code and a stock of a sister is refused in `model.toml`: its settings are missing there, or nobody has sold it so.

## The first start on a code that nobody has started

Lumen OS Live starts the trial by a jump and writes to no partition of the stock but its data and `cache`. Any restart brings the stock back.
A start that hangs mostly ends by itself, because the hardware watchdog restarts the projector within about a minute. If the picture stays black for three minutes, pull out the power adapter, wait 30 seconds, plug it in and press the
power button once, which has ended such a start on a G0080. After a good trial the installation for good can be opened, by one word in `install` of `model.toml`. What to look at:

1. The light, its colours, the fans and the focus. The projector must not switch off within two minutes: the vendor's service then has not taken the watchdog.
2. Wi-Fi and Bluetooth, the remote of the projector, and on v1.8.127 which chip the unit has.
3. Sound of the speaker at a low volume, a film from the network, HDMI.
4. On the G0066: no battery in the menu, white and the colours of the user against the picture of its stock, and whether the light still goes down when somebody steps in front of the lens. On the others: the battery and its charge.
5. Sleep and wake, then a restart back to the stock.

The image calls itself "XGIMI Play 6" on all three, over Bluetooth and in the network, until the user gives it another name.

## Not known

* The size of the stock system of v1.8.127, which an update into super needs.
* Whether the restore stick works on a G0066 and a G0080. The names are those that their stock looks for, and nobody here has tried it.
* A G0066 on v1.8.127: XGIMI has no file of it for this code.
