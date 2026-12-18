// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.signal;

import static com.google.common.truth.Truth.assertWithMessage;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

/**
 * The "Video" line of the apps card: the frame rate of the film an app plays, from the vendor's
 * getVideoInfo in mHz, shown only under fresh playback evidence and never stale. Measured on the maintainer's Flagship
 * (Live, Lumen Play): the rate follows the file (23976 then 24000 in one app, one mode, with the panel timing 119 and
 * Android 60 unchanged); on Home the read is invalid while the panel timing still says 119 for a moment; playing is
 * not told by the motion smoothing's FD boost read (161), so it plays no part here.
 */
public final class LocalVideoTest {
    private static final Set<SignalItem> ITEMS = EnumSet.of(SignalItem.HDMI_INFO, SignalItem.CHIP_RATE, SignalItem.SCREEN,
            SignalItem.VIDEO, SignalItem.PANEL);

    /** The apps on screen: Android at 1920x1080 60 Hz, nothing else known. */
    private static SignalValues apps() {
        SignalValues v = new SignalValues();
        v.port = 0;
        v.screenWidth = 1920; v.screenHeight = 1080; v.screenRateCenti = 6000;
        return v;
    }

    /** One answer of the video read: {@code milli} (0 = invalid), asked at {@code asked}, answered at {@code at}. */
    private static void video(SignalValues v, int milli, long asked, long at) {
        SignalValues fresh = new SignalValues();
        fresh.videoMilli = milli;
        v.merge(fresh, List.of(SignalItem.VIDEO), at, asked);
    }

    private static void panel(SignalValues v, int hz, long at) {
        SignalValues fresh = new SignalValues();
        fresh.panelHz = hz;
        v.merge(fresh, List.of(SignalItem.PANEL), at);
    }

    /** The card's rows at {@code now}. */
    private static String card(SignalValues v, long now) {
        v.tick(now);
        return SignalSheet.build(v, ITEMS, SignalTest.WORDS).cardRows.toString();
    }

    private static final String SCREEN_ROW = "r_screen = 1920\u00d71080 @ hz|60";

    @Test
    void aRateShowsOnlyAfterTwoAgreeingReadsUnderPlaybackEvidence() {
        SignalValues v = apps();
        assertWithMessage("nothing read yet: unknown, never Android's 60")
                .that(card(v, 0)).isEqualTo("[r_video = unknown, " + SCREEN_ROW + ", r_panel = unknown]");
        v.playback(true, 1000);
        video(v, 23976, 1000, 1010);
        assertWithMessage("one read is not enough").that(card(v, 1100)).contains("r_video = unknown");
        v.playback(true, 3000);
        video(v, 23976, 3000, 3010);
        assertWithMessage("two reads in a row: the film's rate, with the language's decimal sign")
                .that(card(v, 3100)).contains("r_video = fps|23,976");
        assertWithMessage("a model whose data lists no video row has none")
                .that(SignalSheet.build(v, EnumSet.of(SignalItem.SCREEN), SignalTest.WORDS).cardRows.toString())
                .isEqualTo("[" + SCREEN_ROW + "]");
    }

    @Test
    void anotherFileInTheSameAppAndModeNeverKeepsTheOldRate() {
        SignalValues v = apps();
        v.playback(true, 1000);
        panel(v, 119, 1000);
        video(v, 23976, 1000, 1010);
        v.playback(true, 3000);
        video(v, 23976, 3000, 3010);
        assertWithMessage("first file").that(card(v, 3100)).contains("r_video = fps|23,976");
        // the app, Android's 60 and the panel timing 119 stay; the second file reads 24000
        v.playback(true, 5000);
        panel(v, 119, 5000);
        video(v, 24000, 5000, 5010);
        String one = card(v, 5100);
        assertWithMessage("one read of the new rate: unknown, not the old 23.976 (" + one + ")")
                .that(one).contains("r_video = unknown");
        assertWithMessage("the panel timing is its own line").that(one).contains("r_panel = hz|119");
        v.playback(true, 7000);
        video(v, 24000, 7000, 7010);
        String two = card(v, 7100);
        assertWithMessage("confirmed: the new rate (" + two + ")").that(two).contains("r_video = fps|24");
        assertWithMessage("never the old one again").that(two).doesNotContain("23,976");
    }

