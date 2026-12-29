// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;
import java.util.stream.IntStream;

import org.lumen.control.Projector;
import org.lumen.moduleapi.CorePort;
import org.lumen.moduleapi.CoreProtocol;

/**
 * Core's capability {@link CoreProtocol#CAP_CONTROL} (API level 5, every model): what the remote and Lumen Home ask of
 * the projector besides the menu's rows (keys, volume, sleep, Turn off screen, the inputs, autofocus, a notice, the lens
 * memory, the lens steps and the four corners), for the image's own apps only: a caller signed by this image's platform key (the network
 * API app, netapi of lumen-modules, which the Store installs and updates with the key of the image). A module
 * signed by the Lumen module key is denied: these act like the remote in the user's hand. Every verb is one method of
 * the menu engine ({@link Projector}, lumen-menu MenuRemote), the same one the menu operations use, so the network API
 * answers from its own app exactly as it did inside the projector app. Plain Java, any thread (the engine waits for its
 * main thread itself).
 */
public final class ControlCap implements CoreCalls.Capability {
    /** One verb: what it asks of the projector, with the arguments of the call. */
    private interface Verb {
        Map<String, Object> answer(Projector p, Map<String, Object> args) throws Missing;
    }

    /** An argument is not there or is no value: nothing is asked of the projector. */
    private static final class Missing extends Exception {
        private static final long serialVersionUID = 1L;
    }

    private static final Map<String, Verb> TABLE = new LinkedHashMap<>();

    static {
        TABLE.put(CoreProtocol.CONTROL_KEY, (p, a) -> done(p.key(text(a, CoreProtocol.KEY_ID), text(a, CoreProtocol.KEY_VALUE))));
        TABLE.put(CoreProtocol.CONTROL_VOLUME, (p, a) -> volume(p));
        TABLE.put(CoreProtocol.CONTROL_VOLUME_SET, (p, a) -> done(p.setVolume(number(a, CoreProtocol.KEY_VALUE))));
        TABLE.put(CoreProtocol.CONTROL_AWAKE, (p, a) -> Map.of(CoreProtocol.KEY_ON, p.awake()));
        TABLE.put(CoreProtocol.CONTROL_STANDBY, (p, a) -> CoreCalls.outcome(p.standby()));
        TABLE.put(CoreProtocol.CONTROL_PICTURE_OFF, (p, a) -> known(CoreProtocol.KEY_ON, p.pictureOff()));
        TABLE.put(CoreProtocol.CONTROL_PICTURE_OFF_SET, (p, a) -> CoreCalls.outcome(p.pictureOff(yesOrNo(a, CoreProtocol.KEY_ON))));
        TABLE.put(CoreProtocol.CONTROL_INPUTS, (p, a) -> Map.of(CoreProtocol.KEY_IDS, list(p.inputs())));
        TABLE.put(CoreProtocol.CONTROL_INPUT, (p, a) -> known(CoreProtocol.KEY_VALUE, p.input()));
        TABLE.put(CoreProtocol.CONTROL_INPUT_SET, (p, a) -> CoreCalls.outcome(p.input(text(a, CoreProtocol.KEY_VALUE))));
        TABLE.put(CoreProtocol.CONTROL_AUTOFOCUS, (p, a) -> CoreCalls.outcome(p.autofocus()));
        TABLE.put(CoreProtocol.CONTROL_NOTICE, (p, a) -> {
            p.notice(text(a, CoreProtocol.KEY_ID), CoreCalls.word(a, CoreProtocol.KEY_VALUE));
            return Map.of();
        });
        TABLE.put(CoreProtocol.CONTROL_LENS_MEMORY, (p, a) -> lensMemory(p));
        TABLE.put(CoreProtocol.CONTROL_LENS_BUSY, (p, a) -> known(CoreProtocol.KEY_REASON, p.lensBusy()));
        TABLE.put(CoreProtocol.CONTROL_LENS_MOTORS, (p, a) -> Map.of(CoreProtocol.KEY_NAMES, list(p.lensMotors())));
        TABLE.put(CoreProtocol.CONTROL_LENS_STEP, (p, a) -> CoreCalls.outcome(
                p.lensStep(text(a, CoreProtocol.KEY_ID), text(a, CoreProtocol.KEY_VALUE), number(a, CoreProtocol.KEY_STEPS))));
        TABLE.put(CoreProtocol.CONTROL_LENS_RECALL, (p, a) -> CoreCalls.outcome(p.lensRecall(number(a, CoreProtocol.KEY_SLOT))));
        TABLE.put(CoreProtocol.CONTROL_CORNERS, (p, a) -> corners(p, Boolean.TRUE.equals(a.get(CoreProtocol.KEY_POINTS))));
        TABLE.put(CoreProtocol.CONTROL_CORNER_STEP, (p, a) -> CoreCalls.outcome(
                p.cornerStep(text(a, CoreProtocol.KEY_ID), text(a, CoreProtocol.KEY_VALUE), number(a, CoreProtocol.KEY_STEPS))));
    }

