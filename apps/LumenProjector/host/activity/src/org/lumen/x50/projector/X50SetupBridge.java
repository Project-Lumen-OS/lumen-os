// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.util.Log;

import org.lumen.projector.ak.AkScreen;
import org.lumen.projector.geometry.GeometryOwner;
import org.lumen.projector.setup.SetupBridge;
import org.lumen.remote.RemotePairing;

/**
 * The Lumen Setup bridge on the X50: the X50 family's hardware methods of the shared protocol (apps/LumenProjector/core
 * setup/SetupBridge, apps/setup Bridge.java): authority org.lumen.projector.setupbridge (the X50 image has no
 * org.lumen.projector, so the authority is free), permission SETUP_BRIDGE (signature, defined by this app). With it Setup's Picture step (auto focus, auto
 * keystone, manual corners, manual focus, the move AK switch) and the remote step's remote_state work. No POWER_ON_AF
 * toggle (t17): the stock X50 has no power-on AF setting (its tree has only smart auto focus, which also turns on the
 * AF when moved, so Setup's "auto focus at power on" label would not describe it); toggles_get leaves the name out,
 * so Setup (unchanged, shared with Z9X / HB) hides that row, and toggle_set refuses it.
 * Only the menu's own stock sequences are reachable (Sequences / Gmpf), no generic call. Not offered: kst_fit
 * ("unsupported": Setup hides the row), set_launcher ("unsupported": Setup records the choice, as before t12).
 */
public final class X50SetupBridge extends SetupBridge {
    public X50SetupBridge() {
        super(App.TAG);
    }

    @Override protected Bundle hardware(Context app, String method, String arg, Bundle x) throws Exception {
        if (!App.isX50()) return err("not_ready");
        Hal hal = new Gmpf();
        switch (method) {
            case "remote_state": {
                Bundle b = RemotePairing.state(app).bundle();
                if (!b.containsKey("ok")) b.putBoolean("ok", true);
                return b;
            }
            case "hal_state": {
                Bundle b = ok();
                boolean ready;
                try {
                    hal.get(HalToggle.SMART_AF);
                    ready = true;
                } catch (Exception e) {
                    ready = false;
                }
                b.putBoolean("ready", ready);
                b.putBoolean("kstRunning", GeometryOwner.isOpen(GeometryOwner.Tool.KEYSTONE));
                b.putBoolean("afBusy", false);
                b.putBoolean("akOverlay", AkScreen.isActive());     // the auto keystone screen is up (Setup waits)
                b.putBoolean("curtainFit", false);
                return b;
            }
            case "af_run":
                return KeyReceiver.autoFocus(app, false) ? ok() : err("busy");
            case "kst_auto": {
                Object run = new Object();
                if (!GeometryOwner.take(GeometryOwner.Tool.KEYSTONE, run)) return err("busy");
                new Thread(() -> {
                    try {
                        Sequences.autoKeystone(new Gmpf());
                    } catch (Exception e) {
                        Log.w(App.TAG, "bridge kst_auto: " + e);
                    } finally {
                        GeometryOwner.closed(run);
                    }
                }, "lumen-bridge-kst").start();
                return ok();
            }
            case "kst_fit":
                return err("unsupported");
            case "kst_manual":
                if (ModelMenu.lacks(App.bootModel(), org.lumen.menu.FeatureId.KEYSTONE_MANUAL)) {
                    return err("unsupported");                          // no four-corner row on this model (G0153)
                }
                if (GeometryOwner.refusal() != null) return err("busy");
                app.startActivity(new Intent(app, CornerActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                return ok();
            case "focus_manual":
                // the stock manual focus overlay (as the remote's manual focus key), not the menu
                return GeometryOwner.refusal() == null && FocusActivity.open(app) ? ok() : err("busy");
            case "toggles_get":
                return toggles(hal);
            case "toggle_set": {
                String name = x.getString("name");
                if (name == null || !x.containsKey("on")) return err("denied");
                if (!"MOVE_AK".equals(name)) return err("denied");    // the only Setup switch the X50 has
                Sequences.toggle(hal, HalToggle.MOVE_AK, x.getBoolean("on"));
                return toggles(hal);
            }
            case "set_launcher":
                return err("unsupported");
            default:
                return null;
        }
    }

    private static Bundle toggles(Hal hal) throws Exception {
        Bundle b = ok();
        b.putBoolean("MOVE_AK", hal.get(HalToggle.MOVE_AK));
        return b;
    }
}
