// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.signal;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.util.EnumSet;
import java.util.Set;

import org.junit.jupiter.api.Test;

/**
 * The "Video" line of the apps card: the size and the frame rate of the film an app plays, from the vendor's
 * getVideoInfo, the rate in mHz, shown only under fresh playback evidence and never stale. Measured on the maintainer's Flagship
 * (Live, Lumen Play): the rate follows the file (23976 then 24000 in one app, one mode, with the panel timing 119 and
 * Android 60 unchanged); on Home the read is invalid while the panel timing still says 119 for a moment; playing is
 * not told by the motion smoothing's FD boost read (161), so it plays no part here.
 */
public final class LocalVideoTest {
    private static final Set<SignalItem> ITEMS = EnumSet.of(SignalItem.HDMI_INFO, SignalItem.CHIP_RATE, SignalItem.SCREEN,
            SignalItem.VIDEO, SignalItem.PANEL);

    /** The apps on screen: Android at 1920x1080 60 Hz, the film's reads and the panel timing (its own age: SignalStateTest). */
    private static final class Apps {
        final LocalVideo film = new LocalVideo();
        Rate panel = Rate.NONE;

        /** The film in front now ({@code null} = nothing plays). */
        void playback(String id, long at) { film.playback(id, at); }

        void playback(boolean on, long at) { film.playback(on ? "org.example.player/1" : null, at); }

        /** One answer of the video read: {@code milli} (0 = invalid), asked at {@code asked}, answered at {@code at}. */
        void video(int milli, long asked, long at) { film.read(milli, null, asked, at); }

        /** The same with the size of the decoder's buffer. */
        void video(int milli, int width, int height, long at) { film.read(milli, FilmSize.of(width, height), at, at); }

        /** The card's rows at {@code now}. */
        String card(long now) { return card(now, ITEMS); }

        String card(long now, Set<SignalItem> items) {
            Shown v = new Shown();
            v.screenWidth = 1920; v.screenHeight = 1080; v.screenRate = Rate.centi(6000, 0);
            v.videoRate = Rate.milli(film.rate(now));
            FilmSize size = film.size(now);
            if (size != null) { v.videoWidth = size.width(); v.videoHeight = size.height(); }
            v.panelRate = panel;
            return v.sheet(items, SignalTest.WORDS).cardRows.toString();
        }
    }

    private static final String SCREEN_ROW = "r_screen = 1920\u00d71080 @ hz|60";

    @Test
    void aRateShowsOnlyAfterTwoAgreeingReadsUnderPlaybackEvidence() {
        Apps v = new Apps();
        assertWithMessage("nothing read yet: unknown, never Android's 60")
                .that(v.card(0)).isEqualTo("[r_video = unknown, " + SCREEN_ROW + ", r_panel = unknown]");
        v.playback(true, 1000);
        v.video(23976, 1000, 1010);
        assertWithMessage("one read is not enough").that(v.card(1100)).contains("r_video = unknown");
        v.playback(true, 3000);
        v.video(23976, 3000, 3010);
        assertWithMessage("two reads in a row: the film's rate, with the language's decimal sign")
                .that(v.card(3100)).contains("r_video = fps|23,976");
        assertWithMessage("a model whose data lists no video row has none")
                .that(v.card(3100, EnumSet.of(SignalItem.SCREEN)))
                .isEqualTo("[]");
    }

    @Test
    void anotherFileInTheSameAppAndModeNeverKeepsTheOldRate() {
        Apps v = new Apps();
        v.playback(true, 1000);
        v.panel = Rate.wholeHz(119);
        v.video(23976, 1000, 1010);
        v.playback(true, 3000);
        v.video(23976, 3000, 3010);
        assertWithMessage("first file").that(v.card(3100)).contains("r_video = fps|23,976");
        // the app, Android's 60 and the panel timing 119 stay; the second file reads 24000
        v.playback(true, 5000);
        v.panel = Rate.wholeHz(119);
        v.video(24000, 5000, 5010);
        String one = v.card(5100);
        assertWithMessage("one read of the new rate: unknown, not the old 23.976 (" + one + ")")
                .that(one).contains("r_video = unknown");
        assertWithMessage("the panel timing is its own line").that(one).contains("r_panel = hz|119");
        v.playback(true, 7000);
        v.video(24000, 7000, 7010);
        String two = v.card(7100);
        assertWithMessage("confirmed: the new rate (" + two + ")").that(two).contains("r_video = fps|24");
        assertWithMessage("never the old one again").that(two).doesNotContain("23,976");
    }

