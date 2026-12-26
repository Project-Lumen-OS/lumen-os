// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import static org.lumen.projector.geometry.GeometryLimit.read;

import android.content.Context;
import android.util.Log;

import org.lumen.hdmi.InputWindow;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.projector.Family;
import org.lumen.projector.R;
import org.lumen.projector.game.GameState;
import org.lumen.projector.geometry.GeometryLimit;
import org.lumen.projector.hal.GameModeOption;
import org.lumen.projector.hal.Gmpf2Client;
import org.lumen.projector.hal.GmpfClient;
import org.lumen.projector.ui.Notify;

/**
 * {@link GeometryLimit} on the gmpf projectors, by the vendor's values of this moment, for the auto keystone, the corners, the zoom and the
 * rotation. The family says what a 3D picture is to its stock ({@link Family#threeD}). HAL thread.
 */
public final class KeystoneRule {
    private KeystoneRule() {}

    static GeometryLimit now(GmpfClient g, Gmpf2Client g2) {
        GeometryLimit w = GeometryLimit.now(new GeometryLimit.Vendor() {
            @Override public Integer speed() {
                GameModeOption o = read(g::getGameModeOption);
                return o == null ? null : o.wire;
            }

            @Override public boolean hdmi() { return InputWindow.get().onHdmi(g::getCurrentInputSource); }

            /** An answer of another speed is one of another input or moment. */
            @Override public Boolean game(int speed) {
                GameState now = g2 == null ? null : GameState.of(read(g2::getGameModeProp), speed);
                return now == null ? null : (Boolean) now.running;
            }

            @Override public Integer picture() { return read(g::getPictureModeRaw); }

            @Override public boolean threeD() { return Family.threeD(g); }
        });
        if (w != GeometryLimit.NONE) Log.i("LumenRules", "the picture stays: " + w);
        return w;
    }

    /** The note, 0 = the picture may be moved. */
    static int refusal(GmpfClient g, Gmpf2Client g2) { return note(now(g, g2)); }

    private static int note(GeometryLimit w) {
        return w == GeometryLimit.TOP_SPEED ? R.string.panel_kst_game_mode : w == GeometryLimit.THREE_D ? R.string.lumen_m_original_3d : 0;
    }

    /** The same for a row of the menu and for the network, null = it may. */
    static Result refused(GmpfClient g, Gmpf2Client g2) {
        GeometryLimit w = now(g, g2);
        return w == GeometryLimit.NONE ? null : Result.refused(w == GeometryLimit.TOP_SPEED ? "panel_kst_game_mode" : "lumen_m_original_3d", null);
    }

    /** True: "Auto keystone now" does not start, and the user is told why. "Fit to screen now" has no such rule. */
    public static boolean refused(Context app, GmpfClient g, Gmpf2Client g2) {
        int no = refusal(g, g2);
        if (no == 0) return false;
        Notify.show(app, app.getString(R.string.lumen_auto_keystone_now), app.getString(no));
        return true;
    }
}
