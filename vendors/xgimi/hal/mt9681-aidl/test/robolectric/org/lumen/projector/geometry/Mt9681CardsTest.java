// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.geometry;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.Assert.assertThrows;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.os.Handler;

import java.io.IOException;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.menu.ResultKind;
import org.lumen.projector.R;
import org.lumen.projector.parts.corners.Mt9681Corners;
import org.lumen.projector.parts.rotation.Mt9681RotateIo;
import org.lumen.projector.parts.rotation.RotationHal;
import org.lumen.projector.parts.zoom.Mt9681Zoom;
import org.lumen.projector.parts.zoom.ZoomHal;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.util.ReflectionHelpers;

/** What the cards of the corners and of the rotation send to an MT9681 vendor, the stock's calls in the stock's order, and how the motors behind the cards stop. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = {NamedResources.class, NoVirtualDevices.class})
public final class Mt9681CardsTest implements InvocationHandler {
    private static final int TOP_SPEED = 3, BASIC = 0, RUNS = 0, OFF = 1;

    private final List<String> sent = new ArrayList<>();
    private final Set<String> lost = new HashSet<>();
    private int option = BASIC;
    private int[] game = {OFF, 1, 0};
    private boolean moveAk = true;
    private float[] angles = {-10f, 10f, 1.5f, 0f};
    private Keystone.Grid grid = grid(0, 0, 3839, 0, 3839, 2159, 0, 2159);

    private static Keystone.Grid grid(int... xy) {
        Keystone.Grid g = new Keystone.Grid(Keystone.MODE_FOUR_POINT);
        Arrays.fill(g.x, 7);                                                      // the points that are no corners
        for (int i = 0; i < 4; i++) {
            g.x[Keystone.CORNER[i]] = xy[2 * i];
            g.y[Keystone.CORNER[i]] = xy[2 * i + 1];
        }
        return g;
    }

    @Override public Object invoke(Object proxy, Method m, Object[] args) throws Throwable {
        String call = m.getName() + (args == null ? "" : text(args));
        sent.add(call);
        if (lost.contains(call)) throw new IOException("lost");
        switch (m.getName()) {
            case "gameOption": return option;
            case "gameProp": return game;
            case "moveAk": return moveAk;
            case "keystoneGet": return grid.copy();
            case "keystoneApply": grid = ((Keystone.Grid) args[0]).copy(); return true;
            case "rotationInfo": return angles;
            default:
        }
        if (m.getReturnType() == int.class) return 0;
        return m.getReturnType() == boolean.class ? true : null;
    }

    private static String text(Object[] args) {
        if (!(args[0] instanceof Keystone.Grid)) return Arrays.toString(args);
        return Arrays.toString(Keystone.corners((Keystone.Grid) args[0]));
    }

    private <T> T vendor(Class<T> hal) { return hal.cast(Proxy.newProxyInstance(hal.getClassLoader(), new Class<?>[] {hal}, this)); }

    private List<String> sent() {
        List<String> out = new ArrayList<>(sent);
        sent.clear();
        return out;
    }

    @Before public void aProjector() {
        NamedResources.use(R.class);
        GeometryOwed.install(new OwedCalls(new OwedCalls.Memory(), (key, e) -> { }));
        ReflectionHelpers.<List<?>>getStaticField(MotorThread.class, "ALL").clear();              // the motors of the process of another test
    }

    // ------------------------------------------------------------------ the corners
    private int refused;

    private CornerSession corners() {
        CornersIo io = new Mt9681Corners(vendor(GeometryHal.class));
        CardVendor<CornersIo> thread = new CardVendor<CornersIo>() {
            @Override public boolean ready() { return true; }

            @Override public boolean run(Job<CornersIo> job) {
                try {
                    job.run(io);
                } catch (Exception e) {
                    throw new AssertionError(e);
                }
                return true;
            }
        };
        return new CornerSession(thread, new CornerSession.Card() {
            @Override public void changed() { }

            @Override public void refused(CornerSession.Why why, int rule) { refused = rule; }

            @Override public void failed(CornerSession.Why why) { throw new AssertionError(why); }

            @Override public void resetFirst(CornerSession.Why why) { throw new AssertionError(why); }

            @Override public void limit() { }

            @Override public void reset() { }

            @Override public void saved() { }
        }, () -> 1, ms -> { }, line -> { });
    }

    @Test public void aSessionOfTheCornersIsTheOneOfTheStock() {
        CornerSession s = corners();
        s.start();
        assertThat(sent()).containsExactly("gameOption", "pushPullScreenState[1]", "moveAk", "moveAkTriggerSet[false]", "keystoneGet").inOrder();
        s.key();
        s.move(Way.RIGHT, 0);
        assertThat(sent()).containsExactly("kstPrepare[true, 0]", "keystoneCheck[6, 0, 3839, 0, 3839, 2159, 0, 2159]",
                "keystoneApply[6, 0, 3839, 0, 3839, 2159, 0, 2159]", "keystoneGet", "keystoneGet").inOrder();
        s.close(() -> { });
        assertThat(sent()).containsExactly("keystoneGet", "kstPrepare[false, 0]", "moveAkTriggerSet[true]", "pushPullScreenState[0]").inOrder();
    }

    /** The network API: the session of the stock around one move, by pixels. */
    @Test public void aStepOfTheNetworkApiIsOneSessionOfTheCorners() {
        CornersIo io = new Mt9681Corners(vendor(GeometryHal.class));
        List<CardVendor.Job<CornersIo>> queue = new ArrayList<>();
        CardVendor<CornersIo> thread = new CardVendor<CornersIo>() {
            @Override public boolean ready() { return true; }

            @Override public boolean run(Job<CornersIo> job) {
                queue.add(job);
                if (queue.size() > 1) return true;                                // a job asks for the next one
                for (; !queue.isEmpty(); queue.remove(0)) {
                    try {
                        queue.get(0).run(io);
                    } catch (Exception e) {
                        throw new AssertionError(e);
                    }
                }
                return true;
            }
        };
        CornerSteps steps = new CornerSteps(() -> thread, id -> "rule", () -> false, () -> 1, ms -> { }, line -> { });
        assertThat(steps.cornerStep("top_right", "left", 4).kind).isEqualTo(ResultKind.DONE);
        assertThat(sent()).containsExactly("gameOption", "pushPullScreenState[1]", "moveAk", "moveAkTriggerSet[false]", "keystoneGet", "kstPrepare[true, 0]",
                "keystoneCheck[0, 0, 3835, 0, 3839, 2159, 0, 2159]", "keystoneApply[0, 0, 3835, 0, 3839, 2159, 0, 2159]", "keystoneGet", "keystoneGet", "keystoneGet",
                "keystoneGet", "kstPrepare[false, 0]", "moveAkTriggerSet[true]", "pushPullScreenState[0]").inOrder();
        assertThat(steps.corners().x).isEqualTo(new int[] {0, 3835, 3839, 0});
        assertThat(grid.x[80]).isEqualTo(7);
        assertThat(GeometryOwner.busy()).isFalse();
    }

    /** The vendor's grid has 81 points: those that are no corners go back as they came. */
    @Test public void theOtherPointsOfTheGridStay() {
        CornerSession s = corners();
        s.start();
        s.move(Way.DOWN, 0);
        assertThat(grid.y[Keystone.CORNER[Corners.TL]]).isEqualTo(3);
        assertThat(grid.x[80]).isEqualTo(7);
        assertThat(grid.y[80]).isEqualTo(0);
    }

    @Test public void theResetIsTheOneOfTheCornersAlone() {
        CornerSession s = corners();
        s.start();
        sent();
        s.key();
        s.reset();
        assertThat(sent()).containsExactly("kstPrepare[true, 0]", "keystoneReset", "keystoneMode", "keystoneGet", "keystoneGet", "keystoneGet").inOrder();
    }

    @Test public void inATopSpeedGameNothingIsOpened() {
        option = TOP_SPEED;
        game = new int[] {RUNS, 1, TOP_SPEED};
        CornerSession s = corners();
        s.start();
        s.close(() -> { });
        assertThat(sent()).containsExactly("gameOption", "gameProp").inOrder();
        assertThat(refused).isEqualTo(R.string.game_fast_keystone);
    }

    // ------------------------------------------------------------------ the rotation
    @Test public void aSessionOfTheRotationIsTheOneOfTheStock() throws Exception {
        Mt9681RotateIo r = new Mt9681RotateIo(vendor(RotationHal.class));
        assertThat(r.refusal()).isEqualTo(0);
        assertThat(r.open("rotation")).isTrue();
        assertThat(r.rotation()[2]).isEqualTo(1.5f);
        assertThat(r.rotate(true, 0.5f)).isTrue();
        assertThat(r.rotate(false, 2f)).isTrue();
        assertThat(r.close("rotation", true)).isTrue();
        assertThat(sent()).containsExactly("gameOption", "pushPullScreenState[1]", "moveAk", "moveAkTriggerSet[false]", "rotationInfo", "kstPrepare[true, 0]",
                "rotate[5, 0.5]", "rotate[6, 2.0]", "pushPullScreenState[0]", "moveAkTriggerSet[true]", "kstPrepare[false, 0]").inOrder();
    }

    /** The way back to an angle that another app left is no whole number of steps, and the vendor's client refuses anything else. */
    @Test public void theVendorTurnsByHalfDegreesOnly() throws Exception {
        Mt9681RotateIo r = new Mt9681RotateIo(vendor(RotationHal.class));
        r.open("rotation");
        sent();
        assertThat(r.rotate(false, 1.4999f)).isTrue();
        assertThat(r.rotate(true, 0.2f)).isTrue();
        assertThat(sent()).containsExactly("kstPrepare[true, 0]", "rotate[6, 1.5]").inOrder();
    }

    @Test public void anglesThatMakeNoDialAreRefused() {
        Mt9681RotateIo r = new Mt9681RotateIo(vendor(RotationHal.class));
        for (float[] bad : new float[][] {null, {0f, 0f}, {-10f, 10f, 11f, 0f}, {-60f, 60f, 0f, 0f}, {Float.NaN, 10f, 0f, 0f}}) {
            angles = bad;
            assertThat(r.badReply(assertThrows(IllegalStateException.class, r::rotation))).isTrue();
        }
    }

    /** What did not go through is still owed, and the next process sends it. */
    @Test public void aLostClosingCallStaysOwed() throws Exception {
        Mt9681RotateIo r = new Mt9681RotateIo(vendor(RotationHal.class));
        r.open("rotation");
        lost.add("pushPullScreenState[0]");
        assertThat(r.close("rotation", false)).isFalse();
        assertThat(GeometryOwed.owed(GeometryOwed.SCREEN)).isTrue();
        assertThat(GeometryOwed.owed(GeometryOwed.MOVE_AK)).isFalse();
    }

    // ------------------------------------------------------------------ the motors behind the cards

    /** The vendor has no end of its own for a held arrow: a key up that never came is replaced by the timer. */
    @Test public void aLensWhoseKeyUpNeverCameIsStoppedByItsTimer() {
        Mt9681Zoom zoom = new Mt9681Zoom(vendor(ZoomHal.class), 1, line -> { });
        zoom.timer(Mt9681Card.motor(zoom.motor(), "lens shift", zoom::timeUp)::arm);
        Mt9681Card<ZoomIo> card = new Mt9681Card<>(zoom);
        ShadowLooper thread = shadowOf(((Handler) ReflectionHelpers.getStaticField(Mt9681Card.class, "HAL")).getLooper());
        card.run(io -> io.shift().press(Way.UP, false));
        thread.idle();
        sent();
        for (int i = 0; i < 5; i++) {
            thread.idleFor(Duration.ofMillis(500));
            card.run(io -> io.shift().press(Way.UP, true));
            thread.idle();
        }
        assertThat(sent()).isEmpty();
        lost.add("shiftMove[5]");
        thread.idleFor(Duration.ofMillis(750));
        assertThat(sent()).containsExactly("shiftMove[5]");
        lost.clear();
        thread.idleFor(Duration.ofMillis(250));
        assertThat(sent()).containsExactly("shiftMove[5]", "shiftCompensation").inOrder();
        thread.idleFor(Duration.ofMillis(60_000));
        assertThat(sent()).isEmpty();
    }

    /** The vendor takes no call for an hour: the tries end after two minutes, and the lens gets its stop and its compensation when the vendor is back. */
    @Test public void aStopThatNobodyTakesWaitsForTheNextReason() {
        Mt9681Zoom zoom = new Mt9681Zoom(vendor(ZoomHal.class), 1, line -> { });
        zoom.timer(Mt9681Card.motor(zoom.motor(), "lens shift", zoom::timeUp)::arm);
        ShadowLooper thread = shadowOf(((Handler) ReflectionHelpers.getStaticField(Mt9681Card.class, "HAL")).getLooper());
        new Mt9681Card<ZoomIo>(zoom).run(io -> io.shift().press(Way.UP, false));
        thread.idle();
        lost.add("shiftMove[5]");
        thread.idleFor(Duration.ofMinutes(3));
        sent();
        thread.idleFor(Duration.ofHours(1));
        assertThat(sent()).isEmpty();
        lost.clear();
        MotorThread.stopAll("the vendor is there");
        thread.idle();
        assertThat(sent()).containsExactly("shiftMove[5]", "shiftCompensation").inOrder();
        assertThat(zoom.motor().running()).isFalse();
    }

    @Test public void noPageOpensUnderAnAutoKeystoneOrAMovingLens() {
        Application app = RuntimeEnvironment.getApplication();
        assertThat(Mt9681Card.refused(app)).isFalse();
        GeometryOwner.keystone(() -> true);
        assertThat(Mt9681Card.refused(app)).isTrue();
        GeometryOwner.keystone(() -> false);
        GeometryOwner.take(GeometryOwner.Tool.MEMORY, this);
        assertThat(Mt9681Card.refused(app)).isTrue();
        GeometryOwner.closed(this);
        assertThat(Mt9681Card.refused(app)).isFalse();
    }
}
