// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import android.content.Context;
import android.util.Log;
import android.view.WindowManager;

import org.lumen.projector.ak.AkSteps;
import org.lumen.projector.ak.CurtainAlignView;
import org.lumen.projector.ui.OverlayHost;

/**
 * Z9X HB hb-t7 (2026-10-30): the stock "fit to screen" hint window.
 *
 * With "Fit to screen" on, the first "Fit to screen now" (newAutoKst(11)) makes the HB vendor reset the keystone to
 * the full frame, send focusEvent 105 "AK_Curtain_Fit_Guide" and wait. Stock HB SystemUI:
 * FocusUIV2.onProjectorFocusEventCall shows AuxiliaryCurtainAlignDialog, a full-screen white
 * window: title auxiliary_curtain_alignment ("Learn Screen Alignment"), text auxiliary_curtain_alignment_desc ("Move
 * the projector so the projection image exceeds the four edges of the screen") and at the bottom "After adjustment,
 * press [OK] Continue" (btn1, OK icon, btn2). AuxiliaryCurtainAlignDialog.java:
 *   show()    :215-217  super.show(), then GmDisplayManager.temporarySwitchTrigger(2, false)
 *   onKeyUp   :221-233  a key up within 200 ms of the previous one is ignored; KEYCODE_DPAD_CENTER (23): dismiss(),
 *                       then GmDisplayManager.newAutoKst(12); every other key: Dialog.onKeyUp (BACK cancels)
 *   dismiss() :266-268  super.dismiss(), then GmDisplayManager.temporarySwitchTrigger(0, false)
 * No timeout. Here: the same window drawn by us (ak/CurtainAlignView), the same calls in the same order on
 * HalController's threads: (2, false) on show, on OK dismiss with
 * (0, false) and then newAutoKst(12) through GmpfFocus.requestCurtainAlign (keystone thread, motor interlock),
 * BACK dismisses with (0, false) only. Not shown during standby. Main thread only.
 */
final class CurtainAlignOverlay {
    private static final String TAG = "LumenFitGuide";
    /** The focusEvent 105 value that opens the window (ak/AkSteps.FIT_GUIDE, stock AK2Window.MSG_AK_UI_CURTAIN_FIT_GUIDE). */
    private static final String VALUE = AkSteps.FIT_GUIDE;

    private static CurtainAlignView sCard;
    private static boolean sShown;

    private CurtainAlignOverlay() {}

    static boolean isShown() { return sShown; }

    /**
     * MAIN thread, from HalController.dispatchEvent of each family with the window: shows it for the event that asks for
     * it (ak/AkSteps.fitGuide). True when the event was the window's.
     */
    static boolean onFocusEvent(int type, String value) {
        if (!AkSteps.fitGuide(type, value)) return false;
        try {
            show();
        } catch (Throwable t) {
            Log.w(TAG, "105 " + VALUE + ": " + t);
        }
        return true;
    }

    /** MAIN thread: focusEvent 105 with {@link #VALUE}. */
    private static void show() {
        if (sShown) {
            Log.i(TAG, "105 " + VALUE + ": window already shown");
            return;
        }
        if (org.lumen.projector.power.StandbyState.isActive()) {
            Log.w(TAG, "105 " + VALUE + " during standby: not shown");
            return;
        }
        HalController hc = HalController.peek();
        if (hc == null) return;
        Context app = hc.appContext();
        if (sCard == null) sCard = new CurtainAlignView(app, () -> dismiss("OK", true), () -> dismiss("BACK", false));
        WindowManager.LayoutParams lp = OverlayHost.fullscreenParams();
        lp.setTitle("LumenFitGuide");
        OverlayHost host = OverlayHost.get(app);
        host.dismissAll(false);                               // stock BaseExclusionDialog: the other dialogs go
        if (!host.addStatic(sCard, lp)) {
            Log.e(TAG, "105 " + VALUE + ": window could not be added");
            return;
        }
        sShown = true;
        sCard.requestFocus();
        Log.i(TAG, "105 " + VALUE + ": fit-to-screen hint window shown");
        hc.halHandler().post(() -> {
            try {
                Log.i(TAG, "temporarySwitchTrigger(2, false) -> " + hc.client().setRealtimeAkTemporarily(false));
            } catch (Throwable t) {
                Log.w(TAG, "temporarySwitchTrigger(2, false): " + t);
            }
        });
    }

    /** Main thread: removes the window and sends (0, false); {@code cont}: then newAutoKst(12). */
    private static void dismiss(String why, boolean cont) {
        if (!sShown) return;
        sShown = false;
        HalController hc = HalController.peek();
        Context app = hc == null ? null : hc.appContext();
        if (app != null) OverlayHost.get(app).removeStatic(sCard);
        Log.i(TAG, "hint window closed (" + why + ")" + (cont ? ": continue with newAutoKst(12)" : ""));
        if (hc == null) return;
        hc.halHandler().post(() -> {
            try {
                Log.i(TAG, "temporarySwitchTrigger(0, false) -> " + hc.client().resetRealtimeAkTemporary());
            } catch (Throwable t) {
                Log.w(TAG, "temporarySwitchTrigger(0, false): " + t);
            }
            if (cont) hc.focus().requestCurtainAlign();               // after (0, false), as stock (dismiss() first)
        });
    }
}
