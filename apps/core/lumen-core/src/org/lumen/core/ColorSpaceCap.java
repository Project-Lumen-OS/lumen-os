// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.LongSupplier;

import org.lumen.moduleapi.CorePort;
import org.lumen.moduleapi.CoreProtocol;

/**
 * Capability "colorspace" (Core API level 12) for the Auto colour space module: what the HDMI input on screen shows
 * (the vendor's HDR type and the colour space its AVI InfoFrame labels, the game picture) and the colour space row of
 * the projector. Core owns the vendor path ({@link Unit}: the signal panel's reads and the menu's colour space row
 * with its stock refusals and read-back, no call of its own); the rule (what to pick, when) lives in the module.
 *
 * <p>Rules: (1) a read is at most once per {@link Unit#minMs} (a faster ask gets the last one, marked
 * {@link CoreProtocol#KEY_LIMITED}), because every read costs vendor service time; (2) a write takes only a token of
 * {@link Unit#options} and answers with the value read back, never a guess; (3) the value is not held: the vendor saves a
 * colour space per input, picture mode and HDR type, so a write is the user's own kind of change and needs no lease,
 * the module remembers the value it replaced and gives it back itself; (4) one read or write at a time; (5) one module
 * steers: while one says what its Auto stands for ({@link CoreProtocol#COLORSPACE_AUTO}), a write or a mark of another is
 * refused {@link CoreProtocol#KEY_BUSY}, or each would take the write of the other for the user's.
 */
public final class ColorSpaceCap implements CoreCalls.Capability {
    /** What one read of the input on screen found. */
    public static final class Facts {
        /** The HDMI input on screen, 0 = none (the internal player, the home screen). */
        public int port;
        /** The input shows a signal with a size. */
        public boolean present;
        /** The vendor's HDR type and colour space code, null when unread. */
        public Integer hdrType, label;
        /** The game picture is on. */
        public boolean game;
        /** The row's token of the slot on screen and the picture mode token, set only when the value was asked. */
        public String value, mode;
        /**
         * The vendor switches the colour space in the lens mode on now (null = the unit does not tell): false in the
         * 5-segment Boost mode, where dispcomm.ini LensDispSupportColorSpace {1, 0} says it does not. Set only when the
         * value was asked, from the unit's own lens mode read.
         */
        public Boolean switchable;
    }

    /**
     * A family with a control of its own beside the menu's row (its stock closes the row in the AI
     * picture modes), handed to Core by the family (LumenCore.colorSpace). The reads of the label, the HDR type and the
     * picture's size are the signal reader's, the label from the receiver's report where the stock has no label call.
     * Every call runs on Core's thread, one at a time.
     */
    public interface Path {
        /** The tokens the control takes in the stock order; empty = none on this unit. */
        List<String> options();

        /** {the colour space of the slot on screen (a token), the picture mode (a token)}, null items = unread. */
        String[] state() throws Exception;

        /** The vendor switches the colour space in the lens mode now; null = not told. */
        Boolean switchable() throws Exception;

        /** Writes {@code token} as the control writes it, with the family's stock refusals: null when done, else the reason. */
        String write(String token) throws Exception;
    }

    /** The family's path: its signal reads and its colour space row. */
    public interface Unit {
        /** The tokens the row takes on this unit, in the stock order; empty = no colour space row or label here. */
        List<String> options();

        /** One fresh read; {@code withValue}: also the row's value and the picture mode (a full menu read, costlier). */
        Facts read(boolean withValue) throws Exception;

        /** Writes {@code token} as the menu row does: null when done, else the refusal (the menu's reason). */
        String write(String token) throws Exception;

        /** The shortest time between two reads. */
        long minMs();

        /** The stock lets its user change the colour space in a game: its game menu has it. */
        default boolean inGame() { return false; }

        /** {@link #label} is there: the vendor has a call for the label alone. */
        default boolean labels() { return false; }

        /** The input on screen and its label, nothing else. */
        default Facts label() throws Exception { return new Facts(); }
    }

    private final Unit unit;
    private final LongSupplier clock;
    private final Object io = new Object();
    private Map<String, Object> last, lastLabel;
    private boolean lastValue;
    private long lastAt, labelAt;
    /** What Auto stands for now and the client that said it (a module's own mark, cleared when it is gone). */
    private volatile String autoToken;
    private volatile Object autoClient;

    public ColorSpaceCap(Unit unit, LongSupplier clock) {
        this.unit = unit;
        this.clock = clock;
    }

    /** The colour space the Auto module stands for now (a token of the row), null = none: for the signal panel. */
    public String autoToken() {
        String t = autoToken;
        return t != null && unit.options().contains(t) ? t : null;
    }

    @Override public synchronized void clientGone(Object client) {
        if (client.equals(autoClient)) {
            autoToken = null;
            autoClient = null;
        }
    }

