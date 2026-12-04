// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.model;

/**
 * What the update chip in Home's corner says (2026-11-30: people did not see that an update was waiting). Pure:
 * the activity reads the updater's state (content://org.lumen.updater, call state, ProjectorBridge.updateState) and
 * the version the user hid, and paints the result.
 *
 * <p>An offer (available, downloaded, paused) says Update Lumen OS X.Y; a download or install under way says it runs;
 * an installed update waiting for the restart says Restart to update. Nothing while idle, checking, after an error,
 * without a version, or for the version the user hid (held OK on the chip, Hide): once per version, the next version
 * shows again. After the install the updater no longer offers it, so the chip goes by itself.
 */
public final class UpdateOffer {
    public static final int NONE = 0, OFFER = 1, BUSY = 2, RESTART = 3;
    public static final UpdateOffer HIDDEN = new UpdateOffer(NONE, "");

    public final int kind;
    /** The offered Lumen OS version ("" with NONE). */
    public final String version;

    private UpdateOffer(int kind, String version) {
        this.kind = kind;
        this.version = version;
    }

    /**
     * {@code state} the updater's state name (idle, checking, available, downloading, paused, downloaded, installing,
     * ready, error; null when the updater is missing or refused), {@code version} the offered version, {@code hidden}
     * the version the user hid ("" none).
     */
    public static UpdateOffer of(String state, String version, String hidden) {
        String v = version == null ? "" : version.trim();
        if (state == null || v.isEmpty() || v.equals(hidden)) return HIDDEN;
        switch (state) {
            case "available":
            case "downloaded":
            case "paused":
                return new UpdateOffer(OFFER, v);
            case "downloading":
            case "installing":
                return new UpdateOffer(BUSY, v);
            case "ready":
                return new UpdateOffer(RESTART, v);
            default:
                return HIDDEN;
        }
    }

    public boolean shown() {
        return kind != NONE;
    }

    /** The same text on the chip: no repaint, no layout pass. */
    public boolean same(UpdateOffer o) {
        return o != null && o.kind == kind && o.version.equals(version);
    }

    @Override
    public String toString() {
        return kind == NONE ? "none" : (kind == OFFER ? "offer:" : kind == BUSY ? "busy:" : "restart:") + version;
    }
}
