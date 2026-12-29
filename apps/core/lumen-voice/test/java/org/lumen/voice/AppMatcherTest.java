// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.voice;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.util.ArrayList;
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

    private static List<App> named(String... labels) {
        List<App> l = new ArrayList<>();
        for (int i = 0; i < labels.length; i++) l.add(new App("app" + (i + 1), labels[i]));
        return l;
    }

    /** A name that is no known one is compared with the labels: the whole label, its beginning, a part of it, or a letter that is not right. */
    @Test
    void aNameIsComparedWithTheLabels() {
        means("плекс", named("Plex Media"), "app1");
        means("плекс медиа", named("Plex"), "app1");
        means("plex", named("Plex Media Player"), "nothing");       // too much more than what was said
        means("plex", named("My Plex"), "app1");
        means("kion", named("My Kion"), "app1");                    // a part of it from four letters on
        means("ion", named("My Kion"), "nothing");
        means("plex", named("Super Mega Plex"), "nothing");
        means("амедиатека", named("Amediateka"), "app1");
        means("amediateka", named("Амедиатека"), "app1");
        means("амедиатика", named("Кинозал", "Амедиатека"), "app2");
        means("plex", named("Plox", "Plex TV", "Plex UK", "Plix"), "app2");   // the nearest, and of two such the first
        means("!", named("Plex"), "nothing");
        means("plex", named("***", "Plex"), "app2");
        means("plex", null, "nothing");
        means("plex", named(), "nothing");
    }

    @Test
    void allScriptsBecomeTheSameLetters() {
        assertThat(AppMatcher.latin("az AZ 09 `{/: é")).isEqualTo("azaz09");
        assertThat(AppMatcher.latin("абвгдеёжзийклмнопрстуфхцчшщъыьэюя")).isEqualTo(AppMatcher.latin("abvgdeezhziiklmnoprstufhtschshschyeyuya"));
        assertThat(AppMatcher.latin("youphwckxqeeooyc")).isEqualTo("iufvkkskiuik");
    }

    @Test
    void theDistanceCountsTheLettersThatDiffer() {
        assertThat(AppMatcher.distance("kitten", "sitting")).isEqualTo(3);
        assertThat(AppMatcher.distance("sitting", "kitten")).isEqualTo(3);
        assertThat(AppMatcher.distance("kino", "kino")).isEqualTo(0);
        assertThat(AppMatcher.distance("", "kino")).isEqualTo(4);
        assertThat(AppMatcher.distance("kino", "")).isEqualTo(4);
        assertThat(AppMatcher.distance("ok", "ko")).isEqualTo(2);
    }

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

    /** What a console calls itself on its input, against what is said in the room. */
    @Test
    void aDeviceIsFoundByItsName() {
        List<App> on = Arrays.asList(new App("1", "PlayStation 5"), new App("2", "Xbox Series X"), new App("3", "Apple TV"), new App("4", "Roku"));
        String[][] said = {{"плейстейшн", "1"}, {"playstation 5", "1"}, {"плойку", "1"}, {"xbox", "2"}, {"икс бокс", "2"}, {"эпл тв", "3"}, {"apple tv", "3"}, {"playstatoin 5", "1"}, {"roku", "4"}};
        for (String[] s : said) assertWithMessage(s[0]).that(AppMatcher.device(s[0], on).pkg).isEqualTo(s[1]);
        for (String none : new String[] {"nintendo", "тв", "five", "", "интерстеллар"}) assertWithMessage(none).that(AppMatcher.device(none, on)).isNull();
        assertThat(AppMatcher.device("xbox", Arrays.asList(new App("1", "")))).isNull();
    }
}
