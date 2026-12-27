// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.power;

import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.UserManager;

import org.lumen.projector.CallProvider;
import org.lumen.projector.Family;

import java.util.List;

/**
 * The current lamp-only standby state for the other apps of the image.
 *
 * Only {@link #call}: method {@value #METHOD} -> Bundle {standby: boolean} =
 * {@link StandbyState#isActive} (also true while a standby of this boot waits for its re-enter
 * after a process restart). Authority {@value #AUTHORITY}, exported, guarded by the signature
 * permission {@link StandbyState#PERMISSION_STANDBY_STATE}, checked by hand in call() (the
 * framework enforces a provider's read / write permissions only for query / insert / update / delete).
 *
 * A family without the lamp-only standby answers false and no CEC wake (Family.cecWake).
 *
 * Lumen OS 1.0: method {@value #METHOD_CEC_WAKE} (same permission): the CEC wake request of
 * org.lumen.tvinput (HdmiWatcher, &lt;Active Source&gt; during the lamp-only standby), answered by the cec module.
 *
 * Client: org.lumen.tvinput (HdmiWatcher) asks before every automatic HDMI switch (cable plug, HPD /
 * +5V re-assert, CEC &lt;Active Source&gt;, open on boot) and treats standby like "screen is off", so its
 * viewer and its TIF hardware audio patch never start behind the black standby screen. A query
 * instead of only the broadcast: it is right after a restart of either process.
 */
public final class StandbyStateProvider extends CallProvider {
    public static final String AUTHORITY = "org.lumen.projector.standbystate";
    public static final String METHOD = "standby_state";
    public static final String KEY_STANDBY = "standby";
    /**
     * Lumen OS 1.0 (cec module): org.lumen.tvinput saw a CEC source become the active source.
     * Extras port, la, type, vendor, osd -> {accepted, standby} (org.lumen.projector.cec.CecPolicy).
     */
    public static final String METHOD_CEC_WAKE = "cec_wake";
    /** Read-only handoff of the retired projector boot source to the TV input store. */
    private static final String METHOD_LEGACY_BOOT_SOURCE = "legacy_boot_source";

    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        Context c = getContext();
        if (method == null || !List.of(METHOD, METHOD_CEC_WAKE, METHOD_LEGACY_BOOT_SOURCE).contains(method)) return null;
        if (c == null || c.checkCallingPermission(StandbyState.PERMISSION_STANDBY_STATE) != PackageManager.PERMISSION_GRANTED) {
            throw new SecurityException("needs " + StandbyState.PERMISSION_STANDBY_STATE);
        }
        return switch (method) {
            case METHOD_CEC_WAKE -> Family.cecWake(c, extras);
            case METHOD_LEGACY_BOOT_SOURCE -> legacyBootSource(c);
            default -> {
                Bundle b = new Bundle();
                b.putBoolean(KEY_STANDBY, StandbyState.isActive());
                yield b;
            }
        };
    }

    /** No writes here. A missing value is Home; locked credential storage is retried by the reader. */
    private static Bundle legacyBootSource(Context c) {
        if (!c.getSystemService(UserManager.class).isUserUnlocked()) return null;
        int port;
        try {
            port = c.getSharedPreferences("boot_source", Context.MODE_PRIVATE).getInt("source", 0);
        } catch (ClassCastException e) {
            port = 0;
        }
        Bundle b = new Bundle();
        b.putInt("port", port);
        return b;
    }
}