    @Test
    void homeOrAnInvalidReadClearsTheRateBeforeThePanelTimingChanges() {
        SignalValues v = apps();
        v.playback(true, 1000);
        video(v, 24000, 1000, 1010);
        v.playback(true, 3000);
        video(v, 24000, 3000, 3010);
        panel(v, 119, 3010);
        assertWithMessage("playing").that(card(v, 3100)).contains("r_video = fps|24");
        // Home: no playback, the read is invalid, the panel timing still reads 119 for a moment
        v.playback(false, 4000);
        video(v, 0, 4000, 4010);
        panel(v, 119, 4010);
        String home = card(v, 4100);
        assertWithMessage("Home: the rate is gone at once (" + home + ")").that(home).contains("r_video = unknown");
        assertWithMessage("while the panel timing still says 119").that(home).contains("r_panel = hz|119");
        panel(v, 120, 6000);
        assertWithMessage("later the panel timing is 120, the video stays unknown")
                .that(card(v, 6100)).isEqualTo("[r_video = unknown, " + SCREEN_ROW + ", r_panel = hz|120]");
        // the same invalid read while an old session still says playing: also unknown at once
        v.playback(true, 7000);
        video(v, 24000, 7000, 7010);
        v.playback(true, 9000);
        video(v, 24000, 9000, 9010);
        assertWithMessage("a film again").that(card(v, 9100)).contains("r_video = fps|24");
        video(v, 0, 9500, 9510);
        assertWithMessage("invalid while evidence lingers").that(card(v, 9600)).contains("r_video = unknown");
    }

    @Test
    void aLateOldAnswerNeverOverwritesANewerOne() {
        SignalValues v = apps();
        v.playback(true, 1000);
        video(v, 24000, 1000, 1010);
        v.playback(true, 3000);
        video(v, 24000, 3000, 3010);
        assertWithMessage("playing").that(card(v, 3100)).contains("r_video = fps|24");
        v.playback(true, 12000);
        video(v, 0, 12000, 12100);                       // Home's invalid read, asked at 12000
        assertWithMessage("cleared").that(card(v, 12200)).contains("r_video = unknown");
        video(v, 24000, 11000, 12300);                   // two answers to older questions arrive late
        video(v, 24000, 11500, 12350);
        assertWithMessage("late answers of the old film are dropped").that(card(v, 12400)).contains("r_video = unknown");
    }

    @Test
    void answersToRequestsInTheSameMillisecondAreNotOlder() {
        SignalValues v = apps();
        v.playback(true, 1000);
        video(v, 24000, 1100, 1110);
        video(v, 24000, 1100, 1120);
        assertWithMessage("the second answer can confirm even when the recorded request times are equal")
                .that(card(v, 1120)).contains("r_video = fps|24");
    }

    @Test
    void playbackEvidenceIsFreshThroughTheLastMillisecond() {
        SignalValues v = apps();
        v.playback(true, 1000);
        video(v, 23976, 1000, 1010);
        video(v, 23976, 2400, 2500);
        assertWithMessage("at 1500 ms of evidence age, the answer can confirm and the rate can still be shown")
                .that(card(v, 2500)).contains("r_video = fps|23,976");
        assertWithMessage("one millisecond later the playback evidence has expired")
                .that(card(v, 2501)).contains("r_video = unknown");
    }

    @Test
    void aConfirmedReadExpiresEvenIfPlaybackEvidenceIsStillFresh() {
        SignalValues v = apps();
        v.playback(true, 1000);
        video(v, 24000, 1000, 1010);
        video(v, 24000, 1500, 1510);
        v.playback(true, 6500);
        assertWithMessage("5000 ms after confirmation the rate is still fresh")
                .that(card(v, 6510)).contains("r_video = fps|24");
        assertWithMessage("current playback alone cannot keep an expired rate")
                .that(card(v, 6511)).contains("r_video = unknown");
    }

