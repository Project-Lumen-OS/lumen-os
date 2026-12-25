// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.lumen.core.UiRefresh.Mode;

/** When Lumen's own screens run at 120 Hz: on a stock that does it, with its panel at 120 Hz, and never with a film or a game in front. */
public final class UiRefreshTest {
    private static final String HOME = "org.lumen.home/org.lumen.home.HomeActivity", PANEL = "org.lumen.panelapp/org.lumen.projector.ui.PanelActivity",
            COVER = "org.lumen.eyecover/org.lumen.eyecover.CoverActivity", FILM = "org.example.player/org.example.player.PlayerActivity";
    private static final Set<String> OVER = Set.of("org.lumen.panelapp", "org.lumen.eyecover");
    private static final Mode NOW = new Mode(3, 1920, 1080, 60.000004f);
    private static final List<Mode> FLAGSHIP = List.of(new Mode(1, 1920, 1080, 120.00001f), new Mode(2, 1920, 1080, 100f), NOW, new Mode(4, 1920, 1080, 50f));

    private static int rate(String flag, int timing, List<Mode> modes, String... tops) {
        return UiRefresh.request(flag, timing, Arrays.asList(tops), OVER, UiRefresh.screens(), modes, NOW);
    }

    @Test
    void onlyLumensOwnScreensAreFast() {
        for (String fast : new String[] {HOME, "org.lumen.home/org.lumen.home.search.SearchActivity", "org.lumen.store/x.Y", "org.lumen.setup/x.Y", "com.android.tv.settings/x.Y", "org.lumen.files/org.lumen.files.ui.FilesActivity"}) {
            assertWithMessage(fast).that(rate("1", 120, FLAGSHIP, fast)).isEqualTo(120);
        }
        for (String other : new String[] {FILM, "org.lumen.files/org.lumen.files.open.PlayerActivity", "org.lumen.files/org.lumen.files.open.PhotoActivity", "org.lumen.miracast/x.Y", "org.lumen.airplay/x.Y",
                "org.lumen.tvinput/x.Y", "org.lumen.installer/x.Y", "org.lumen.home.evil/x.Y", "org.lumen.home", "/x", ""}) {
            assertWithMessage(other).that(rate("1", 120, FLAGSHIP, other)).isEqualTo(0);
        }
        assertThat(UiRefresh.listed(null, UiRefresh.screens())).isFalse();
        assertThat(UiRefresh.listed(HOME, null)).isFalse();
    }

    /** The menu over a film must not switch the display, and over the launcher it must not slow it down. */
    @Test
    void whatLiesOverTheScreenDecidesNothing() {
        assertThat(rate("1", 120, FLAGSHIP, PANEL, HOME)).isEqualTo(120);
        assertThat(rate("1", 120, FLAGSHIP, COVER, PANEL, HOME)).isEqualTo(120);
        assertThat(rate("1", 120, FLAGSHIP, null, "", "/x", HOME)).isEqualTo(120);
        assertThat(rate("1", 120, FLAGSHIP, PANEL, FILM, HOME)).isEqualTo(0);
        assertThat(rate("1", 120, FLAGSHIP, PANEL, COVER)).isEqualTo(0);
        assertThat(rate("1", 120, FLAGSHIP)).isEqualTo(0);
        assertThat(UiRefresh.front(null, OVER)).isNull();
        assertThat(UiRefresh.front(List.of(PANEL, COVER), OVER)).isNull();
        assertThat(UiRefresh.front(List.of(PANEL, HOME), null)).isEqualTo(PANEL);
    }

    @Test
    void theStockHasToDoItToo() {
        for (String flag : new String[] {null, "", "0", "true", " 1"}) assertWithMessage(flag).that(rate(flag, 120, FLAGSHIP, HOME)).isEqualTo(0);
        for (int timing : new int[] {0, 60, 100}) assertWithMessage("a panel at " + timing).that(rate("1", timing, FLAGSHIP, HOME)).isEqualTo(0);
    }

    @Test
    void theDisplayNeedsAModeOf120InItsSize() {
        assertThat(rate("1", 120, List.of(NOW), HOME)).isEqualTo(0);
        assertThat(rate("1", 120, List.of(NOW, new Mode(9, 3840, 2160, 120f), new Mode(8, 1920, 1200, 120f)), HOME)).isEqualTo(0);
        assertThat(UiRefresh.target(FLAGSHIP, NOW).id).isEqualTo(1);
        for (float hz : new float[] {119.88f, 119.5f, 120.5f}) assertWithMessage("" + hz).that(UiRefresh.target(List.of(new Mode(7, 1920, 1080, hz)), NOW).id).isEqualTo(7);
        for (float hz : new float[] {119.4f, 120.6f}) assertWithMessage("" + hz).that(UiRefresh.target(List.of(new Mode(7, 1920, 1080, hz)), NOW)).isNull();
        assertThat(UiRefresh.target(List.of(new Mode(6, 1920, 1080, 120f), new Mode(5, 1920, 1080, 120f), new Mode(7, 1920, 1080, 120f)), NOW).id).isEqualTo(5);
        assertThat(UiRefresh.target(null, NOW)).isNull();
        assertThat(UiRefresh.target(FLAGSHIP, null)).isNull();
        assertThat(UiRefresh.target(Collections.emptyList(), NOW)).isNull();
    }

    /** Nobody else writes 120, so one without a note is what a Core left there that is gone. */
    @Test
    void whatIsGivenBack() {
        assertThat(UiRefresh.before(120f)).isEqualTo(0f);
        assertThat(UiRefresh.before(0f)).isEqualTo(0f);
        assertThat(UiRefresh.before(60f)).isEqualTo(60f);
    }
}
