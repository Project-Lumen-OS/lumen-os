// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.geometry;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.lumen.menu.ProjectorFeatures.LensPositions;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.menu.ResultKind;

/** The gate of what the network API moves: who has the motors, and the eye protection that comes up in the middle. */
public final class NetworkStepsTest {
    private final AtomicBoolean covered = new AtomicBoolean();

    @AfterEach
    void nothingRuns() { GeometryOwner.closed(this); }

    @Test
    void aMoveHasTheMotorsUntilItEnds() {
        Result r = NetworkSteps.run(covered::get, may -> {
            assertThat(GeometryOwner.isOpen(GeometryOwner.Tool.STEPS)).isTrue();
            assertThat(may.getAsBoolean()).isTrue();
            return Result.failed(null);
        });
        assertThat(r.kind).isEqualTo(ResultKind.FAILED);
        assertThat(GeometryOwner.busy()).isFalse();
        GeometryOwner.opened(GeometryOwner.Tool.ZOOM, this);
        assertThat(NetworkSteps.run(covered::get, may -> { throw new AssertionError("somebody has them"); }).reason).isEqualTo(LensPositions.SCREEN_OPEN);
    }

    @Test
    void underTheEyeProtectionNothingBegins() {
        covered.set(true);
        Result r = NetworkSteps.run(covered::get, may -> { throw new AssertionError("somebody is near the lens"); });
        assertThat(r.kind).isEqualTo(ResultKind.REFUSED);
        assertThat(r.reason).isEqualTo(LensPositions.EYE_PROTECTION);
        assertThat(GeometryOwner.busy()).isFalse();
    }

    /** Whatever the move makes of it, the answer says why. A call that was stopped does not go on when the person has gone. */
    @Test
    void aMoveThatIsStoppedStaysStoppedAndSaysSo() {
        Result r = NetworkSteps.run(covered::get, may -> {
            assertThat(may.getAsBoolean()).isTrue();
            covered.set(true);
            assertThat(may.getAsBoolean()).isFalse();
            covered.set(false);
            assertThat(may.getAsBoolean()).isFalse();
            return Result.done(null);
        });
        assertThat(r.kind).isEqualTo(ResultKind.REFUSED);
        assertThat(r.reason).isEqualTo(LensPositions.EYE_PROTECTION);
    }

    /** It came up after the last step: that one is done. */
    @Test
    void aMoveThatNeverHadToStopIsDone() {
        Result r = NetworkSteps.run(covered::get, may -> {
            assertThat(may.getAsBoolean()).isTrue();
            covered.set(true);
            return Result.done(null);
        });
        assertThat(r.kind).isEqualTo(ResultKind.DONE);
    }

    /** The steps ask on the thread of the vendor, the window is one of the main thread. */
    @Test
    void anotherThreadStopsItToo() {
        Result r = NetworkSteps.run(covered::get, may -> {
            covered.set(true);
            assertWithMessage("on the vendor's thread").that(elsewhere(may)).isFalse();
            return Result.done(null);
        });
        assertThat(r.reason).isEqualTo(LensPositions.EYE_PROTECTION);
    }

    private static boolean elsewhere(BooleanSupplier may) {
        AtomicBoolean got = new AtomicBoolean(true);
        Thread vendor = new Thread(() -> got.set(may.getAsBoolean()));
        vendor.start();
        try {
            vendor.join();
        } catch (InterruptedException e) {
            throw new AssertionError(e);
        }
        return got.get();
    }
}
