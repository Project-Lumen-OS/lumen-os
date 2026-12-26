// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.setup.net;

/**
 * One try to join a network, from the press to its end: which network, what is known so far and what that means. It asks nothing itself;
 * the step tells it what Android says ({@link #look}) and shows the answer. An answer to an older try finds another object here.
 */
public final class WifiAttempt {
    public enum Phase { CONNECTING, CHECKING, CAPTIVE, NO_INTERNET, CONNECTED, WRONG_PASSWORD, TIMEOUT }

    static final long TIMEOUT_MS = 30_000, NO_INTERNET_MS = 20_000, SAVED_EVERY_MS = 1_000, DISABLED_AFTER_MS = 3_000;

    public final String ssid;
    public final int sec;
    /** null for an open network and for a saved one */
    public final String password;
    public final boolean hidden;
    /** the saved network to join, -1: a new one is made */
    public final int networkId;
    public final long start;
    /** Android said that the password is refused */
    public boolean refused;
    private int baseline;
    private long onTarget, savedAsked;
    private Phase phase = Phase.CONNECTING;

    public WifiAttempt(String ssid, int sec, String password, boolean hidden, int networkId, long now) {
        this.ssid = ssid;
        this.sec = sec;
        this.password = password;
        this.hidden = hidden;
        this.networkId = networkId;
        this.start = now;
    }

    public Phase phase() { return phase; }

    public boolean secured() { return sec == WifiUtil.SEC_PSK || sec == WifiUtil.SEC_SAE; }

    /** What it has come to at {@code now}: joined to this network or not, and what Android found out about the internet behind it. */
    public Phase look(long now, boolean joined, boolean validated, boolean captive) {
        if (joined && validated) phase = Phase.CONNECTED;
        else if (joined && captive) {
            onTarget = 0;                                     // after the login the internet is looked for from the start
            phase = Phase.CAPTIVE;
        } else if (joined) {
            if (onTarget == 0) onTarget = now;
            phase = now - onTarget > NO_INTERNET_MS ? Phase.NO_INTERNET : Phase.CHECKING;
        } else if (refused && secured()) phase = Phase.WRONG_PASSWORD;
        else if (now - start > TIMEOUT_MS) phase = Phase.TIMEOUT;
        return phase;
    }

    /** Whether the saved network is to be asked now for a refused password: while it is not joined, once a second. */
    public boolean asksSaved(long now) {
        if (!secured() || savedAsked != 0 && now - savedAsked < SAVED_EVERY_MS) return false;
        savedAsked = now;
        return true;
    }

    /** How often Android had counted a wrong password for this network before the try. Worker thread, as {@link #wrong}. */
    public void before(int wrongPasswords) { baseline = wrongPasswords; }

    /** The saved network says that this try had a wrong password: Android counted one more, or has switched the network off for it. */
    public boolean wrong(int wrongPasswords, boolean disabled, long now) { return wrongPasswords > baseline || disabled && now - start > DISABLED_AFTER_MS; }
}