    @Test
    void aPauseOrAResumeNeverCountsAnAnswerAskedBeforeIt() {
        SignalValues v = apps();
        v.playback(true, 1000);
        video(v, 24000, 1000, 1010);
        v.playback(true, 1500);
        video(v, 24000, 1500, 1510);
        assertWithMessage("playing").that(card(v, 1600)).contains("r_video = fps|24");
        v.playback(false, 2000);
        assertWithMessage("pause: unknown at once").that(card(v, 2000)).contains("r_video = unknown");
        v.playback(true, 3000);                          // resumed
        assertWithMessage("resumed: the old rate does not come back by itself").that(card(v, 3000)).contains("r_video = unknown");
        video(v, 24000, 2500, 3100);                     // asked while paused
        video(v, 24000, 2600, 3200);
        assertWithMessage("answers asked before the resume do not count").that(card(v, 3300)).contains("r_video = unknown");
        video(v, 24000, 3300, 3310);
        video(v, 24000, 3800, 3810);
        v.playback(true, 3900);
        assertWithMessage("answers asked after it do").that(card(v, 4000)).contains("r_video = fps|24");
        assertWithMessage("evidence that stops coming expires the rate (no tick for 2 s)")
                .that(card(v, 4000 + LocalVideo.EVIDENCE_MS + 1)).contains("r_video = unknown");
    }

    @Test
    void onlyMeasuredRatesAndOnlyOkAnswersShow() {
        SignalValues v = apps();
        v.playback(true, 1000);
        video(v, 60000, 1000, 1010);                     // what the vendor says with nothing playing: ok and 60000
        v.playback(true, 3000);
        video(v, 60000, 3000, 3010);
        assertWithMessage("the idle default is never a film's rate").that(card(v, 3100)).contains("r_video = unknown");
        video(v, 0, 3500, 3510);
        assertWithMessage("a failed read").that(card(v, 3600)).contains("r_video = unknown");
        SignalValues w = apps();
        w.playback(true, 1000);
        video(w, 24000, 1000, 1010);
        w.failed(List.of(SignalItem.VIDEO));
        w.playback(true, 1500);
        video(w, 24000, 1500, 1510);
        assertWithMessage("a read that failed as a whole drops what it had").that(card(w, 1600)).contains("r_video = unknown");
    }

    @Test
    void theApplicationScreenIsNeverTheVideoRateAndNeverOverHdmi() {
        SignalValues v = apps();
        assertWithMessage("Android's 60 Hz is its own line, the video stays unknown")
                .that(card(v, 0)).isEqualTo("[r_video = unknown, " + SCREEN_ROW + ", r_panel = unknown]");
        // an HDMI input: the video row does not exist, whatever a stale local rate says
        SignalValues h = SignalTest.full();
        h.videoMilli = 24000;
        h.panelHz = 119;
        SignalSheet s = SignalSheet.build(h, ITEMS, SignalTest.WORDS);
        assertWithMessage("over HDMI no video row").that(s.valueRows().toString()).doesNotContain("r_video");
        assertWithMessage("over HDMI no panel row").that(s.valueRows().toString()).doesNotContain("r_panel");
        assertWithMessage("over HDMI the input rate stays the 1/100 Hz read").that(s.big).isEqualTo("3840\u00d72160 @ hz|23,976");
        // the apps-only reads are never due over HDMI, and both are due over the apps
        SignalBudget b = new SignalBudget(EnumSet.of(SignalItem.VIDEO, SignalItem.PANEL, SignalItem.HDMI_INFO));
        assertWithMessage("HDMI on screen: no local read").that(b.due(0, PanelMode.COMPACT, true))
                .containsExactly(SignalItem.HDMI_INFO);
        assertWithMessage("apps on screen: the local reads").that(b.due(5000, PanelMode.COMPACT, false))
                .containsExactly(SignalItem.VIDEO, SignalItem.PANEL);
    }

