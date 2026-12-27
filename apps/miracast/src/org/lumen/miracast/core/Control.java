// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.miracast.core;

/**
 * Plain decisions of the control API that other Lumen apps use (StateProvider, the projector's quick menu), kept
 * free of Android so the host checks can run them: which setting a call changes, how a switch value is read, and
 * the one status the settings screen and the quick menu both show.
 */
public final class Control {
    private Control() {}

    /** call("state"): the current settings and status. */
    public static final String STATE = "state";
    /** call("set_enabled", "1" | "0"): screen mirroring on or off. */
    public static final String SET_ENABLED = "set_enabled";
    /** call("set_ask", "1" | "0"): ask before every connection, or not. */
    public static final String SET_ASK = "set_ask";
    /** call("set_quality", "1" | "-1"): the next or the previous picture quality (WfdQuality.step), then the state. */
    public static final String SET_QUALITY = "set_quality";
    /** call("follow_name"): drop the receiver's own name, it lists the system device name again, then the state. */
    public static final String FOLLOW_NAME = "follow_name";
    /** call("hold_discovery", ms): no peer discovery for ms (a lease, DiscoveryHold), "0" ends it, then the state. */
    public static final String HOLD_DISCOVERY = "hold_discovery";

    /** "1" is on, "0" is off, anything else is null: the call then changes nothing. */
    public static Boolean parseSwitch(String arg) {
        if ("1".equals(arg)) return Boolean.TRUE;
        if ("0".equals(arg)) return Boolean.FALSE;
        return null;
    }

    /**
     * The status line: off while the setting is off, starting until the service runs, the peer while a session
     * runs, then the state of Wi-Fi Direct and its fault: a lasting one (Wi-Fi Direct
     * does not answer, or the system cannot finish a connection) makes the receiver FAULT, so the status line names
     * the cause instead of starting forever.
     */
    public static ReceiverStatus status(boolean enabled, boolean serviceUp, boolean mirroring, P2pState p2p, P2pHealth.Fault fault) {
        if (!enabled) return ReceiverStatus.OFF;
        if (!serviceUp) return ReceiverStatus.STARTING;
        if (mirroring) return ReceiverStatus.IN_USE;
        if (p2p == P2pState.UNSUPPORTED) return ReceiverStatus.UNSUPPORTED;
        if (p2p == P2pState.WIFI_OFF) return ReceiverStatus.NO_WIFI;
        if (P2pHealth.lasting(fault)) return ReceiverStatus.FAULT;
        return p2p == P2pState.VISIBLE ? ReceiverStatus.READY : ReceiverStatus.STARTING;
    }
}
