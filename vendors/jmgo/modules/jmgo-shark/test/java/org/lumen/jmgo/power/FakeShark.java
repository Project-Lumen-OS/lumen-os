// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.jmgo.power;

import org.lumen.jmgo.shark.Shark;
import org.lumen.jmgo.shark.SharkCall;
import org.lumen.jmgo.shark.SharkException;
import org.lumen.jmgo.shark.SharkWire;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/**
 * A recording shark and wake flag: every call as one line ("put 205 0", "get 205", "flag 0"), answers queued. The light currents are kept
 * as the vendor keeps them: what was written is read.
 */
public final class FakeShark implements Shark, DlpPower.Flag {
    public final List<String> calls = new ArrayList<>();
    public final List<String> log = new ArrayList<>();
    public final Deque<Integer> putAnswers = new ArrayDeque<>();
    public final Deque<Integer> getAnswers = new ArrayDeque<>();
    String flagValue = "1";
    public boolean dead;
    public boolean deadGet;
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
        return putAnswers.isEmpty() ? 0 : putAnswers.poll();
    }

    @Override
    public int get(SharkCall call) throws SharkException {
        Shark.require(call, SharkWire.GET_INT);
        calls.add("get " + call.id);
        if (dead || deadGet) throw new SharkException("not running");
        return getAnswers.isEmpty() ? 0 : getAnswers.poll();
    }

    @Override
    public int putText(SharkCall call, String value) throws SharkException {
        Shark.require(call, SharkWire.PUT_STRING);
        calls.add("put " + call.id + " " + value);
        if (dead) throw new SharkException("not running");
        if (textWrites-- <= 0) return -1;
        currents = keeps == null ? value : keeps;
        return 0;
    }

    @Override
    public String getText(SharkCall call) throws SharkException {
        Shark.require(call, SharkWire.GET_STRING);
        if (dead || deadGet) throw new SharkException("not running");
        return currents;
    }

    @Override
    public void write(String value) {
        calls.add("flag " + value);
        flagValue = value;
    }

    @Override
    public String read() {
        return flagValue;
    }

    DlpPower power() {
        return new DlpPower(this, this, log::add);
    }
}
