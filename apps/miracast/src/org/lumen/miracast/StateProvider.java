// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.miracast;

import android.content.Context;
import android.os.Binder;
import android.os.Bundle;
import android.util.Log;

import org.lumen.miracast.core.Control;
import org.lumen.miracast.core.DiscoveryHold;
import org.lumen.miracast.core.ReceiverStatus;
import org.lumen.system.CallProvider;

/**
 * content://org.lumen.miracast, the screen mirroring switches for other Lumen apps (the projector's quick menu tile).
 * Callers need org.lumen.miracast.permission.CONTROL (signature: only apps signed with the platform key).
 *   call("state")                 -> the state below
 *   call("set_enabled", "1"|"0")  -> on or off, then the state
 *   call("set_ask", "1"|"0")      -> ask before connecting or not, then the state
 *   call("set_quality", "1"|"-1") -> the next (or the one before) picture quality, then the state
 *   call("follow_name")           -> the name follows the system device name again, then the state
 *   call("hold_discovery", ms)    -> no peer discovery for ms (at most 2 min, renewed by the caller), "0" ends
 *                                    it, then the state: the AirPlay app holds it during its sessions
 * State keys: enabled, ask (boolean), name (what phones and computers list), status (the status line in the
 * user's language), quality (the picture quality in the user's language), code (ReceiverStatus name), detail (the cause behind STARTING or FAULT in the user's language,
 * or what keeps phones away while it is READY, empty when there is none), mirroring (boolean). A bad method or value changes nothing and
 * returns null. The quick menu and the casting screen of Lumen AirPlay show and change these; the page of the receiver
 * itself is SettingsActivity.
 */
public final class StateProvider extends CallProvider {
    static final String PERM_CONTROL = "org.lumen.miracast.permission.CONTROL";
    /** call("diag"): verdict, report and the last finished attempt of the stage diagnostics. */
    static final String DIAG = "diag";

    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        Context c = getContext();
        c.enforceCallingOrSelfPermission(PERM_CONTROL, "screen mirroring control");
        if (method == null) return null;
        switch (method) {
            case Control.STATE -> { }
            case Control.SET_ENABLED, Control.SET_ASK -> {
                Boolean on = Control.parseSwitch(arg);
                if (on == null) return null;
                if (method.equals(Control.SET_ENABLED)) Prefs.setEnabled(c, on);
                else Prefs.setAsk(c, on);
            }
            case Control.SET_QUALITY -> Prefs.stepQuality(c, "-1".equals(arg) ? -1 : 1);
            case Control.FOLLOW_NAME -> Prefs.followName(c);
            case Control.HOLD_DISCOVERY -> {
                Long ms = DiscoveryHold.parse(arg);
                if (ms == null) return null;
                Log.i(MiracastService.TAG, "hold discovery " + ms + " ms by uid " + Binder.getCallingUid());
                MiracastService s = MiracastService.instance();
                if (s != null) s.holdDiscovery(ms);
            }
            case DIAG -> {
                return diag(c);
            }
            default -> {
                return null;
            }
        }
        ReceiverStatus st = StatusText.status(c);
        MiracastService s = MiracastService.instance();
        Bundle b = new Bundle();
        b.putBoolean("enabled", Prefs.enabled(c));
        b.putBoolean("ask", Prefs.ask(c));
        b.putString("name", Prefs.name(c));
        b.putString("code", st.name());
        b.putString("status", StatusText.of(c, st));
        String detail = StatusText.detail(c, st);
        b.putString("detail", detail != null ? detail : "");
        b.putBoolean("mirroring", s != null && s.mirroring());
        b.putString("quality", StatusText.quality(c, Prefs.quality(c)));
        return b;
    }

    /** The report of the stages (hidden status page, support): no switch changes. */
    private static Bundle diag(Context c) {
        Bundle d = new Bundle();
        d.putString("verdict", MiracastService.diag().verdict());
        d.putString("report", MiracastService.diag().report());
        d.putString("last", MiracastService.lastReport(c));
        return d;
    }
}
