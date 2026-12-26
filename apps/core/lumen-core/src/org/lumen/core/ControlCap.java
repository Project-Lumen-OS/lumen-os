// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;

import org.lumen.moduleapi.CoreProtocol;
import org.lumen.control.Projector;

/**
 * Core's capability {@link CoreProtocol#CAP_CONTROL} (API level 5, every model): what the remote and Lumen Home ask of
 * the projector besides the menu's rows (keys, volume, sleep, Turn off screen, the inputs, autofocus, a notice, the lens
 * memory and the lens steps), for the image's own apps only: a caller signed by this image's platform key (the network
 * API app, netapi of lumen-modules, which the Store installs and updates with the key of the image). A module
 * signed by the Lumen module key is denied: these act like the remote in the user's hand. Every verb is one method of
 * the menu engine ({@link Projector}, lumen-menu MenuRemote), the same one the menu operations use, so the network API
 * answers from its own app exactly as it did inside the projector app. Plain Java, any thread (the engine waits for its
 * main thread itself).
 */
public final class ControlCap implements CoreCalls.Capability {
    static final String[] VERBS = {CoreProtocol.CONTROL_KEY, CoreProtocol.CONTROL_VOLUME, CoreProtocol.CONTROL_VOLUME_SET,
            CoreProtocol.CONTROL_AWAKE, CoreProtocol.CONTROL_STANDBY, CoreProtocol.CONTROL_PICTURE_OFF,
            CoreProtocol.CONTROL_PICTURE_OFF_SET, CoreProtocol.CONTROL_INPUTS, CoreProtocol.CONTROL_INPUT,
            CoreProtocol.CONTROL_INPUT_SET, CoreProtocol.CONTROL_AUTOFOCUS, CoreProtocol.CONTROL_NOTICE,
            CoreProtocol.CONTROL_LENS_MEMORY, CoreProtocol.CONTROL_LENS_BUSY, CoreProtocol.CONTROL_LENS_MOTORS,
            CoreProtocol.CONTROL_LENS_STEP, CoreProtocol.CONTROL_LENS_RECALL};

    private final Supplier<Projector> engine;

    /** @param engine the projector app's menu engine (null until the app built it) */
    public ControlCap(Supplier<Projector> engine) {
        this.engine = engine;
    }

    @Override public String[] verbs() { return VERBS.clone(); }

    @Override public Map<String, Object> call(String verb, Map<String, Object> args, Object client) {
        if (!(client instanceof CoreCalls.Caller) || !((CoreCalls.Caller) client).platform) {
            return CoreCalls.error(CoreProtocol.ERR_DENIED);
        }
        if (!Arrays.asList(VERBS).contains(verb)) return null;
        Projector p;
        try {
            p = engine.get();
        } catch (RuntimeException e) {
            p = null;
        }
        if (p == null) return CoreCalls.error(CoreProtocol.ERR_NOT_READY);
        return answer(p, verb, args == null ? new HashMap<>() : args);
    }