    @Test
    void homeOrAnInvalidReadClearsTheRateBeforeThePanelTimingChanges() {
        Apps v = new Apps();
        v.playback(true, 1000);
        v.video(24000, 1000, 1010);
        v.playback(true, 3000);
        v.video(24000, 3000, 3010);
        v.panel = Rate.wholeHz(119);
        assertWithMessage("playing").that(v.card(3100)).contains("r_video = fps|24");
        // Home: no playback, the read is invalid, the panel timing still reads 119 for a moment
        v.playback(false, 4000);
        v.video(0, 4000, 4010);
        v.panel = Rate.wholeHz(119);
        String home = v.card(4100);
        assertWithMessage("Home: the rate is gone at once (" + home + ")").that(home).contains("r_video = unknown");
        assertWithMessage("while the panel timing still says 119").that(home).contains("r_panel = hz|119");
        v.panel = Rate.wholeHz(120);
        assertWithMessage("later the panel timing is 120, the video stays unknown")
                .that(v.card(6100)).isEqualTo("[r_video = unknown, " + SCREEN_ROW + ", r_panel = hz|120]");
        // the same invalid read while an old session still says playing: also unknown at once
        v.playback(true, 7000);
        v.video(24000, 7000, 7010);
        v.playback(true, 9000);
        v.video(24000, 9000, 9010);
        assertWithMessage("a film again").that(v.card(9100)).contains("r_video = fps|24");
        v.video(0, 9500, 9510);
        assertWithMessage("invalid while evidence lingers").that(v.card(9600)).contains("r_video = unknown");
    }

    @Test
    void aLateOldAnswerNeverOverwritesANewerOne() {
        Apps v = new Apps();
        v.playback(true, 1000);
        v.video(24000, 1000, 1010);
        v.playback(true, 3000);
        v.video(24000, 3000, 3010);
        assertWithMessage("playing").that(v.card(3100)).contains("r_video = fps|24");
        v.playback(true, 12000);
        v.video(0, 12000, 12100);                       // Home's invalid read, asked at 12000
        assertWithMessage("cleared").that(v.card(12200)).contains("r_video = unknown");
        v.video(24000, 11000, 12300);                   // two answers to older questions arrive late
        v.video(24000, 11500, 12350);
        assertWithMessage("late answers of the old film are dropped").that(v.card(12400)).contains("r_video = unknown");
    }

    @Test
    void answersToRequestsInTheSameMillisecondAreNotOlder() {
        Apps v = new Apps();
        v.playback(true, 1000);
        v.video(24000, 1100, 1110);
        v.video(24000, 1100, 1120);
        assertWithMessage("the second answer can confirm even when the recorded request times are equal")
                .that(v.card(1120)).contains("r_video = fps|24");
    }

    @Test
    void playbackEvidenceIsFreshThroughTheLastMillisecond() {
        Apps v = new Apps();
        v.playback(true, 1000);
        v.video(23976, 1000, 1010);
        v.video(23976, 2400, 2500);
        assertWithMessage("at 1500 ms of evidence age, the answer can confirm and the rate can still be shown")
                .that(v.card(2500)).contains("r_video = fps|23,976");
        assertWithMessage("one millisecond later the playback evidence has expired")
                .that(v.card(2501)).contains("r_video = unknown");
    }

    @Test
    void aConfirmedReadExpiresEvenIfPlaybackEvidenceIsStillFresh() {
        Apps v = new Apps();
        v.playback(true, 1000);
        v.video(24000, 1000, 1010);
        v.video(24000, 1500, 1510);
        v.playback(true, 6500);
        assertWithMessage("5000 ms after confirmation the rate is still fresh")
                .that(v.card(6510)).contains("r_video = fps|24");
        assertWithMessage("current playback alone cannot keep an expired rate")
                .that(v.card(6511)).contains("r_video = unknown");
    }