    static final String[] VERBS = TABLE.keySet().toArray(new String[0]);

    private final Supplier<Projector> engine;

    /** @param engine the projector app's menu engine (null until the app built it) */
    public ControlCap(Supplier<Projector> engine) {
        this.engine = engine;
    }

    @Override public String[] verbs() { return VERBS.clone(); }

    @Override public Map<String, Object> call(String verb, Map<String, Object> args, Object client) {
        if (!(client instanceof CoreCalls.Caller who) || !who.platform) return CoreCalls.error(CoreProtocol.ERR_DENIED);
        Verb v = TABLE.get(verb);
        if (v == null) return null;
        Projector p;
        try {
            p = engine.get();
        } catch (RuntimeException e) {
            p = null;
        }
        if (p == null) return CoreCalls.error(CoreProtocol.ERR_NOT_READY);
        try {
            return v.answer(p, args == null ? Map.of() : args);
        } catch (Missing e) {
            return CoreCalls.error(CoreProtocol.ERR_BAD_ARGS);
        }
    }

    // ---- the arguments

    private static String text(Map<String, Object> a, String key) throws Missing {
        String word = CoreCalls.word(a, key);
        if (word == null) throw new Missing();
        return word;
    }

    /** A whole number, also as text. */
    private static int number(Map<String, Object> a, String key) throws Missing {
        String word = CoreCalls.word(a, key);
        try {
            int n = word != null ? Integer.parseInt(word) : CorePort.i(a, key, Integer.MIN_VALUE);
            if (n != Integer.MIN_VALUE) return n;
        } catch (NumberFormatException e) {
            // no number
        }
        throw new Missing();
    }

    private static boolean yesOrNo(Map<String, Object> a, String key) throws Missing {
        if (a.get(key) instanceof Boolean yes) return yes;
        throw new Missing();
    }

    // ---- the answers

    private static Map<String, Object> done(boolean taken) { return taken ? Map.of() : CoreCalls.error(CoreProtocol.ERR_FAILED); }

    /** What the projector does not say now is left out. */
    private static Map<String, Object> known(String key, Object value) { return value == null ? Map.of() : Map.of(key, value); }

    private static String[] list(Collection<String> names) { return names == null ? new String[0] : names.toArray(new String[0]); }

    private static Map<String, Object> volume(Projector p) {
        int[] v = p.volume();
        boolean known = v != null && v.length == 2;
        Map<String, Object> r = CorePort.args(CoreProtocol.KEY_MAX, known ? v[0] : 0, CoreProtocol.KEY_VALUE, known ? v[1] : 0);
        r.putAll(known(CoreProtocol.KEY_ON, p.muted()));
        return r;
    }

    private static Map<String, Object> lensMemory(Projector p) {
        boolean has = p.hasLensMemory();
        Projector.LensMemory m = has ? p.lensMemory() : null;
        if (m == null) return Map.of(CoreProtocol.KEY_ON, has);
        return Map.of(CoreProtocol.KEY_ON, true, CoreProtocol.KEY_CURRENT, m.current, CoreProtocol.KEY_MOVING, m.moving,
                CoreProtocol.KEY_SLOTS, m.slots.stream().mapToInt(s -> s.id).toArray(),
                CoreProtocol.KEY_NAMES, m.slots.stream().map(s -> Objects.toString(s.name, "")).toArray(String[]::new));
    }

    /** Whether they are there costs the vendor nothing; where they stand is read when the caller wants it. */
    private static Map<String, Object> corners(Projector p, boolean read) {
        boolean has = p.hasCorners();
        Projector.Corners c = has && read ? p.corners() : null;
        if (c == null) return Map.of(CoreProtocol.KEY_ON, has);
        return Map.of(CoreProtocol.KEY_ON, true, CoreProtocol.KEY_WIDTH, c.width, CoreProtocol.KEY_HEIGHT, c.height,
                CoreProtocol.KEY_POINTS, IntStream.range(0, 2 * c.x.length).map(k -> k % 2 == 0 ? c.x[k / 2] : c.y[k / 2]).toArray());
    }
}