    private static Map<String, Object> answer(Projector p, String verb, Map<String, Object> a) {
        Map<String, Object> r = new HashMap<>();
        switch (verb) {
            case CoreProtocol.CONTROL_KEY: {
                String key = str(a, CoreProtocol.KEY_ID), action = str(a, CoreProtocol.KEY_VALUE);
                if (key == null || action == null) return CoreCalls.error(CoreProtocol.ERR_BAD_ARGS);
                return p.key(key, action) ? Collections.emptyMap() : CoreCalls.error(CoreProtocol.ERR_FAILED);
            }
            case CoreProtocol.CONTROL_VOLUME: {
                int[] v = p.volume();
                boolean known = v != null && v.length == 2;
                r.put(CoreProtocol.KEY_MAX, known ? v[0] : 0);
                r.put(CoreProtocol.KEY_VALUE, known ? v[1] : 0);
                Boolean muted = p.muted();
                if (muted != null) r.put(CoreProtocol.KEY_ON, muted);
                return r;
            }
            case CoreProtocol.CONTROL_VOLUME_SET: {
                Integer step = num(a, CoreProtocol.KEY_VALUE);
                if (step == null) return CoreCalls.error(CoreProtocol.ERR_BAD_ARGS);
                return p.setVolume(step) ? Collections.emptyMap() : CoreCalls.error(CoreProtocol.ERR_FAILED);
            }
            case CoreProtocol.CONTROL_AWAKE:
                r.put(CoreProtocol.KEY_ON, p.awake());
                return r;
            case CoreProtocol.CONTROL_STANDBY: return CoreCalls.outcome(p.standby());
            case CoreProtocol.CONTROL_PICTURE_OFF: {
                Boolean off = p.pictureOff();
                if (off != null) r.put(CoreProtocol.KEY_ON, off);
                return r;
            }
            case CoreProtocol.CONTROL_PICTURE_OFF_SET: {
                Object on = a.get(CoreProtocol.KEY_ON);
                if (!(on instanceof Boolean)) return CoreCalls.error(CoreProtocol.ERR_BAD_ARGS);
                return CoreCalls.outcome(p.pictureOff((Boolean) on));
            }
            case CoreProtocol.CONTROL_INPUTS: {
                List<String> in = p.inputs();
                r.put(CoreProtocol.KEY_IDS, in == null ? new String[0] : in.toArray(new String[0]));
                return r;
            }
            case CoreProtocol.CONTROL_INPUT: {
                String in = p.input();
                if (in != null) r.put(CoreProtocol.KEY_VALUE, in);
                return r;
            }
            case CoreProtocol.CONTROL_INPUT_SET: {
                String in = str(a, CoreProtocol.KEY_VALUE);
                if (in == null) return CoreCalls.error(CoreProtocol.ERR_BAD_ARGS);
                return CoreCalls.outcome(p.input(in));
            }
            case CoreProtocol.CONTROL_AUTOFOCUS: return CoreCalls.outcome(p.autofocus());
            case CoreProtocol.CONTROL_NOTICE: {
                String what = str(a, CoreProtocol.KEY_ID);
                if (what == null) return CoreCalls.error(CoreProtocol.ERR_BAD_ARGS);
                p.notice(what, str(a, CoreProtocol.KEY_VALUE));
                return Collections.emptyMap();
            }
            case CoreProtocol.CONTROL_LENS_MEMORY: return lensMemory(p, r);
            case CoreProtocol.CONTROL_LENS_BUSY: {
                String why = p.lensBusy();
                if (why != null) r.put(CoreProtocol.KEY_REASON, why);
                return r;
            }
            case CoreProtocol.CONTROL_LENS_MOTORS:
                r.put(CoreProtocol.KEY_NAMES, new ArrayList<>(p.lensMotors()).toArray(new String[0]));
                return r;
            case CoreProtocol.CONTROL_LENS_STEP: {
                String motor = str(a, CoreProtocol.KEY_ID), dir = str(a, CoreProtocol.KEY_VALUE);
                Integer steps = num(a, CoreProtocol.KEY_STEPS);
                if (motor == null || dir == null || steps == null) return CoreCalls.error(CoreProtocol.ERR_BAD_ARGS);
                return CoreCalls.outcome(p.lensStep(motor, dir, steps));
            }
            case CoreProtocol.CONTROL_LENS_RECALL: {
                Integer slot = num(a, CoreProtocol.KEY_SLOT);
                if (slot == null) return CoreCalls.error(CoreProtocol.ERR_BAD_ARGS);
                return CoreCalls.outcome(p.lensRecall(slot));
            }
            default: throw new IllegalStateException("a verb without an answer: " + verb);
        }
    }

    private static Map<String, Object> lensMemory(Projector p, Map<String, Object> r) {
        boolean has = p.hasLensMemory();
        r.put(CoreProtocol.KEY_ON, has);
        if (!has) return r;
        Projector.LensMemory m = p.lensMemory();
        if (m == null) return r;
        int[] ids = new int[m.slots.size()];
        String[] names = new String[m.slots.size()];
        for (int k = 0; k < ids.length; k++) {
            ids[k] = m.slots.get(k).id;
            names[k] = Objects.toString(m.slots.get(k).name, "");
        }
        r.put(CoreProtocol.KEY_SLOTS, ids);
        r.put(CoreProtocol.KEY_NAMES, names);
        r.put(CoreProtocol.KEY_CURRENT, m.current);
        r.put(CoreProtocol.KEY_MOVING, m.moving);
        return r;
    }

    private static String str(Map<String, Object> a, String key) {
        Object v = a.get(key);
        return v instanceof String && !((String) v).isEmpty() ? (String) v : null;
    }

    private static Integer num(Map<String, Object> a, String key) {
        Object v = a.get(key);
        if (v instanceof Integer) return (Integer) v;
        if (v instanceof Long) return (int) (long) (Long) v;
        if (v instanceof String) {
            try {
                return Integer.parseInt((String) v);
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return null;
    }
}
