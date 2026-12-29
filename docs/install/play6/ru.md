<a name="play6"></a>

# Lumen OS на XGIMI Play 6

[English version](en.md). Другие проекторы: [Установка Lumen OS](../ru.md).

Эта страница для XGIMI Play 6, код модели G0058, и его вариантов: Play 6e (G0066) и Play 6 Speed (G0080). Установка через Lumen OS Live готовится. Пока её нет, новых версий
Lumen OS для этого проектора не выходит, и приложение Lumen OS Live на нём Lumen OS не запустит.

<a name="play6-need"></a><a name="play6-choose"></a><a name="play6-prepare"></a><a name="play6-files"></a><a name="play6-check"></a><a name="play6-install"></a><a name="play6-wifi"></a><a name="play6-verify"></a><a name="play6-google"></a><a name="play6-one-pass"></a><a name="play6-gsf"></a><a name="play6-changes"></a>

<a id="что-нужно"></a><a id="1-подготовьте-проектор"></a><a id="2-скачайте-файлы"></a><a id="3-установка"></a><a id="4-первый-запуск"></a><a id="проверьте-установку"></a><a id="сервисы-google"></a>

## Последняя выпущенная версия

Последняя выпущенная версия: Lumen OS 1.0.10. Она ставится с компьютера, её собственный установщик лежит в архиве
`lumen-os-play6-1.0.10-installer.zip` в [её выпуске](https://github.com/Project-Lumen-OS/lumen-os/releases/tag/play6-1.0.10).
Все шаги, в том числе про сервисы Google, есть в
[инструкции к этому установщику](https://github.com/Project-Lumen-OS/lumen-os/blob/2083b1b74efc32ad7409f063da0ddd5cdc0eaafc/docs/install/computer-install/ru.md).

Для неё нужна прошивка XGIMI V1.7.116 или V1.8.127, а установка стирает всё на проекторе.

<a name="updates"></a><a id="обновления"></a>

## Lumen OS уже стоит на вашем проекторе

Она работает дальше так же, как сейчас, и с сервисами Google, если вы их добавили. По Wi-Fi Play 6 пока не
обновляется. Когда установка через Lumen OS Live будет готова, на этой странице появится, что делать.

<a name="play6-problems"></a><a name="play6-noboot"></a><a name="problems"></a>

## Если что-то пошло не так

Проектор не запускается или выключается после логотипа XGIMI:

1. Оставьте в порту USB только флешку FAT32. Без кабеля, сетевого адаптера и хаба.
2. Выдерните блок питания, подождите 30 секунд, вставьте его снова и один раз нажмите кнопку питания. Не держите
   кнопку, когда вставляете питание, это запускает восстановление XGIMI.
3. Первый запуск после установки может занять до 15 минут. Если проектор выключается после логотипа XGIMI,
   повторите пункт 2 от трёх до пяти раз.
4. Если он так и не запускается, напишите нам или верните систему XGIMI, как описано ниже.

Если Google не пускает в аккаунт, в
[инструкции для 1.0.10](https://github.com/Project-Lumen-OS/lumen-os/blob/2083b1b74efc32ad7409f063da0ddd5cdc0eaafc/docs/install/computer-install/ru.md#problems)
сказано, как зарегистрировать проектор.

Спрашивайте в Telegram-канале [@projector_lumenos](https://t.me/projector_lumenos) или в
[issues на GitHub](https://github.com/Project-Lumen-OS/lumen-os/issues). Напишите версию Lumen OS, прошивку XGIMI и
что вы делали.

<a name="play6-stock"></a><a name="play6-rescue"></a><a name="stock"></a>

## Возврат к системе XGIMI

Систему XGIMI возвращает флешка восстановления XGIMI. Она стирает всё на проекторе.

1. Скачайте официальный файл XGIMI для своего проектора. Файл Play 6 называется
   `XGIMI_DRAGONHEALTHY_XN03C.bin`. Play 6e и Play 6 Speed ищут на флешке другое имя, оно есть в таблице и стоит
   ниже везде вместо имени файла Play 6.

   | Прошивка | Для каких | Файл | Размер в байтах, MD5 |
   |---|---|---|---|
   | V1.8.127 | с чипом Wi-Fi AIC или серийным номером XHF, и любой Play 6, на котором была V1.8.x | [V1.8.127](https://product-library.static.xgimi.com/firmware/release/MTK9270/dayao/MTK9270_APHRODIT_1.8.127_20260410-175145/XGIMI_DRAGONHEALTHY_XN03C.bin) | 2 115 834 528, `a14277a6c73676487a7de5ede36dc017` |
   | V1.7.116 | только с чипом Wi-Fi MediaTek, пришедшие с V1.7.116 или ниже | [V1.7.116](https://product-library.static.xgimi.com/firmware/release/MTK9270/dayao/MTK9270_APHRODIT_1.7.116_20251125-162039/XGIMI_DRAGONHEALTHY_XN03C.bin) | 2 051 543 712, `55ae66ed7e14a20759ea4b9d5686d591` |
   | V1.7.116 | Play 6e (G0066) | [V1.7.116, XN03D](https://product-library.static.xgimi.com/firmware/release/MTK9270/dayao/MTK9270_APHRODIT_1.7.116_20251125-162039/XGIMI_DRAGONHEALTHY_XN03D.bin) | 2 051 543 712, `55ae66ed7e14a20759ea4b9d5686d591` |
   | V1.1.10 | Play 6 Speed (G0080) | [V1.1.10, XN03C01](https://product-library.static.xgimi.com/firmware/release/MTK9270/dayao/MTK9270_APHRODIT_1.1.10_20250516-135436/XGIMI_DRAGONHEALTHY_XN03C01.bin) | 1 881 215 552, `4570bfee124b68f25dc7f2d9161e970e` |

   На Play 6e и Play 6 Speed флешку у нас ещё никто не пробовал. Имена взяты из их собственных прошивок, а файлы с
   сервера XGIMI.

   Никогда не ставьте V1.7.116 на проектор с чипом AIC или на тот, где была V1.8.x: перестанут работать Wi-Fi и
   Bluetooth. Если вы не знаете чип и не можете посмотреть серийный номер, сначала спросите нас.
2. Отформатируйте флешку: таблица разделов MBR и один раздел FAT32. Проще всего с флешкой на 32 ГБ или меньше.
   На Mac: Дисковая утилита, Вид, Показывать все устройства, выберите саму флешку, Стереть, формат MS-DOS (FAT),
   схема Основная загрузочная запись (MBR).
3. На флешке должны быть только два файла: `XGIMI_DRAGONHEALTHY_XN03C.bin` ровно с этим именем и пустой файл
   `factory.txt`. На Mac копируйте в Терминале, потому что Finder добавляет скрытые файлы:

   ```
   cp -X ~/Downloads/XGIMI_DRAGONHEALTHY_XN03C.bin /Volumes/STICK/
   ```

   ```
   touch /Volumes/STICK/factory.txt
   ```

4. Проверьте флешку:
   - Таблица разделов MBR, а не GPT, раздел один, второго нет, формат FAT32.
   - У файла `.bin` на флешке размер и MD5 из таблицы. Mac `md5 ФАЙЛ`, Linux `md5sum ФАЙЛ`, Windows
     `certutil -hashfile ФАЙЛ MD5`.
   - В `factory.txt` 0 байт. В Windows включите показ расширений файлов, чтобы он не назывался
     `factory.txt.txt`.
   - Больше на флешке ничего нет, и скрытых файлов с именем на `._` тоже. На Mac их показывает
     `ls -a /Volumes/STICK`, удалите их там же. Папки `.Trashes`, `.fseventsd`, `.Spotlight-V100` и
     `System Volume Information`, которые компьютер создаёт сам, не мешают.
5. Выньте всё из порта USB проектора и вставьте флешку. Выключите проектор и выдерните шнур питания.
6. Зажмите кнопку питания на проекторе, вставьте шнур питания и держите кнопку около 5 секунд, на
   Play 6e не меньше 7. На экране появится 正在检测加载更新包 (поиск обновления), потом
   系统更新中，请勿断开电源，预计4分钟 (обновление, около 4 минут).
7. Не отключайте питание. Если оно всё же пропало, повторите шаги 5 и 6 с той же флешкой. Потом запустится
   система XGIMI, как с завода.
8. Выньте флешку и удалите с неё `factory.txt`, чтобы прошивка случайно не поставилась снова.

Lumen OS делается независимо. XGIMI, Google и LineageOS к ней отношения не имеют. Вы ставите её на свой страх и
риск.
