// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.netapi;

import java.util.List;
import java.util.Map;

/**
 * What the network API may ask of the projector: the engines the remote and the menu already use (the menu's own
 * reads and writes, its actions and screens, the remote's keys and volume, Turn off screen, the Source key, Lumen
 * Home's Sleep and Autofocus requests). The API names no vendor, model or HAL; the projector app gives the one
 * implementation (lumen-menu MenuRemote). Every call may block up to a few seconds and never runs on the main thread.
 */
public interface Projector {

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
    }

    String TOGGLE = "toggle", CHOICE = "choice", SLIDER = "slider", ACTION = "action", SCREEN = "screen", INFO = "info";

    /** How a write, action or open ended. */
    final class Outcome {
        public enum Kind { DONE, REFUSED, FAILED, NOT_READY, TIMEOUT }

        public final Kind kind;
        /** REFUSED: why, as the menu names it (a string resource name or a short token); else null. */
        public final String reason;

        private Outcome(Kind kind, String reason) {
            this.kind = kind;
            this.reason = reason;
        }

        public static final Outcome DONE = new Outcome(Kind.DONE, null);
        public static final Outcome FAILED = new Outcome(Kind.FAILED, null);
        public static final Outcome NOT_READY = new Outcome(Kind.NOT_READY, null);
        public static final Outcome TIMEOUT = new Outcome(Kind.TIMEOUT, null);

        public static Outcome refused(String reason) { return new Outcome(Kind.REFUSED, reason); }

        @Override public String toString() { return reason == null ? kind.name() : kind + " " + reason; }
    }

    /** Model code, marketing name, device name and Lumen build of this unit. */
    Map<String, String> info();

    /** The features the menu offers on this unit, in menu order. */
    List<Feature> features();

    /** The current value of every readable feature (id to value); a value the device did not answer is left out. */
    Map<String, String> read();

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

    /** Autofocus the way the remote's focus key starts it; false where the unit has none. */
    Outcome autofocus();

    /** Shows a short notice on the projector: {@link #NOTICE_PAIR_CODE} or {@link #NOTICE_PAIRED} with its text. */
    void notice(String what, String arg);

    String NOTICE_PAIR_CODE = "pair_code", NOTICE_PAIRED = "paired";
}
