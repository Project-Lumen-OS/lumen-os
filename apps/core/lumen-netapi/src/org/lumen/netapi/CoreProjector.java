// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.netapi;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.lumen.moduleapi.CoreProtocol;
import org.lumen.moduleapi.CorePort;

/**
 * The projector as the network API app sees it (netapi of lumen-modules): every {@link Projector} call is one Lumen Core
 * operation (lumen-module-api CoreProtocol), answered in the projector app by the same menu engine the API used when it
 * ran there (lumen-menu MenuRemote): the menu's features, reads, writes, actions and screens (info, features, read,
 * set, run, open) and the remote's requests (capability control, API level 5). A Core that is not there or not ready
 * answers like a projector that is not ready. Plain Java: on Android the port is the Core's provider
 * (CoreClient.port), in host tests Core itself. Any thread but the main thread (every call blocks).
 */
public final class CoreProjector implements Projector {
    private final CorePort core;
    private volatile List<Feature> features;

    public CoreProjector(CorePort core) {
        this.core = core;
    }

    private Map<String, Object> call(String op, Map<String, Object> args) {
        Map<String, Object> r = core.call(op, args == null ? new HashMap<>() : args);
        return r == null ? new HashMap<>() : r;
    }

    private Map<String, Object> control(String verb, Object... kv) {
        Map<String, Object> a = new HashMap<>();
        for (int k = 0; k < kv.length; k += 2) a.put((String) kv[k], kv[k + 1]);
        return call(CoreProtocol.CAP_CONTROL + CoreProtocol.CAPABILITY_SEPARATOR + verb, a);
    }

    /** Core's capability signal (lumen-core ReadingCaps, verb info); null when the unit has no reader. */
    @Override public Map<String, Object> signal() {
        Map<String, Object> r = call(CoreProtocol.CAP_SIGNAL + CoreProtocol.CAPABILITY_SEPARATOR + SIGNAL_INFO, null);
        if (!CorePort.ok(r)) return null;
        Map<String, Object> out = new LinkedHashMap<>(r);
        out.remove(CoreProtocol.KEY_OK);
        return out;
    }

    /** The verb of Core's signal capability. */
    static final String SIGNAL_INFO = "info";

    @Override public Map<String, String> info() {
        Map<String, Object> r = call(CoreProtocol.OP_INFO, null);
        Map<String, String> m = new LinkedHashMap<>();
        m.put("model", str(r, CoreProtocol.KEY_MODEL));
        m.put("name", str(r, CoreProtocol.KEY_NAME));
        m.put("device", str(r, CoreProtocol.KEY_DEVICE));
        m.put("build", str(r, CoreProtocol.KEY_LUMEN));
        return m;
    }

    @Override public List<Feature> features() {
        List<Feature> f = features;
        if (f != null) return f;
        Map<String, Object> r = call(CoreProtocol.OP_FEATURES, null);
        if (!CorePort.ok(r)) return Collections.emptyList();
        String[] ids = strings(r, CoreProtocol.KEY_IDS), kinds = strings(r, CoreProtocol.KEY_KINDS);
        String[] options = strings(r, CoreProtocol.KEY_OPTIONS);
        int[] min = ints(r, CoreProtocol.KEY_MIN), max = ints(r, CoreProtocol.KEY_MAX);
        List<Feature> out = new ArrayList<>();
        for (int k = 0; k < ids.length; k++) {
            String o = k < options.length ? options[k] : "";
            out.add(new Feature(ids[k], k < kinds.length ? kinds[k] : INFO,
                    o.isEmpty() ? Collections.emptyList() : Arrays.asList(o.split("\\|")),
                    k < min.length ? min[k] : 0, k < max.length ? max[k] : 0));
        }
        features = Collections.unmodifiableList(out);
        return features;
    }

    @Override public Map<String, String> read() {
        Map<String, Object> r = call(CoreProtocol.OP_READ, null);
        if (!CorePort.ok(r)) return Collections.emptyMap();
        Map<String, String> m = new LinkedHashMap<>();
        String[] ids = strings(r, CoreProtocol.KEY_IDS), values = strings(r, CoreProtocol.KEY_VALUES);
        for (int k = 0; k < ids.length && k < values.length; k++) m.put(ids[k], values[k]);
        return m;
    }

    @Override public Outcome set(String id, String value) {
        Map<String, Object> a = new HashMap<>();
        a.put(CoreProtocol.KEY_ID, id);
        a.put(CoreProtocol.KEY_VALUE, value);
        return outcome(call(CoreProtocol.OP_SET, a));
    }

    @Override public Outcome run(String id) { return outcome(call(CoreProtocol.OP_RUN, one(CoreProtocol.KEY_ID, id))); }

