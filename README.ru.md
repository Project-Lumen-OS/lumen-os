# Lumen OS: кастомная прошивка для проекторов XGIMI

[English](README.md) | Русский

<p align="center">
  <a href="#поддержать-проект"><img src="docs/repo/support/banner-ru.svg" width="100%" alt="Поддержать Lumen OS: все донаты идут на быстрый компьютер для сборки"></a>
</p>
<p align="center">
  <a href="https://send.leobank.az/moneybox/W8IoNRjea6"><img src="https://img.shields.io/badge/💳_Любая_карта-Поддержать-ff3d8b?style=for-the-badge" alt="Поддержать любой картой"></a>
  <a href="https://pay.cloudtips.ru/p/723aaba1"><img src="https://img.shields.io/badge/🇷🇺_Карты_РФ_·_СБП-Поддержать-0f9d58?style=for-the-badge" alt="Поддержать картой РФ или через СБП"></a>
  <a href="#поддержать-проект"><img src="https://img.shields.io/badge/🪙_USDT_·_TON-Крипта-6d4dff?style=for-the-badge" alt="Поддержать криптой"></a>
</p>

Lumen OS это бесплатная кастомная прошивка для проекторов XGIMI: Android TV 14 на основе LineageOS 21, на русском языке,
со своим главным экраном, быстрым меню и настройками проектора. Работает на XGIMI Z9X, Z9X HB, X50 Ultra, Play 6, RS 20,
T10, RS30, TITAN, MIRA и AURA, а как Lumen OS Live ещё на JMGO N5S Ultra Max и Dangbei S9 Ultra Max. Список ниже. Сайт и инструкция по установке: [lumen-os.net](https://lumen-os.net/).

<p align="center">
<img src="docs/images/readme/home-ru.webp" width="49%" alt="Lumen Home на проекторе XGIMI: продолжить просмотр, часы, погода и плитки приложений">
<img src="docs/images/readme/quick-menu-ru.webp" width="49%" alt="Быстрое меню Lumen OS: автокоррекция трапеции, режим изображения, источник, игровой режим, Bluetooth и яркость">
<img src="docs/images/readme/all-settings-ru.webp" width="49%" alt="Все настройки проектора, страница Трапеция с автотрапецией, обходом препятствий и фокусом">
<img src="docs/images/readme/screen-casting-ru.webp" width="49%" alt="Трансляция экрана: AirPlay для iPhone и Mac, повтор экрана для Android и Windows, DLNA">
</p>

## Поддерживаемые проекторы

<!-- models:install:begin -->
| Проектор | Код модели | Что можно | Инструкция |
|---|---|---|---|
| XGIMI Play 6 | G0058 | Lumen OS Live, Установить Lumen OS насовсем | [инструкция](docs/install/play6/ru.md) |
| XGIMI Play 6 Speed | G0080 | Lumen OS Live, Установить Lumen OS насовсем | [инструкция](docs/install/play6/ru.md) |
| XGIMI Play 6e | G0066 | Lumen OS Live, Установить Lumen OS насовсем | [инструкция](docs/install/play6/ru.md) |
| XGIMI Z9X | G0082 | Lumen OS Live, Установить Lumen OS насовсем | [инструкция](docs/install/hidl/ru.md) |
| XGIMI Z9X Flagship | G0118 | Lumen OS Live, Установить Lumen OS насовсем | [инструкция](docs/install/aidl/ru.md) |
| XGIMI Z9X HB | G0130, G0148 | Lumen OS Live, Установить Lumen OS насовсем | [инструкция](docs/install/aidl/ru.md) |
| XGIMI RS 20 | G0087 | Lumen OS Live, Установить Lumen OS насовсем, бета | [инструкция](docs/install/hidl/ru.md) |
| XGIMI RS 20 Plus | G0063 | Lumen OS Live, Установить Lumen OS насовсем, бета | [инструкция](docs/install/hidl/ru.md) |
| XGIMI RS 20 Plus Highlight | G0079 | Lumen OS Live, Установить Lumen OS насовсем, бета | [инструкция](docs/install/hidl/ru.md) |
| XGIMI RS 20 Plus New | G0086 | Lumen OS Live, Установить Lumen OS насовсем, бета | [инструкция](docs/install/hidl/ru.md) |
| XGIMI RS 20 Pro | G0088 | Lumen OS Live, Установить Lumen OS насовсем, бета | [инструкция](docs/install/hidl/ru.md) |
| XGIMI RS 20 Pro Master | G0077 | Lumen OS Live, Установить Lumen OS насовсем, бета | [инструкция](docs/install/hidl/ru.md) |
| XGIMI RS 20 Pro Max Highlight | G0089 | Lumen OS Live, Установить Lumen OS насовсем, бета | [инструкция](docs/install/hidl/ru.md) |
| XGIMI RS 20 Ultra | G0067 | Lumen OS Live, Установить Lumen OS насовсем, бета | [инструкция](docs/install/hidl/ru.md) |
| XGIMI RS 20 Ultra Master | G0078 | Lumen OS Live, Установить Lumen OS насовсем, бета | [инструкция](docs/install/hidl/ru.md) |
| XGIMI RS30 Pro | G0125 | Lumen OS Live, Установить Lumen OS насовсем, бета | [инструкция](docs/install/mt9681-aidl/ru.md) |
| XGIMI RS30 Pro Flagship | G0171 | Lumen OS Live, Установить Lumen OS насовсем, бета | [инструкция](docs/install/mt9681-aidl/ru.md) |
| XGIMI RS30 Pro Highlight | G0168 | Lumen OS Live, Установить Lumen OS насовсем, бета | [инструкция](docs/install/mt9681-aidl/ru.md) |
| XGIMI RS30 Pro Max | G0124 | Lumen OS Live, Установить Lumen OS насовсем, бета | [инструкция](docs/install/mt9681-aidl/ru.md) |
| XGIMI RS30 Ultra | G0114 | Lumen OS Live, Установить Lumen OS насовсем, бета | [инструкция](docs/install/mt9681-aidl/ru.md) |
| XGIMI RS30 Ultra Flagship | G0169 | Lumen OS Live, Установить Lumen OS насовсем, бета | [инструкция](docs/install/mt9681-aidl/ru.md) |
| XGIMI RS30 Ultra Highlight | G0170 | Lumen OS Live, Установить Lumen OS насовсем, бета | [инструкция](docs/install/mt9681-aidl/ru.md) |
| XGIMI RS30 Ultra Max | G0115 | Lumen OS Live, Установить Lumen OS насовсем, бета | [инструкция](docs/install/mt9681-aidl/ru.md) |
| XGIMI RS30 Ultra Max Flagship | G0155 | Lumen OS Live, Установить Lumen OS насовсем, бета | [инструкция](docs/install/mt9681-aidl/ru.md) |
| XGIMI T10 | G0070 | Lumen OS Live, Установить Lumen OS насовсем, бета | [инструкция](docs/install/hidl/ru.md) |
| XGIMI TITAN Noir | H0061 | Lumen OS Live, Установить Lumen OS насовсем, бета | [инструкция](docs/install/mt9681-aidl/ru.md) |
| XGIMI TITAN Noir Max | H0063 | Lumen OS Live, Установить Lumen OS насовсем, бета | [инструкция](docs/install/mt9681-aidl/ru.md) |
| XGIMI TITAN Noir Pro | H0062 | Lumen OS Live, Установить Lumen OS насовсем, бета | [инструкция](docs/install/mt9681-aidl/ru.md) |
| XGIMI X50 Ultra | G0111 | Lumen OS Live, Установить Lumen OS насовсем, бета | [инструкция](docs/install/mt9681-aidl/ru.md) |
| XGIMI X50 Ultra Max | G0100 | Lumen OS Live, Установить Lumen OS насовсем, бета | [инструкция](docs/install/mt9681-aidl/ru.md) |
| Dangbei S9 Ultra Max | G0153 | только Lumen OS Live, бета | [инструкция](docs/install/ru.md) |
| JMGO N5S Ultra Max | KD11CN | только Lumen OS Live, бета | [инструкция](docs/install/ru.md) |
| XGIMI AURA 3 Max | G0104 | только Lumen OS Live, бета | [инструкция](docs/install/mt9681-aidl/ru.md) |
| XGIMI MIRA 4K | G0109 | только Lumen OS Live, бета | [инструкция](docs/install/mt9681-aidl/ru.md) |
| XGIMI MIRA 4K Pro | G0110 | только Lumen OS Live, бета | [инструкция](docs/install/mt9681-aidl/ru.md) |
| XGIMI Z6X Pro Flagship | G0147 | только Lumen OS Live, бета | [инструкция](docs/install/aidl/ru.md) |
<!-- models:end -->

Lumen OS Live запускает Lumen OS с проектора и не трогает систему XGIMI. Установить Lumen OS насовсем значит заменить
систему XGIMI, при этом данные на проекторе один раз стираются.

## Как установить

Всё делается на самом проекторе через его интернет, компьютер не нужен. Подробно по шагам:
[инструкция на lumen-os.net](https://lumen-os.net/install/).

1. Скачайте файл Lumen OS Live с окончанием `.apk1` из
   [последнего выпуска](https://github.com/Project-Lumen-OS/lumen-installer/releases/latest) и скопируйте его на флешку.
2. Вставьте флешку в проектор и откройте файл в файловом менеджере XGIMI.
3. Подключите проектор к интернету, откройте приложение Lumen OS Live и запустите Lumen OS Live.
4. Если понравилось, внутри Lumen OS Live откройте «Установить Lumen OS насовсем».

Play 6 ставится так начиная с 1.0.11-beta1. Чем он отличается, написано на [странице Play 6](docs/install/play6/ru.md).

## Обновления и возврат

Lumen OS обновляется сама. Программа обновления показывает новую версию и ставит её, когда вы согласитесь.
В Lumen OS Live систему XGIMI возвращает обычный перезапуск.
После установки насовсем пункт Настройки > Настройки устройства > Об устройстве > Возврат к системе XGIMI назовёт нужный
файл, а на странице [Вернуть систему XGIMI](https://lumen-os.net/restore/) есть шаги для каждой модели.

## Для разработчиков

Приложения собираются из этого репозитория и открытых файлов на любом компьютере с Linux и Docker или с JDK 21
и несколькими программами:

```sh
git clone https://github.com/Project-Lumen-OS/lumen-os.git && cd lumen-os
docker build -t lumen-build tools/container && mkdir -p ~/.cache/lumen
lumen() { docker run --rm --init -u "$(id -u):$(id -g)" -v "$PWD:/work" -v "$HOME/.cache/lumen:/cache" lumen-build ./gradlew "$@"; }
lumen doctor                   # чего ещё не хватает и где это взять (Android SDK спросит вашего согласия)
lumen fetchInputs              # 20 МБ, которые не хранятся в Git
lumen apps                     # все приложения всех образов, в image-plan/build/apps/packages
```

Системному образу нужна ещё база Android. Нашу мы не раздаём, но её исходники, патчи и способ собрать такую же лежат
здесь: [база Android](docs/BASE.md), затем [образ на ней](image-plan/SELFBUILD.md). Такой образ не подписан: он для
изучения, не для установки.

Подробные инструкции на английском:

- [Что нужно для сборки](docs/ENVIRONMENT.md), [приложения и образы](docs/BUILD.md), [какой файл править](docs/TABLES.md), [если что-то не работает](docs/TROUBLESHOOTING.md)
- [Как всё устроено, со схемой](docs/ARCHITECTURE.md), [где что лежит](docs/STRUCTURE.md), [как внести изменение](CONTRIBUTING.md)
- [Тесты](docs/TESTING.md), [скорость работы на проекторе](docs/PERFORMANCE.md)
- [Добавить проектор](docs/ADD_A_MODEL.md), [база Android](docs/BASE.md), [процессы на GitHub](docs/CI.md), [от образа к выпуску](docs/RELEASE.md)
- [Написать модуль для Lumen Store](https://github.com/Project-Lumen-OS/lumen-modules), он живёт в отдельном репозитории

## Ссылки

- Сайт: [lumen-os.net](https://lumen-os.net/)
- Новости и вопросы: [сервер в Discord](https://discord.gg/9sTYayZhs4),
  [канал в Telegram](https://t.me/projector_lumenos) и
  [тема XGIMI Z9X на 4PDA](https://4pda.to/forum/index.php?showtopic=1121837)
- [Lumen OS Live](https://github.com/Project-Lumen-OS/lumen-installer)
- [Сообщить о проблеме](https://github.com/Project-Lumen-OS/lumen-os/issues)
- [Что нового в каждой версии](CHANGELOG.md)

## Поддержать проект

<div align="center">

<img src="https://raw.githubusercontent.com/Tarikul-Islam-Anik/Animated-Fluent-Emojis/master/Emojis/Smilies/Smiling%20Face%20with%20Hearts.png" alt="Спасибо" width="80" />

**❤️ Если Lumen OS подарила вашему проектору вторую жизнь, поддержите проект!**

Lumen OS бесплатна и никогда не продаётся. Её делают в свободное время на медленном компьютере, где один образ собирается часами.<br>
Все донаты идут на **быстрый компьютер для сборки** 🚀: обновления и новые проекторы выйдут быстрее.

<br>

### 💳 Картой

[![Любой банковской картой](https://img.shields.io/badge/💳_Любая_карта-Копилка-ff69b4?style=for-the-badge)](https://send.leobank.az/moneybox/W8IoNRjea6)
[![Карты РФ и СБП](https://img.shields.io/badge/🇷🇺_Карты_РФ_·_СБП-CloudTips-0f9d58?style=for-the-badge)](https://pay.cloudtips.ru/p/723aaba1)

<br>

### 🪙 Или криптой

| Валюта | Сеть | Адрес | QR |
|:------:|:----:|:------|:--:|
| **USDT** | TRC20 (только TRON) | `TRjBAWuPa7WjdsATNkgwy955imhobH6sQV` | <img src="docs/repo/support/usdt-trc20.png" width="110" alt="QR USDT TRC20"> |
| **TON**, **USDT** | TON | `UQA2yAApJyyZ_vOYwrM6E0K2hwmn_35Y7m68UbCN6Y_A1L6x` | <img src="docs/repo/support/ton.png" width="110" alt="QR TON"> |

⚠️ Проверьте сеть перед отправкой. USDT в сетях ERC20 или BEP20 на адрес TRON потеряется.

**🙏 Спасибо!**

</div>

## Лицензия

<!-- licence:begin -->
Lumen OS создал Kamal Muradov. Собственный код проекта распространяется по лицензии [PolyForm Noncommercial License 1.0.0](LICENSE).
Простыми словами:

- Можно бесплатно пользоваться дома, для учёбы, как хобби и в некоммерческих организациях, например в школах
  и благотворительных фондах.
- Можно читать исходный код и изучать, как всё устроено.
- Можно делиться официальными сборками без изменений, вместе с лицензией и файлом [NOTICE](NOTICE).
- Нельзя использовать в коммерческих целях: продавать, брать деньги за установку, использовать в работе
  компании, делать на основе проекта платные дополнения или услуги.

Лицензия действует для всего репозитория, в том числе для прежних версий. Копии, полученные по лицензии
Apache 2.0 до 26 ноября 2026, сохраняют права, которые дала та лицензия.

Части, которые написали другие люди, остаются под своими лицензиями (Apache 2.0, GPL 3.0 у приёмника AirPlay, ISC, OFL, CC BY): [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md). Название и логотип:
[TRADEMARKS.md](TRADEMARKS.md).

Это короткий пересказ. Решает текст лицензии в [LICENSE](LICENSE).
<!-- licence:end -->

Lumen OS это независимый проект, он не связан с XGIMI, Google, MediaTek и LineageOS. Их названия принадлежат их
владельцам. На снимках экрана кадр из фильма Sintel, Blender Foundation, CC BY 3.0.
