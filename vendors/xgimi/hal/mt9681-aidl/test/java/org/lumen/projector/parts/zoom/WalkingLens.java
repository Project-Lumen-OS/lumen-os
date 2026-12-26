// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.parts.zoom;

import java.io.IOException;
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

    /** The two halves of the vendor's lens as the app has them, in one client. */
    public interface Client extends ZoomHal, LensMemoryHal {}

    private static final int NOWHERE = Integer.MIN_VALUE, DIGITAL_MAX = 6, LIMITS = 3;

    public final List<String> sent = new ArrayList<>();
    /** Calls as they are written down, which the vendor answers with no, and those that get lost. Reads by their name. */
    public final Set<String> refused = new HashSet<>(), lost = new HashSet<>();
    public int opticalMax = 10;
    public int optical = 3, digital, limit, hallH, hallV, iris = 20, light = 7;
    public final Keystone.Grid corners = new Keystone.Grid(Keystone.MODE_FOUR_POINT);
    /** Below this step the zoom does not go while the lens is shifted. */
    public int shiftedLimit;
    /** How far an axis comes between two reads, 0 is at once, and how far short of its aim it stops. */
    public int pace, shortBy;
    /** So many reads pass before an axis starts, and the halls of a lens that stands differ by so much from read to read. */
    public int late, jitter;
    public boolean zoomStands, cornersMove, cornersStand;
    /** Another tool of the vendor has the keystone now, from the next write of the corners on. */
    public boolean warped, warpsNext;
    /** The halls cannot be read. */
    public boolean noHalls;
    private int aimH = NOWHERE, aimV = NOWHERE, shake;

    public String list = "{\"count\":0,\"memories\":[]}", status;
    /** While the vendor's own recall runs. */
    public Happens during;

    /** The time of the waits. */
    public long now;
    public int sleeps;

    public final Client lens = as(Client.class);
    public final LensMemoryHal memory = lens;
    public final PicturePageHal page = as(PicturePageHal.class);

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
            case "irisLevel": return iris;
            case "lightLevel": return light;
            case "keystoneGet": return warped ? new Keystone.Grid(Keystone.MODE_FOUR_POINT + 1) : corners.copy();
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
                warped = warpsNext;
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
        if (step > opticalMax || limit != 0) return -1;
        if (step < optical && step < shiftedLimit && (hallH != 0 || hallV != 0)) return -1;
        if (zoomStands) return 0;
        optical += Integer.signum(step - optical);
        if (cornersMove) corners.x[0]++;
        return 0;
    }

    private String halls() {
        if (late > 0) late--;
        else {
            hallH = run(hallH, aimH);
            hallV = run(hallV, aimV);
        }
        shake = jitter - shake;
        return noHalls ? "" : "Hor hall " + (hallH + shake) + ", step 3600; ver hall " + (hallV + shake) + ", step 850";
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
