# Lumen OS: custom firmware for XGIMI projectors

English | [Русский](README.ru.md)

<p align="center">
  <a href="#support-the-project"><img src="docs/repo/support/banner-en.svg" width="100%" alt="Support Lumen OS: every donation goes to a faster build computer"></a>
</p>
<p align="center">
  <a href="https://send.leobank.az/moneybox/W8IoNRjea6"><img src="https://img.shields.io/badge/💳_Any_card-Donate-ff3d8b?style=for-the-badge" alt="Donate by any card"></a>
  <a href="https://pay.cloudtips.ru/p/723aaba1"><img src="https://img.shields.io/badge/🇷🇺_Russian_cards_·_SBP-Donate-0f9d58?style=for-the-badge" alt="Donate with a Russian card or SBP"></a>
  <a href="#support-the-project"><img src="https://img.shields.io/badge/🪙_USDT_·_TON-Crypto-6d4dff?style=for-the-badge" alt="Donate in crypto"></a>
</p>

Lumen OS is free custom firmware for XGIMI projectors: Android TV 14 built on LineageOS 21, with its own home screen,
quick menu and projector settings. It runs on the XGIMI Z9X, Z9X HB, X50 Ultra, Play 6, RS 20, T10, RS30, TITAN, MIRA and
AURA, and as Lumen OS Live on the JMGO N5S Ultra Max and the Dangbei S9 Ultra Max. See the list below. Website and install guide: [lumen-os.net](https://lumen-os.net/en/).

<p align="center">
<img src="docs/images/readme/home-en.webp" width="49%" alt="Lumen Home on an XGIMI projector: Continue watching, clock, weather and app tiles">
<img src="docs/images/readme/quick-menu-en.webp" width="49%" alt="Lumen OS quick menu with auto keystone, picture mode, input, game mode, Bluetooth and brightness">
<img src="docs/images/readme/all-settings-en.webp" width="49%" alt="All settings of the projector, Keystone page with auto keystone, obstacle avoidance and focus">
<img src="docs/images/readme/screen-casting-en.webp" width="49%" alt="Screen casting page with AirPlay for iPhone and Mac, screen mirroring for Android and Windows, and DLNA">
</p>

## Supported projectors

<!-- models:install:begin -->
| Projector | Model code | What you can do | Guide |
|---|---|---|---|
| XGIMI Play 6 | G0058 | Lumen OS Live, Install Lumen OS permanently | [guide](docs/install/play6/en.md) |
| XGIMI Play 6 Speed | G0080 | Lumen OS Live, Install Lumen OS permanently | [guide](docs/install/play6/en.md) |
| XGIMI Play 6e | G0066 | Lumen OS Live, Install Lumen OS permanently | [guide](docs/install/play6/en.md) |
| XGIMI Z9X | G0082 | Lumen OS Live, Install Lumen OS permanently | [guide](docs/install/hidl/en.md) |
| XGIMI Z9X Flagship | G0118 | Lumen OS Live, Install Lumen OS permanently | [guide](docs/install/aidl/en.md) |
| XGIMI Z9X HB | G0130, G0148 | Lumen OS Live, Install Lumen OS permanently | [guide](docs/install/aidl/en.md) |
| XGIMI RS 20 | G0087 | Lumen OS Live, Install Lumen OS permanently, beta | [guide](docs/install/hidl/en.md) |
| XGIMI RS 20 Plus | G0063 | Lumen OS Live, Install Lumen OS permanently, beta | [guide](docs/install/hidl/en.md) |
| XGIMI RS 20 Plus Highlight | G0079 | Lumen OS Live, Install Lumen OS permanently, beta | [guide](docs/install/hidl/en.md) |
| XGIMI RS 20 Plus New | G0086 | Lumen OS Live, Install Lumen OS permanently, beta | [guide](docs/install/hidl/en.md) |
| XGIMI RS 20 Pro | G0088 | Lumen OS Live, Install Lumen OS permanently, beta | [guide](docs/install/hidl/en.md) |
| XGIMI RS 20 Pro Master | G0077 | Lumen OS Live, Install Lumen OS permanently, beta | [guide](docs/install/hidl/en.md) |
| XGIMI RS 20 Pro Max Highlight | G0089 | Lumen OS Live, Install Lumen OS permanently, beta | [guide](docs/install/hidl/en.md) |
| XGIMI RS 20 Ultra | G0067 | Lumen OS Live, Install Lumen OS permanently, beta | [guide](docs/install/hidl/en.md) |
| XGIMI RS 20 Ultra Master | G0078 | Lumen OS Live, Install Lumen OS permanently, beta | [guide](docs/install/hidl/en.md) |
| XGIMI RS30 Pro | G0125 | Lumen OS Live, Install Lumen OS permanently, beta | [guide](docs/install/mt9681-aidl/en.md) |
| XGIMI RS30 Pro Flagship | G0171 | Lumen OS Live, Install Lumen OS permanently, beta | [guide](docs/install/mt9681-aidl/en.md) |
| XGIMI RS30 Pro Highlight | G0168 | Lumen OS Live, Install Lumen OS permanently, beta | [guide](docs/install/mt9681-aidl/en.md) |
| XGIMI RS30 Pro Max | G0124 | Lumen OS Live, Install Lumen OS permanently, beta | [guide](docs/install/mt9681-aidl/en.md) |
| XGIMI RS30 Ultra | G0114 | Lumen OS Live, Install Lumen OS permanently, beta | [guide](docs/install/mt9681-aidl/en.md) |
| XGIMI RS30 Ultra Flagship | G0169 | Lumen OS Live, Install Lumen OS permanently, beta | [guide](docs/install/mt9681-aidl/en.md) |
| XGIMI RS30 Ultra Highlight | G0170 | Lumen OS Live, Install Lumen OS permanently, beta | [guide](docs/install/mt9681-aidl/en.md) |
| XGIMI RS30 Ultra Max | G0115 | Lumen OS Live, Install Lumen OS permanently, beta | [guide](docs/install/mt9681-aidl/en.md) |
| XGIMI RS30 Ultra Max Flagship | G0155 | Lumen OS Live, Install Lumen OS permanently, beta | [guide](docs/install/mt9681-aidl/en.md) |
| XGIMI T10 | G0070 | Lumen OS Live, Install Lumen OS permanently, beta | [guide](docs/install/hidl/en.md) |
| XGIMI TITAN Noir | H0061 | Lumen OS Live, Install Lumen OS permanently, beta | [guide](docs/install/mt9681-aidl/en.md) |
| XGIMI TITAN Noir Max | H0063 | Lumen OS Live, Install Lumen OS permanently, beta | [guide](docs/install/mt9681-aidl/en.md) |
| XGIMI TITAN Noir Pro | H0062 | Lumen OS Live, Install Lumen OS permanently, beta | [guide](docs/install/mt9681-aidl/en.md) |
| XGIMI X50 Ultra | G0111 | Lumen OS Live, Install Lumen OS permanently, beta | [guide](docs/install/mt9681-aidl/en.md) |
| XGIMI X50 Ultra Max | G0100 | Lumen OS Live, Install Lumen OS permanently, beta | [guide](docs/install/mt9681-aidl/en.md) |
| Dangbei S9 Ultra Max | G0153 | Lumen OS Live only, beta | [guide](docs/install/en.md) |
| JMGO N5S Ultra Max | KD11CN | Lumen OS Live only, beta | [guide](docs/install/en.md) |
| XGIMI AURA 3 Max | G0104 | Lumen OS Live only, beta | [guide](docs/install/mt9681-aidl/en.md) |
| XGIMI MIRA 4K | G0109 | Lumen OS Live only, beta | [guide](docs/install/mt9681-aidl/en.md) |
| XGIMI MIRA 4K Pro | G0110 | Lumen OS Live only, beta | [guide](docs/install/mt9681-aidl/en.md) |
| XGIMI Z6X Pro Flagship | G0147 | Lumen OS Live only, beta | [guide](docs/install/aidl/en.md) |
<!-- models:end -->

Lumen OS Live starts Lumen OS from the projector and leaves the XGIMI system as it is. Install Lumen OS permanently
replaces the XGIMI system and erases the data on the projector once.

## How to install

Everything happens on the projector over its own internet connection, no computer needed. Step by step:
[install guide on lumen-os.net](https://lumen-os.net/en/install/).

1. Download the Lumen OS Live file that ends in `.apk1` from the
   [latest release](https://github.com/Project-Lumen-OS/lumen-installer/releases/latest) and copy it to a USB stick.
2. Plug the stick into the projector and open the file in the XGIMI file manager.
3. Connect the projector to the internet, open the app Lumen OS Live and start Lumen OS Live.
4. If you like it, open Install Lumen OS permanently inside Lumen OS Live.

The Play 6 is installed this way from 1.0.11-beta1 on. What is different there is on the [Play 6 page](docs/install/play6/en.md).

## Updates and going back

Lumen OS updates itself. Its updater shows the newest version and installs it when you agree.
In Lumen OS Live a restart brings the XGIMI system back.
After a permanent install, Settings > Device Preferences > About > Back to the XGIMI system names the file you need,
and the page [Restore the XGIMI system](https://lumen-os.net/en/restore/) has the steps for each model.

## For developers

The apps are built from this repository with public files, on any computer with Linux and Docker, or with a JDK 21
and a few programs:

```sh
git clone https://github.com/Project-Lumen-OS/lumen-os.git && cd lumen-os
docker build -t lumen-build tools/container && mkdir -p ~/.cache/lumen
lumen() { docker run --rm --init -u "$(id -u):$(id -g)" -v "$PWD:/work" -v "$HOME/.cache/lumen:/cache" lumen-build ./gradlew "$@"; }
lumen doctor                   # what is still missing, and how to get it (the Android SDK asks for your consent)
lumen fetchInputs              # 20 MB that Git cannot hold
lumen apps                     # every app of all images, in image-plan/build/apps/packages
```

A system image also needs an Android base. We do not give ours out, but its sources, its patches and the way to build one
are here: [the Android base](docs/BASE.md), then [an image on it](image-plan/SELFBUILD.md). Such an image is not signed, so it is
for looking into and not for installing.

- [What the build needs](docs/ENVIRONMENT.md), [apps and images](docs/BUILD.md), [which file to edit](docs/TABLES.md), [when something does not work](docs/TROUBLESHOOTING.md)
- [How it is built up, with a scheme](docs/ARCHITECTURE.md), [where things are](docs/STRUCTURE.md), [how to change something](CONTRIBUTING.md)
- [The tests](docs/TESTING.md), [how fast it runs on a projector](docs/PERFORMANCE.md)
- [Add a projector](docs/ADD_A_MODEL.md), [the Android base](docs/BASE.md), [the workflows](docs/CI.md), [from an image to a release](docs/RELEASE.md)
- [Write a module for Lumen Store](https://github.com/Project-Lumen-OS/lumen-modules), in a repository of its own

## Links

- Website: [lumen-os.net](https://lumen-os.net/en/)
- News and questions: [Discord server](https://discord.gg/9sTYayZhs4) (in English and Russian),
  [Telegram channel](https://t.me/projector_lumenos) and the
  [XGIMI Z9X thread on 4PDA](https://4pda.to/forum/index.php?showtopic=1121837) (in Russian)
- [The app Lumen OS Live](https://github.com/Project-Lumen-OS/lumen-installer)
- [Report a problem](https://github.com/Project-Lumen-OS/lumen-os/issues)
- [What changed in each version](CHANGELOG.md)

## Support the project

<div align="center">

<img src="https://raw.githubusercontent.com/Tarikul-Islam-Anik/Animated-Fluent-Emojis/master/Emojis/Smilies/Smiling%20Face%20with%20Hearts.png" alt="Love" width="80" />

**❤️ If Lumen OS gave your projector a second life, please consider supporting it!**

Lumen OS is free and never sold. It is built in spare time on a slow computer, where one image takes hours.<br>
Every donation goes to **a faster build computer** 🚀, so updates and new projectors come sooner.

<br>

### 💳 Donate by card

[![Any bank card](https://img.shields.io/badge/💳_Any_card-Moneybox-ff69b4?style=for-the-badge)](https://send.leobank.az/moneybox/W8IoNRjea6)
[![Russian cards and SBP](https://img.shields.io/badge/🇷🇺_Russian_cards_·_SBP-CloudTips-0f9d58?style=for-the-badge)](https://pay.cloudtips.ru/p/723aaba1)

<br>

### 🪙 Or send crypto

| Currency | Network | Address | QR |
|:--------:|:-------:|:--------|:--:|
| **USDT** | TRC20 (TRON only) | `TRjBAWuPa7WjdsATNkgwy955imhobH6sQV` | <img src="docs/repo/support/usdt-trc20.png" width="110" alt="USDT TRC20 QR"> |
| **TON**, **USDT** | TON | `UQA2yAApJyyZ_vOYwrM6E0K2hwmn_35Y7m68UbCN6Y_A1L6x` | <img src="docs/repo/support/ton.png" width="110" alt="TON QR"> |

⚠️ Check the network before you send. USDT sent to the TRON address over ERC20 or BEP20 is lost.

**🙏 Thank you!**

</div>

## License

<!-- licence:begin -->
Lumen OS is the work of Kamal Muradov. Its own code is under the [PolyForm Noncommercial License 1.0.0](LICENSE). In plain words:

- You may use it for free at home, for study, as a hobby and in non-profit organisations such as schools and
  charities.
- You may read the source code and learn from it.
- You may share the official builds unchanged, together with the licence and the [NOTICE](NOTICE).
- You may not use it for anything commercial: no selling it, no paid installation, no use in a business, no paid
  add-ons or services built on it.

This licence covers the whole repository, its earlier versions included. Copies obtained under the Apache License
2.0 before 26 November 2026 keep the rights that licence gave.

Parts written by other people keep their own licences (Apache 2.0, GPL 3.0 for the AirPlay receiver, ISC, OFL, CC BY): [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md). The name and the logo: [TRADEMARKS.md](TRADEMARKS.md).

This is a short summary. The licence text in [LICENSE](LICENSE) is what counts.
<!-- licence:end -->

Lumen OS is an independent project, not affiliated with XGIMI, Google, MediaTek or LineageOS. Their names are
trademarks of their owners. The screenshots show the film Sintel by Blender Foundation, CC BY 3.0.