    @Override public Outcome open(String id) { return outcome(call(CoreProtocol.OP_OPEN, one(CoreProtocol.KEY_ID, id))); }

    @Override public boolean key(String key, String action) {
        return CorePort.ok(control(CoreProtocol.CONTROL_KEY, CoreProtocol.KEY_ID, key, CoreProtocol.KEY_VALUE, action));
    }

    @Override public int[] volume() {
        Map<String, Object> r = control(CoreProtocol.CONTROL_VOLUME);
        if (!CorePort.ok(r)) return new int[] {0, 0};
        return new int[] {CorePort.i(r, CoreProtocol.KEY_MAX, 0), CorePort.i(r, CoreProtocol.KEY_VALUE, 0)};
    }

    @Override public boolean setVolume(int step) {
        return CorePort.ok(control(CoreProtocol.CONTROL_VOLUME_SET, CoreProtocol.KEY_VALUE, step));
    }

    @Override public Boolean muted() {
        Map<String, Object> r = control(CoreProtocol.CONTROL_VOLUME);
        return CorePort.ok(r) ? bool(r, CoreProtocol.KEY_ON) : null;
    }

    /** A projector whose Core does not answer is taken as asleep: it cannot be controlled now. */
    @Override public boolean awake() { return CorePort.b(control(CoreProtocol.CONTROL_AWAKE), CoreProtocol.KEY_ON); }

    @Override public Outcome standby() { return outcome(control(CoreProtocol.CONTROL_STANDBY)); }

    @Override public Boolean pictureOff() {
        Map<String, Object> r = control(CoreProtocol.CONTROL_PICTURE_OFF);
        return CorePort.ok(r) ? bool(r, CoreProtocol.KEY_ON) : null;
    }

    @Override public Outcome pictureOff(boolean off) {
        return outcome(control(CoreProtocol.CONTROL_PICTURE_OFF_SET, CoreProtocol.KEY_ON, off));
    }

    @Override public List<String> inputs() {
        Map<String, Object> r = control(CoreProtocol.CONTROL_INPUTS);
        return CorePort.ok(r) ? Arrays.asList(strings(r, CoreProtocol.KEY_IDS)) : Collections.emptyList();
    }

    @Override public String input() {
        Map<String, Object> r = control(CoreProtocol.CONTROL_INPUT);
        return CorePort.ok(r) ? str(r, CoreProtocol.KEY_VALUE, null) : null;
    }

    @Override public Outcome input(String input) {
        return outcome(control(CoreProtocol.CONTROL_INPUT_SET, CoreProtocol.KEY_VALUE, input));
    }

    @Override public Outcome autofocus() { return outcome(control(CoreProtocol.CONTROL_AUTOFOCUS)); }

    @Override public void notice(String what, String arg) {
        control(CoreProtocol.CONTROL_NOTICE, CoreProtocol.KEY_ID, what, CoreProtocol.KEY_VALUE, arg == null ? "" : arg);
    }

    @Override public boolean hasLensMemory() {
        return CorePort.b(control(CoreProtocol.CONTROL_LENS_MEMORY), CoreProtocol.KEY_ON);
    }

    @Override public LensMemory lensMemory() {
        Map<String, Object> r = control(CoreProtocol.CONTROL_LENS_MEMORY);
        if (!CorePort.ok(r) || !(r.get(CoreProtocol.KEY_SLOTS) instanceof int[])) return null;
        int[] ids = ints(r, CoreProtocol.KEY_SLOTS);
        String[] names = strings(r, CoreProtocol.KEY_NAMES);
        List<LensSlot> slots = new ArrayList<>();
        for (int k = 0; k < ids.length; k++) slots.add(new LensSlot(ids[k], k < names.length ? names[k] : ""));
        return new LensMemory(slots, CorePort.i(r, CoreProtocol.KEY_CURRENT, -1), CorePort.b(r, CoreProtocol.KEY_MOVING));
    }

    /** A Core that does not answer refuses the move like a projector that is not ready. */
    @Override public String lensBusy() {
        Map<String, Object> r = control(CoreProtocol.CONTROL_LENS_BUSY);
        if (!CorePort.ok(r)) return CoreProtocol.ERR_NOT_READY;
        return str(r, CoreProtocol.KEY_REASON, null);
    }

    @Override public Set<String> lensMotors() {
        Map<String, Object> r = control(CoreProtocol.CONTROL_LENS_MOTORS);
        return CorePort.ok(r) ? new LinkedHashSet<>(Arrays.asList(strings(r, CoreProtocol.KEY_NAMES)))
                : Collections.emptySet();
    }

    @Override public Outcome lensStep(String motor, String dir, int steps) {
        return outcome(control(CoreProtocol.CONTROL_LENS_STEP, CoreProtocol.KEY_ID, motor, CoreProtocol.KEY_VALUE, dir,
                CoreProtocol.KEY_STEPS, steps));
    }

