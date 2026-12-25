# Lumen OS на XGIMI X50 Ultra, X50 Ultra Max, RS30 и TITAN

[English version](en.md). Другие проекторы: [Установка Lumen OS](../ru.md).

Эта страница для этих проекторов XGIMI. Lumen OS ставится с самого проектора, приложением Lumen OS Live.
Lumen OS скачивается через интернет проектора, по Wi-Fi или Ethernet. Компьютер и кабель USB не
нужны, другого способа установки нет.

| Проектор | Код модели | Lumen OS Live запускается с прошивкой XGIMI | Насовсем |
|---|---|---|---|
| X50 Ultra | G0111 | V1.3.38, V1.2.66, V1.2.64 или V1.2.54 | V1.3.38 или V1.2.66 |
| X50 Ultra Max | G0100 | V1.3.38, V1.2.66, V1.2.64 или V1.2.54 | V1.3.38 или V1.2.66 |
| RS30 Ultra | G0114 | V1.2.27 или V1.1.47 | V1.2.27 или V1.1.47 |
| RS30 Ultra Max | G0115 | V1.2.27 или V1.1.47 | V1.2.27 или V1.1.47 |
| RS30 Pro Max | G0124 | V1.2.27 или V1.1.47 | V1.2.27 или V1.1.47 |
| RS30 Pro | G0125 | V1.2.27 или V1.1.47 | V1.2.27 или V1.1.47 |
| RS30 Pro Highlight | G0168 | V1.2.5 | V1.2.5 |
| RS30 Ultra Highlight | G0170 | V1.2.5 | V1.2.5 |
| RS30 Ultra Max Flagship | G0155 | V1.2.28, V1.1.78, V1.1.66 или V1.1.42 | V1.2.28, V1.1.78 или V1.1.66 |
| RS30 Ultra Flagship | G0169 | V1.2.28, V1.2.11, V1.1.78 или V1.1.66 | V1.2.28, V1.2.11 или V1.1.78 |
| RS30 Pro Flagship | G0171 | V1.2.28, V1.2.11, V1.1.78 или V1.1.66 | V1.2.28 или V1.2.11 |
| TITAN Noir | H0061 | V1.3.44, V1.3.38, V1.2.99 или V1.2.54 | V1.3.44 или V1.3.38 |
| TITAN Noir Pro | H0062 | V1.3.44, V1.3.38, V1.2.99 или V1.2.54 | V1.3.44 или V1.3.38 |
| TITAN Noir Max | H0063 | V1.3.44, V1.3.38, V1.2.99 или V1.2.54 | V1.3.44 или V1.3.38 |
| AURA 3 Max | G0104 | V1.4.3 или V1.3.1 | нет |
| MIRA 4K | G0109 | V1.4.3 или V1.3.1 | нет |
| MIRA 4K Pro | G0110 | V1.4.3 или V1.3.1 | нет |

