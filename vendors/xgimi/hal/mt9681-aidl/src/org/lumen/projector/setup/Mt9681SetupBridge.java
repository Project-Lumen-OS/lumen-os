// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.setup;

import android.content.Context;
import android.os.Bundle;
import android.util.Log;

import org.lumen.menu.FeatureId;
import org.lumen.projector.Mt9681Keys;
import org.lumen.projector.Mt9681Parts;
import org.lumen.projector.Ui;
import org.lumen.projector.ak.AkScreen;
import org.lumen.projector.eye.EyeCover;
import org.lumen.projector.geometry.FocusPanel;
import org.lumen.projector.geometry.GeometryHal;
import org.lumen.projector.geometry.GeometryOwner;
import org.lumen.projector.geometry.GeometrySequences;
import org.lumen.projector.hal.GeometryGmpf;
import org.lumen.projector.hal.HalToggle;
import org.lumen.projector.model.ModelMenu;
import org.lumen.projector.model.Unit;
import org.lumen.remote.RemotePairing;

/**
 * What Lumen Setup may ask of the hardware (core SetupBridge, apps/setup Bridge.java): autofocus, auto keystone, the corners, the manual focus and the switch of the auto
 * keystone after a move, all with the calls of the menu and no generic one. The bridge does not name the autofocus at power on, so Setup hides its row: most stocks of this
 * family have none, and where the menu has focus.on_power (the MIRA line) the switch is in the focus settings alone. kst_fit answers "unsupported".
 */
public final class Mt9681SetupBridge extends SetupBridge {
    public Mt9681SetupBridge() {
        super(Unit.TAG);
    }

    @Override protected Bundle hardware(Context app, String method, String arg, Bundle x) throws Exception {
        if (!Unit.known()) return err("not_ready");
        GeometryHal hal = new GeometryGmpf();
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
                return Mt9681Keys.autoFocus(app, false) ? ok() : err("busy");
            case "kst_auto": {
                Object run = new Object();
                if (!GeometryOwner.take(GeometryOwner.Tool.KEYSTONE, run)) return err("busy");
                new Thread(() -> {
                    try {
                        GeometrySequences.autoKeystone(new GeometryGmpf());
                    } catch (Exception e) {
                        Log.w(Unit.TAG, "bridge kst_auto: " + e);
                    } finally {
                        GeometryOwner.closed(run);
                    }
                }, "lumen-bridge-kst").start();
                return ok();
            }
            case "kst_fit":
                return err("unsupported");
            case "kst_manual":
                if (ModelMenu.lacks(Unit.model(), FeatureId.KEYSTONE_MANUAL)) {
                    return err("unsupported");                          // no four-corner row on this model
                }
                return card(app, () -> Mt9681Parts.open(app, FeatureId.KEYSTONE_MANUAL, null));
            case "focus_manual":
                // the stock manual focus overlay (as the remote's manual focus key), not the menu
                return card(app, () -> FocusPanel.open(app, null));
            case "toggles_get":
                return toggles(hal);
            case "toggle_set": {
                String name = x.getString("name");
                if (name == null || !x.containsKey("on")) return err("denied");
                if (!"MOVE_AK".equals(name)) return err("denied");    // the only switch of Setup that this family has
                GeometrySequences.toggle(hal, HalToggle.MOVE_AK, x.getBoolean("on"));
                return toggles(hal);
            }
            default:
                return null;
        }
    }

    /** A card opens on the main thread, when nothing else has the motors and the cover of the eye protection is not in front. */
    private static Bundle card(Context app, Runnable open) {
        if (GeometryOwner.refusal() != null || !EyeCover.allows(app, "a card for the setup")) return err("busy");
        Ui.main().post(open);
        return ok();
    }

    private static Bundle toggles(GeometryHal hal) throws Exception {
        Bundle b = ok();
        b.putBoolean("MOVE_AK", hal.get(HalToggle.MOVE_AK));
        return b;
    }
}
