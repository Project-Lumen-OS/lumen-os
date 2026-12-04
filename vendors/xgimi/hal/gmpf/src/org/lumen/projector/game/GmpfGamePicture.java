// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.game;

import android.util.Log;

import org.lumen.menu.GamePictureOption;
import org.lumen.projector.AiScenePolicy;
import org.lumen.projector.hal.Gmpf2Client;
import org.lumen.projector.hal.GmpfClient;
import org.lumen.projector.hal.MemcLevel;
import org.lumen.projector.hal.NoiseReduction;
import org.lumen.projector.hal.PictureMode;

import java.util.ArrayList;
import java.util.List;

/**
 * The gmpf driver of core {@link GamePicture} (Z9X, RS 20, Z9X HB): the user's picture mode in game mode when the option
 * Allow picture mode in game mode is on. Calls: getGameModeProp (IGmpf2 55, HB DISPLAY 148), getHdrType (620, HB TV 78),
 * the picture mode (667 / 668, HB TV 33 / 34, as the menu's picture mode row writes it, then AiScenePolicy.afterOwnWrite),
 * motion compensation (669 / 670, HB TV 31 / 32) and noise reduction (HB TV 29 / 30, the 3DNR pair of the professional
 * page), each only where its getter answers in range on this unit (the setting exists). Ultra 120 Hz (Z9X) is an output
 * timing Lumen keeps in its own preference, not a value of a picture mode, so a picture mode change does not turn it on.
 * Two entries: {@link #picked} after the menu's picture mode write (HbPictureRows, Z9xPictureRows), {@link #keep} at the
 * re-send moments ({@link GmpfGameKeep}). HAL thread only.
 */
public final class GmpfGamePicture {
    private static final String TAG = "LumenGamePicture";
    /** The vendor's game picture mode (getPictureMode reads 4 while its game mode runs: stock isGameModeBasic). */
    static final int GAME_PICTURE = 4;

    private GmpfGamePicture() {}

    /** The AI scenes 10..17 read as the AI mode (PictureMode.fromWire), so a scene change is no picture mode change. */
    static int plain(int raw) {
        PictureMode m = PictureMode.fromWire(raw);
        return m == null ? raw : m.wire;
    }

    /** The gmpf calls of the shared rule. */
    static GamePicture.Vendor vendor(final GmpfClient g, final Gmpf2Client g2) {
        final List<GamePicture.Latency> latency = new ArrayList<>();
        latency.add(new GamePicture.Latency() {
            @Override public String name() { return "memc"; }
            @Override public int read() { return inRange(g::getMemcLevel, MemcLevel.values().length); }
            @Override public int off() { return MemcLevel.OFF.wire; }
            @Override public boolean write(int level) throws Exception {
                g.setMemcLevel(MemcLevel.values()[level]);
                return g.getMemcLevel() == level;
            }
        });
        latency.add(new GamePicture.Latency() {
            @Override public String name() { return "nr"; }
            @Override public int read() { return inRange(g::getNoiseReduction, NoiseReduction.values().length); }
            @Override public int off() { return NoiseReduction.OFF.wire; }
            @Override public boolean write(int level) throws Exception {
                g.setNoiseReduction(NoiseReduction.values()[level]);
                return g.getNoiseReduction() == level;
            }
        });
        return new GamePicture.Vendor() {
            @Override public int[] prop() throws Exception { return g2.getGameModeProp(); }
            @Override public int hdrType() throws Exception { return g.getHdrType(); }
            @Override public int mode() throws Exception { return plain(g.getPictureModeRaw()); }
            @Override public boolean write(int mode) throws Exception {
                PictureMode m = PictureMode.fromWire(mode);
                if (m == null || !g.setPictureMode(m)) return false;                  // a user mode is not written back
                AiScenePolicy.afterOwnWrite(g, m.wire);
                return plain(g.getPictureModeRaw()) == m.wire;
            }
            @Override public boolean gamePicture(int mode) { return mode == GAME_PICTURE; }
            @Override public List<GamePicture.Latency> latency() { return latency; }
        };
    }

    /** One getter of a latency setting. */
    interface Getter {
        int get() throws Exception;
    }

    /**
     * The getter's answer inside the enum's wire range, else NONE: a model without the setting answers outside it or has
     * no code for it (the client refuses the call), so the setting is left alone.
     */
    static int inRange(Getter r, int count) {
        try {
            int v = r.get();
            return v >= 0 && v < count ? v : GamePicture.NONE;
        } catch (Exception e) {
            return GamePicture.NONE;
        }
    }

    /**
     * HAL thread, after the menu's picture mode write returned true: with the option on and game mode running the mode is
     * the game mode's pick, and the settings that add frames of delay go off at once. Nothing read with the option off.
     */
    public static void picked(GmpfClient g, Gmpf2Client g2, int wire) throws Exception {
        if (!GamePictureOption.on() || !GamePicture.installed()) return;
        GamePicture.Vendor v = vendor(g, g2);
        String r = GamePicture.chose(v, true, plain(wire));
        if (r.startsWith("picked")) r += "; " + GamePicture.apply(v, true);
        Log.i(TAG, "picture mode in game: " + r);
    }

    /** HAL thread, a re-send moment: the pick back where the vendor's game picture replaced it, then latency off. */
    static String keep(GmpfClient g, Gmpf2Client g2) throws Exception {
        if (!GamePicture.busy()) return "kept: nothing picked";
        return GamePicture.apply(vendor(g, g2), GamePictureOption.on());
    }
}