Lumen OS для этих моделей пока бета. Сначала она запускается один раз как Lumen OS Live. Система XGIMI и ваши файлы
остаются как есть. В последнем столбце написано, с какой прошивки её можно установить насовсем. На RS30 это
появилось 25 декабря 2026 года: до установки приготовьте [флешку восстановления XGIMI](#stock). Установка один раз
стирает всё на проекторе. Lumen OS заменяет только систему: прошивка XGIMI и калибровка остаются как есть.

## Что нужно

- Проектор на своей системе XGIMI, подключённый к интернету по Wi-Fi или Ethernet.
- Флешка FAT32 или exFAT. Она нужна только чтобы перенести на проектор приложение Lumen OS Live.
- Свободное место в памяти проектора. Сколько нужно, Lumen OS Live скажет сама.
- Проектор всё время включён в розетку.

<a name="install"></a>

## Установка

1. На компьютере или телефоне скачайте из
   [последнего выпуска Lumen OS Live](https://github.com/Project-Lumen-OS/lumen-installer/releases/latest)
   файл Lumen OS Live с окончанием `.apk1`. Скопируйте его на флешку как есть.
2. Вставьте флешку в проектор. Откройте файл в файловом менеджере XGIMI и подтвердите установку.
3. Откройте Lumen OS Live. Вверху она показывает модель и её прошивку XGIMI. Ниже написано, работает ли Lumen
   OS на этом проекторе.
4. Нажмите **Подготовить Lumen OS Live**. Приложение проверит проектор, скачает Lumen OS, проверит загрузку и
   подготовит Lumen OS Live. Это около 10 минут, почти всё время уходит на загрузку. Можно нажать **Пауза** и
   продолжить позже.
5. Нажмите **Запустить Lumen OS Live** и подтвердите. Потом нажмите **Перезапустить**. Lumen OS запустится один раз
   как Lumen OS Live.
6. Пройдите настройку на экране и попробуйте Lumen OS. Чтобы вернуться, просто перезапустите проектор.
7. Чтобы оставить Lumen OS, откройте **Установить Lumen OS насовсем**. Это верхняя строка шага с языком в настройке, она
   есть и на главном экране Lumen OS Live.
8. Включите защиту глаз, если она выключена: шестерёнка, **Защита глаз**, любой режим. Без неё установка не начнётся. Выберите, нужны ли сервисы Google: нажмите OK на этой строке, чтобы переключить **Да** и **Нет**. Потом
   нажмите **Продолжить**. Приложение проверит проектор. Пока ничего не меняется.
9. Когда появится **Всё готово**, нажмите **Установить**. Если приложение спросит
   **Разрешить копирование файлов XGIMI?**, выберите **Разрешить и продолжить**. Потом подтвердите
   **Стереть и установить**.
10. Подождите около 10 минут и не выключайте проектор. Когда появится **Lumen OS установлена**, нажмите
    **Перезапустить**. Проектор один раз очистит память, потом запустится Lumen OS и её настройка.

Вопрос **Разрешить копирование файлов XGIMI?** появляется, когда две копии прошивки XGIMI в проекторе
различаются, например после обновления XGIMI. Тогда Lumen OS копирует рабочую прошивку поверх второй копии без
изменений, как это делают обновления самой XGIMI.

<a name="google"></a>

## Сервисы Google

Lumen OS ставится без Google. Чтобы были Google Play, YouTube и ваш аккаунт Google, выберите **Да** на шаге 8.
Тогда Lumen OS скачает сервисы Google с их официальной страницы, около 400 МБ. Обновления и сброс настроек их
сохраняют. Выбрать их можно только при установке. Чтобы добавить их позже, поставьте Lumen OS
заново с проектора: сначала верните систему XGIMI флешкой восстановления.

Chromecast built-in не работает ни с Google, ни без него: Google даёт его только моделям, которые сам
сертифицировал. Используйте AirPlay с iPhone, iPad или Mac или DLNA («отправить на телевизор») из приложения на
телефоне.

<a name="updates"></a>

## Обновления

Откройте Настройки > Настройки устройства > Об устройстве > Обновление Lumen OS. Обычно новая версия
скачивается сама и ставится только после вашего согласия. Приложения, настройки и файлы сохраняются.

- Перед первым обновлением Lumen OS спросит **Разрешить копирование файлов XGIMI?** Выберите
  **Разрешить и установить**.
- Если новая версия не запустится, проектор вернётся к той версии, что была раньше.
- X50 Ultra с Lumen OS бета 5 или бета 6 сам не обновляется. Скопируйте на флешку файл Lumen OS Live с
  окончанием `.apk` и поставьте его из «Файлов» в Lumen Home. Откройте Lumen OS Live и нажмите
  **Обновить Lumen OS**. Подтвердите на открывшемся экране. Потом нажмите **Открыть Обновление Lumen OS** и
  **Загрузить и установить**. Данные сохраняются.

<a name="problems"></a><a name="rescue"></a><a name="vbmeta"></a>

## Если что-то пошло не так

- Lumen OS Live остановилась с сообщением. Сделайте, что в нём написано. Если ничего не изменилось, он
  всегда это говорит.
- Вашей прошивки XGIMI нет в списке. Чтобы только попробовать Lumen OS на своей версии, поставьте галочку
  **Запустить Lumen OS Live всё равно**. Установить насовсем с этой версии нельзя.
- Загрузка всё время обрывается. Проверьте, что у проектора есть интернет, и снова нажмите
  **Подготовить Lumen OS Live**. Загрузка продолжится с того места, где остановилась.
- Lumen OS Live работает не так. Перезапустите проектор, он вернётся к системе XGIMI. Чтобы освободить
  место, откройте приложение Lumen OS Live и нажмите **Удалить Lumen OS Live**.
- Установка закончилась экраном **Установка остановилась**. Система XGIMI не изменилась. Можно попробовать
  ещё раз.
- Приложение пишет **Что-то пошло не так после переключения на Lumen OS**. Не перезапускайте проектор.
  Сфотографируйте экран с кодом для помощи и напишите нам.
- После установки картинки нет. Подождите 20 минут. Версия новее 25 декабря 2026 года сама вернёт проектор к системе
  XGIMI, если Lumen OS не запустится. Если версия старше или ничего не происходит, выдерните вилку из розетки,
  вставьте снова и включите проектор коротким нажатием. После нескольких попыток он тоже вернётся.

Спрашивайте в Telegram-канале [@projector_lumenos](https://t.me/projector_lumenos) или в
[issues на GitHub](https://github.com/Project-Lumen-OS/lumen-os/issues). Напишите модель, прошивку XGIMI и что
вы делали. Ещё лучше нажать **Отправить сведения** в Lumen OS Live и назвать нам код, который она покажет.

<a name="stock"></a>

## Возврат к системе XGIMI

В Lumen OS Live просто перезапустите проектор. После установки систему XGIMI возвращает флешка
восстановления XGIMI. Она стирает всё на проекторе. Имя файла для флешки Lumen OS показывает в
Настройки > Настройки устройства > Об устройстве > Возврат к системе XGIMI.

1. Скачайте официальный файл XGIMI для вашей модели и той прошивки, что стояла до Lumen OS.

   | Проектор | Прошивка была | Файл | Размер в байтах |
   |---|---|---|---|
   | X50 Ultra | V1.3.38 | [XGIMI_HORSEPOPULAR_XR04E.bin](https://product-library.static.xgimi.com/firmware/release/MTK9681/diana/MTK9681_DOHKO_1.3.38_20261118-170828/XGIMI_HORSEPOPULAR_XR04E.bin) | 2 867 991 104 |
   | X50 Ultra | V1.2.66 | [XGIMI_HORSEPOPULAR_XR04E.bin](https://product-library.static.xgimi.com/firmware/release/MTK9681/diana/MTK9681_DOHKO_1.2.66_20260703-183119/XGIMI_HORSEPOPULAR_XR04E.bin) | 2 694 058 848 |
   | X50 Ultra | V1.2.64 | [XGIMI_HORSEPOPULAR_XR04E.bin](https://product-library.static.xgimi.com/firmware/release/MTK9681/diana/MTK9681_DOHKO_1.2.64_20260629-115816/XGIMI_HORSEPOPULAR_XR04E.bin) | 2 693 993 312 |
   | X50 Ultra | V1.2.54 | [XGIMI_HORSEPOPULAR_XR04E.bin](https://product-library.static.xgimi.com/firmware/release/MTK9681/diana/MTK9681_DOHKO_1.2.54_20260615-231328/XGIMI_HORSEPOPULAR_XR04E.bin) | 2 693 731 168 |
   | X50 Ultra Max | V1.3.38 | [XGIMI_HORSEPOPULAR_XR03E.bin](https://product-library.static.xgimi.com/firmware/release/MTK9681/diana/MTK9681_DOHKO_1.3.38_20261118-170828/XGIMI_HORSEPOPULAR_XR03E.bin) | 2 867 991 104 |
   | X50 Ultra Max | V1.2.66 | [XGIMI_HORSEPOPULAR_XR03E.bin](https://product-library.static.xgimi.com/firmware/release/MTK9681/diana/MTK9681_DOHKO_1.2.66_20260703-183119/XGIMI_HORSEPOPULAR_XR03E.bin) | 2 694 058 848 |
   | X50 Ultra Max | V1.2.64 | [XGIMI_HORSEPOPULAR_XR03E.bin](https://product-library.static.xgimi.com/firmware/release/MTK9681/diana/MTK9681_DOHKO_1.2.64_20260629-115816/XGIMI_HORSEPOPULAR_XR03E.bin) | 2 693 993 312 |
   | X50 Ultra Max | V1.2.54 | [XGIMI_HORSEPOPULAR_XR03E.bin](https://product-library.static.xgimi.com/firmware/release/MTK9681/diana/MTK9681_DOHKO_1.2.54_20260615-231328/XGIMI_HORSEPOPULAR_XR03E.bin) | 2 693 731 168 |
   | RS30 Ultra | V1.2.27 | [XGIMI_HORSEPOPULAR_XR07C.bin](https://product-library.static.xgimi.com/firmware/release/MTK9681/athenathirdultra/MTK9681_DOHKO_1.2.27_20260629-223527/XGIMI_HORSEPOPULAR_XR07C.bin) | 2 399 802 112 |
   | RS30 Ultra | V1.1.47 | [XGIMI_HORSEPOPULAR_XR07C.bin](https://product-library.static.xgimi.com/firmware/release/MTK9681/athenathirdultra/MTK9681_DOHKO_1.1.47_20260524-180039/XGIMI_HORSEPOPULAR_XR07C.bin) | 2 390 561 536 |
   | RS30 Ultra Max | V1.2.27 | [XGIMI_HORSEPOPULAR_XR08C.bin](https://product-library.static.xgimi.com/firmware/release/MTK9681/athenathirdultra/MTK9681_DOHKO_1.2.27_20260629-223527/XGIMI_HORSEPOPULAR_XR08C.bin) | 2 399 802 112 |
   | RS30 Ultra Max | V1.1.47 | [XGIMI_HORSEPOPULAR_XR08C.bin](https://product-library.static.xgimi.com/firmware/release/MTK9681/athenathirdultra/MTK9681_DOHKO_1.1.47_20260524-180039/XGIMI_HORSEPOPULAR_XR08C.bin) | 2 390 561 536 |
   | RS30 Pro Max | V1.2.27 | [XGIMI_HORSEPOPULAR_XR06C.bin](https://product-library.static.xgimi.com/firmware/release/MTK9681/athenathirdultra/MTK9681_DOHKO_1.2.27_20260629-223527/XGIMI_HORSEPOPULAR_XR06C.bin) | 2 399 802 112 |
   | RS30 Pro Max | V1.1.47 | [XGIMI_HORSEPOPULAR_XR06C.bin](https://product-library.static.xgimi.com/firmware/release/MTK9681/athenathirdultra/MTK9681_DOHKO_1.1.47_20260524-180039/XGIMI_HORSEPOPULAR_XR06C.bin) | 2 390 561 536 |
   | RS30 Pro | V1.2.27 | [XGIMI_HORSEPOPULAR_XR04C.bin](https://product-library.static.xgimi.com/firmware/release/MTK9681/athenathirdultra/MTK9681_DOHKO_1.2.27_20260629-223527/XGIMI_HORSEPOPULAR_XR04C.bin) | 2 399 802 112 |
   | RS30 Pro | V1.1.47 | [XGIMI_HORSEPOPULAR_XR04C.bin](https://product-library.static.xgimi.com/firmware/release/MTK9681/athenathirdultra/MTK9681_DOHKO_1.1.47_20260524-180039/XGIMI_HORSEPOPULAR_XR04C.bin) | 2 390 561 536 |
   | RS30 Pro Highlight | V1.2.5 | [XGIMI_HORSEPOPULAR_XR04C2.bin](https://product-library.static.xgimi.com/firmware/release/MTK9681/athenathirtyfivepro/MTK9681_DOHKO_1.2.5_20261112-171555/XGIMI_HORSEPOPULAR_XR04C2.bin) | 2 414 220 032 |
   | RS30 Ultra Highlight | V1.2.5 | [XGIMI_HORSEPOPULAR_XR07C.bin](https://product-library.static.xgimi.com/firmware/release/MTK9681/athenathirtyfivepro/MTK9681_DOHKO_1.2.5_20261112-171555/XGIMI_HORSEPOPULAR_XR07C.bin) | 2 414 220 032 |
   | RS30 Ultra Max Flagship | V1.2.28 | [XGIMI_HORSEPOPULAR_XR08C.bin](https://product-library.static.xgimi.com/firmware/release/MTK9681/athenathirtyfiveultramax/MTK9681_DOHKO_1.2.28_20261217-140855/XGIMI_HORSEPOPULAR_XR08C.bin) | 2 442 924 800 |
   | RS30 Ultra Max Flagship | V1.1.78 | [XGIMI_HORSEPOPULAR_XR08C.bin](https://product-library.static.xgimi.com/firmware/release/MTK9681/athenathirtyfiveultramax/MTK9681_DOHKO_1.1.78_20261104-153435/XGIMI_HORSEPOPULAR_XR08C.bin) | 2 360 873 728 |
   | RS30 Ultra Max Flagship | V1.1.66 | [XGIMI_HORSEPOPULAR_XR08C.bin](https://product-library.static.xgimi.com/firmware/release/MTK9681/athenathirtyfiveultramax/MTK9681_DOHKO_1.1.66_20261021-022104/XGIMI_HORSEPOPULAR_XR08C.bin) | 2 360 939 264 |
   | RS30 Ultra Max Flagship | V1.1.42 | [XGIMI_HORSEPOPULAR_XR08C.bin](https://product-library.static.xgimi.com/firmware/release/MTK9681/athenathirtyfiveultramax/MTK9681_DOHKO_1.1.42_20261007-134216/XGIMI_HORSEPOPULAR_XR08C.bin) | 2 357 924 560 |
   | RS30 Ultra Flagship | V1.2.28 | [XGIMI_HORSEPOPULAR_XR06C.bin](https://product-library.static.xgimi.com/firmware/release/MTK9681/athenathirtyfiveultramax/MTK9681_DOHKO_1.2.28_20261217-140855/XGIMI_HORSEPOPULAR_XR06C.bin) | 2 442 924 800 |
   | RS30 Ultra Flagship | V1.2.11 | [XGIMI_HORSEPOPULAR_XR06C.bin](https://product-library.static.xgimi.com/firmware/release/MTK9681/athenathirtyfiveultramax/MTK9681_DOHKO_1.2.11_20261116-155115/XGIMI_HORSEPOPULAR_XR06C.bin) | 2 441 351 936 |
   | RS30 Ultra Flagship | V1.1.78 | [XGIMI_HORSEPOPULAR_XR06C.bin](https://product-library.static.xgimi.com/firmware/release/MTK9681/athenathirtyfiveultramax/MTK9681_DOHKO_1.1.78_20261104-153435/XGIMI_HORSEPOPULAR_XR06C.bin) | 2 360 873 728 |
   | RS30 Ultra Flagship | V1.1.66 | [XGIMI_HORSEPOPULAR_XR06C.bin](https://product-library.static.xgimi.com/firmware/release/MTK9681/athenathirtyfiveultramax/MTK9681_DOHKO_1.1.66_20261021-022104/XGIMI_HORSEPOPULAR_XR06C.bin) | 2 360 939 264 |
   | RS30 Pro Flagship | V1.2.28 | [XGIMI_HORSEPOPULAR_XR05C.bin](https://product-library.static.xgimi.com/firmware/release/MTK9681/athenathirtyfiveultramax/MTK9681_DOHKO_1.2.28_20261217-140855/XGIMI_HORSEPOPULAR_XR05C.bin) | 2 442 924 800 |
   | RS30 Pro Flagship | V1.2.11 | [XGIMI_HORSEPOPULAR_XR05C.bin](https://product-library.static.xgimi.com/firmware/release/MTK9681/athenathirtyfiveultramax/MTK9681_DOHKO_1.2.11_20261116-155115/XGIMI_HORSEPOPULAR_XR05C.bin) | 2 441 351 936 |
   | RS30 Pro Flagship | V1.1.78 | [XGIMI_HORSEPOPULAR_XR05C.bin](https://product-library.static.xgimi.com/firmware/release/MTK9681/athenathirtyfiveultramax/MTK9681_DOHKO_1.1.78_20261104-153435/XGIMI_HORSEPOPULAR_XR05C.bin) | 2 360 873 728 |
   | RS30 Pro Flagship | V1.1.66 | [XGIMI_HORSEPOPULAR_XR05C.bin](https://product-library.static.xgimi.com/firmware/release/MTK9681/athenathirtyfiveultramax/MTK9681_DOHKO_1.1.66_20261021-022104/XGIMI_HORSEPOPULAR_XR05C.bin) | 2 360 939 264 |
   | TITAN Noir | V1.3.44 | [XGIMI_HORSEPOPULAR_XR06EOS.bin](https://product-library.static.xgimi.com/firmware/release/MTK9681/dianahy/MTK9681_DOHKO_1.3.44_20261204-162022/XGIMI_HORSEPOPULAR_XR06EOS.bin) | 2 734 101 008 |
   | TITAN Noir | V1.3.38 | [XGIMI_HORSEPOPULAR_XR06EOS.bin](https://product-library.static.xgimi.com/firmware/release/MTK9681/dianahy/MTK9681_DOHKO_1.3.38_20261116-213152/XGIMI_HORSEPOPULAR_XR06EOS.bin) | 2 734 101 008 |
   | TITAN Noir | V1.2.99 | [XGIMI_HORSEPOPULAR_XR06EOS.bin](https://product-library.static.xgimi.com/firmware/release/MTK9681/dianahy/MTK9681_DOHKO_1.2.99_20260907-104602/XGIMI_HORSEPOPULAR_XR06EOS.bin) | 2 519 405 360 |
   | TITAN Noir Pro | V1.3.44 | [XGIMI_HORSEPOPULAR_XR04EOS.bin](https://product-library.static.xgimi.com/firmware/release/MTK9681/dianahy/MTK9681_DOHKO_1.3.44_20261204-162022/XGIMI_HORSEPOPULAR_XR04EOS.bin) | 2 734 101 008 |
   | TITAN Noir Pro | V1.3.38 | [XGIMI_HORSEPOPULAR_XR04EOS.bin](https://product-library.static.xgimi.com/firmware/release/MTK9681/dianahy/MTK9681_DOHKO_1.3.38_20261116-213152/XGIMI_HORSEPOPULAR_XR04EOS.bin) | 2 734 101 008 |
   | TITAN Noir Pro | V1.2.99 | [XGIMI_HORSEPOPULAR_XR04EOS.bin](https://product-library.static.xgimi.com/firmware/release/MTK9681/dianahy/MTK9681_DOHKO_1.2.99_20260907-104602/XGIMI_HORSEPOPULAR_XR04EOS.bin) | 2 519 405 360 |
   | TITAN Noir Max | V1.3.44 | [XGIMI_HORSEPOPULAR_XR03EOS.bin](https://product-library.static.xgimi.com/firmware/release/MTK9681/dianahy/MTK9681_DOHKO_1.3.44_20261204-162022/XGIMI_HORSEPOPULAR_XR03EOS.bin) | 2 734 101 008 |
   | TITAN Noir Max | V1.3.38 | [XGIMI_HORSEPOPULAR_XR03EOS.bin](https://product-library.static.xgimi.com/firmware/release/MTK9681/dianahy/MTK9681_DOHKO_1.3.38_20261116-213152/XGIMI_HORSEPOPULAR_XR03EOS.bin) | 2 734 101 008 |
   | TITAN Noir Max | V1.2.99 | [XGIMI_HORSEPOPULAR_XR03EOS.bin](https://product-library.static.xgimi.com/firmware/release/MTK9681/dianahy/MTK9681_DOHKO_1.2.99_20260907-104602/XGIMI_HORSEPOPULAR_XR03EOS.bin) | 2 519 405 360 |

   Проверьте, что размер совпадает до байта. Имя файла зависит от проектора: у X50 Ultra и X50 Ultra Max они
   разные, а у некоторых RS30 одинаковые, хотя сами файлы разные. Берите файл из строки своего проектора.
2. Отформатируйте флешку: таблица разделов MBR и один раздел FAT32. На Mac: Дисковая утилита, Вид, Показывать
   все устройства, выберите саму флешку, Стереть, формат MS-DOS (FAT), схема Основная загрузочная запись (MBR).
3. На флешке должен быть только файл `.bin`, ровно с его именем. На Mac копируйте его в Терминале, потому что
   Finder добавляет скрытые файлы, например:

   ```
   cp -X ~/Downloads/XGIMI_HORSEPOPULAR_XR04E.bin /Volumes/STICK/
   ```

4. Вставьте флешку в проектор. Выдерните шнур питания.
5. Зажмите кнопку питания на самом проекторе, вставьте шнур питания и держите кнопку, пока не появится экран
   обновления, около 5 секунд.
6. Не отключайте питание, пока идёт обновление. Всё на проекторе сотрётся, потом запустится система XGIMI.

Lumen OS делается независимо. XGIMI, Google и LineageOS к ней отношения не имеют. Вы ставите её на свой страх и
риск.
