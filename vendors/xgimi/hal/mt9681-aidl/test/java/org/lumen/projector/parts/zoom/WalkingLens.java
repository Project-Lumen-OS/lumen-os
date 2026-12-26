// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.parts.zoom;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.lumen.projector.geometry.Keystone;
import org.lumen.projector.parts.lensmemory.LensMemoryHal;
import org.lumen.projector.parts.lensmemory.LensSnapshot;
import org.lumen.projector.picture.PicturePageHal;

/**
 * A lens as the vendor of the TITANs moves it: one step of the zoom for each call, whatever step was asked for, the corners go along, the
 * shift takes its time, and a small picture is refused while the lens is shifted. It writes down what is sent and not what is read.
 */
public final class WalkingLens implements InvocationHandler, LensSnapshot.Clock {
    public interface Happens { void run() throws Exception; }

    private static final int NOWHERE = Integer.MIN_VALUE, OPTICAL_MAX = 10, DIGITAL_MAX = 6, LIMITS = 3;

    public final List<String> sent = new ArrayList<>();
    /** Calls as they are written down, which the vendor answers with no. */
    public final Set<String> refused = new HashSet<>();
    public int optical = 3, digital, limit, hallH, hallV, iris = 20, light = 7;
    public final Keystone.Grid corners = new Keystone.Grid(Keystone.MODE_FOUR_POINT);
    /** Below this step the zoom does not go while the lens is shifted. */
    public int shiftedLimit;
    /** How far an axis comes between two reads, 0 is at once, and how far short of its aim it stops. */
    public int pace, shortBy;
    public boolean zoomStands, cornersMove, cornersStand;
    /** The halls cannot be read. */
    public boolean noHalls;
    private int aimH = NOWHERE, aimV = NOWHERE;

    public String list = "{\"count\":0,\"memories\":[]}", status;
    /** While the vendor's own recall runs. */
    public Happens during;

    /** The time of the waits. */
    public long now;
    public int sleeps;

    public final ZoomHal lens = as(ZoomHal.class);
    public final LensMemoryHal memory = as(LensMemoryHal.class);
    public final PicturePageHal page = as(PicturePageHal.class);

    private <T> T as(Class<T> hal) { return hal.cast(Proxy.newProxyInstance(hal.getClassLoader(), new Class<?>[] {hal}, this)); }

    @Override public long now() { return now; }

    @Override public void sleep(long ms) {
        now += ms;
        sleeps++;
    }

    @Override public Object invoke(Object proxy, Method m, Object[] args) throws Throwable {
        switch (m.getName()) {
            case "lensList": return list;
            case "lensStatus": return status;
            case "zoomStep": return new int[] {0, optical, digital};
            case "zoomLimitStep": return new int[] {0, limit, 0};
            case "shiftHalls": return halls();
            case "irisLevel": return iris;
            case "lightLevel": return light;
            case "keystoneGet": return corners.copy();
            default:
        }
        String call = m.getName() + (args == null ? "[]" : args[0] instanceof Keystone.Grid ? "" : Arrays.toString(args));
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
                if ((int) args[0] == ZoomHal.SHIFT_AIM_H) aimH = (int) args[1];
                else aimV = (int) args[1];
                return true;
            case "irisLevelSet": iris = (int) args[0]; return null;
            case "lightLevelSet": light = (int) args[0]; return null;
            case "keystoneApply":
                Keystone.Grid g = (Keystone.Grid) args[0];
                if (!cornersStand) for (int i = 0; i < g.x.length; i++) at(i, g.x[i], g.y[i]);
                return false;                                                       // the vendor's 0 for done arrives as a no
            default: return true;
        }
    }

    private void at(int i, int x, int y) {
        corners.x[i] = x;
        corners.y[i] = y;
    }

    private int zoom(int step) {
        if (step > OPTICAL_MAX || limit != 0) return -1;
        if (step < optical && step < shiftedLimit && (hallH != 0 || hallV != 0)) return -1;
        if (zoomStands) return 0;
        optical += Integer.signum(step - optical);
        if (cornersMove) corners.x[0]++;
        return 0;
    }

    private String halls() {
        hallH = run(hallH, aimH);
        hallV = run(hallV, aimV);
        return noHalls ? "" : "Hor hall " + hallH + ", step 3600; ver hall " + hallV + ", step 850";
    }

    private int run(int at, int aim) {
        if (aim == NOWHERE) return at;
        int far = Math.max(0, Math.abs(aim - at) - shortBy);
        return at + Integer.signum(aim - at) * (pace == 0 ? far : Math.min(pace, far));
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
