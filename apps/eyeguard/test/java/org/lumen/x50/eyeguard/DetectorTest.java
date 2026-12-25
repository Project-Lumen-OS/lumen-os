// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.eyeguard;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.lumen.x50.eyeguard.Given.STARTED;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.lumen.hal.GmpfModel;

/** The vendor's program that looks for people, seen once a second: whether it runs, since when, and how often it has stopped. */
final class DetectorTest {
    private final Detector.Track d = new Detector.Track("hd_server2");

    /** It runs as this process from one moment to another, both seen. */
    private void runs(long from, long to, String pid) {
        for (long t = from; t < to; t += 1_000) d.observe(t, "running", pid, STARTED);
        d.observe(to, "running", pid, STARTED);
    }

    private void stops(long now) { d.observe(now, "restarting", "", STARTED); }

    /** Every model with a detector of its own needs it, and so does one that nobody knows. */
    @Test
    void theModelSaysWhichProgramItIs() {
        for (String model : new String[] {"G0111", "G0100", "H0061", "H0062", "H0063"}) {
            assertWithMessage(model).that(Detector.serviceOf(GmpfModel.of(model.toLowerCase(), model, ""))).isEqualTo("hd_server2");
        }
        for (String model : new String[] {"G0153", "G0155", "G0168", "G0169", "G0170", "G0171", "G0114", "G0115", "G0124", "G0125", "G0104", "G0109", "G0110"}) {
            assertWithMessage(model).that(Detector.serviceOf(GmpfModel.of(model.toLowerCase(), model, ""))).isEmpty();
        }
        assertThat(Detector.serviceOf(null)).isEqualTo("hd_server2");
        assertThat(new Detector.Track(null).service).isEqualTo("hd_server2");
        assertThat(d.inVendor()).isFalse();
        assertThat(new Detector.Track(" ").inVendor()).isTrue();
    }

    @Test
    void itsTimeBeginsAgainWithEachProcess() {
        assertThat(d.stableFor(1_000)).isEqualTo(-1);
        runs(20_000, 30_000, "1952");
        assertThat(d.stableFor(30_000)).isEqualTo(10_000);
        d.observe(31_000, "running", "1995", STARTED);
        assertThat(d.pid).isEqualTo("1995");
        assertThat(d.stableFor(35_000)).isEqualTo(4_000);
        stops(36_000);
        assertThat(d.pid).isEmpty();
        assertThat(d.stableFor(40_000)).isEqualTo(-1);
        d.observe(41_000, " running\n", " 1995 ", STARTED);                        // the same number again is another start
        assertThat(d.stableFor(41_000)).isEqualTo(0);
    }

    @Test
    void theFirstMomentOfTheClockIsATimeToo() {
        runs(0, 12_000, "2949");
        assertThat(d.stableFor(12_000)).isEqualTo(12_000);
        stops(13_000);
        assertThat(d.stopsSince(0)).isEqualTo(1);
    }

    @ParameterizedTest
    @CsvSource(value = {"running, ''", "running, 0", "running, NULL", "running, 12a", "running, -5", "stopped, 812", "restarting, 812", "'', 812", "NULL, 812"}, nullValues = "NULL")
    void onlyAProcessThatRunsIsOne(String service, String pid) {
        d.observe(20_000, service, pid, "");
        d.observe(40_000, service, pid, "0");
        d.observe(41_000, service, pid, null);
        d.observe(42_000, service, pid, "x");
        assertThat(d.stableFor(42_000)).isEqualTo(-1);
        assertThat(d.started).isFalse();
        d.observe(43_000, service, pid, " 1\n");
        assertThat(d.started).isTrue();
    }

    @Test
    void aProcessThatRunsHasStarted() {
        d.observe(20_000, "running", "2949", "");
        assertThat(d.started).isTrue();
    }

