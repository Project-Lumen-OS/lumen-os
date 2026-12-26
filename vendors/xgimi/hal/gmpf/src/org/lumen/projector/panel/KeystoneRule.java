// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.util.Log;

import org.lumen.hdmi.InputWindow;
import org.lumen.projector.Family;
import org.lumen.projector.R;
import org.lumen.projector.game.GameState;
import org.lumen.projector.hal.GameModeOption;
import org.lumen.projector.hal.Gmpf2Client;
import org.lumen.projector.hal.GmpfClient;
import org.lumen.projector.ui.Notify;

/**
 * What the stock asks before it corrects the picture ({@link KstGameLock#keystone}), by the vendor's values of this moment. The family says
 * what a 3D picture is to its stock and with which words it refuses. HAL thread; a read that fails refuses nothing.
 */
public final class KeystoneRule {
    private static final String TAG = "LumenRules";

    private KeystoneRule() {}

    public static RefusalReason now(GmpfClient g, Gmpf2Client g2) {
        Integer option = null, picture = null;
        Boolean game = null;
        try {
            GameModeOption o = g.getGameModeOption();
            option = o == null ? null : o.wire;
        } catch (Throwable t) { Log.d(TAG, "speed of the game mode: " + t); }
        boolean hdmi = InputWindow.get().onHdmi(g::getCurrentInputSource);
        if (hdmi && option != null && g2 != null) {
            try {
                GameState now = GameState.of(g2.getGameModeProp(), option);
                if (now != null) game = now.running;
            } catch (Throwable t) { Log.d(TAG, "game mode: " + t); }
        }
        try { picture = g.getPictureModeRaw(); } catch (Throwable t) { Log.d(TAG, "picture mode: " + t); }
        return KstGameLock.keystone(option, hdmi, game, picture, Family.threeD(g));
    }

    /** True: "Auto keystone now" does not start, and the user is told why. "Fit to screen now" has no such rule. */
    public static boolean refused(Context app, GmpfClient g, Gmpf2Client g2) {
        RefusalReason w = now(g, g2);
        if (w == RefusalReason.NONE) return false;
        Log.i("LumenHal", "keystone refused: stock rule " + w);
        Notify.show(app, app.getString(R.string.lumen_auto_keystone_now), app.getString(Family.keystoneNote(w)));
        return true;
    }
}
