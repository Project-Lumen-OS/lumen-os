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

/** A recording shark and wake flag: every call as one line ("put 205 0", "get 205", "flag 0"), answers queued. */
final class FakeShark implements Shark, DlpPower.Flag {
    final List<String> calls = new ArrayList<>();
    final List<String> log = new ArrayList<>();
    final Deque<Integer> putAnswers = new ArrayDeque<>();
    final Deque<Integer> getAnswers = new ArrayDeque<>();
    String flagValue = "1";
    boolean dead;
    boolean deadGet;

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