    /** The first starts of a boot often end early, which is as on the stock. */
    @Test
    void whatEndsBeforeItEverRanWellIsNoStop() {
        runs(20_000, 31_999, "1952");
        stops(32_000);
        runs(35_000, 46_000, "1995");
        runs(47_000, 58_000, "2093");
        assertThat(d.stopsSince(0)).isEqualTo(0);
        d.observe(59_000, "running", "2093", STARTED);                             // 12 s
        d.observe(60_000, "running", "2200", STARTED);
        assertThat(d.stopsSince(0)).isEqualTo(1);
        assertThat(d.notSteady(61_000, 0)).isEqualTo(BlankCause.DETECTOR_RESTARTED);
    }

    /** What never ran well promises nothing. */
    @Test
    void withoutAStopNothingComesBackByItself() {
        d.observe(399_000, "running", "812", STARTED);
        assertThat(d.notSteady(400_000, 4_000)).isEqualTo(BlankCause.DETECTOR_UNSTEADY);
    }

    @Test
    void theThirdStopWithinTenMinutesIsALoop() {
        runs(20_000, 60_000, "100");
        stops(400_000);
        assertThat(d.notSteady(401_000, 4_000)).isEqualTo(BlankCause.DETECTOR_RESTARTED);
        runs(405_000, 409_000, "101");
        stops(410_000);
        stops(411_000);                                                            // still the same stop
        assertThat(d.stopsSince(400_000)).isEqualTo(2);
        assertThat(d.stopsSince(400_001)).isEqualTo(1);
        assertThat(d.notSteady(411_000, 4_000)).isEqualTo(BlankCause.DETECTOR_RESTARTED);
        runs(415_000, 999_000, "102");
        d.observe(1_000_000, "running", "103", STARTED);
        assertThat(d.notSteady(1_000_000, 4_000)).isEqualTo(BlankCause.DETECTOR_UNSTEADY);
        assertThat(d.notSteady(1_000_001, 4_000)).isEqualTo(BlankCause.DETECTOR_RESTARTED);     // the first one is more than ten minutes ago
    }

    /** It keeps the newest three. */
    @Test
    void aLoopThatEndedLongAgoIsForgotten() {
        runs(20_000, 60_000, "100");
        for (int i = 1; i <= 3; i++) d.observe(60_000 + i * 10_000, "running", "10" + i, STARTED);
        assertThat(d.stopsSince(70_000)).isEqualTo(3);
        d.observe(100_000, "running", "104", STARTED);
        assertThat(d.stopsSince(0)).isEqualTo(3);
        assertThat(d.stopsSince(80_001)).isEqualTo(2);
        d.observe(1_200_000, "running", "105", STARTED);
        assertThat(d.notSteady(1_201_000, 4_000)).isEqualTo(BlankCause.DETECTOR_RESTARTED);
    }

    /** 30 s to start and 12 s to settle: after that the picture does not come back by itself. */
    @Test
    void aStopThatLastsPromisesNothing() {
        runs(20_000, 60_000, "300");
        stops(400_000);
        assertThat(d.notSteady(442_000, 4_000)).isEqualTo(BlankCause.DETECTOR_RESTARTED);
        assertThat(d.notSteady(442_001, 4_000)).isEqualTo(BlankCause.DETECTOR_UNSTEADY);
    }

    /** Switched off, the vendor stops it itself. */
    @Test
    void aStopFromBeforeTheSwitchOnIsNone() {
        runs(20_000, 60_000, "400");
        stops(120_000);
        assertThat(d.notSteady(130_000, 120_000)).isEqualTo(BlankCause.DETECTOR_RESTARTED);
        assertThat(d.notSteady(130_000, 120_001)).isEqualTo(BlankCause.DETECTOR_UNSTEADY);
        runs(210_000, 260_000, "402");
        d.observe(261_000, "running", "403", STARTED);
        d.observe(262_000, "running", "404", STARTED);
        assertThat(d.notSteady(262_000, 4_000)).isEqualTo(BlankCause.DETECTOR_UNSTEADY);
        assertThat(d.notSteady(262_000, 200_000)).isEqualTo(BlankCause.DETECTOR_RESTARTED);
    }
}
