// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.control;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The projector for a caller without its remote, Lumen Core and through it the network API and the modules of the Store: the engines
 * the remote and the menu already use (the menu's own reads and writes, its actions and screens, the remote's keys and
 * volume, Turn off screen, the Source key, Lumen Home's Sleep and Autofocus requests). It names no vendor, model or HAL; the
 * projector app gives the one implementation (lumen-menu MenuRemote). Every call may block up to a few seconds and never runs on
 * the main thread.
 */
public interface Projector {

    // ------------------------------------------------------------------ the network API as an app of its own

    /**
     * The network API's app (netapi of lumen-modules: an app that the Store installs and
     * updates; older images carried it): its own menu row {@link #ROW} turns it on (Lumen Core binds it while the row
     * is on and Android is awake). Before it was an app, the projector app ran the API and kept the switch and the paired
     * clients in its preferences {@link #OLD_PREFS} (keys {@link #OLD_ON}, {@link #OLD_PIN}, {@link #OLD_CLIENTS}):
     * Lumen Core hands them over once (lumen-core NetApiHandover) into the app's store in Core, the row's value and
     * {@link #HANDOVER_PIN}, {@link #HANDOVER_CLIENTS}, which the app takes into its own pairing at its first start, so a
     * paired controller keeps working after the update.
     */
    String MODULE = "org.lumen.module.netapi", ROW = "network_control";
    String OLD_PREFS = "lumen_netapi", OLD_ON = "on", OLD_PIN = "pin", OLD_CLIENTS = "clients";
    String HANDOVER_PIN = "handover.pin", HANDOVER_CLIENTS = "handover.clients";

    /** A feature of this unit as the menu offers it: its id, kind and the values it takes. */
    final class Feature {
        public final String id;
        /** toggle, choice, slider, action, screen or info (lumen-menu FeatureKind, lower case). */
        public final String kind;
        /** choice: the option tokens; else empty. */
        public final List<String> options;
        /** slider: the range; else 0. */
        public final int min, max;

        public Feature(String id, String kind, List<String> options, int min, int max) {
            this.id = id;
            this.kind = kind;
            this.options = options;
            this.min = min;
            this.max = max;
        }

        public boolean settable() {
            return TOGGLE.equals(kind) || CHOICE.equals(kind) || SLIDER.equals(kind);
        }

        /** It has a value: what can be set, and what is only shown. */
        public boolean readable() { return settable() || INFO.equals(kind); }
    }

    String TOGGLE = "toggle", CHOICE = "choice", SLIDER = "slider", ACTION = "action", SCREEN = "screen", INFO = "info";

    /** How a write, action or open ended. */
    final class Outcome {
        public enum Kind { DONE, REFUSED, FAILED, NOT_READY, TIMEOUT }

        /** DONE: the projector took the command. That it has the value now is known from {@link #now} alone. */
        public final Kind kind;
        /** REFUSED: why, as the menu names it (a string resource name or a short token); else null. */
        public final String reason;
        /** DONE of a write: the value that the projector reads after it; null when it was not read, or for no write. */
        public final String now;

        private Outcome(Kind kind, String reason, String now) {
            this.kind = kind;
            this.reason = reason;
            this.now = now;
        }

        public static final Outcome DONE = new Outcome(Kind.DONE, null, null);
        public static final Outcome FAILED = new Outcome(Kind.FAILED, null, null);
        public static final Outcome NOT_READY = new Outcome(Kind.NOT_READY, null, null);
        public static final Outcome TIMEOUT = new Outcome(Kind.TIMEOUT, null, null);

        /** {@link #DONE}, and the projector reads {@code now} then (null: it was not read). */
        public static Outcome done(String now) { return now == null ? DONE : new Outcome(Kind.DONE, null, now); }

        public static Outcome refused(String reason) { return new Outcome(Kind.REFUSED, reason, null); }

        @Override public String toString() { return kind + (reason == null ? "" : " " + reason) + (now == null ? "" : ", reads " + now); }
    }

    /**
     * The projector answers now. False: its app is starting again or did not answer, so nothing that is asked of it is known, and no
     * answer of the calls below stands for one.
     */
    default boolean ready() { return true; }

    /** Model code, marketing name, device name and Lumen build of this unit. */
    Map<String, String> info();

    /** The features the menu offers on this unit, in menu order. */
    List<Feature> features();

    /** The current value of every readable feature (id to value); a value the device did not answer is left out. */
    Map<String, String> read();

    /** One answer to the question for every value: what the projector said, and what it has and did not say. */
    final class Reading {
        public final Map<String, String> values;
        /** The readable features whose value is not known now. They are there: no value may stand in for theirs. */
        public final Set<String> unread;

        public Reading(Map<String, String> values, Set<String> unread) {
            this.values = values;
            this.unread = unread;
        }
    }

    /** {@link #read}, and the features whose value was asked for and not said. */
    default Reading reading() { return new Reading(read(), Collections.emptySet()); }

    /** Writes a toggle ("on" / "off"), choice (an option token) or slider (a number), after the stock refusals. */
    Outcome set(String id, String value);

    /** Runs an action feature after the stock refusals. */
    Outcome run(String id);

    /** Opens a screen feature as its menu row does. */
    Outcome open(String id);

    /** Presses a remote key (lumen-control RemoteKey name, lower case): click, down or up. */
    boolean key(String key, String action);

    /** Media volume {max, current}; {0, 0} when unknown. */
    int[] volume();

    boolean setVolume(int step);

    /** True when the sound is muted, null when unknown. */
    Boolean muted();

    /** True while the projector is on and awake (it cannot answer in standby). */
    boolean awake();

    /** The sleep of the remote's power key. */
    Outcome standby();

    /** True while Turn off screen holds the picture off; null when this unit has no such feature. */
    Boolean pictureOff();

    Outcome pictureOff(boolean off);

    /** The inputs a user can pick: "home" and the HDMI ports ("hdmi1" ...). */
    List<String> inputs();

    /** The input on screen ("home" or "hdmiN"), null when unknown. */
    String input();

    Outcome input(String input);

    /** Autofocus the way the remote's focus key starts it; {@link Outcome#FAILED} where the unit has none. */
    Outcome autofocus();

    /** Shows a short notice on the projector: {@link #NOTICE_PAIR_CODE} or {@link #NOTICE_PAIRED} with its text. */
    void notice(String what, String arg);

    /** {@link #NOTICE_PAIRED_LINK}: a client paired whose token is also taken in the address (?token=). */
    String NOTICE_PAIR_CODE = "pair_code", NOTICE_PAIRED = "paired", NOTICE_PAIRED_LINK = "paired_link";

    // ------------------------------------------------------------------ the signal on screen

    /**
     * The input signal as the projector's signal panel shows it (Lumen Core's capability signal, lumen-core
     * SignalInfo): {@code port} (the HDMI port on screen, 0 = none), {@code width}, {@code height}, {@code rate_centi}
     * (1/100 Hz) and, where the unit reads them, {@code rate_milli} (the same in mHz, Core API 14), {@code hdr}
     * (lumen-signal's token: hdr_sdr, hdr_hdr10, hdr_dolby, hdr_hlg, hdr_hdr10_plus, hdr_vivid, hdr_other),
     * {@code interlaced}, {@code vrr}, {@code allm}, {@code range}. Null where this unit has no signal reader.
     */
    default Map<String, Object> signal() { return null; }

    // ------------------------------------------------------------------ stored lens positions (the stock lens memory)

    /** One stored lens position: the vendor's id and the name the user gave it. */
    final class LensSlot {
        public final int id;
        public final String name;

        public LensSlot(int id, String name) {
            this.id = id;
            this.name = name;
        }
    }

    /** The stored lens positions in the vendor's order, the one the lens stands on (-1: none) and a move running. */
    final class LensMemory {
        public final List<LensSlot> slots;
        public final int current;
        public final boolean moving;

        public LensMemory(List<LensSlot> slots, int current, boolean moving) {
            this.slots = slots;
            this.current = current;
            this.moving = moving;
        }
    }

    /**
     * True where this unit keeps stored lens positions that {@link #lensRecall} moves to without opening a screen (its
     * stock lens memory list). Cheap. False: no lens memory endpoint but the screen of {@code zoom.memory}.
     */
    default boolean hasLensMemory() { return false; }

    /** The stored lens positions as the projector's own list reads them; null when they could not be read now. */
    default LensMemory lensMemory() { return null; }

    /** Why no lens and no corner may move now (a screen of the projector or an auto keystone has the motors, the eye protection covers the picture), or null. */
    default String lensBusy() { return null; }

    /**
     * Moves the lens to the stored position {@code id} exactly as OK on that row of the projector's own list does, and
     * blocks until the vendor answered (the motors stopped, then one autofocus pass): several seconds.
     */
    default Outcome lensRecall(int id) { return Outcome.FAILED; }

    // ------------------------------------------------------------------ lens steps (one call moves a motor)

    /** The motors of {@link #lensMotors}: the focus, the optical zoom, the lens shift, and the lens shift in the small steps of its screen. */
    String FOCUS = "focus", ZOOM = "zoom", SHIFT = "shift", SHIFT_FINE = "shift_fine";

    /**
     * The lens motors this unit moves by steps without its screen ({@link #FOCUS}, {@link #ZOOM}, {@link #SHIFT},
     * {@link #SHIFT_FINE}), empty where none. Cheap.
     */
    default Set<String> lensMotors() { return Collections.emptySet(); }

    /**
     * Moves {@code motor} {@code steps} steps towards {@code dir} (focus: near, far; zoom: bigger, smaller; shift: up,
     * down, left, right) with the vendor calls one short press on its screen sends, and blocks until the motor stopped:
     * DONE, refused {@code at_end} at the end of travel, {@code lens_moving} while another move runs, {@code eye_protection} when the eye
     * protection covers the picture before the last step (those before it are done), FAILED.
     */
    default Outcome lensStep(String motor, String dir, int steps) { return Outcome.FAILED; }

    // ------------------------------------------------------------------ the four corners of the picture (the manual keystone)

    /** The names of the corners, in the order of {@link Corners#x}. */
    List<String> CORNERS = List.of("top_left", "top_right", "bottom_right", "bottom_left");

    /** Where the four corners of the picture stand on the panel of the projector, in its pixels, counted from the top left. */
    final class Corners {
        /** The panel. */
        public final int width, height;
        /** One number for each of {@link Projector#CORNERS}. */
        public final int[] x, y;

        public Corners(int width, int height, int[] x, int[] y) {
            this.width = width;
            this.height = height;
            this.x = x;
            this.y = y;
        }
    }

    /** True where this unit has the manual keystone by four corners, which {@link #corners} reads and {@link #cornerStep} moves. */
    default boolean hasCorners() { return false; }

    /** The corners as the projector holds them now; null when they could not be read. */
    default Corners corners() { return null; }

    /**
     * Moves {@code corner} (one of {@link #CORNERS}) {@code steps} pixels up, down, left or right, with the checks and limits of the
     * projector's own corner screen, and blocks until it is there: DONE, refused {@code at_end} at the edge of the panel or where the
     * projector allows no such picture (then nothing moved), {@code reset_first} while the corners can only be reset, FAILED.
     */
    default Outcome cornerStep(String corner, String dir, int steps) { return Outcome.FAILED; }
}
