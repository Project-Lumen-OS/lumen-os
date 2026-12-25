// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.voice;

import static com.google.common.truth.Truth.assertWithMessage;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** What the projector understands by itself. */
final class CommandsTest {
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "Сделай погромче | VOLUME_UP[2]",
            "сделай намного громче | VOLUME_UP[5]",
            "Тише, пожалуйста | VOLUME_DOWN[2]",
            "громкость 30 | VOLUME_SET[30]",
            "Поставь громкость на 50% | VOLUME_SET[50]",
            "volume 20 percent | VOLUME_SET[20]",
            "выключи звук | MUTE",
            "включи звук | UNMUTE",
            "пауза | PAUSE",
            "Продолжи | PLAY",
            "следующая серия | NEXT",
            "предыдущий трек | PREVIOUS",
            "на главную | HOME",
            "Сделай автофокус | AUTOFOCUS",
            "выровняй картинку | KEYSTONE",
            "настройки звука | SECTION(sound)",
            "режим изображения | SECTION(picture)",
            "открой настройки | SETTINGS",
            "убавь яркость | SECTION(lamp)",
            "Который час? | TIME",
            "открой ютуб | OPEN_APP(ютуб)",
            "Запусти Кинопоиск | OPEN_APP(кинопоиск)",
            "open netflix | OPEN_APP(netflix)",
            "включи вк видео | OPEN_APP(вк видео)[1]",
            "найди интерстеллар | SEARCH(интерстеллар)",
            "хочу посмотреть Кухню | SEARCH(кухню)",
            "найди котиков на ютубе | YOUTUBE(котиков)",
            "ютуб лофай музыка | YOUTUBE(лофай музыка)",
            "play lofi on youtube | YOUTUBE(lofi)",
            "Люмен, расскажи анекдот | UNKNOWN",
            "какая погода завтра | UNKNOWN",
            "открой тв-каналы | OPEN_APP(тв каналы)",
            "включи IPTV | OPEN_APP(iptv)[1]",
            "' ' | UNKNOWN",
            "громкость 300 | VOLUME_SET[100]",
            "люмен найди источники света | SECTION(input)",
            "открой источник | OPEN_APP(источник)"})
    void whatWasSaidIsACommand(String said, String command) {
        assertWithMessage(said).that(Commands.parse(said).toString()).isEqualTo(command);
    }
}
