// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.updater;

/**
 * What follows the end of an update_engine install (UpdateService.onComplete). Plain Java: host test DeltaTest.
 * <p>
 * A Lumen payload carries the system only. update_engine copies every other partition of ro.product.ab_ota_partitions
 * (the XGIMI set) from the running half into the other one and checks each copy against the checksum it read of the
 * running half when the install began. The X50 family mounts one of them, xgimiconfig, read-write: the vendor's
 * picture service writes it when the input or a picture setting changes. A write during the install makes the copy
 * differ from that checksum and update_engine ends with code 20 (kDownloadStateInitializationError), for a delta and
 * for the full package alike (a tester's X50 on 2026-12-01: an HDMI switch 15 s into a delta install of beta 26). Such an
 * end says nothing about the package, so the same package is installed once more with the files it has. A second
 * code 20 of the same package on the same build counts as the package's own fault: a delta gives way to the full
 * package (DeltaRule), a full package shows its error in plain words (Outcome.installError).
 */
final class ApplyEnd {
    private ApplyEnd() {}

    enum Next {
        /** The other half is written and checked: restart to finish. */
        READY,
        /**
         * The other half is written and checked, the slot not switched yet (an image with a last copy installs with
         * SWITCH_SLOT_ON_REBOOT=0): the last copy, then update_engine switches the slot (Finish).
         */
        FINISH,
        /** The user cancelled: the download stays. */
        KEEP,
        /** The same package once more, its files kept. */
        RETRY,
        /** The delta did not fit: the full package of the same release is the offer. */
        FULL,
        /** The error stays on screen. */
        ERROR
    }

    /** update_engine's kDownloadStateInitializationError: a partition the install reads is not what it was. */
    static final int CODE_SOURCE_CHANGED = 20;
    /** Installs of one package on one build that may end with code 20 before it counts as the package's fault. */
    static final int TRIES = 2;

    /**
     * @param code         update_engine's end code (negative: no answer)
     * @param delta        the installed package is a delta
     * @param failedBefore earlier code 20 ends of this package on the running build ({@link #failures})
     */
    static Next of(int code, boolean delta, int failedBefore) { return of(code, delta, failedBefore, false); }

    /**
     * @param lastCopy the image copies its last copy itself (Finish): the install ran without the slot switch, so its
     *                 end 52 (kUpdatedButNotActive) asks for the last step; without it 52 is READY as before
     */
    static Next of(int code, boolean delta, int failedBefore, boolean lastCopy) {
        if (code == Ota.ERR_UPDATED_BUT_NOT_ACTIVE && lastCopy) return Next.FINISH;
        if (code == Ota.ERR_SUCCESS || code == Ota.ERR_UPDATED_BUT_NOT_ACTIVE) return Next.READY;
        if (code == Ota.ERR_USER_CANCELED) return Next.KEEP;
        if (code == CODE_SOURCE_CHANGED && failedBefore + 1 < TRIES) return Next.RETRY;
        if (delta && DeltaRule.applyFailed(code)) return Next.FULL;
        return Next.ERROR;
    }

    /**
     * The applyPayload header of the slot switch: none at the end of the install when the image copies its last copy
     * itself (Finish asks update_engine for the switch after that copy), else at once as before.
     */
    static String switchHeader(boolean lastCopy) { return "SWITCH_SLOT_ON_REBOOT=" + (lastCopy ? "0" : "1"); }

    /**
     * The code 20 ends of package {@code sha} on build {@code build} kept in {@code stored} ("build|sha|count"): 0 for
     * another build or package, for a unit without a build id and for anything unreadable.
     */
    static int failures(String stored, String build, String sha) {
        String[] f = stored == null ? new String[0] : stored.split("\\|", -1);
        if (f.length != 3 || build.isEmpty() || !f[0].equals(build) || !f[1].equals(sha)) return 0;
        try {
            return Math.max(0, Integer.parseInt(f[2]));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** {@code stored} after one more code 20 end of {@code sha} on {@code build} (one package and build kept). */
    static String failed(String stored, String build, String sha) {
        return build + "|" + sha + "|" + (failures(stored, build, sha) + 1);
    }
}
