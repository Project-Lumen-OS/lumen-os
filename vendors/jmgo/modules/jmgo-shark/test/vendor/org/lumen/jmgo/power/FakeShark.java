// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.jmgo.power;

import org.lumen.jmgo.shark.Shark;
import org.lumen.jmgo.shark.SharkCall;
import org.lumen.jmgo.shark.SharkException;
import org.lumen.jmgo.shark.SharkWire;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * A recording shark and wake flag: every call as one line ("put 205 0", "get 205", "flag 0"), answers queued. The light currents, the light with
 * its lasers and the flag are kept as the vendor and the kernel keep them: what was written is read, and the light takes its lasers along.
 */
public class FakeShark implements Shark, DlpPower.Flag {
    public final List<String> calls = new ArrayList<>();
    public final List<String> log = new ArrayList<>();
    public final Deque<Integer> putAnswers = new ArrayDeque<>();
    public final Deque<Integer> getAnswers = new ArrayDeque<>();
    /** What the converter of the board measures, by its channel. */
    public final Map<Integer, Integer> volts = new HashMap<>();
    /** What the fans were told last, and what they say of themselves. */
    public int[] duty, tachometer = {1443, 1467};
    /** The vendor answers no to every list of numbers. */
    public boolean refusesArrays;
    /** Calls that get no answer while the others do. */
    public final Set<SharkCall> gone = EnumSet.noneOf(SharkCall.class);
    /** The version of the light engine, and what it answers for the function it was asked for. */
    public String version = "3.0.4";
    public int[] function = {};
    /** The pin at the open end of the iris, "" for none. */
    public String pin = "1";
    public boolean dead;
    public boolean deadGet;
    /** 205 and 215 as the driver has them. */
    public int enable = 1, lasers = 1;
    /** The next reads of the freeze that the driver refuses, because the chip starts. */
    public int starting;
    /** The kernel's flag; null = it cannot be read. */
    public String flag = "1";
    /** The light currents of the vendor. */
    public String currents = "R1023G950B920C0";
    /** The vendor takes this many writes of the currents, then it answers no. */
    public int textWrites = Integer.MAX_VALUE;
    /** What the vendor keeps of a write, when it is something else. */
    public String keeps;

    @Override
    public int put(SharkCall call, int value) throws SharkException {
        Shark.require(call, SharkWire.PUT_INT);
        calls.add("put " + call.id + " " + value);
        if (dead) throw new SharkException("not running");
        int answer = putAnswers.isEmpty() ? 0 : putAnswers.poll();
        if (answer >= 0 && call == SharkCall.DISPLAY_SET_ENABLE) enable = lasers = value;
        if (answer >= 0 && call == SharkCall.DISPLAY_SET_LSR_ENABLE) lasers = value;
        return answer;
    }

    @Override
    public int get(SharkCall call) throws SharkException {
        Shark.require(call, SharkWire.GET_INT);
        calls.add("get " + call.id);
        if (dead || deadGet) throw new SharkException("not running");
        if (!getAnswers.isEmpty()) return getAnswers.poll();
        if (call == SharkCall.DISPLAY_IS_ENABLE) return enable;
        if (call == SharkCall.DISPLAY_GET_LSR_ENABLE) return lasers;
        return call == SharkCall.DISPLAY_IS_FREEZE && starting-- > 0 ? -1 : 0;
    }

    @Override
    public int putText(SharkCall call, String value) throws SharkException {
        Shark.require(call, SharkWire.PUT_STRING);
        calls.add("put " + call.id + " " + value);
        if (dead || gone.contains(call)) throw new SharkException("not running");
        if (textWrites-- <= 0) return -1;
        currents = keeps == null ? value : keeps;
        return 0;
    }

    @Override
    public String getText(SharkCall call) throws SharkException {
        Shark.require(call, SharkWire.GET_STRING);
        if (dead || deadGet || gone.contains(call)) throw new SharkException("not running");
        return call == SharkCall.DISPLAY_GET_VERSION ? version : currents;
    }

    @Override
    public int putArray(SharkCall call, int... values) throws SharkException {
        Shark.require(call, SharkWire.PUT_INT_ARRAY);
        calls.add("put " + call.id + " " + Arrays.toString(values));
        if (dead || gone.contains(call)) throw new SharkException("not running");
        if (refusesArrays) return -1;
        if (call == SharkCall.FAN_SET_DUTY) duty = values;
        return 0;
    }

    @Override
    public String readNode(SharkCall call) throws SharkException {
        Shark.require(call, SharkWire.READ_SYSFS);
        if (dead || deadGet || gone.contains(call)) throw new SharkException("not running");
        return pin;
    }

    /** A channel of the converter that nobody measures answers with nothing. */
    @Override
    public int[] getArray(SharkCall call, String key, int... what) throws SharkException {
        Shark.require(call, SharkWire.GET_INT_ARRAY);
        if (call != SharkCall.IIO_GET_VOLTAGES) {
            if (dead || deadGet || gone.contains(call)) throw new SharkException("not running");
            return call == SharkCall.FAN_GET_TACHOMETER ? tachometer : function;
        }
        calls.add("array " + call.id + " " + key + " " + what[0]);
        if (dead || deadGet) throw new SharkException("not running");
        return volts.containsKey(what[0]) ? new int[] {volts.get(what[0])} : new int[0];
    }

    @Override
    public void write(String value) {
        calls.add("flag " + value);
        flag = value;
    }

    @Override
    public String read() { return flag; }

    DlpPower power() {
        return new DlpPower(this, this, log::add);
    }
}
