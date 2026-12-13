// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.module.auto3d;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

/**
 * "Auto 3D" for the HDMI input: switch the projector's 3D mode on when the signal on screen is 3D, back off when it
 * is 2D again. Pure state machine, no Android: the driver feeds one {@link Obs} per check and runs the returned
 * {@link Action}, and reports the vendor's answer to every switch-on with {@link #applied}.
 *
 * <p>Rules (each one has a test in test/Auto3dTest):
 * <ul>
 * <li>Only proofs switch: a VSIF that announces 3D or a frame-packed timing ({@link Detection}); SBS/TB without a VSIF
 *     is never guessed.</li>
 * <li>Debounce: on after the same 3D layout for {@link #ON_STABLE_MS}, off after 2D for {@link #OFF_STABLE_MS}
 *     (HDCP re-authentication and source re-sync briefly drop facts); missing facts hold the state, and only after
 *     {@link #LOSS_GRACE_MS} without facts does an owned 3D go off.</li>
 * <li>Ownership: Auto 3D only turns off a mode it turned on itself. When the user (or the vendor, e.g. HDR) changes
 *     the 3D mode while Auto 3D owns it, Auto 3D lets go and waits for a 2D signal before acting again.</li>
 * <li>A 3D mode the projector lacks (model data, e.g. frame packing on a model whose stock has no such mode) gives one
 *     toast and no call. A vendor refusal is retried once after {@link #RETRY_MS}, then one toast.</li>
 * <li>Leaving the HDMI input, turning the setting off, or losing the signal for good turns an owned 3D off.</li>
 * </ul>
 */
public final class Auto3d {
    public static final long ON_STABLE_MS = 1_500, OFF_STABLE_MS = 3_000, LOSS_GRACE_MS = 5_000, RETRY_MS = 3_000;

    /** toast keys (strings live in the module's resources) */
    public static final String T_ON_SBS = "lumen_auto3d_on_sbs", T_ON_TB = "lumen_auto3d_on_tb",
            T_ON_FP = "lumen_auto3d_on_frame_packing", T_OFF = "lumen_auto3d_off",
            T_UNSUPPORTED = "lumen_auto3d_unsupported", T_REFUSED = "lumen_auto3d_refused";

    public enum State { IDLE, PENDING_ON, SWITCHING, ON_AUTO, PENDING_OFF, HOLD }

    /** One check: the setting, whether HDMI is on screen, what the signal is, what the projector reads back. */
    public static final class Obs {
        public final long nowMs;
        public final boolean enabled, hdmiOnScreen;
        public final Detection det;
        /** the projector's 3D mode read back now, null = unknown */
        public final Mode3d projector;

        public Obs(long nowMs, boolean enabled, boolean hdmiOnScreen, Detection det, Mode3d projector) {
            this.nowMs = nowMs;
            this.enabled = enabled;
            this.hdmiOnScreen = hdmiOnScreen;
            this.det = det == null ? Detection.UNKNOWN : det;
            this.projector = projector;
        }
    }

    /** What to do now: a 3D mode to send (null = none) and a toast (null = none). */
    public static final class Action {
        public static final Action NONE = new Action(null, null, null);
        public final Mode3d set;
        public final String toast, detail;

        Action(Mode3d set, String toast, String detail) {
            this.set = set;
            this.toast = toast;
            this.detail = detail;
        }

        public boolean none() { return set == null && toast == null; }

        @Override public String toString() {
            return none() ? "-" : (set == null ? "" : "set " + set) + (toast == null ? "" : " toast " + toast)
                    + (detail == null ? "" : " (" + detail + ")");
        }
    }

    private final Set<Mode3d> supported;
    private State state = State.IDLE;
    private Stereo candidate;
    private Mode3d owned, pending;
    private long since, lostSince = -1, plainSince = -1;
    private boolean retried;

    /** {@code supported}: the 3D modes this model's projector takes (model data). */
    public Auto3d(Set<Mode3d> supported) {
        this.supported = supported == null || supported.isEmpty() ? Collections.<Mode3d>emptySet()
                : Collections.unmodifiableSet(EnumSet.copyOf(supported));
    }

    public State state() { return state; }

    /** The mode Auto 3D turned on and still owns, null when none. */
    public Mode3d owned() { return owned; }

