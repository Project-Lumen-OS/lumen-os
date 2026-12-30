<a name="play6"></a>

# Lumen OS on the XGIMI Play 6

[Русская версия](ru.md). Other projectors: [Installing Lumen OS](../en.md).

This page is for the XGIMI Play 6, model code G0058, and for its sisters, the Play 6e (G0066) and the Play 6 Speed (G0080). You install Lumen OS
from the projector itself, with the Lumen OS Live app. You need no computer and no USB cable.

| Projector | Model code | Lumen OS Live starts on XGIMI firmware | Install permanently |
|---|---|---|---|
| Play 6 | G0058 | V1.7.116 or V1.8.127 | V1.7.116, and V1.8.127 with a Lumen OS newer than 1.0.11-beta1 |
| Play 6e | G0066 | V1.7.116 | V1.7.116, with a Lumen OS newer than 1.0.11-beta1 |
| Play 6 Speed | G0080 | V1.1.10 | V1.1.10, with a Lumen OS newer than 1.0.11-beta1 |

What has been tried so far:

- **Play 6 with V1.7.116:** Lumen OS Live, the permanent install and updates, all on one projector.
- **Play 6 Speed with V1.1.10:** Lumen OS Live runs on the projector of a tester, who has also brought the XGIMI system back. Nobody has made the permanent install there yet.
- **Play 6e with V1.7.116:** one user has started Lumen OS Live. Nobody has made the permanent install there yet.
- **Play 6 with V1.8.127:** nobody has started Lumen OS there yet. First check in Lumen OS Live the remote, Wi-Fi and the sound, and whether the projector stays on for ten minutes.

