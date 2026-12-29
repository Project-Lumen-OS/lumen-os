<a name="play6"></a>

# Lumen OS on the XGIMI Play 6

[Русская версия](ru.md). Other projectors: [Installing Lumen OS](../en.md).

This page is for the XGIMI Play 6, model code G0058, and for its sisters, the Play 6e (G0066) and the Play 6 Speed (G0080). Installation through Lumen OS Live is being prepared. Until
it is ready there is no new version of Lumen OS for this projector, and the Lumen OS Live app cannot start it here.

<a name="play6-need"></a><a name="play6-choose"></a><a name="play6-prepare"></a><a name="play6-files"></a><a name="play6-check"></a><a name="play6-install"></a><a name="play6-wifi"></a><a name="play6-verify"></a><a name="play6-google"></a><a name="play6-one-pass"></a><a name="play6-gsf"></a><a name="play6-changes"></a>

<a id="what-you-need"></a><a id="1-prepare-the-projector"></a><a id="2-download-the-files"></a><a id="3-install"></a><a id="4-first-start"></a><a id="check-the-install"></a><a id="google-services"></a>

## The last released version

The last released version is Lumen OS 1.0.10. It is installed with a computer, and its own installer is in the
archive `lumen-os-play6-1.0.10-installer.zip` of
[its release](https://github.com/Project-Lumen-OS/lumen-os/releases/tag/play6-1.0.10). Every step, Google services
too, is in [the guide for this installer](https://github.com/Project-Lumen-OS/lumen-os/blob/2083b1b74efc32ad7409f063da0ddd5cdc0eaafc/docs/install/computer-install/en.md).

It needs XGIMI firmware V1.7.116 or V1.8.127, and the installation erases everything on the projector.

<a name="updates"></a>

## Lumen OS is on your projector already

It keeps working as it does now, with the Google services if you have added them. The Play 6 does not update over
Wi-Fi yet. When the installation through Lumen OS Live is ready, this page will say what to do.

<a name="play6-problems"></a><a name="play6-noboot"></a><a name="problems"></a>

## Something went wrong

The projector does not start, or it switches off after the XGIMI logo:

1. Leave only a FAT32 USB stick in the USB port. No cable, no network adapter, no hub.
2. Pull the power adapter, wait 30 seconds, plug it in again and press the power button once. Do not hold the
   button while you plug it in, that starts the XGIMI restore.
3. The first start after an installation can take up to 15 minutes. If the projector switches off after the XGIMI
   logo, repeat item 2 three to five times.
4. If it still does not start, write to us, or put the XGIMI system back as described below.

If Google refuses the sign-in, the
[guide for 1.0.10](https://github.com/Project-Lumen-OS/lumen-os/blob/2083b1b74efc32ad7409f063da0ddd5cdc0eaafc/docs/install/computer-install/en.md#problems)
says how to register the projector.

Ask in the Telegram channel [@projector_lumenos](https://t.me/projector_lumenos) or in
[GitHub issues](https://github.com/Project-Lumen-OS/lumen-os/issues). Say the Lumen OS version, the XGIMI firmware
and what you did.

<a name="play6-stock"></a><a name="play6-rescue"></a><a name="stock"></a>

## Back to the XGIMI system

The XGIMI recovery USB stick brings the XGIMI system back. It erases everything on the projector.

1. Download the official XGIMI file for your projector. The file of the Play 6 is called
   `XGIMI_DRAGONHEALTHY_XN03C.bin`. The Play 6e and the Play 6 Speed look for another name, the one in the table, and
   everywhere below it stands in place of that of the Play 6.

   | Firmware | For | File | Size in bytes, MD5 |
   |---|---|---|---|
   | V1.8.127 | units with the AIC Wi-Fi chip or serial XHF, and every Play 6 that ran V1.8.x | [V1.8.127](https://product-library.static.xgimi.com/firmware/release/MTK9270/dayao/MTK9270_APHRODIT_1.8.127_20260410-175145/XGIMI_DRAGONHEALTHY_XN03C.bin) | 2,115,834,528, `a14277a6c73676487a7de5ede36dc017` |
   | V1.7.116 | only units with the MediaTek Wi-Fi chip that came with V1.7.116 or lower | [V1.7.116](https://product-library.static.xgimi.com/firmware/release/MTK9270/dayao/MTK9270_APHRODIT_1.7.116_20251125-162039/XGIMI_DRAGONHEALTHY_XN03C.bin) | 2,051,543,712, `55ae66ed7e14a20759ea4b9d5686d591` |
   | V1.7.116 | the Play 6e (G0066) | [V1.7.116, XN03D](https://product-library.static.xgimi.com/firmware/release/MTK9270/dayao/MTK9270_APHRODIT_1.7.116_20251125-162039/XGIMI_DRAGONHEALTHY_XN03D.bin) | 2,051,543,712, `55ae66ed7e14a20759ea4b9d5686d591` |
   | V1.1.10 | the Play 6 Speed (G0080) | [V1.1.10, XN03C01](https://product-library.static.xgimi.com/firmware/release/MTK9270/dayao/MTK9270_APHRODIT_1.1.10_20250516-135436/XGIMI_DRAGONHEALTHY_XN03C01.bin) | 1,881,215,552, `4570bfee124b68f25dc7f2d9161e970e` |

   Nobody here has tried the stick on a Play 6e or a Play 6 Speed yet. The names are those that their own firmware
   looks for, and the files are those of XGIMI's server.

   Never put V1.7.116 on a unit with the AIC chip or on one that ran V1.8.x, Wi-Fi and Bluetooth then stop
   working. If you do not know the chip and cannot see the serial number, ask us first.
2. Format a USB stick with an MBR partition table and one FAT32 partition. A stick of 32 GB or less is the
   easiest. On a Mac: Disk Utility, View, Show All Devices, select the stick itself, Erase, format MS-DOS (FAT),
   scheme Master Boot Record.
3. Put only two files on the stick: `XGIMI_DRAGONHEALTHY_XN03C.bin` with exactly this name and an empty file
   `factory.txt`. On a Mac copy in the Terminal, because Finder adds hidden files:

   ```
   cp -X ~/Downloads/XGIMI_DRAGONHEALTHY_XN03C.bin /Volumes/STICK/
   ```

   ```
   touch /Volumes/STICK/factory.txt
   ```

4. Check the stick:
   - The stick has an MBR partition table, not GPT, one partition and no second one, and its format is FAT32.
   - The `.bin` file on the stick has the size and the MD5 of the table. Mac `md5 FILE`, Linux `md5sum FILE`,
     Windows `certutil -hashfile FILE MD5`.
   - `factory.txt` has 0 bytes. In Windows turn on file name extensions, so that it is not named
     `factory.txt.txt`.
   - Nothing else is on the stick, also no hidden file whose name begins with `._`. On a Mac
     `ls -a /Volumes/STICK` shows them, delete them there. The folders `.Trashes`, `.fseventsd`,
     `.Spotlight-V100` and `System Volume Information`, which a computer makes itself, do no harm.
5. Take everything out of the projector's USB port and put the stick in. Switch the projector off and unplug the
   power cable.
6. Hold the power button on the projector, plug the power cable in and keep holding for about 5 seconds, on the
   Play 6e for at least 7. The screen shows 正在检测加载更新包 (looking for the update), then
   系统更新中，请勿断开电源，预计4分钟 (updating, about 4 minutes).
7. Do not cut the power. If it does go off, do steps 5 and 6 again with the same stick. Then the XGIMI system
   starts as it came from the factory.
8. Take the stick out and delete `factory.txt` from it, so it does not restore again by accident.

Lumen OS is an independent project. XGIMI, Google and LineageOS have nothing to do with it. You install it at
your own risk.