    @Override public Outcome lensRecall(int id) {
        return outcome(control(CoreProtocol.CONTROL_LENS_RECALL, CoreProtocol.KEY_SLOT, id));
    }

    // ------------------------------------------------------------------ the app's own state in Core

    /**
     * The pairing Lumen Core handed over from the projector app (lumen-core NetApiHandover: Projector.HANDOVER_PIN,
     * Projector.HANDOVER_CLIENTS in this app's store in Core): {pin, clients}, a part null when absent, and both removed
     * from Core so it is taken once; null when there was nothing.
     */
    public static String[] takeHandover(CorePort core) {
        String pin = setting(core, Projector.HANDOVER_PIN), clients = setting(core, Projector.HANDOVER_CLIENTS);
        if (pin == null && clients == null) return null;
        for (String k : new String[] {Projector.HANDOVER_PIN, Projector.HANDOVER_CLIENTS}) {
            core.call(SETTINGS_REMOVE, one(CoreProtocol.KEY_KEY, k));
        }
        return new String[] {pin, clients};
    }

    /**
     * The app's row (Projector.ROW) as Core keeps it: false only when Core says it is off. The service stops for a
     * sleep too; only the row turned off forgets the paired clients, and a Core that does not answer forgets nothing.
     */
    public static boolean rowOn(CorePort core) {
        Map<String, Object> r = core.call(ROWS_VALUE, one(CoreProtocol.KEY_ID, Projector.ROW));
        return !CorePort.ok(r) || !"off".equals(r.get(CoreProtocol.KEY_VALUE));
    }

    /**
     * The live line under the app's row (CoreProtocol.noteKey, Core API 5): {@code text} while the API runs (the
     * pairing code and the address), null removes it (the row's own summary shows again).
     */
    public static void note(CorePort core, String text) {
        Map<String, Object> a = one(CoreProtocol.KEY_KEY, CoreProtocol.noteKey(Projector.ROW));
        if (text == null) {
            core.call(SETTINGS_REMOVE, a);
            return;
        }
        a.put(CoreProtocol.KEY_VALUE, text);
        core.call(SETTINGS_PUT, a);
    }

    static final String SETTINGS_GET = CoreProtocol.CAP_SETTINGS + CoreProtocol.CAPABILITY_SEPARATOR + "get";
    static final String SETTINGS_PUT = CoreProtocol.CAP_SETTINGS + CoreProtocol.CAPABILITY_SEPARATOR + "put";
    static final String SETTINGS_REMOVE = CoreProtocol.CAP_SETTINGS + CoreProtocol.CAPABILITY_SEPARATOR + "remove";
    static final String ROWS_VALUE = CoreProtocol.CAP_ROWS + CoreProtocol.CAPABILITY_SEPARATOR + "value";

    private static String setting(CorePort core, String key) {
        Map<String, Object> r = core.call(SETTINGS_GET, one(CoreProtocol.KEY_KEY, key));
        Object v = CorePort.ok(r) ? r.get(CoreProtocol.KEY_VALUE) : null;
        return v instanceof String && !((String) v).isEmpty() ? (String) v : null;
    }

    /** A Core answer as the menu's outcome: ok, refused with its reason, timeout, not ready, else failed. */
    static Outcome outcome(Map<String, Object> r) {
        if (CorePort.ok(r)) return Outcome.DONE;
        String e = str(r, CoreProtocol.KEY_ERROR, "");
        switch (e) {
            case CoreProtocol.ERR_REFUSED: return Outcome.refused(str(r, CoreProtocol.KEY_REASON, "refused"));
            case CoreProtocol.ERR_TIMEOUT: return Outcome.TIMEOUT;
            case CoreProtocol.ERR_NOT_READY: return Outcome.NOT_READY;
            default: return Outcome.FAILED;
        }
    }

    private static Map<String, Object> one(String key, Object value) {
        Map<String, Object> a = new HashMap<>();
        a.put(key, value);
        return a;
    }

    private static String str(Map<String, Object> r, String key) { return str(r, key, ""); }

    private static String str(Map<String, Object> r, String key, String none) {
        Object v = r == null ? null : r.get(key);
        return v instanceof String ? (String) v : none;
    }

    private static Boolean bool(Map<String, Object> r, String key) {
        Object v = r.get(key);
        return v instanceof Boolean ? (Boolean) v : null;
    }

    private static String[] strings(Map<String, Object> r, String key) {
        Object v = r.get(key);
        return v instanceof String[] ? (String[]) v : new String[0];
    }

    private static int[] ints(Map<String, Object> r, String key) {
        Object v = r.get(key);
        return v instanceof int[] ? (int[]) v : new int[0];
    }
}