The permanent install is open on all three. Before you press **Install**, have the [recovery stick](#stock) for exactly your model and firmware ready: if Lumen OS does not start, only the
stick can bring the projector back. Please write how it went.

<a name="play6-need"></a><a name="play6-choose"></a><a name="play6-prepare"></a><a name="play6-files"></a><a name="play6-check"></a><a name="play6-install"></a><a name="play6-wifi"></a><a name="play6-verify"></a><a name="play6-google"></a><a name="play6-one-pass"></a><a name="play6-gsf"></a><a name="play6-changes"></a>

<a id="what-you-need"></a><a id="1-prepare-the-projector"></a><a id="2-download-the-files"></a><a id="3-install"></a><a id="4-first-start"></a><a id="check-the-install"></a><a id="google-services"></a>

## Install

Prepare the [XGIMI recovery stick](#stock) for exactly your model and your firmware version before you install Lumen OS permanently. If Lumen OS does not start after the install,
this stick is the sure way back.

1. On a computer or a phone, download the Lumen OS Live file that ends in `.apk1` from the
   [latest Lumen OS Live release](https://github.com/Project-Lumen-OS/lumen-installer/releases/latest). Copy it to a USB stick as it is.
   On the Play 6 the app has to be newer than 1.0.17. An older one shows the projector and refuses the start.
2. Plug the stick into the projector. Open the file in the XGIMI file manager and confirm the install.
3. Connect the projector to the internet and open Lumen OS Live. At the top it shows your model and its XGIMI firmware.
4. Press **Prepare Lumen OS Live**. The app downloads and checks Lumen OS. You can press **Pause** and continue later.
5. Press **Start Lumen OS Live** and confirm. Then press **Restart now**. Your XGIMI system and your files stay as they are.
   If the picture stays dark for more than three minutes, pull the power adapter, wait 30 seconds, plug it in again and press the power button once.
6. Go through the setup on the screen and try Lumen OS. To go back, just restart the projector.
7. To keep Lumen OS, plug in the power adapter and open **Install Lumen OS permanently**. It is on the home screen of Lumen OS Live. Press
   **Continue**. The app checks the projector, and nothing changes yet.
8. When it says **All set**, press **Install** and confirm with **Erase and install**. This erases everything on the projector once.
9. Do not switch the projector off. When it says **Lumen OS is installed**, press **Restart**. The projector clears its memory, then Lumen OS
   starts with its setup.

If the check says that the XGIMI system has an update or a reset waiting, restart the projector and let the XGIMI system finish it. Otherwise it would remove Lumen OS at the next restart.

**If the first start does not work.** A Lumen OS newer than 1.0.11-beta1 counts its first starts. When three in a row do not get to the end, the fourth one should bring the XGIMI system back by itself, with empty
memory. This was tested on a computer and not on a projector yet. It cannot help if Lumen OS breaks in the very first moment. Then use the stick.

**What you must never do.** Do not open the recovery menu of XGIMI and do not wipe data or cache there while Lumen OS is installed: Lumen OS lies in that place, and afterwards only the stick helps. To erase everything, use the
factory reset in the settings of Lumen OS. This reset was tested on a computer and not on a projector yet, so have the stick ready for it too.

### Google services

Lumen OS comes without Google. A Lumen OS newer than 1.0.11-beta1 can add the Play Store and your Google account after the install, if you want them:

1. Open Settings > Device Preferences > About > **Google services** and press **Add**.
2. Lumen OS downloads about 220 MB from the official page of the MindTheGapps project. Leave the page open until then. If you go back, the download stops, and the next time it goes on from there. Then Lumen OS checks
   every file and unpacks it.
3. Press **Restart**. After the restart open the Play Store and sign in.

To remove them, open the same page, press **Remove** and restart. The Google apps go with their data. Everything else stays.

- On one Play 6 the sign-in and the install of an app from the Play Store worked. Nobody has tried it on other projectors yet. Google keeps about 100 MB of memory for itself, and the projector has little of it, so it may get slower.
- An update of Lumen OS keeps the Google services. A factory reset removes them, and you can add them again.
- If the projector does not start properly with them, it should turn them off by itself. The page then says why, and you can add them again or remove them there.
- In Lumen OS Live they cannot be added.

<a name="updates"></a>

## Lumen OS is on your projector already

**Lumen OS 1.0.10 or older.** It keeps working as it does now, with the Google services if you have added them. It cannot update itself. The new version
has to be installed by hand once: put the XGIMI system [back with the stick](#stock), then install Lumen OS as described above. Both erase everything on
the projector, and the Google services are gone then. If you need them, stay on 1.0.10.

**Lumen OS 1.0.11-beta1 or newer.** Updates come over the internet: Settings > Device Preferences > About > Lumen OS update. Your apps, settings and
files stay.

- The new version is written while you use the projector and starts at the next restart. Keep the power adapter connected.
- The first update takes the place of the XGIMI system. From then on the projector keeps two versions of Lumen OS, and only the
  [XGIMI recovery stick](#stock) brings the XGIMI system back.
- After the restart leave the projector switched on for about three minutes. Only then does it count the new version as good. If you switch it off earlier
  three times in a row, it goes back to the version before and says that the update could not start.
- If a new version does not start, the projector should go back to the one before after a few tries. It can switch itself off meanwhile, then switch it on
  again. A version that fails in the very first moment of the start cannot be taken back. Then the stick helps.
- This is new. On one Play 6 updates went in both directions, one of them over the internet, and a version that was broken on purpose was taken back by itself in under two minutes. Nobody has tried it on another
  projector yet, so keep the stick at hand.

<a name="play6-1.0.10"></a>

## The version before, 1.0.10

Lumen OS 1.0.10 is installed with a computer, and its own installer is in the archive `lumen-os-play6-1.0.10-installer.zip` of
[its release](https://github.com/Project-Lumen-OS/lumen-os/releases/tag/play6-1.0.10). Every step, Google services too, is in
[the guide for this installer](https://github.com/Project-Lumen-OS/lumen-os/blob/2083b1b74efc32ad7409f063da0ddd5cdc0eaafc/docs/install/computer-install/en.md).
It needs XGIMI firmware V1.7.116 or V1.8.127, and the installation erases everything on the projector.

<a name="play6-problems"></a><a name="play6-noboot"></a><a name="problems"></a>

## Something went wrong

The projector does not start, or it switches off after the XGIMI logo:

1. Leave only a FAT32 USB stick in the USB port. No cable, no network adapter, no hub.
2. Pull the power adapter, wait 30 seconds, plug it in again and press the power button once. Do not hold the
   button while you plug it in, that starts the XGIMI restore.
3. The first start after an installation can take up to 15 minutes. If the projector switches off after the XGIMI
   logo, repeat item 2 three to five times.
4. If it still does not start, write to us, or put the XGIMI system back as described below.

If Google refuses the sign-in on Lumen OS 1.0.10, the
[guide for 1.0.10](https://github.com/Project-Lumen-OS/lumen-os/blob/2083b1b74efc32ad7409f063da0ddd5cdc0eaafc/docs/install/computer-install/en.md#problems)
says how to register the projector.

Ask in the Telegram channel [@projector_lumenos](https://t.me/projector_lumenos) or in
[GitHub issues](https://github.com/Project-Lumen-OS/lumen-os/issues). Say the Lumen OS version, the XGIMI firmware
and what you did.

<a name="play6-stock"></a><a name="play6-rescue"></a><a name="stock"></a>

## Back to the XGIMI system

In Lumen OS Live, just restart the projector. After an install, the XGIMI recovery USB stick brings the XGIMI system back. It erases everything on the projector.

1. Download the official XGIMI file for your projector. The file of the Play 6 is called
   `XGIMI_DRAGONHEALTHY_XN03C.bin`. The Play 6e and the Play 6 Speed look for another name, the one in the table, and
   everywhere below it stands in place of that of the Play 6.

   | Firmware | For | File | Size in bytes, MD5 |
   |---|---|---|---|
   | V1.8.127 | units with the AIC Wi-Fi chip or serial XHF, and every Play 6 that ran V1.8.x | [V1.8.127](https://product-library.static.xgimi.com/firmware/release/MTK9270/dayao/MTK9270_APHRODIT_1.8.127_20260410-175145/XGIMI_DRAGONHEALTHY_XN03C.bin) | 2,115,834,528, `a14277a6c73676487a7de5ede36dc017` |
   | V1.7.116 | only units with the MediaTek Wi-Fi chip that came with V1.7.116 or lower | [V1.7.116](https://product-library.static.xgimi.com/firmware/release/MTK9270/dayao/MTK9270_APHRODIT_1.7.116_20251125-162039/XGIMI_DRAGONHEALTHY_XN03C.bin) | 2,051,543,712, `55ae66ed7e14a20759ea4b9d5686d591` |
   | V1.7.116 | the Play 6e (G0066) | [V1.7.116, XN03D](https://product-library.static.xgimi.com/firmware/release/MTK9270/dayao/MTK9270_APHRODIT_1.7.116_20251125-162039/XGIMI_DRAGONHEALTHY_XN03D.bin) | 2,051,543,712, `55ae66ed7e14a20759ea4b9d5686d591` |
   | V1.1.10 | the Play 6 Speed (G0080) | [V1.1.10, XN03C01](https://product-library.static.xgimi.com/firmware/release/MTK9270/dayao/MTK9270_APHRODIT_1.1.10_20250516-135436/XGIMI_DRAGONHEALTHY_XN03C01.bin) | 1,881,215,552, `4570bfee124b68f25dc7f2d9161e970e` |

   Nobody here has tried the stick on a Play 6e or with V1.8.127 yet. The names are those that the projectors’ own firmware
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