    @Test
    void aPauseOrAResumeNeverCountsAnAnswerAskedBeforeIt() {
        Apps v = new Apps();
        v.playback(true, 1000);
        v.video(24000, 1000, 1010);
        v.playback(true, 1500);
        v.video(24000, 1500, 1510);
        assertWithMessage("playing").that(v.card(1600)).contains("r_video = fps|24");
        v.playback(false, 2000);
        assertWithMessage("pause: unknown at once").that(v.card(2000)).contains("r_video = unknown");
        v.playback(true, 3000);                          // resumed
        assertWithMessage("resumed: the old rate does not come back by itself").that(v.card(3000)).contains("r_video = unknown");
        v.video(24000, 2500, 3100);                     // asked while paused
        v.video(24000, 2600, 3200);
        assertWithMessage("answers asked before the resume do not count").that(v.card(3300)).contains("r_video = unknown");
        v.video(24000, 3300, 3310);
        v.video(24000, 3800, 3810);
        v.playback(true, 3900);
        assertWithMessage("answers asked after it do").that(v.card(4000)).contains("r_video = fps|24");
        assertWithMessage("evidence that stops coming expires the rate (no tick for 2 s)")
                .that(v.card(4000 + LocalVideo.EVIDENCE_MS + 1)).contains("r_video = unknown");
    }

    @Test
    void onlyMeasuredRatesAndOnlyOkAnswersShow() {
        Apps v = new Apps();
        v.playback(true, 1000);
        v.video(60000, 1000, 1010);                     // what the vendor says with nothing playing: ok and 60000
        v.playback(true, 3000);
        v.video(60000, 3000, 3010);
        assertWithMessage("the idle default is never a film's rate").that(v.card(3100)).contains("r_video = unknown");
        v.video(0, 3500, 3510);
        assertWithMessage("a failed read").that(v.card(3600)).contains("r_video = unknown");
        Apps w = new Apps();
        w.playback(true, 1000);
        w.video(24000, 1000, 1010);
        w.film.failed();
        w.playback(true, 1500);
        w.video(24000, 1500, 1510);
        assertWithMessage("a read that failed as a whole drops what it had").that(w.card(1600)).contains("r_video = unknown");
    }

    @Test
    void aFilmAtARateNobodyMeasuredHasItsSizeAlone() {
        Apps v = new Apps();
        v.video(60000, 1920, 1080, 500);                // the idle answer, ok as ever
        v.video(60000, 1920, 1080, 900);
        assertWithMessage("nothing plays").that(v.card(950)).contains("r_video = unknown");
        v.playback(true, 1000);
        v.video(50000, 3840, 2176, 1000);
        assertWithMessage("one read is not enough").that(v.card(1000)).contains("r_video = unknown");
        assertWithMessage("it is asked again soon").that(v.film.pending()).isTrue();
        v.video(50000, 3840, 2176, 1500);
        assertThat(v.card(1500)).startsWith("[r_video = 3840\u00d72160, ");
        assertWithMessage("no rate to wait for").that(v.film.pending()).isFalse();
        v.playback(false, 2000);
        assertWithMessage("paused or left").that(v.card(2000)).contains("r_video = unknown");
        v.playback(true, 2500);
        assertWithMessage("the size does not come back by itself").that(v.card(2500)).contains("r_video = unknown");
    }

    /** A film from the network changes its size on the way. */
    @Test
    void theSizeAndTheRateDoNotWaitForEachOther() {
        Apps v = new Apps();
        v.playback(true, 1000);
        v.video(24000, 1920, 1088, 1000);
        v.video(24000, 1920, 1088, 1500);
        assertThat(v.card(1500)).startsWith("[r_video = 1920\u00d71080 @ fps|24, ");
        v.video(24000, 3840, 2176, 2000);
        assertWithMessage("never the old size, and the rate stays").that(v.card(2000)).startsWith("[r_video = fps|24, ");
        v.video(24000, 3840, 2176, 2500);
        assertThat(v.card(2500)).startsWith("[r_video = 3840\u00d72160 @ fps|24, ");
        v.film.failed();
        assertWithMessage("a read that failed as a whole").that(v.card(2500)).contains("r_video = unknown");
    }

