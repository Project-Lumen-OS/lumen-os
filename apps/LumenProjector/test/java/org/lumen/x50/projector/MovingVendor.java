// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import java.io.IOException;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.lumen.projector.geometry.OwedCalls;
import org.lumen.projector.geometry.Placement;

/**
 * The vendor of an MT9681 projector as far as it moves things: it writes down every call but the reads of the lens and the
 * picture, answers yes, and loses or refuses the calls that a test names. {@link #disk} is what a dead process left.
 */
final class MovingVendor implements InvocationHandler {
    final List<String> sent = new ArrayList<>();
    /** Calls as they are written down, e.g. "shiftMove[5]". */
    final Set<String> lost = new HashSet<>(), refused = new HashSet<>();
    final OwedCalls.Memory disk = new OwedCalls.Memory();
    int put = Placement.FRONT_DESK;
    /** The answers of 98 and 97 per axis; null = the read fails. */
    String horizontal = "0,0", vertical = "0,0";
    Boolean movesH = false, movesV = false;
    /** The four corners of the picture as x, y of top left, top right, bottom right, bottom left; null = the read fails. */
    int[] corners = {0, 0, 3840, 0, 3840, 2160, 0, 2160};
    /** The ways that translate finds free (PanTiltHal.UP and the others). */
    final Set<Integer> free = new HashSet<>();

    final ZoomHal hal = (ZoomHal) Proxy.newProxyInstance(Hal.class.getClassLoader(), new Class<?>[] {ZoomHal.class}, this);
    final PanTiltHal head = (PanTiltHal) Proxy.newProxyInstance(Hal.class.getClassLoader(), new Class<?>[] {PanTiltHal.class}, this);

    MovingVendor() { process(); }

    /** What the pages of the lens and the head can owe. */
    java.util.List<OwedCalls.Close> parts() {
        List<OwedCalls.Close> all = new ArrayList<>(LensOpen.owed(hal));
        all.addAll(PanTiltMove.owed(head));
        return all;
    }

    /** A new process: it knows of the ones before only what is on the disk. */
    void process() { GeometryOwed.install(new OwedCalls(disk, (key, e) -> { })); }

    @Override public Object invoke(Object proxy, java.lang.reflect.Method m, Object[] args) throws Throwable {
        switch (m.getName()) {
            case "putMode": return put;
            case "shiftPosition": return answer((int) args[0] == 0 ? horizontal : vertical);
            case "shiftMoving": return answer((int) args[0] == 0 ? movesH : movesV);
            case "keystoneGet": return grid(answer(corners));
            case "moveAk": return true;
            default:
        }
        if (m.getName().equals("translate") && (boolean) args[1]) return free.contains(args[0]) ? PanTiltHal.CAN_MOVE : PanTiltHal.AT_EDGE;
        String call = m.getName() + (args == null ? "[]" : Arrays.toString(args));
        sent.add(call);
        if (lost.contains(call)) throw new IOException("lost");
        if (m.getReturnType() == int.class) return 0;
        return m.getReturnType() == boolean.class ? !refused.contains(call) : null;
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
