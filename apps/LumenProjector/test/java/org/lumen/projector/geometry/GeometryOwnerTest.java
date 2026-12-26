// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.geometry;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.lumen.projector.geometry.GeometryOwner.Tool.CORNERS;
import static org.lumen.projector.geometry.GeometryOwner.Tool.KEYSTONE;
import static org.lumen.projector.geometry.GeometryOwner.Tool.MEMORY;
import static org.lumen.projector.geometry.GeometryOwner.Tool.STEPS;
import static org.lumen.projector.geometry.GeometryOwner.Tool.ZOOM;

import java.io.IOException;
import java.lang.reflect.Field;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** One owner of the motors at a time. A screen gets them always, a move without a screen only when they are free. */
public final class GeometryOwnerTest {
    private static final Field KEYSTONE_RUNS = field();
    private final Object before = get();

    private static Field field() {
        try {
            Field f = GeometryOwner.class.getDeclaredField("sKeystone");
            f.setAccessible(true);
            return f;
        } catch (NoSuchFieldException e) {
            throw new AssertionError(e);
        }
    }

    private static Object get() {
        try {
            return KEYSTONE_RUNS.get(null);
        } catch (IllegalAccessException e) {
            throw new AssertionError(e);
        }
    }

    /** As the class is before a family has said how it sees an auto keystone. */
    @AfterEach
    public void asItWas() throws Exception { KEYSTONE_RUNS.set(null, before); }

    @Test
    public void untilAFamilySaysMoreNoAutoKeystoneRuns() {
        assertThat(GeometryOwner.keystoneRuns()).isFalse();
        assertThat(GeometryOwner.refusal()).isNull();
    }

    @Test
    public void aCardThatWasReplacedDoesNotCloseTheNewOne() {
        Object zoom = new Object(), corners = new Object();
        assertThat(GeometryOwner.busy()).isFalse();
        GeometryOwner.opened(ZOOM, zoom);
        assertThat(GeometryOwner.isOpen(ZOOM)).isTrue();
        GeometryOwner.opened(CORNERS, corners);
        GeometryOwner.closed(zoom);                                     // its window goes after the new one came
        assertThat(GeometryOwner.holds(corners)).isTrue();
        assertThat(GeometryOwner.isOpen(ZOOM)).isFalse();
        GeometryOwner.closed(corners);
        assertThat(GeometryOwner.busy()).isFalse();
    }

    @Test
    public void aMoveWithoutAScreenWaitsForAFreeMotor() {
        Object corners = new Object(), steps = new Object(), recall = new Object();
        GeometryOwner.opened(CORNERS, corners);
        assertThat(GeometryOwner.take(STEPS, steps)).isFalse();
        GeometryOwner.closed(corners);
        assertThat(GeometryOwner.take(STEPS, steps)).isTrue();
        assertThat(GeometryOwner.take(MEMORY, recall)).isFalse();
        assertThat(GeometryOwner.taken()).isTrue();
        assertThat(GeometryOwner.refusal()).isEqualTo(GeometryOwner.Refusal.LENS_MOVES);
        GeometryOwner.closed(recall);                                   // never had them
        assertThat(GeometryOwner.busy()).isTrue();
        GeometryOwner.closed(steps);
        assertThat(GeometryOwner.taken()).isFalse();
        assertThat(GeometryOwner.refusal()).isNull();
    }

    /** Another screen is no reason to refuse one: it closes. */
    @Test
    public void onlyAScreenIsReplaced() {
        Object zoom = new Object();
        GeometryOwner.opened(ZOOM, zoom);
        assertThat(GeometryOwner.refusal()).isNull();
        GeometryOwner.closed(zoom);
    }

    @Test
    public void anAutoKeystoneHasTheMotorsWhoeverStartedIt() {
        GeometryOwner.keystone(() -> true);                             // the vendor's own
        assertThat(GeometryOwner.refusal()).isEqualTo(GeometryOwner.Refusal.KEYSTONE);
        assertThat(GeometryOwner.taken()).isTrue();
        assertThat(GeometryOwner.take(KEYSTONE, this)).isFalse();
        GeometryOwner.keystone(() -> false);
        assertThat(GeometryOwner.take(KEYSTONE, this)).isTrue();
        assertThat(GeometryOwner.refusal()).isEqualTo(GeometryOwner.Refusal.KEYSTONE);
        GeometryOwner.closed(this);
    }

    /** The motor may still turn, so nothing else may move until the vendor took the stop. */
    @Test
    public void aLostStopKeepsTheMotors() throws Exception {
        boolean[] lost = {true};
        HeldMotor motor = new HeldMotor(new HeldMotor.Drive() {
            @Override public void start(int way) {}

            @Override public void stop() throws IOException { if (lost[0]) throw new IOException("lost"); }
        }, new OwedCalls(new OwedCalls.Memory(), (key, e) -> { }).mark("motor"), HeldMotor.Written.AFTER_THE_START);
        GeometryOwner.add(motor);
        motor.press(0);
        assertThrows(IOException.class, motor::stop);
        assertThat(GeometryOwner.taken()).isTrue();
        lost[0] = false;
        motor.timeUp();
        assertThat(GeometryOwner.taken()).isFalse();
    }
}
