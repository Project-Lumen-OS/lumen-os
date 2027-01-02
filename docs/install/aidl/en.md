# Lumen OS on the XGIMI Z9X HB, Z6X Pro Flagship and Z6X 5th Gen Highlight

[Русская версия](ru.md). Other projectors: [Installing Lumen OS](../en.md).

This page is for the XGIMI Z9X HB, model codes G0130 and G0148, and the XGIMI Z9X Flagship, model code G0118. You
install Lumen OS from the projector itself, with the Lumen OS Live app. Lumen OS downloads over the projector's own
internet connection, Wi-Fi or Ethernet. You need no computer and no USB cable, and there is no other way to install
it.

Two models have Lumen OS Live only: the XGIMI Z6X Pro Flagship, model code G0147, and the XGIMI Z6X 5th Gen Highlight, model
code G0113. What is different there is at the end of this page, for the [Z6X Pro Flagship](#z6x-pro-flagship) and for the
[Z6X 5th Gen Highlight](#z6x-5th-gen-highlight). Read that part first.

First Lumen OS starts once as Lumen OS Live. Your XGIMI system and your files stay as they are. If you like it,
you install it permanently from inside Lumen OS Live. Installing erases everything on the projector once. Lumen OS
replaces only the system: the XGIMI firmware, calibration, focus, keystone and lamp stay as they are.

<a name="requirements"></a>

## What you need

- The Z9X HB on its XGIMI system, connected to the internet over Wi-Fi or Ethernet.
- XGIMI firmware V6.16.24, V6.17.12 or V6.17.18 on the G0130, V6.17.12 or V6.17.18 on the G0148 and the G0118.
- A USB stick with FAT32 or exFAT. It only carries the Lumen OS Live app to the projector.
- Free space in the projector's memory. Lumen OS Live tells you how much it needs.
- The projector plugged in the whole time.

Never put V6.16.24 on a G0148 or a G0118, or on any projector that came with V6.17.12 or newer. It is made
for other models.

<a name="install"></a>

## Install

1. On a computer or a phone, download the Lumen OS Live file that ends in `.apk1` from the
   [latest Lumen OS Live release](https://github.com/Project-Lumen-OS/lumen-installer/releases/latest).
   Copy it to the USB stick as it is.
2. Plug the stick into the projector. Open the file in the XGIMI file manager and confirm the install.
3. Open Lumen OS Live. At the top it shows your model and its XGIMI firmware. Below it says whether Lumen OS
   works on this projector.
4. Press **Prepare Lumen OS Live**. The app checks the projector, downloads Lumen OS, checks the download and
   prepares Lumen OS Live. This takes about 10 minutes. Most of it is the download. You can press **Pause** and
   continue later.
5. Press **Start Lumen OS Live** and confirm. Then press **Restart now**. Lumen OS starts once as Lumen OS Live.
6. Go through the setup on the screen and try Lumen OS. To go back, just restart the projector.
7. To keep Lumen OS, open **Install Lumen OS permanently**. It is the top line of the language step in the setup, and it is
   on the home screen of Lumen OS Live too.
8. Choose Google services: press OK on that line to switch between **Yes** and **No**. Then press
   **Continue**. The app checks the projector. Nothing changes yet.
9. When it says **All set**, press **Install**. If the app asks **Allow copying the XGIMI files?**, choose
   **Allow and continue**. Then confirm with **Erase and install**.
10. Wait about 10 minutes and do not switch the projector off. When it says **Lumen OS is installed**, press
    **Restart**. The projector clears its memory once, then Lumen OS starts with its setup.

The app asks **Allow copying the XGIMI files?** when the projector's two copies of the XGIMI firmware differ,
for example after an XGIMI update. Lumen OS then copies the firmware in use over the other copy, unchanged,
as XGIMI's own updates do.

<a name="google"></a>

## Google services

Lumen OS comes without Google. To get Google Play, YouTube and your Google account, choose **Yes** at step 8.
Lumen OS then downloads Google services from their official page, about 400 MB. Updates and a factory reset
keep them. You choose them only at the install. To add them later, install Lumen OS again from the
projector: first put back the XGIMI system with the recovery stick.

Chromecast built-in does not work, with or without Google: Google gives it only to the models it has certified.
Use AirPlay from an iPhone, iPad or Mac, or DLNA (send to TV) from a phone app.

<a name="updates"></a>

## Updates

Open Settings > Device Preferences > About > Lumen OS update. By default a new version downloads by itself and
installs only after your OK. Your apps, settings and files stay.

- Before the first update Lumen OS asks **Allow copying the XGIMI files?** Choose **Allow and install**.
- If a new version does not start, the projector goes back to the version it had before.
- While an update installs, until the projector asks you to restart, do not change the picture settings or
  the keystone. A change made during that time is lost.

<a name="problems"></a><a name="rescue"></a><a name="advanced"></a><a name="vbmeta"></a>

## Something went wrong

- Lumen OS Live stops with a message. Do what it says. It always tells you when nothing was changed.
- Your XGIMI firmware is not in the list. Lumen OS Live says which version Lumen OS needs. How you get it:
  [Your projector or firmware is not in the list](../en.md#new-model).
- The download keeps failing. Check that the projector is online and press **Prepare Lumen OS Live** again.
  The download goes on from where it stopped.
- Lumen OS Live does not work right. Restart the projector. It goes back to the XGIMI system. To free the space,
  open the Lumen OS Live app and press **Remove Lumen OS Live**.
- The install stopped with **Installing stopped**. Your XGIMI system has not changed. You can try again.
- The app says **Something went wrong after the switch to Lumen OS**. Do not restart. Take a photo of the
  screen with the help code and ask us.
- After the install the picture stays dark. Wait 20 minutes. If Lumen OS does not start, the projector goes back
  to the XGIMI system by itself. If nothing happens, unplug the projector, plug it in again and switch it on with
  a short press. After a few tries it goes back too.
- Lumen OS shows **One-time step needed for updates**. Only a projector that got Lumen OS from a computer
  long ago shows it. Put back the XGIMI system with the recovery stick, see Back to the XGIMI system below.
  Then install Lumen OS again from the projector.
- Google refuses the sign-in. Usually it just works. If not, write to us (below) and name your Lumen OS version.

Ask in the Telegram channel [@projector_lumenos](https://t.me/projector_lumenos) or in
[GitHub issues](https://github.com/Project-Lumen-OS/lumen-os/issues). Say your model, the XGIMI firmware and
what you did. It helps if you also press **Send info** in Lumen OS Live and tell us the code it shows.

<a name="stock"></a>

## Back to the XGIMI system

In Lumen OS Live, just restart the projector. After an install, the XGIMI recovery USB stick brings the XGIMI
system back. It erases everything on the projector. Lumen OS shows the file name for the stick in
Settings > Device Preferences > About > Back to the XGIMI system.

1. Download the official XGIMI file for the firmware your projector had before Lumen OS. Both files have the
   same name, `XGIMI_GOATELEGANT_XR03D.bin`.

   | Your firmware was | File | Size in bytes |
   |---|---|---|
   | V6.17.12, on all three models | [V6.17.12](https://product-library.static.xgimi.com/firmware/release/MTK9660_AOSP/dapeng/MTK9660_AOSP_GEMINI_6.17.12_20260728-200706/XGIMI_GOATELEGANT_XR03D.bin) | 2,178,814,576 |
   | V6.16.24, the G0130 only | [V6.16.24](https://product-library.static.xgimi.com/firmware/release/MTK9660_AOSP/dapeng/MTK9660_AOSP_GEMINI_6.16.24_20260428-152516/XGIMI_GOATELEGANT_XR03D.bin) | 2,160,464,496 |

   Check that the size matches to the byte. Never use a file for another model.

   **V6.17.18:** we do not know an address of its official file yet. The projector may refuse the older V6.17.12 file,
   so ask XGIMI support for the V6.17.18 file or a newer one before you install permanently, if a way back matters to you.
2. Format a USB stick with an MBR partition table and one FAT32 partition. On a Mac: Disk Utility, View, Show
   All Devices, select the stick itself, Erase, format MS-DOS (FAT), scheme Master Boot Record.
3. Put only two files on the stick: `XGIMI_GOATELEGANT_XR03D.bin` with exactly this name and an empty file
   `factory.txt`. On a Mac copy in the Terminal, because Finder adds hidden files:

   ```
   cp -X ~/Downloads/XGIMI_GOATELEGANT_XR03D.bin /Volumes/STICK/
   ```

   ```
   touch /Volumes/STICK/factory.txt
   ```

4. Put the stick into the projector's USB port. Unplug the power cable.
5. Hold the power button on the projector, plug the power cable in and keep holding for 6 to 7 seconds. If
   nothing happens, try the other USB port.
6. The restore takes a few minutes. Do not cut the power. If the power does go off, leave the stick in and
   switch the projector on again. Then the XGIMI system starts as it came from the factory.
7. Take the stick out and delete `factory.txt` from it, so it does not restore again by accident.

<a name="z6x-pro-flagship"></a>

## Z6X Pro Flagship

XGIMI sells several projectors with the name Z6X Pro and the label XP05A, and inside they are different. Lumen OS Live
is for the Z6X Pro Flagship of 2026 with the model code **G0147** and the XGIMI firmware **V3.2.1**. The Lumen OS Live app
shows both at the top of its screen. It does not offer the start on any other Z6X Pro, such as the G0107, which has
another chip. Do not put the firmware of one onto the other.

- **Lumen OS Live only.** Steps 1 to 6 above are all there is. You cannot install Lumen OS permanently on this model, and
  there are no updates over the air: for a newer version prepare Lumen OS Live again.
- **It is a young beta.** Its first owner runs it since 29 December 2026. Its settings were read from the XGIMI firmware V3.2.1, and
  most of them were checked only on a computer. The projector has less memory than the Z9X HB, so expect the first start to take several
  minutes and the menu to be slower.
- **Keystone, picture rotation and digital zoom** should move the menu and the video. Nobody has tried that on this projector yet, and in
  1.0.10-beta1 only a video that you cast moved. Corners from before, also from the XGIMI system, count from the first start on. If the picture
  is crooked, choose **Restore screen to default**. This changes the same setting in the XGIMI system.
- **At the first start** stay beside the projector. Look whether the fan runs, whether the picture goes dark when somebody
  walks in front of the lens, and whether the remote connects.
- **The way back is a restart.** Nothing of the XGIMI system is replaced. If Lumen OS does not come up, the projector restarts by itself
  after about 15 minutes. You do not have to wait: unplug the power cable, plug it in again and switch the
  projector on. The XGIMI system starts.
- Then tell us how it went, also if all is well. **Send info** in the Lumen OS Live app gives you a code for that.

<a name="z6x-5th-gen-highlight"></a>

## Z6X 5th Gen Highlight

This is the bright version of the Z6X of the 5th generation, with the model code **G0113** and the XGIMI firmware **V1.1.1**. The
Lumen OS Live app shows both at the top of its screen. There are other projectors with the name Z6X, also of the 5th generation,
such as the G0076, and inside they are different: the app does not offer the start there.

- **Lumen OS Live only.** Steps 1 to 6 above are all there is. You cannot install Lumen OS permanently on this model, and
  there are no updates over the air: for a newer version prepare Lumen OS Live again.
- **Nobody has started it on this projector yet.** Its settings were read from the XGIMI firmware V1.1.1 and checked on a computer. The
  projector has less memory than the Z9X HB, so expect the first start to take several minutes and the menu to be slower.
- **There is no row for the brightness.** The XGIMI system has none on this model either.
- **At the first start** stay beside the projector. Look whether the fan runs, whether the picture goes dark when somebody
  walks in front of the lens, and whether the remote connects.
- **The way back is a restart.** Nothing of the XGIMI system is replaced. If Lumen OS does not come up, the projector restarts by itself
  after about 15 minutes. You do not have to wait: unplug the power cable, plug it in again and switch the
  projector on. The XGIMI system starts.
- Then tell us how it went, also if all is well. **Send info** in the Lumen OS Live app gives you a code for that.

Lumen OS is an independent project. XGIMI, Google and LineageOS have nothing to do with it. You install it at
your own risk.
