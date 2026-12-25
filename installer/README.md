# Lumen OS installer

Installs Lumen OS from a computer on an XGIMI Play 6 (G0058, XGIMI firmware V1.7.116 or V1.8.127), the only
projector that needs a computer. Follow its install guide, it has every step in order:
[English](https://github.com/Project-Lumen-OS/lumen-os/blob/main/docs/install/computer-install/en.md),
[Русский](https://github.com/Project-Lumen-OS/lumen-os/blob/main/docs/install/computer-install/ru.md).

Every other projector, the XGIMI Z9X included, installs only from the projector itself: Lumen OS Live downloads
Lumen OS over the network. See the install guide:
[English](https://github.com/Project-Lumen-OS/lumen-os/blob/main/docs/install/en.md),
[Русский](https://github.com/Project-Lumen-OS/lumen-os/blob/main/docs/install/ru.md).

## Files

| File | What it is |
|---|---|
| `lumen-install.sh` | the installer for macOS and Linux (bash 3.2 or newer) |
| `lumen-install.cmd`, `lumen-install.ps1` | the installer for Windows 10/11; beta, not tested on Windows yet |
| `release.conf` | the version of the image that this folder came with |
| `lib/projector.conf` | what the Play 6 is: model code, board, firmware versions, image name, certificate, the official files of the way back. `./gradlew :image-plan:modelTables` makes it of `devices/g0058/model.toml` (data only, what the installer may write stays in the scripts) |
| `lib/messages.tsv` | every text both scripts show, one row per text, one column per language (English, Russian and the other languages of Lumen OS; an empty cell shows the English text) |
| `lib/play6/gapps_allow.txt` | the one MindTheGapps zip (32-bit Android 14 TV) the `gapps` step accepts, its official URL, and the files it installs from it (hashes only) |
| `lib/play6/gapps_fill.sh`, `lib/play6/lumen-gapps.xml` | runs on the projector during `gapps` and formats and fills the `lumen_gapps` partition; the Lumen settings it adds for the Google apps |
| `certs/play6/ota.x509.pem` | the certificate that checks `SHA256SUMS.sig` |

Put `lumen-os-play6-<version>-nogms-system.img`, `SHA256SUMS` and `SHA256SUMS.sig` from the same release next to
`lumen-install.sh`. The installer refuses an image of another projector or another version.

## adb and fastboot

The installer never uses an adb or fastboot installed on the computer. On the first run it downloads Google's
Android SDK Platform-Tools 35.0.2 from dl.google.com (`platform-tools_r35.0.2-<darwin|linux|win>.zip`), checks
the sha256 written in the scripts, unpacks it into `tools/platform-tools` next to itself and checks those files
again on every later run. The zip is not part of the download because Google's license does not allow passing it
on. Its adb server runs on port 5038 (adb's usual one is 5037), so adb servers of other programs (Android Studio,
phone managers, scrcpy) cannot get in the way; only that server is stopped at the end. Every adb and fastboot
call has a time limit; a call that hangs stops the installer with a message. Offline: put the zip into `tools/`,
or pass `--platform-tools DIR` (`-PlatformTools DIR`), a folder with adb and fastboot 35 or newer. Linux on ARM: Google's
zip is x86-64 only, use `--platform-tools`. On Windows the installer also warns when it runs from a USB stick or network
drive, and when the projector does not show up in fastboot mode it looks for a USB device without a driver and explains the
Google USB Driver.

## Commands

`bash lumen-install.sh --ip ADDRESS [options] [command]`. On Windows: `lumen-install.cmd [command] -Ip ADDRESS [options]`.
The projector has no USB debugging: `--ip` is its Wi-Fi address, saved after the first run.

| Command | What it does | Writes to the projector |
|---|---|---|
| none | runs `check`, `backup` (asked) and `flash` in order and resumes where it stopped | yes |
| none, with `--gapps-zip FILE` | Lumen OS and Google services in one run: checks the zip, writes the system, creates `lumen_gapps` and leaves the erase request in the same fastboot session; after the light first start on clean data the user turns debugging on again, the installer adds the Google apps as root, then Android's factory reset of the clean system; resumes where it stopped | yes, erases data |
| `check` | connects over Wi-Fi, checks the computer, projector, firmware, and the image's release version (from its name, against `release.conf`), signature and checksum; the pre-checks: Wi-Fi and Bluetooth chip, serial batch, battery and power adapter (refuses below 50 % or on battery), what is in the USB port; all logged in `~/.lumen-installer/play6/install.log` | no |
| `backup` | copies your apps (APK files), photos, videos, downloads and settings lists over Wi-Fi to `~/Lumen-backup/play6-<date>` | no |
| `flash` | asks for the A-to-A cable, writes the system and the erase request for XGIMI's recovery in one fastboot session; the recovery erases all data before the first start of Lumen OS (if the request is refused or not carried out: the first start on the old data, then Android's factory reset) | yes, erases data |
| `flash --keep-data` | repair: writes the system again and keeps the data | yes |
| `verify` | later, after joining Wi-Fi and turning debugging on again: checks the clean install | only if you agree to a wipe |
| `stick DIR` | checks a stock-restore USB stick: MBR, one FAT32 partition, the firmware file, an empty `factory.txt` | no (nothing on the computer either) |
| `gapps --zip FILE` | adds Google services from your own MindTheGapps download: creates `lumen_gapps` in fastboot mode (A-to-A cable), fills it over Wi-Fi, then Android's factory reset (`--keep-data`: no reset) | yes, erases data |
| `gapps --remove` | removes the Google services you added (fastboot mode, A-to-A cable), with the same factory reset | yes, erases data |
| `gapps` | shows the state of the Google services you added | no |
| `gsf` | shows the GSF ID to register at google.com/android/uncertified, when Google services are installed | no |
| `status`, `reset` | shows or forgets the installer's saved progress | no |

Options:

| macOS, Linux | Windows | Meaning |
|---|---|---|
| `--ip ADDRESS[:PORT]` | `-Ip ADDRESS[:PORT]` | the projector's Wi-Fi address (port 5555 if not given) |
| `--image FILE` | `-Image FILE` | the system image to use; needed when the folder holds more than one |
| `--serial SERIAL` | `-Serial SERIAL` | the serial that the projector at this address must have |
| `--lang LANG` | `-Lang LANG` | language of the messages: `en`, `ru`, `ar`, `be`, `de`, `es`, `fr`, `it`, `ja`, `kk`, `ko`, `pl`, `pt`, `tr`, `uk`, `zh-CN`, `zh-TW` (default: the computer's language, else English) |
| `--keep-data` | `-KeepData` | no data wipe (`flash`, `gapps`) |
| `--zip FILE`, `--remove` | `-Zip FILE`, `-Remove` | for `gapps` |
| `--gapps-zip FILE` | `-GappsZip FILE` | install Lumen OS and Google services in one run; not with a command name or `--keep-data` |
| `--platform-tools DIR` | `-PlatformTools DIR` | adb and fastboot from DIR instead of the installer's own download (offline computers) |
| `--unsigned-image` | `-UnsignedImage` | your own build without a signed `SHA256SUMS`, never for a downloaded image |
| `stick DIR` | `stick -Path E:\` | the stick to check |

## What it writes

It writes `system` and the first 2 KiB of `misc`, and with `gapps` it creates, resizes or deletes `lumen_gapps`. Nothing else: no
format, erase or `-w`. Every partition write goes through an allow-list in the script. (`fastboot flash system` itself fits the
logical `system` partition in `super` to the image, as every fastboot write of a logical partition does.) The 2 KiB are the erase request for XGIMI's
recovery (`boot-recovery`, `--wipe_data`), byte for byte what Android's factory reset writes there; the installer
checks them against a pinned sha256 before the write and never writes them with `--keep-data`. XGIMI's recovery
then erases userdata and cache before the first start of Lumen OS, as Settings > Reset does, and clears the
request. If fastboot mode refuses it or the recovery does not carry it out, the data is erased the earlier way:
Android's own factory reset, asked for as root over adb on the first start of Lumen OS. Vendor, boot, recovery,
MBOOT, the env partition (MPOOL), calibration and factory data are never written.

## For developers

| Test (a row of `tools/suites.tsv`) | What it asks |
|---|---|
| `release-installer-play6` | whole installs on a fake Play 6 over Wi-Fi and in fastboot mode, every refusal, the installer's own Platform-Tools |
| `release-installer-play6-gapps` | `gapps`, `gsf` and `--gapps-zip`, with the script of the image that mounts the partition |
| `release-installer-ps1-play6` | the PowerShell script gives the same erase request, checks and firmware of the way back as the shell script (needs `pwsh`) |
| `installer-messages` | `lib/messages.tsv` against both scripts: ids, values, languages |
| `release-pack-installer` | the zip of a release belongs to its image |

Texts: the scripts call `m ID value...` (sh) and `M ID value...` (ps1); `lib/messages.tsv` holds the text of each id
in every language, with `{1}`, `{2}`, ... for the values. `tools/devices/installer_msgs_lang.py export|import LANG` takes one
language out for translation and back in.