    @Test
    void theApplicationScreenIsNeverTheVideoRateAndNeverOverHdmi() {
        Apps v = new Apps();
        assertWithMessage("Android's 60 Hz is its own line, the video stays unknown")
                .that(v.card(0)).isEqualTo("[r_video = unknown, " + SCREEN_ROW + ", r_panel = unknown]");
        // an HDMI input: the video row does not exist, whatever a stale local rate says
        Shown h = SignalTest.full();
        h.videoRate = Rate.milli(24000);
        h.videoWidth = 3840;
        h.videoHeight = 2160;
        h.panelRate = Rate.wholeHz(119);
        SignalSheet s = h.sheet(ITEMS, SignalTest.WORDS);
        assertWithMessage("over HDMI no video row").that(s.valueRows().toString()).doesNotContain("r_video");
        assertWithMessage("over HDMI no panel row").that(s.valueRows().toString()).doesNotContain("r_panel");
        assertWithMessage("over HDMI the input rate stays the input's read").that(s.big).isEqualTo("3840\u00d72160 @ hz|23,976");
        // the apps-only reads are never due over HDMI, and both are due over the apps
        SignalBudget<SignalItem> b = new SignalBudget<>(SignalItem.HAL);
        Set<SignalItem> local = EnumSet.of(SignalItem.VIDEO, SignalItem.PANEL, SignalItem.HDMI_INFO);
        assertWithMessage("HDMI on screen: no local read").that(SignalTest.due(b, local, 0, PanelMode.COMPACT, true))
                .containsExactly(SignalItem.HDMI_INFO);
        assertWithMessage("apps on screen: the local reads").that(SignalTest.due(b, local, 5000, PanelMode.COMPACT, false))
                .containsExactly(SignalItem.VIDEO, SignalItem.PANEL);
    }

    @Test
    void theVideoReadIsAskedAgainSoonWhileARateWaitsForItsConfirmation() {
        Apps v = new Apps();
        v.playback(true, 1000);
        assertWithMessage("playback without a candidate is not waiting for confirmation").that(v.film.pending()).isFalse();
        v.video(23976, 1000, 1010);
        assertWithMessage("one read waits for the second").that(v.film.pending()).isTrue();
        v.video(23976, 1500, 1510);
        assertWithMessage("confirmed: nothing waits").that(v.film.pending()).isFalse();
    }

    @Test
    void aRateIsBoundToThePlaybackItWasReadFor() {
        Apps v = new Apps();
        v.playback("org.example.a/1", 1000);
        v.video(24000, 1000, 1010);
        v.playback("org.example.a/1", 3000);
        v.video(24000, 3000, 3010);
        assertWithMessage("the playback in front").that(v.card(3100)).contains("r_video = fps|24");
        // another app (or another session) takes over within one tick: the evidence never breaks, the playback differs
        v.playback("org.example.b/7", 3500);
        assertWithMessage("another playback: unknown at once, not the old rate").that(v.card(3500)).contains("r_video = unknown");
        v.video(24000, 3000, 3600);                     // the old question answers late
        assertWithMessage("a late answer of the old playback's question counts for nothing")
                .that(v.card(3700)).contains("r_video = unknown");
        v.playback("org.example.b/7", 4000);
        v.video(24000, 4000, 4010);
        v.playback("org.example.b/7", 6000);
        v.video(24000, 6000, 6010);
        assertWithMessage("its own two reads").that(v.card(6100)).contains("r_video = fps|24");
    }

    @Test
    void noPlaybackClearsAtOnceAndAnswersAskedDuringItNeverReturn() {
        Apps v = new Apps();
        v.playback("org.example.a/1", 1000);
        v.video(23976, 1000, 1010);
        v.playback("org.example.a/1", 3000);
        v.video(23976, 3000, 3010);
        assertWithMessage("shown").that(v.card(3100)).contains("r_video = fps|23,976");
        v.playback(null, 3200);                 // paused or left, music plays on elsewhere
        assertWithMessage("cleared at the very next tick").that(v.card(3200)).contains("r_video = unknown");
        v.video(23976, 3100, 3300);                     // the stale valid answer arrives late
        v.playback("org.example.a/1", 3500);             // resumed: a new run
        assertWithMessage("not even after the resume: it was asked before the run").that(v.card(3510)).contains("r_video = unknown");
    }
}
