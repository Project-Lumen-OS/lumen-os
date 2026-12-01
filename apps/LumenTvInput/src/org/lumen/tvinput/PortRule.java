// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.tvinput;

/**
 * The one rule of an HDMI port's state and name. PortState feeds it what the framework and our sessions report,
 * HdmiStateProvider serves the result to every app (lumen-hdmiports: Lumen Home's chips, the menu's HDMI page and its
 * input list, the Source key), the viewer shows it. Plain Java, host-tested (test/PortRuleTest.java).
 *
 * <p>A port is connected ({@link #ON}, {@link #ASLEEP} or {@link #NO_SIGNAL}) when any of these holds:
 * <ul>
 *   <li>+5V: the framework's input state of the port is CONNECTED (the HDMI hotplug; stock reads exactly this,
 *       xhplayer / XGIMI Home MstPlayManager.checkSignalSourceVersionP: {@code getInputState(id) == 0});</li>
 *   <li>a CEC device on the port: a source, or an audio system (an ARC / eARC soundbar, an AVR), whose HDMI output
 *       may send no +5V at all;</li>
 *   <li>a stable signal: a session of ours shows a picture from it.</li>
 * </ul>
 * Rules in order: no input yet -> {@link #UNKNOWN}; a picture -> {@link #ON}; a CEC source in standby (or listed while
 * +5V is gone and it is not waking: a source going to sleep drops +5V before its power status says so) ->
 * {@link #ASLEEP}; +5V -> {@link #ON}, {@link #NO_SIGNAL} while a session gets no video; a source still listed ->
 * {@link #NO_SIGNAL}; an audio system -> {@link #ASLEEP} in standby, else {@link #ON}; else
 * {@link #DISCONNECTED}.
 *
 * <p>The name: the user's label of the input, else the source's (brand or its own CEC name), else the audio system's
 * own CEC name (the eARC port reads "LG WOWCAST"), else none. A source without a name is never called by the AVR's.
 */
final class PortRule {
    static final int UNKNOWN = 0, ON = 1, ASLEEP = 2, NO_SIGNAL = 3, DISCONNECTED = 4;
    private static final String[] NAMES = {"unknown", "on", "asleep", "no_signal", "disconnected"};

    /** HdmiControlManager.POWER_STATUS_*. */
    static final int POWER_UNKNOWN = -1, POWER_ON = 0, POWER_STANDBY = 1, POWER_TRANSIENT_TO_ON = 2,
            POWER_TRANSIENT_TO_STANDBY = 3;
    /** TvInputManager.INPUT_STATE_CONNECTED: the port has +5V. */
    static final int TIF_CONNECTED = 0;

    private PortRule() {}

    /**
     * {@code inputState}: the port input's framework state; {@code source} / {@code sourcePower}: a CEC source
     * listed on the port and its power status; {@code audio} / {@code audioPower}: an audio system listed there;
     * {@code picture}: a session on the port shows video; {@code noSignal}: a session on it reports none.
     */
    static int classify(boolean portKnown, int inputState, boolean source, int sourcePower, boolean audio,
            int audioPower, boolean picture, boolean noSignal) {
        if (!portKnown) return UNKNOWN;
        if (picture) return ON;
        boolean fiveVolt = inputState == TIF_CONNECTED;
        if (source) {
            if (standby(sourcePower)) return ASLEEP;
            if (!fiveVolt && sourcePower != POWER_TRANSIENT_TO_ON) return ASLEEP;
        }
        if (fiveVolt) return noSignal ? NO_SIGNAL : ON;
        if (source) return NO_SIGNAL;
        if (audio) return standby(audioPower) ? ASLEEP : ON;
        return DISCONNECTED;
    }

    /** What to call the device on the port, null without a name (see the class comment). */
    static String title(String custom, boolean source, String sourceName, String audioName) {
        if (!blank(custom)) return custom;
        if (source) return blank(sourceName) ? null : sourceName;
        return blank(audioName) ? null : audioName.trim();
    }

    /** Something is on the port. */
    static boolean connected(int state) {
        return state == ON || state == ASLEEP || state == NO_SIGNAL;
    }

    static String name(int state) {
        return state >= 0 && state < NAMES.length ? NAMES[state] : NAMES[UNKNOWN];
    }

    private static boolean standby(int power) {
        return power == POWER_STANDBY || power == POWER_TRANSIENT_TO_STANDBY;
    }

    private static boolean blank(String s) {
        return s == null || s.trim().isEmpty();
    }
}
