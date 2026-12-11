// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.eyeguard;

/**
 * State of the stock eye-protection drawer /system/bin/nativeui on the Lumen X50 image (pure, host-tested).
 *
 * Inputs, all system properties:
 *  - sys.lumen.nui, set once per boot by tools/ota/image/lumen_blobs.sh (post-fs-data) and lumen_nui.rc:
 *    "ok" (both need=eye files verified and bound: the service may start), "missing" / "missing:PATH" (no blobs
 *    partition, or a file not there), "bad:WHY" (a file or the partition failed a check), "target:", "noplaceholder:",
 *    "option:", "mount:" (the bind could not be set up), and "down" (lumen_nui.rc: init.svc.nativeui went stopped);
 *  - init.svc.nativeui: "running" while the drawer runs (oneshot, as on stock: never restarted in a boot);
 *  - sys.boot_completed: before it, "ok" with the service not yet running is the normal start-up order
 *    (class main starts nativeui on nonencrypted), so it waits; after it, that is a failure.
 * Eye follow (vendor mode 0) has a drawn mask only in {@link NuiKind#OK}. Every other value, also one this code does not
 * know, means the vendor's mask command draws nothing (libxgimi never falls back, devices/g0111/stock analysis
 * section 5): fail closed.
 */
final class NuiState {
    final NuiKind kind;
    final String nui;
    final String svc;

    private NuiState(NuiKind kind, String nui, String svc) {
        this.kind = kind;
        this.nui = nui;
        this.svc = svc;
    }

    static NuiState of(String nui, String svc, boolean bootCompleted) { return of(nui, svc, "", bootCompleted); }

    /** {@code stub}: sys.lumen.nui_fifo, "ready" where the image's fifo stub answers the vendor (the Lumen eye card). */
    static NuiState of(String nui, String svc, String stub, boolean bootCompleted) {
        String n = nui == null ? "" : nui;
        String s = svc == null ? "" : svc;
        return new NuiState("ready".equals(stub) ? NuiKind.CARD : classify(n, s, bootCompleted), n, s);
    }

    private static NuiKind classify(String n, String s, boolean boot) {
        if ("stopped".equals(s) || "down".equals(n)) return NuiKind.DOWN;
        if ("ok".equals(n)) {
            if ("running".equals(s)) return NuiKind.OK;
            return boot ? NuiKind.NOT_RUNNING : NuiKind.PENDING;
        }
        if (n.isEmpty()) return boot ? NuiKind.UNKNOWN : NuiKind.PENDING;
        if ("missing".equals(n) || n.startsWith("missing:")) return NuiKind.MISSING;
        if (n.startsWith("bad:")) return NuiKind.BAD;
        return NuiKind.SETUP;
    }

    /** Eye follow must be refused and not kept. */
    boolean unsafe() {
        return kind != NuiKind.OK && kind != NuiKind.PENDING && kind != NuiKind.CARD;
    }

    /**
     * The vendor's eye card is answered: the stock drawer is verified and running, or the image's fifo stub answers it
     * and this app draws the Lumen card (every RS30). A blank episode may end and restore on it.
     */
    boolean ready() {
        return kind == NuiKind.OK || kind == NuiKind.CARD;
    }

    /** The only state in which eye follow (mode 0) may be offered: the drawer is verified and running. */
    boolean eyeFollowAllowed() {
        return kind == NuiKind.OK;
    }

    @Override public boolean equals(Object o) {
        if (!(o instanceof NuiState)) return false;
        NuiState x = (NuiState) o;
        return kind == x.kind && nui.equals(x.nui) && svc.equals(x.svc);
    }

    @Override public int hashCode() {
        return (kind.hashCode() * 31 + nui.hashCode()) * 31 + svc.hashCode();
    }

    @Override public String toString() {
        return kind + " (sys.lumen.nui=" + nui + ", init.svc.nativeui=" + svc + ")";
    }
}
