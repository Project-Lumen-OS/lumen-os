// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.game;

import org.lumen.projector.hal.Gmpf2Client;
import org.lumen.projector.hal.GmpfClient;
import org.lumen.projector.hal.MemcLevel;
import org.lumen.projector.hal.NoiseReduction;
import org.lumen.projector.hal.PictureMode;

import java.util.ArrayList;
import java.util.List;

/**
 * The gmpf driver of core {@link GamePicture} (Z9X, RS 20, HB): the user's own motion compensation and noise reduction
 * levels that the removed option Allow picture mode in game mode held come back when the game mode reads off. Calls:
 * getGameModeProp (IGmpf2 55, HB DISPLAY 148), getHdrType (620, HB TV 78), the picture mode (668, HB TV 34), motion
 * compensation (669 / 670, HB TV 31 / 32) and noise reduction (HB TV 29 / 30, the 3DNR pair of the professional page),
 * each only where its getter answers in range on this unit (the setting exists). One entry: {@link #keep} at the re-send
 * moments ({@link GmpfGameKeep}), only while something is held. HAL thread only.
 */
public final class GmpfGamePicture {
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

    /** HAL thread, a re-send moment: the held levels back once the game mode reads off. Nothing read without a hold. */
    static String keep(GmpfClient g, Gmpf2Client g2) throws Exception {
        if (!GamePicture.busy()) return "kept: nothing held";
        return GamePicture.restore(vendor(g, g2));
    }
}