    @Override public String[] verbs() {
        if (unit.options().isEmpty()) return new String[0];
        return unit.labels() ? new String[] {CoreProtocol.COLORSPACE_INFO, CoreProtocol.COLORSPACE_SET, CoreProtocol.COLORSPACE_AUTO, CoreProtocol.COLORSPACE_LABEL}
                : new String[] {CoreProtocol.COLORSPACE_INFO, CoreProtocol.COLORSPACE_SET, CoreProtocol.COLORSPACE_AUTO};
    }

    @Override public Map<String, String> limits() {
        if (unit.options().isEmpty()) return Collections.emptyMap();
        return Map.of("options", String.join(",", unit.options()), "min_ms", String.valueOf(unit.minMs()));
    }

    @Override public Map<String, Object> call(String verb, Map<String, Object> args, Object client) throws Exception {
        if (unit.options().isEmpty()) return null;
        return switch (verb) {
            case CoreProtocol.COLORSPACE_INFO -> info(CorePort.b(args, CoreProtocol.KEY_ON));
            case CoreProtocol.COLORSPACE_LABEL -> unit.labels() ? label() : null;
            case CoreProtocol.COLORSPACE_SET -> taken(client) ? CoreCalls.refused(CoreProtocol.KEY_BUSY) : set(CorePort.s(args, CoreProtocol.KEY_VALUE));
            case CoreProtocol.COLORSPACE_AUTO -> auto(CoreCalls.word(args, CoreProtocol.KEY_VALUE), client);
            default -> null;
        };
    }

    /** The module's mark: what Auto stands for now ("BT.2020 (Auto)" in the signal panel); empty = none. */
    private Map<String, Object> auto(String token, Object client) {
        if (token != null && !unit.options().contains(token)) return CoreCalls.refused(CoreProtocol.COLORSPACE_NOT_A_VALUE);
        synchronized (this) {
            if (taken(client)) return CoreCalls.refused(CoreProtocol.KEY_BUSY);
            autoToken = token;
            autoClient = token == null ? null : client;
        }
        return Collections.emptyMap();
    }

    /** Another module than {@code client} steers the colour space now. */
    private boolean taken(Object client) {
        Object steers = autoClient;
        return steers != null && !CoreCalls.sameApp(steers, client);
    }

    private Map<String, Object> info(boolean withValue) throws Exception {
        synchronized (io) {
            long now = clock.getAsLong();
            if (last != null && now - lastAt < unit.minMs() && (!withValue || lastValue)) {
                return limited(last);
            }
            Map<String, Object> m = render(unit.read(withValue));
            last = m;
            lastValue = withValue;
            lastAt = now;
            return m;
        }
    }

    /** The label alone, at the pace of {@link #info}. Neither is an answer to the other. */
    private Map<String, Object> label() throws Exception {
        synchronized (io) {
            long now = clock.getAsLong();
            if (lastLabel != null && now - labelAt < unit.minMs()) return limited(lastLabel);
            Facts f = unit.label();
            lastLabel = known(CorePort.args(CoreProtocol.KEY_PORT, f.port, CoreProtocol.KEY_LABEL, f.label));
            labelAt = now;
            return lastLabel;
        }
    }

    private static Map<String, Object> limited(Map<String, Object> last) {
        Map<String, Object> m = new LinkedHashMap<>(last);
        m.put(CoreProtocol.KEY_LIMITED, true);
        return m;
    }

    private Map<String, Object> set(String want) throws Exception {
        if (want == null || !unit.options().contains(want)) return CoreCalls.refused(CoreProtocol.COLORSPACE_NOT_A_VALUE);
        synchronized (io) {
            String why;
            try {
                why = unit.write(want);
            } catch (Exception e) {
                why = CoreProtocol.COLORSPACE_VENDOR;
            }
            last = null;                                          // what was read before a write is no longer true
            if (why != null) return CoreCalls.refused(why);
            Map<String, Object> m = render(unit.read(true));      // the read-back: what the vendor kept
            last = m;
            lastValue = true;
            lastAt = clock.getAsLong();
            return m;
        }
    }

    private Map<String, Object> render(Facts f) {
        return known(CorePort.args(CoreProtocol.KEY_PORT, f.port, CoreProtocol.KEY_PRESENT, f.present, CoreProtocol.KEY_GAME, f.game,
                CoreProtocol.KEY_OPTIONS, unit.options().toArray(new String[0]), CoreProtocol.KEY_HDR_TYPE, f.hdrType, CoreProtocol.KEY_LABEL, f.label,
                CoreProtocol.KEY_VALUE, f.value, CoreProtocol.KEY_MODE, f.mode, CoreProtocol.KEY_SWITCHABLE, f.switchable,
                CoreProtocol.KEY_IN_GAME, unit.inGame() ? true : null));
    }

    /** What was not read is left out. */
    private static Map<String, Object> known(Map<String, Object> m) {
        m.values().removeIf(Objects::isNull);
        return m;
    }
}
