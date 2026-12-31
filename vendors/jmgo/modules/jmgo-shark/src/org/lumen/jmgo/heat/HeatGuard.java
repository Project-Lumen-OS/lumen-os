// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.jmgo.heat;

import org.lumen.jmgo.light.DlpBrightness;
import org.lumen.jmgo.shark.Shark;
import org.lumen.jmgo.shark.SharkCall;
import org.lumen.jmgo.shark.SharkException;

import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.StringJoiner;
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
 * <li>A thermistor that says nonsense ends the stock after as many looks as heat does (NTC_ERROR). Here the light goes back to what it was at the start,
 *     which needs no guard. Only where that cannot be done, or nobody knows whether it was, does it end as there.
 * <li>Without any temperature the fans go to the middle of their table. That is our choice: the PID of the stock goes to its slowest step then.
 * <li>A light with more than the brightest level has ({@link DlpBrightness#tame}) goes down to that level at the first look. The stock lets it shine for an
 *     hour, with fans at 95 and 100 %.
 * <li>It looks once more before it ends.
 * </ul>
 *
 * <p>Everything on the thread of the calls.
 */
public final class HeatGuard {
    /** What ends in the projector turning off. */
    public enum Fault {
        HOT,
        /** No temperature, and the light cannot be brought back to what it was at the start. */
        UNREAD,
        /** A fan stands still, or they do not say whether they turn. */
        FAN
    }

    /** Why the light has not all of its levels now. */
    public enum Limit {
        NONE,
        /** Nobody has looked yet, or a temperature cannot be read. */
        UNREAD,
        /** The fans do not take their speed, or do not all turn. */
        FANS,
        /** It was too hot and has not cooled down yet. */
        HOT,
        /** The iris may be nearly closed. */
        IRIS
    }

    /** What the user hears, and the end. */
    public interface Host {
        /** The light went down, {@link Limit#HOT}, {@link Limit#UNREAD} or {@link Limit#FANS}. */
        void lowered(Limit why);

        /** The projector turns off in so many seconds. */
        void warn(Fault why, int seconds);

        /** It does not, or not for this: the fault has gone. */
        void calm();

        /** The light off now, then the projector. Comes again with every look that still happens. */
        void turnOff(Fault why);
    }

    /** What is known of one fault. The stock counts each by itself too. */
    private static final class Case {
        /** Looks in a row that found it. */
        int looks;
        /** When the projector turns off for it, 0 for never. */
        long endAt;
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
    /** When the next look counts. */
    private long checkAt;
    /** Looks in a row that did not have every temperature, and that opened nothing. */
    private int unread, bad;
    private final Map<Fault, Case> cases = new EnumMap<>(Fault.class);
    /** The end that the user was warned of, and the one that has come. */
    private Fault warned, ending;
    /** No laser has more than at the brightest level. Nobody but Lumen writes the light, so that is asked until it is so. */
    private boolean tame;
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
        for (Fault f : Fault.values()) cases.put(f, new Case());
    }

    public Limit limit() { return limit; }

    /** The last look was good: more than the light of the start is open, as far as heat and iris let it. */
    public boolean open() { return limit != Limit.UNREAD && limit != Limit.FANS; }

    /** The iris reads closed, so what it takes from the light does not come back while Lumen runs. */
    public boolean irisClosed() { return Boolean.FALSE.equals(irisOpen); }

    /** The display went off: nobody looks now. The fans go back to what they had at the start. */
    public void stop() {
        close();
        if (warned != null) host.calm();
        if (duty != null && !Arrays.equals(duty, table.floor)) blow(table.floor);
        duty = null;
        step = COOL;
        checkAt = 0;
        unread = bad = 0;
        cases.replaceAll((f, was) -> new Case());
        warned = ending = null;
        tame = false;
    }

    private void close() {
        limit = Limit.UNREAD;
        light.room(DlpBrightness.START, held);
    }

    /** One look; the answer is how many milliseconds later the next one is due. {@code now}: since the start of the projector, its sleep included. */
    public long look(long now) {
        close();                                                   // until this look has ended well
        if (!tame) tame = light.tame();
        DlpHeat.Lasers lasers = heat.lasers(table.nonsense);
        DmdHeat.Now mirrors = dmd.read(table.nonsense);
        step = lasers.hottest == null ? table.fans.size() / 2 : step(table.fans, step, lasers.hottest);
        boolean blown = blow(step == COOL ? table.floor : faster(table.fans.get(step).duty, table.floor));
        String still = still();
        boolean read = lasers.all && mirrors.degrees != null, good = read && blown && still == null;
        int top = good ? top() : DlpBrightness.START;
        if (now >= Math.min(checkAt, endAt())) {
            unread = read ? 0 : unread + 1;
            bad = good ? 0 : bad + 1;
            if (lasers.over(table.dimAt) || mirrors.dim) lower(top);
            DlpBrightness.Fit back = bad < table.count ? DlpBrightness.Fit.KEPT : light.fit();
            if (back == DlpBrightness.Fit.LOWERED) host.lowered(read ? Limit.FANS : Limit.UNREAD);
            Case hot = cases.get(Fault.HOT), fan = cases.get(Fault.FAN);
            if (lasers.over(table.endAt) || mirrors.end) hot.looks++;
            else if (read) hot.looks = 0;                          // a look that has not read everything takes nothing back, as in the stock
            cases.get(Fault.UNREAD).looks = back == DlpBrightness.Fit.FAILED ? unread : 0;
            fan.looks = still == null ? 0 : fan.looks + 1;
            String found = found();
            if (!found.isEmpty() || !good && bad <= table.count) log.accept("lasers " + said(lasers.hottest) + (lasers.all ? "" : ", not all") + ", dmd " + said(mirrors.degrees)
                    + (blown ? "" : ", fans not set") + (still == null ? "" : ", fans " + still) + ": " + (found.isEmpty() ? bad + " in a row" : found));
            end(now);
            checkAt = now + (good && found.isEmpty() ? table.lookMs : table.wrongMs);
        }
        if (good) open(top, lasers.over(table.fans.get(0).from) || mirrors.dim);
        else if (read) limit = Limit.FANS;
        long next = Math.min(checkAt, endAt()) - now;
        if (step != COOL && lasers.hottest != null) next = Math.min(next, table.fansMs);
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

    /**
     * True when the fans have this speed, as far as the vendor says. While a laser is in the table of the fans it goes out with every look, as in the stock
     * (TemperaturePIDControl): one that is lost would be missed there.
     */
    private boolean blow(int[] to) {
        if (step == COOL && Arrays.equals(duty, to)) return true;
        duty = null;
        try {
            if (shark.putArray(SharkCall.FAN_SET_DUTY, to) < 0) return false;
        } catch (SharkException e) {
            return false;
        }
        duty = to;
        return true;
    }

    /** GeneralFanPolicy.getFanStatus: null when every fan turns, else what they say. Fans that do not say it count as one that stands still. */
    private String still() {
        try {
            int[] turns = shark.getArray(SharkCall.FAN_GET_TACHOMETER, "");
            return turns.length >= table.floor.length && Arrays.stream(turns, 0, table.floor.length).allMatch(n -> n > 0) ? null : Arrays.toString(turns);
        } catch (SharkException e) {
            return "not read";
        }
    }

    /** BaseDisplayPolicy.checkHighTemperatureDecBrightness, which leaves the three lowest levels as they are. Here they go to the lowest. */
    private void lower(int top) {
        int now = light.level();
        if (now == 0) return;
        held = Math.min(held, Math.max(1, now - table.lower));
        light.room(top, held);
        if (light.fit() == DlpBrightness.Fit.LOWERED) host.lowered(Limit.HOT);
    }

    /** Each fault counts down by itself, as in the stock, and the user hears of the one that ends first. */
    private void end(long now) {
        Fault next = null;
        for (Map.Entry<Fault, Case> e : cases.entrySet()) {
            Case c = e.getValue();
            if (c.looks == 0) c.endAt = 0;
            else if (c.endAt == 0 && c.looks >= table.count(now)) c.endAt = now + table.countdown * 1000L;
            if (c.endAt > 0 && (next == null || c.endAt < cases.get(next).endAt)) next = e.getKey();
        }
        if (ending == null && next != null && now >= cases.get(next).endAt) ending = next;
        if (ending != null) {
            host.turnOff(ending);
        } else if (next != warned) {
            if (warned != null) host.calm();
            if (next != null) host.warn(next, (int) ((cases.get(next).endAt - now) / 1000));
            warned = next;
        }
    }

    /** When the end comes that the user was warned of; never for none, and for one that has come. */
    private long endAt() { return ending != null || warned == null ? Long.MAX_VALUE : cases.get(warned).endAt; }

    /** The faults of this look for the log, "" for none. */
    private String found() {
        StringJoiner out = new StringJoiner(", ");
        cases.forEach((f, c) -> { if (c.looks > 0) out.add(f + " " + c.looks); });
        return out.toString();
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