    public Action step(Obs o) {
        long now = o.nowMs;
        if (!o.enabled || !o.hdmiOnScreen) return release(o.projector);
        Detection d = o.det;
        if (d.source == Detection.Source.UNKNOWN) {
            if (lostSince < 0) lostSince = now;
            if (owned != null && now - lostSince >= LOSS_GRACE_MS) return release(o.projector);
            return Action.NONE;
        }
        lostSince = -1;
        // someone else changed the mode Auto 3D owns: let go, never fight the user or the vendor
        if (owned != null && state != State.SWITCHING && o.projector != null && o.projector != owned) {
            return hold(d, now, null, null, o.projector);
        }
        switch (state) {
            case IDLE:
                if (d.stereo.is3d()) candidate(d.stereo, now);
                return Action.NONE;
            case PENDING_ON:
                if (d.stereo != candidate) {
                    if (d.stereo.is3d()) follow(d.stereo, now);
                    else if (owned != null) { state = State.PENDING_OFF; since = now; }
                    else state = State.IDLE;
                    return Action.NONE;
                }
                if (now - since < ON_STABLE_MS) return Action.NONE;
                return switchOn(o, now);
            case SWITCHING:
                return Action.NONE;
            case ON_AUTO:
                if (d.stereo == candidate) return Action.NONE;
                if (d.stereo.is3d()) follow(d.stereo, now);
                else { state = State.PENDING_OFF; since = now; }
                return Action.NONE;
            case PENDING_OFF:
                if (d.stereo.is3d()) { follow(d.stereo, now); return Action.NONE; }
                if (now - since < OFF_STABLE_MS) return Action.NONE;
                Mode3d was = owned;
                reset();
                return was == null ? Action.NONE : new Action(Mode3d.OFF, T_OFF, null);
            case HOLD:
            default:
                if (d.stereo.is3d()) { plainSince = -1; return Action.NONE; }
                if (plainSince < 0) plainSince = now;
                if (now - plainSince >= OFF_STABLE_MS) reset();
                return Action.NONE;
        }
    }

    /** The vendor's answer to the switch-on this machine asked for; returns the toast to show. */
    public Action applied(Mode3d mode, boolean ok, String refusal, long nowMs) {
        if (state != State.SWITCHING || mode != pending) return Action.NONE;
        pending = null;
        if (ok) {
            owned = mode;
            state = State.ON_AUTO;
            return new Action(null, toastOn(mode), null);
        }
        if (!retried) {
            retried = true;
            state = State.PENDING_ON;
            since = nowMs - ON_STABLE_MS + RETRY_MS;
            return Action.NONE;
        }
        // still 3D on the wire (the refusal came for a 3D layout): wait in HOLD for a 2D signal
        state = State.HOLD;
        plainSince = -1;
        Mode3d off = owned != null ? Mode3d.OFF : null;
        owned = null;
        return new Action(off, T_REFUSED, refusal);
    }

    private Action switchOn(Obs o, long now) {
        Mode3d target = candidate.projectorMode();
        if (target == null || !supported.contains(target)) {
            return hold(o.det, now, T_UNSUPPORTED, candidate.name(), o.projector);
        }
        if (owned == null && o.projector != null && o.projector.on()) {
            // already in a 3D mode the user (or stock memory) chose: leave it alone
            return hold(o.det, now, null, null, o.projector);
        }
        if (owned == target) { state = State.ON_AUTO; return Action.NONE; }
        state = State.SWITCHING;
        pending = target;
        return new Action(target, null, null);
    }

    private void candidate(Stereo s, long now) {
        candidate = s;
        since = now;
        state = State.PENDING_ON;
    }

    /**
     * The 3D layout on the wire changed while Auto 3D shows (or waits to show) another one: when the mode it owns
     * already shows the new layout just keep it, else debounce the new layout and switch to it.
     */
    private void follow(Stereo s, long now) {
        if (owned != null && owned == s.projectorMode()) {
            candidate = s;
            state = State.ON_AUTO;
        } else {
            candidate(s, now);
        }
    }

    /**
     * Stop acting for this signal until it is 2D again. A mode Auto 3D still owns goes off with it (unless the
     * read-back proves someone else already changed it), so HOLD never leaves an orphan 3D mode behind.
     */
    private Action hold(Detection d, long now, String toast, String detail, Mode3d projector) {
        Mode3d off = owned != null && (projector == null || projector == owned) ? Mode3d.OFF : null;
        owned = null;
        state = State.HOLD;
        plainSince = d.stereo.is3d() ? -1 : now;
        return off == null && toast == null ? Action.NONE : new Action(off, toast, detail);
    }

    private Action release(Mode3d projector) {
        Mode3d was = owned;
        reset();
        if (was == null) return Action.NONE;
        // OFF is never refused by the vendor and harmless when already off; skip it only when the read-back proves
        // someone else already changed the mode
        if (projector != null && projector != was) return Action.NONE;
        return new Action(Mode3d.OFF, T_OFF, null);
    }

    private void reset() {
        state = State.IDLE;
        candidate = null;
        owned = null;
        pending = null;
        lostSince = -1;
        plainSince = -1;
        retried = false;
    }

    private static String toastOn(Mode3d m) {
        switch (m) {
            case FRAME_PACKING: return T_ON_FP;
            case TB: return T_ON_TB;
            default: return T_ON_SBS;
        }
    }
}
