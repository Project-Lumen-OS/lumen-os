// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.geometry;

import java.io.IOException;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * A lens as the vendor of the TITANs moves it: one step of the zoom for each call, whatever step was asked for, the corners go along, the
 * shift takes its time, and a small picture is refused while the lens is shifted. It writes down what is sent and not what is read.
 */
final class WalkingLens implements InvocationHandler, LensSnapshot.Clock {
    interface Happens { void run() throws Exception; }

    private static final int NOWHERE = Integer.MIN_VALUE, DIGITAL_MAX = 6, LIMITS = 3, LIGHT_MIN = 1, LIGHT_MAX = 10;

    public final List<String> sent = new ArrayList<>();
    /** Calls as they are written down, which the vendor answers with no, and those that get lost. Reads by their name. */
    public final Set<String> refused = new HashSet<>(), lost = new HashSet<>();
    public int opticalMax = 10;
    public int optical = 3, digital, limit, hallH, hallV, iris = 20, light = 7;
    /** x, y of the four. */
    public final int[] corners = new int[8];
    /** Below this step the zoom does not go while the lens is shifted. */
    public int shiftedLimit;
    /** How far an axis comes between two reads, 0 is at once, and how far short of its aim it stops. */
    public int pace, shortBy;
    /** So many reads pass before an axis starts, and the halls of a lens that stands differ by so much from read to read. */
    public int late, jitter;
    public boolean zoomStands, cornersMove;
    /** The halls cannot be read. */
    public boolean noHalls;
    /** What the vendor says of them then: the halls from the middle to the lower and the higher end of each axis, where the motor stops. Null = nothing, and no end. */
    public int[] ends;
    /** The hall of the middle of each axis, whose share is 0, and the shares of the horizontal axis with the other sign. */
    public int middleH, middleV;
    public boolean turned;
    private int aimH = NOWHERE, aimV = NOWHERE, shake;

    public String list = "{\"count\":0,\"memories\":[]}", status;
    /** While the vendor's own recall runs. */
    public Happens during;
    /** While our own motor comes to its stop before that. */
    public Happens stops;

    /** The time of the waits. */
    public long now;
    public int sleeps;

    public final LensSnapshot.Lens lens = as(LensSnapshot.Lens.class);
    public final LensMemoryHal memory = as(LensMemoryHal.class);

    private <T> T as(Class<T> hal) { return hal.cast(Proxy.newProxyInstance(hal.getClassLoader(), new Class<?>[] {hal}, this)); }

    @Override public long now() { return now; }

    @Override public void sleep(long ms) {
        now += ms;
        sleeps++;
    }

    @Override public Object invoke(Object proxy, Method m, Object[] args) throws Throwable {
        if (lost.contains(m.getName())) throw new IOException("lost");
        switch (m.getName()) {
            case "lensList": return list;
            case "lensStatus": return status;
            case "zoomStep": return new int[] {0, optical, digital};
            case "zoomLimitStep": return new int[] {0, limit};
            case "shiftHalls": return halls();
            case "shiftShares":
                halls();                                                 // time passes with this read too
                return ends == null ? null : new int[] {(turned ? -1 : 1) * share(hallH - middleH, ends[0], ends[1]), share(hallV - middleV, ends[2], ends[3])};
            case "irisLevel": return iris;
            case "lightLevel": return light;
            case "lightTakes": return (int) args[0] >= LIGHT_MIN && (int) args[0] <= LIGHT_MAX;
            case "corners": return corners.clone();
            case "stopOurs":
                if (stops != null) stops.run();
                return null;
            default:
        }
        String call = m.getName() + (args == null ? "[]" : args[0] instanceof int[] ? Arrays.toString((int[]) args[0]) : Arrays.toString(args));
        sent.add(call);
        if (call.startsWith("lensApply") && during != null) during.run();
        if (refused.contains(call)) return m.getReturnType() == int.class ? (Object) (-1) : m.getReturnType() == boolean.class ? false : null;
        return does(m.getName(), args);
    }

    private Object does(String call, Object[] args) {
        switch (call) {
            case "zoomStart": case "zoomFinish": return 0;
            case "zoomOptical": return zoom((int) args[0]);
            case "zoomDigital":
                if ((int) args[0] > DIGITAL_MAX || (int) args[0] < 0) return -1;
                if (!zoomStands) digital += Integer.signum((int) args[0] - digital);
                return 0;
            case "zoomLimit":
                if (optical != 0 || (int) args[0] < -LIMITS) return -1;
                if (!zoomStands) limit += Integer.signum((int) args[0] - limit);
                return 0;
            case "shiftAim":
                if (args[0] == LensSnapshot.Axis.H) aimH = (int) args[1];
                else aimV = (int) args[1];
                return true;
            case "irisLevelSet": iris = (int) args[0]; return null;
            case "lightLevelSet": light = (int) args[0]; return null;
            case "cornersBack": System.arraycopy((int[]) args[0], 0, corners, 0, corners.length); return true;
            default: return true;
        }
    }

    private int zoom(int step) {
        if (step > opticalMax || limit != 0) return -1;
        if (step < optical && step < shiftedLimit && (hallH != 0 || hallV != 0)) return -1;
        if (zoomStands) return 0;
        optical += Integer.signum(step - optical);
        if (cornersMove) corners[0]++;
        return 0;
    }

    private String halls() {
        if (late > 0) late--;
        else {
            hallH = run(hallH, aimH, middleH, 0);
            hallV = run(hallV, aimV, middleV, 2);
        }
        shake = jitter - shake;
        return noHalls ? "" : "Hor hall " + (hallH + shake) + ", step 3600; ver hall " + (hallV + shake) + ", step 850";
    }

    private static int share(int hall, int lower, int higher) { return Math.max(-100, Math.min(100, Math.round(100f * hall / (hall < 0 ? lower : higher)))); }

    private int run(int at, int aim, int middle, int end) {
        if (aim == NOWHERE) return at;
        int far = Math.max(0, Math.abs(aim - at) - shortBy), to = at + Integer.signum(aim - at) * (pace == 0 ? far : Math.min(pace, far));
        return ends == null ? to : Math.max(middle - ends[end], Math.min(middle + ends[end + 1], to));
    }

    /** Somebody else moves the lens. */
    public void stands(int optical, int digital, int hallH, int hallV) {
        this.optical = optical;
        this.digital = digital;
        this.hallH = hallH;
        this.hallV = hallV;
        aimH = aimV = NOWHERE;
    }
}
