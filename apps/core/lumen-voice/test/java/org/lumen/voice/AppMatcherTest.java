// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.voice;

import static com.google.common.truth.Truth.assertWithMessage;

import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.lumen.voice.AppMatcher.App;

/** Which installed app a spoken name means. */
final class AppMatcherTest {
    private static final App PLAY = new App("com.xgimiru.player", "Lumen Play"), LAMPA = new App("top.rootu.lampa", "LAMPA"),
            YOUTUBE = new App("com.google.android.youtube.tv", "YouTube"), CHANNELS = new App("com.google.android.tv", "Live Channels");
    private static final List<App> APPS = Arrays.asList(YOUTUBE, new App("ru.kinopoisk.tv", "Кинопоиск"), new App("com.vk.tv", "VK Видео"),
            new App("ru.rutube.app.tv", "RUTUBE"), LAMPA, PLAY, new App("com.netflix.ninja", "Netflix"), new App("org.videolan.vlc", "VLC"),
            new App("com.plexapp.android", "Plex"));
    private static final List<App> WITH_IPTV = Arrays.asList(PLAY, LAMPA, new App("ar.tvplayer.tv", "TiviMate"), CHANNELS);

    private static void means(String said, List<App> apps, String pkg) {
        App a = AppMatcher.match(said, apps);
        assertWithMessage(said).that(a == null ? "nothing" : a.pkg).isEqualTo(pkg);
    }

    @ParameterizedTest
    @CsvSource({"ютуб, com.google.android.youtube.tv", "кинопоиск, ru.kinopoisk.tv", "вк видео, com.vk.tv", "рутуб, ru.rutube.app.tv",
            "лампу, top.rootu.lampa", "нетфликс, com.netflix.ninja", "плекс, com.plexapp.android", "влц, org.videolan.vlc",
            "люмен плей, com.xgimiru.player", "интерстеллар, nothing"})
    void aNameInAnyScriptMeansItsApp(String said, String pkg) { means(said, APPS, pkg); }

    /** TV channels are a TV app or nothing (then the words are searched), never Lumen Play, which has no IPTV since 2.0. */
    @ParameterizedTest
    @ValueSource(strings = {"iptv", "IP TV", "айпи тв", "тв каналы", "тв-каналы", "телеканалы", "телевизор", "тв", "приложение iptv", "live TV",
            "TV channels", "Télévision", "chaînes TV", "kanały TV", "TV kanalları", "Fernsehen", "телебачення", "テレビ", "电视", "電視", "티비", "قنوات"})
    void tvChannelsNeverMeanLumenPlay(String said) {
        means(said, APPS, LAMPA.pkg);
        means(said, Arrays.asList(new App(PLAY.pkg, PLAY.label, true), new App("com.phlox.tvwebbrowser", "TV Bro"), YOUTUBE), "nothing");
    }

    @Test
    void theBestTvAppWins() {
        means("тв каналы", WITH_IPTV, "ar.tvplayer.tv");
        means("тв каналы", Arrays.asList(LAMPA, CHANNELS), CHANNELS.pkg);
        means("iptv", Arrays.asList(LAMPA, new App("com.example.channels", "Каналы", true)), "com.example.channels");
        means("live tv", Arrays.asList(PLAY, new App("com.example.m3u", "Smart IPTV")), "com.example.m3u");
        means("лампу", WITH_IPTV, LAMPA.pkg);
    }

    @ParameterizedTest
    @ValueSource(strings = {"кино", "плеер", "видеоплеер", "торренты", "люмен плей", "lumen play", "video player", "torrents"})
    void aPlayerIsLumenPlay(String said) { means(said, WITH_IPTV, PLAY.pkg); }
}