    @Test
    void switchingTheSourceDropsEverythingTheOldOneToldAndLateAnswersOfIt() {
        SignalValues v = apps();
        v.playback(true, 1000);
        video(v, 24000, 1000, 1010);
        v.playback(true, 3000);
        video(v, 24000, 3000, 3010);
        panel(v, 119, 3010);
        v.switchSource(1);                                // HDMI 1
        v.width = 3840; v.height = 2160; v.rateCenti = 5994;
        v.switchSource(2);                                // HDMI 2: nothing of HDMI 1 stays
        assertWithMessage("no input rate of the old source").that(v.hasInput()).isFalse();
        assertWithMessage("no local rate or panel timing").that(v.videoMilli == 0 && v.panelHz == 0).isTrue();
        v.switchSource(0);                                // back to the apps: a new run, nothing from before
        assertWithMessage("back on the apps: unknown, not the old 24")
                .that(card(v, 3200)).isEqualTo("[r_video = unknown, " + SCREEN_ROW + ", r_panel = unknown]");
    }

    @Test
    void thePanelTimingExpiresWithoutNewReads() {
        SignalValues v = apps();
        panel(v, 119, 1000);
        assertWithMessage("fresh").that(card(v, 1100)).contains("r_panel = hz|119");
        assertWithMessage("still fresh at 5000 ms").that(card(v, 6000)).contains("r_panel = hz|119");
        assertWithMessage("old").that(card(v, 1000 + SignalValues.PANEL_MS + 1)).contains("r_panel = unknown");
        panel(v, 119, 7000);
        v.failed(List.of(SignalItem.PANEL));
        assertWithMessage("a failed read").that(card(v, 7100)).contains("r_panel = unknown");
    }

    @Test
    void theVideoReadIsAskedAgainSoonWhileARateWaitsForItsConfirmation() {
        SignalValues v = apps();
        v.playback(true, 1000);
        assertWithMessage("playback without a candidate is not waiting for confirmation").that(v.videoPending()).isFalse();
        video(v, 23976, 1000, 1010);
        assertWithMessage("one read waits for the second").that(v.videoPending()).isTrue();
        video(v, 23976, 1500, 1510);
        assertWithMessage("confirmed: nothing waits").that(v.videoPending()).isFalse();
    }

    @Test
    void aRateIsBoundToThePlaybackItWasReadFor() {
        SignalValues v = apps();
        v.playback("org.example.a/1", 1000);
        video(v, 24000, 1000, 1010);
        v.playback("org.example.a/1", 3000);
        video(v, 24000, 3000, 3010);
        assertWithMessage("the playback in front").that(card(v, 3100)).contains("r_video = fps|24");
        // another app (or another session) takes over within one tick: the evidence never breaks, the playback differs
        v.playback("org.example.b/7", 3500);
        assertWithMessage("another playback: unknown at once, not the old rate").that(card(v, 3500)).contains("r_video = unknown");
        video(v, 24000, 3000, 3600);                     // the old question answers late
        assertWithMessage("a late answer of the old playback's question counts for nothing")
                .that(card(v, 3700)).contains("r_video = unknown");
        v.playback("org.example.b/7", 4000);
        video(v, 24000, 4000, 4010);
        v.playback("org.example.b/7", 6000);
        video(v, 24000, 6000, 6010);
        assertWithMessage("its own two reads").that(card(v, 6100)).contains("r_video = fps|24");
    }

    @Test
    void noPlaybackClearsAtOnceAndAnswersAskedDuringItNeverReturn() {
        SignalValues v = apps();
        v.playback("org.example.a/1", 1000);
        video(v, 23976, 1000, 1010);
        v.playback("org.example.a/1", 3000);
        video(v, 23976, 3000, 3010);
        assertWithMessage("shown").that(card(v, 3100)).contains("r_video = fps|23,976");
        v.playback((String) null, 3200);                 // paused or left, music plays on elsewhere
        assertWithMessage("cleared at the very next tick").that(card(v, 3200)).contains("r_video = unknown");
        video(v, 23976, 3100, 3300);                     // the stale valid answer arrives late
        v.playback("org.example.a/1", 3500);             // resumed: a new run
        assertWithMessage("not even after the resume: it was asked before the run").that(card(v, 3510)).contains("r_video = unknown");
    }
}
