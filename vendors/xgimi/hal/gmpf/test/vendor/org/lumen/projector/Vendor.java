// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import android.os.SystemClock;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * The vendor's gmpf process in a test, behind the binder of either family: it writes down every call with the time since
 * the start of the app's process, keeps the two boot states, and loses or refuses the calls that a test names.
 */
final class Vendor {
    /** What the vendor does with one call. */
    enum Fate { ANSWERED, LOST, REFUSED }

    /** Registered with the service manager; {@link #second}: also IGmpf2 of the HIDL family, its calls named "g2 51()". */
    static volatile boolean up, second;
    static volatile int bootAnim, systemUi;
    /** "4000 391(1)": the milliseconds since {@link #began}, the call as the family's stock names it, its arguments. */
    static final List<String> CALLS = Collections.synchronizedList(new ArrayList<>());
    static final List<Runnable> DEATHS = Collections.synchronizedList(new ArrayList<>());
    /** Reads that do not answer {@link #otherwise}. */
    static final Map<String, Integer> ANSWERS = Collections.synchronizedMap(new HashMap<>());
    static volatile int otherwise;
    /** Reads that answer a struct: its fields, 32 bits each. */
    static final Map<String, int[]> STRUCTS = Collections.synchronizedMap(new HashMap<>());
    /** Reads that answer an array of bytes. */
    static final Map<String, byte[]> BYTES = Collections.synchronizedMap(new HashMap<>());
    /** Reads that answer a text or a broken number, and nothing else. */
    static final Map<String, Object> OTHERS = Collections.synchronizedMap(new HashMap<>());
    /** "195" to "196": what the call writes, that read answers from then on. */
    private static final Map<String, String> SHOWS = Collections.synchronizedMap(new HashMap<>());
    private static final Map<String, Object[]> FIELDS = Collections.synchronizedMap(new HashMap<>());
    /** What else a call does to this vendor before its answer, told as {@link #CALLS} has it without the time; null: nothing. */
    static volatile Consumer<String> effect;
    /** What becomes of every write that {@link #keeps} and {@link #keepsField} name, when a test says nothing of the call itself. */
    static volatile Fate writes = Fate.ANSWERED;
    private static final Map<String, Fate> FATES = Collections.synchronizedMap(new HashMap<>());
    private static final Map<String, Integer> TIMES = Collections.synchronizedMap(new HashMap<>());
    private static final Map<String, Runnable> MEANWHILE = Collections.synchronizedMap(new HashMap<>());
    private static volatile long began;

    private Vendor() {}

    static void reset() {
        up = true;
        second = false;
        otherwise = 0;
        bootAnim = systemUi = 0;
        CALLS.clear();
        DEATHS.clear();
        ANSWERS.clear();
        STRUCTS.clear();
        BYTES.clear();
        OTHERS.clear();
        SHOWS.clear();
        FIELDS.clear();
        effect = null;
        writes = Fate.ANSWERED;
        FATES.clear();
        TIMES.clear();
        MEANWHILE.clear();
        began();
    }

    /** While the vendor works on {@code call}, {@code happens}. */
    static void during(String call, Runnable happens) { MEANWHILE.put(call, happens); }

    /** The app's process starts now. */
    static void began() { began = SystemClock.elapsedRealtime(); }

    /** The next {@code times} of {@code call} do not reach the vendor. */
    static void lose(String call, int times) {
        FATES.put(call, Fate.LOST);
        TIMES.put(call, times);
    }

    /** The next {@code call} reaches the vendor, and its answer is not what was asked for. */
    static void refuse(String call) {
        FATES.put(call, Fate.REFUSED);
        TIMES.put(call, 1);
    }

    static int answer(String call) { return ANSWERS.getOrDefault(call, otherwise); }

    /** The vendor keeps what {@code write} brings, and {@code read} answers it. */
    static void keeps(int write, int read) { keeps(String.valueOf(write), String.valueOf(read)); }

    static void keeps(String write, String read) { SHOWS.put(write, read); }

    static void keepsNothing() { SHOWS.clear(); }

    /** As {@link #keeps}, in one field of the struct that {@code read} answers. */
    static void keepsField(String write, String read, int field) { FIELDS.put(write, new Object[] {read, field, 0}); }

    /** From now on the vendor goes {@code by} further than {@code write} asks. */
    static void jumps(String write, int by) { FIELDS.get(write)[2] = by; }

    /** A write arrived with {@code value}. */
    static void written(String call, int value) {
        String read = SHOWS.get(call);
        if (read != null) ANSWERS.put(read, value);
        Object[] field = FIELDS.get(call);
        if (field != null) STRUCTS.get((String) field[0])[(int) field[1]] = value + (int) field[2];
    }

    /** One call arrives: it is written down, and the test's word on it. */
    static Fate asked(String call) {
        int left = TIMES.getOrDefault(call, 0);
        String name = call.substring(0, call.indexOf('('));
        Fate f = left > 0 ? FATES.get(call) : SHOWS.containsKey(name) || FIELDS.containsKey(name) ? writes : Fate.ANSWERED;
        if (left > 0) TIMES.put(call, left - 1);
        CALLS.add((SystemClock.elapsedRealtime() - began) + " " + call
                + (f == Fate.LOST ? " lost" : f == Fate.REFUSED ? " refused" : ""));
        Runnable happens = MEANWHILE.remove(call);
        if (happens != null) happens.run();
        if (f == Fate.ANSWERED && effect != null) effect.accept(call);
        return f;
    }

    /** The vendor process dies; {@code lost}: the new one starts without the boot states of the old one. */
    static void die(boolean lost) {
        List<Runnable> told = new ArrayList<>(DEATHS);
        DEATHS.clear();
        if (lost) bootAnim = systemUi = 0;
        for (Runnable r : told) r.run();
    }

    /** What came since the last look. */
    static List<String> calls() {
        List<String> out = new ArrayList<>(CALLS);
        CALLS.clear();
        return out;
    }
}
