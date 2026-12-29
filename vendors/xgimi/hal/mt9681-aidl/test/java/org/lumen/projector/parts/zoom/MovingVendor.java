// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.parts.zoom;

import java.io.IOException;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.lumen.projector.geometry.GeometryOwed;
import org.lumen.projector.geometry.Keystone;
import org.lumen.projector.geometry.OwedCalls;
import org.lumen.projector.geometry.Placement;
import org.lumen.projector.parts.pantilt.PanTiltHal;
import org.lumen.projector.parts.pantilt.PanTiltMove;

/**
 * The vendor of an MT9681 projector as far as it moves things: it writes down every call but the reads of the dial, the lens and
 * the picture, answers yes, and loses or refuses the calls that a test names. {@link #disk} is what a dead process left.
 */
public final class MovingVendor implements InvocationHandler {
    public final List<String> sent = new ArrayList<>();
    /** Calls as they are written down, e.g. "shiftMove[5]". */
    public final Set<String> lost = new HashSet<>(), refused = new HashSet<>();
    /** Reads of the dial that come back empty. */
    final Set<String> empty = new HashSet<>();
    final OwedCalls.Memory disk = new OwedCalls.Memory();
    public boolean diskFull;
    int put = Placement.FRONT_DESK;
    /** The answers of 98 and 97 per axis; null = the read fails. */
    String horizontal = "0,0", vertical = "0,0";
    Boolean movesH = false, movesV = false;
    /** The so many-th read of 98 from now on says nothing, 0 = none. */
    int blindAt;
    /** The four corners of the picture as x, y of top left, top right, bottom right, bottom left; null = the read fails. */
    public int[] corners = {0, 0, 3840, 0, 3840, 2160, 0, 2160};
    /** The ways that translate finds free (PanTiltHal.UP and the others). */
    public final Set<Integer> free = new HashSet<>();
    /** The dial: its steps, where it stands, how many limit positions there are, and the ratio at the first step. */
    int opticalMax = 10, digitalMin = 0, digitalMax = 6, limits = 3, optical = 3, digital = 0, limit = 0, ratio = 130;
    /** The auto keystone after a move. The vendor has one byte for the switch of the user and for the pause. */
    boolean moveAk = true;
    /** The speed of the game mode, and whether a game runs. */
    public int speed;
    public boolean plays;
    /** The reads of the dial are written down too. */
    boolean tellsReads;

    public final ZoomHal hal = (ZoomHal) Proxy.newProxyInstance(ZoomHal.class.getClassLoader(), new Class<?>[] {ZoomHal.class}, this);
    public final PanTiltHal head = (PanTiltHal) Proxy.newProxyInstance(PanTiltHal.class.getClassLoader(), new Class<?>[] {PanTiltHal.class}, this);

    public MovingVendor() { process(); }

    /** What the pages of the lens and the head can owe. */
    public java.util.List<OwedCalls.Close> parts() {
        List<OwedCalls.Close> all = new ArrayList<>(Mt9681Zoom.owed(hal));
        all.addAll(PanTiltMove.owed(head));
        return all;
    }

    /** A new process: it knows of the ones before only what is on the disk. */
    public void process() {
        GeometryOwed.install(new OwedCalls(new OwedCalls.Store() {
            @Override public boolean get(String key) { return disk.get(key); }

            @Override public boolean put(String key, boolean on) { return !(on && diskFull) && disk.put(key, on); }
        }, (key, e) -> { }));
    }

    @Override public Object invoke(Object proxy, java.lang.reflect.Method m, Object[] args) throws Throwable {
        switch (m.getName()) {
            case "putMode": return put;
            case "shiftPosition":
                if (blindAt > 0 && --blindAt == 0) return "";
                return answer((int) args[0] == 0 ? horizontal : vertical);
            case "shiftMoving": return answer((int) args[0] == 0 ? movesH : movesV);
            case "keystoneGet": return grid(answer(corners));
            case "moveAk": return moveAk;
            case "gameOption": return speed;
            case "gameProp": return new int[] {plays ? 0 : 1, 0, speed};
            case "pictureMode": return 10;
            case "zoomRange": return read(m, args, new int[] {0, 0, opticalMax, digitalMin, digitalMax});
            case "zoomStep": return read(m, args, new int[] {0, optical, digital});
            case "zoomLimitStep": return read(m, args, new int[] {0, limit, 0});
            case "zoomQuery": return read(m, args, (int) args[0] == ZoomHal.ZOOM_Q_LIMIT_STEPS ? limits : (int) args[0] == ZoomHal.ZOOM_Q_LIMIT_END ? ratio + 2 : ratio);
            default:
        }
        String call = text(m, args);
        if (m.getName().equals("translate") && (boolean) args[1] && !lost.contains(call)) return free.contains(args[0]) ? PanTiltHal.CAN_MOVE : PanTiltHal.AT_EDGE;
        sent.add(call);
        if (lost.contains(call)) throw new IOException("lost");
        if (m.getName().equals("get")) return moveAk;                      // the only switch that anything here asks for
        if (m.getName().equals("moveAkTriggerSet") && !refused.contains(call)) moveAk = (boolean) args[0];
        if (m.getReturnType() == int.class) return refused.contains(call) ? -1 : step(m.getName(), args);
        return m.getReturnType() == boolean.class ? !refused.contains(call) : null;
    }

    private static String text(java.lang.reflect.Method m, Object[] args) { return m.getName() + (args == null ? "[]" : Arrays.toString(args)); }

    private Object read(java.lang.reflect.Method m, Object[] args, Object value) throws IOException {
        if (tellsReads) sent.add(text(m, args));
        if (lost.contains(text(m, args))) throw new IOException("lost");
        return empty.contains(text(m, args)) ? null : value;
    }

    /** One step of the dial, as far as the vendor's own range lets it go. */
    private int step(String call, Object[] args) {
        switch (call) {
            case "zoomOptical":
                if ((int) args[0] > opticalMax || limit != 0) return -1;
                optical = (int) args[0];
                return 0;
            case "zoomDigital":
                digital = (int) args[0];
                return 0;
            case "zoomLimit":
                if (optical != 0 || (int) args[0] < -limits) return -1;
                limit = (int) args[0];
                return 0;
            default:
                return 0;
        }
    }

    private static <T> T answer(T value) throws IOException {
        if (value == null) throw new IOException("no answer");
        return value;
    }

    private static Keystone.Grid grid(int[] corners) {
        Keystone.Grid g = new Keystone.Grid(Keystone.MODE_FOUR_POINT);
        for (int i = 0; i < 4; i++) {
            g.x[Keystone.CORNER[i]] = corners[2 * i];
            g.y[Keystone.CORNER[i]] = corners[2 * i + 1];
        }
        return g;
    }
}
