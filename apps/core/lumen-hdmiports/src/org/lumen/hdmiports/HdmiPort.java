// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.hdmiports;

/**
 * One HDMI port as org.lumen.tvinput's PortState describes it (its hdmi_state provider, bundle "port_n"). The state
 * rule lives there and only there (org.lumen.tvinput PortRule): {@link #ON} a picture, +5V or a CEC device that is on
 * (an ARC / eARC soundbar counts), {@link #ASLEEP} a CEC device in standby, {@link #NO_SIGNAL} +5V without video,
 * {@link #DISCONNECTED} no +5V, no CEC device, no picture. +5V is the framework's input state of the port (TIF
 * CONNECTED), which stock reads the same way (XGIMI Home and xhplayer MstPlayManager: getInputState == 0 is signal
 * in). The CEC name is only a label ({@link #title}). Every app takes "connected" ({@link #connected}) and the words of
 * a state ({@link #wordKey}, HdmiPorts.words) from here, never a rule or a wording of its own.
 */
public final class HdmiPort {
    public static final int UNKNOWN = 0, ON = 1, ASLEEP = 2, NO_SIGNAL = 3, DISCONNECTED = 4;
    private static final String[] NAMES = {"unknown", "on", "asleep", "no_signal", "disconnected"};
    /** The words of each state: the shared texts of lumen-common-strings (module.conf depends on it). */
    private static final String[] WORDS = {"lumen_not_connected", "lumen_connected", "lumen_asleep", "lumen_no_signal",
            "lumen_not_connected"};
    /** The framework's input state of a port with +5V (TvInputManager.INPUT_STATE_CONNECTED). */
    static final int TIF_CONNECTED = 0;

    public final int port;
    /** The port input, and the CEC device's own input when there is one (open it to route to the device). */
    public final String inputId, childInputId;
    /** The port's label ("HDMI 1 (ARC)") and what to call the device on it (null: no name known). */
    public final String label, title;
    /** "console", "player" or "other": the glyph of the device's kind. */
    public final String kind;
    public final int state, inputState, accent;

    public HdmiPort(int port, String inputId, String childInputId, String label, String title, String kind, int state,
            int inputState, int accent) {
        this.port = port;
        this.inputId = inputId;
        this.childInputId = childInputId;
        this.label = label;
        this.title = title;
        this.kind = kind;
        this.state = state;
        this.inputState = inputState;
        this.accent = accent;
    }

    /** The state of a provider name ("on" ...), {@link #UNKNOWN} for anything else. */
    public static int state(String name) {
        for (int i = 0; i < NAMES.length; i++) if (NAMES[i].equals(name)) return i;
        return UNKNOWN;
    }

    public static String name(int state) {
        return state >= 0 && state < NAMES.length ? NAMES[state] : NAMES[UNKNOWN];
    }

    /** A cable with a powered device is in: the stock "signal in" (+5V), what the Source key steps to first. */
    public boolean plugged() {
        return inputState == TIF_CONNECTED;
    }

    /** Something is on the port (on, asleep or without a picture): the one "connected" of every app. */
    public static boolean connected(int state) {
        return state == ON || state == ASLEEP || state == NO_SIGNAL;
    }

    public boolean connected() {
        return connected(state);
    }

    /** The shared text of a state ("Connected", "Asleep", "No signal", else "Not connected"): HdmiPorts.words. */
    public static String wordKey(int state) {
        return state > UNKNOWN && state < WORDS.length ? WORDS[state] : WORDS[UNKNOWN];
    }

    /** The input that shows the device: its CEC input when there is one, else the port's. */
    public String target() {
        return childInputId != null && !childInputId.isEmpty() ? childInputId : inputId;
    }
}
