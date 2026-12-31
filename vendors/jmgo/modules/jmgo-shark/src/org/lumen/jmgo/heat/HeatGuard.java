// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.jmgo.heat;

import org.lumen.jmgo.light.DlpBrightness;
import org.lumen.jmgo.shark.Shark;
import org.lumen.jmgo.shark.SharkCall;
import org.lumen.jmgo.shark.SharkException;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * The guard over the heat of a JMGO projector, as hippo has it in the stock (JmGOSystemCheckThread, GeneralFanPolicy, AlarmUIController): the hotter
 * the lasers, the faster the fans, then less light, then the end. Without it the light may not be brighter than at the start, and it opens the
 * other levels ({@link DlpBrightness#room}) with each look that finds everything in order: every laser and the DMD say a temperature, the fans
 * take their speed and turn. All numbers are data of the line ({@link GuardTable}).
 *
 * <p>Where it is not the stock:
 * <ul>
 * <li>The fans are never slower than the kernel starts them. The stock lets them go down to less than half of that while it is cool.
 * <li>The stock writes the light that it has lowered into the setting of the user, who may raise it again at once. Here his wish stays what it was, and
 *     the levels above come back when the hottest laser has left the table of the fans. The light itself stays down until he chooses, as there.
 * <li>A thermistor that says nonsense ends the stock after as many looks as heat does. Here the light goes back to what it was at the start, which
 *     needs no guard, and the fans to the middle of their table, as the stock has them without a temperature.
 * <li>It looks once more before it ends.
 * </ul>
 *
 * <p>Everything on the thread of the calls.
 */
public final class HeatGuard {
    /** What ends in the projector turning off. */
    public enum Fault { HOT, FAN }

    /** Why the light has not all of its levels now. */
    public enum Limit {
        NONE,
        /** Nobody has looked yet, or something cannot be read. */
        UNREAD,
        /** It was too hot and has not cooled down yet. */
        HOT,
        /** The iris may be nearly closed. */
        IRIS
    }

    /** What the user hears, and the end. */
    public interface Host {
        /** The light went down, {@link Limit#HOT} or {@link Limit#UNREAD}. */
        void lowered(Limit why);

        /** The projector turns off in so many seconds. */
        void warn(Fault why, int seconds);

        /** It does not: the fault has gone. */
        void calm();

        /** The light off now, then the projector. Comes again with every look that still happens. */
        void turnOff(Fault why);
    }

    /** No step of the fans. */
    private static final int COOL = -1;

    private final Shark shark;
    private final DlpHeat heat;
    private final DmdHeat dmd;
    private final GuardTable table;
    private final DlpBrightness light;
    private final Host host;
    private final Consumer<String> log;

    /** The step of the fans, and what they were told; null when that is not known. */
    private int step = COOL;
    private int[] duty;
    /** When the next look counts, and when the projector turns off, 0 for never. */
    private long checkAt, endAt;
    /** Looks in a row that could not read everything, and that found a fault. */
    private int unread, faults;
    private Fault ending;
    /** Null until it was read. Nothing under Lumen moves the iris, so an open one stays open. */
    private Boolean irisOpen;
    private int held;
    private Limit limit = Limit.UNREAD;

    public HeatGuard(Shark shark, DlpHeat heat, DmdHeat dmd, GuardTable table, DlpBrightness light, Host host, Consumer<String> log) {
        this.shark = shark;
        this.heat = heat;
        this.dmd = dmd;
        this.table = table;
        this.light = light;
        this.host = host;
        this.log = log;
        held = light.levels();
    }

    public Limit limit() { return limit; }

    /** The last look has opened levels, and nothing that limits them is still to be read. */
    public boolean settled() { return limit != Limit.UNREAD && irisOpen != null; }

    /** The display went off: nobody looks now. The fans go back to what they had at the start. */
    public void stop() {
        close();
        if (endAt > 0) host.calm();
        if (duty != null && !Arrays.equals(duty, table.floor)) blow(table.floor);
        duty = null;
        step = COOL;
        checkAt = endAt = 0;
        unread = faults = 0;
        ending = null;
    }

    private void close() {
        limit = Limit.UNREAD;
        light.room(DlpBrightness.START, held);
    }

    /** One look; the answer is how many milliseconds later the next one is due. {@code now}: since the start of the projector, its sleep included. */
    public long look(long now) {
        close();                                                   // until this look has ended well
        DlpHeat.Lasers lasers = heat.lasers(table.nonsense);
        DmdHeat.Now mirrors = dmd.read(table.nonsense);
        step = lasers.hottest == null ? table.fans.size() / 2 : step(table.fans, step, lasers.hottest);
        boolean fans = blow(step == COOL ? table.floor : faster(table.fans.get(step).duty, table.floor));
        Boolean turning = turning();
        boolean read = lasers.all && mirrors.degrees != null && fans && turning != null, good = read && turning;
        int top = good ? top() : DlpBrightness.START;
        if (now >= checkAt || endAt > 0 && now >= endAt) {
            Fault fault = lasers.over(table.endAt) || mirrors.end ? Fault.HOT : Boolean.FALSE.equals(turning) ? Fault.FAN : null;
            unread = read ? 0 : unread + 1;
            faults = fault == null ? 0 : faults + 1;
            if (fault != null || !read && unread <= table.count) log.accept("lasers " + said(lasers.hottest) + (lasers.all ? "" : ", not all") + ", dmd " + said(mirrors.degrees)
                    + (fans ? "" : ", fans not set") + (turning == null ? ", fans not read" : turning ? "" : ", a fan stands still") + ": " + (fault == null ? unread : faults) + " in a row");
            if (lasers.over(table.dimAt) || mirrors.dim) lower(top);
            if (unread >= table.count && light.fit()) host.lowered(Limit.UNREAD);
            end(now, fault);
            checkAt = now + (good && fault == null ? table.lookMs : table.wrongMs);
        }
        if (good) open(top, lasers.over(table.fans.get(0).from) || mirrors.dim);
        long next = checkAt - now;
        if (step != COOL && lasers.hottest != null) next = Math.min(next, table.fansMs);
        if (endAt > now) next = Math.min(next, endAt - now);
        return Math.max(1, next);
    }

    /** BaseFanPolicy.getLinearFanSpeedByTemperature: between two rows a laser that cools down keeps the faster one. */
    static int step(List<GuardTable.Fans> fans, int was, double degrees) {
        int now = COOL;
        for (GuardTable.Fans f : fans) if (degrees >= f.from) now++;
        return now != COOL && was > now && degrees >= fans.get(now).back ? now + 1 : now;
    }

    private static int[] faster(int[] a, int[] b) {
        int[] out = a.clone();
        Arrays.setAll(out, i -> Math.max(a[i], b[i]));
        return out;
    }

    /** True when the fans have this speed, as far as the vendor says. */
    private boolean blow(int[] to) {
        if (Arrays.equals(duty, to)) return true;
        duty = null;
        try {
            if (shark.putArray(SharkCall.FAN_SET_DUTY, to) < 0) return false;
        } catch (SharkException e) {
            return false;
        }
        duty = to;
        return true;
    }

    /** GeneralFanPolicy.getFanStatus: false when one of them stands still, null when they do not say it. */
    private Boolean turning() {
        try {
            int[] tachometer = shark.getArray(SharkCall.FAN_GET_TACHOMETER, "");
            if (tachometer.length < table.floor.length) return null;
            for (int i = 0; i < table.floor.length; i++) if (tachometer[i] <= 0) return false;
            return true;
        } catch (SharkException e) {
            return null;
        }
    }

    /** BaseDisplayPolicy.checkHighTemperatureDecBrightness, which leaves the three lowest levels as they are. Here they go to the lowest. */
    private void lower(int top) {
        int now = light.level();
        if (now == 0) return;
        held = Math.min(held, Math.max(1, now - table.lower));
        light.room(top, held);
        boolean went = light.fit();
        close();
        if (went) host.lowered(Limit.HOT);
    }

    /** The warning, its end, or that there is none any more. */
    private void end(long now, Fault fault) {
        if (ending == null && fault == null) {
            if (endAt > 0) host.calm();
            endAt = 0;
        } else if (endAt == 0) {
            if (faults < table.count(now)) return;
            endAt = now + table.countdown * 1000L;
            host.warn(fault, table.countdown);
        } else if (now >= endAt) {
            if (ending == null) ending = fault;
            host.turnOff(ending);
        }
    }

    private void open(int top, boolean warm) {
        int levels = light.levels();
        if (!warm) held = levels;
        light.room(top, held);
        limit = held < levels ? Limit.HOT : top < levels ? Limit.IRIS : Limit.NONE;
    }

    /** The highest level that the iris lets the light have. */
    private int top() {
        if (!Boolean.TRUE.equals(irisOpen)) irisOpen = iris();
        return Boolean.TRUE.equals(irisOpen) ? light.levels() : Math.min(table.iris, light.levels());
    }

    /**
     * The iris is two motors that the stock moves together, and it alone remembers where. At the open end of the second one is an optocoupler
     * (MOTOR_CONFIG, SingleOptMotorDevice): it says 1 for f/2.0, and 0 for each narrower stop. Null when the pin cannot be read.
     */
    private Boolean iris() {
        try {
            switch (String.valueOf(shark.readNode(SharkCall.GPIO_GET_VALUE)).trim()) {
                case "1": return true;
                case "0": return false;
                default: return null;
            }
        } catch (SharkException e) {
            return null;
        }
    }

    private static String said(Double degrees) { return degrees == null ? "none" : String.format(Locale.ROOT, "%.1f", degrees); }
}
