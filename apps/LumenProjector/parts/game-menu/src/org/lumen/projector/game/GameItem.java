// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.game;

/**
 * What the game menu changes on a projector, beside the crosshair, the frame counter and its own look. Which of them a family
 * has, and with which values, is in its {@link GameSteps}. Plain Java.
 */
public enum GameItem {
    /** Response speed and high frame rate: one option of the vendor (GameState.BASIC .. TOP). */
    SPEED("speed"),
    /** VRR of the HDMI input: 0 off, 1 on. */
    VRR("vrr"),
    /** The style of the game picture of the HDMI input: 0 standard, 1 FPS, 2 RPG, 3 RTS, 4 sports. */
    PICTURE("pic"),
    /** Brighter dark scenes, one switch per style and input. */
    DARK("dark"),
    SUPER_RESOLUTION("sr"),
    /** 190 off, 191 surround, 192 story, 193 clarity, 194 balanced. */
    SOUND("snd"),
    /** Of an HDR10 signal: 0 off, 1 dynamic tone mapping, 2 HGiG ({@link GameHdr}). */
    HDR("hdr"),
    /** The value of getDispColorSpace. */
    COLOR_SPACE("cs"),
    /** AMD FreeSync Premium. */
    FREE_SYNC("fs"),
    /** The value of getAspectRatio. */
    ASPECT("ar");

    /** Its name in the game menu (lumen-gamemenu GmModel) and in the profiles (menu.json game_menu.items). */
    public final String key;

    GameItem(String key) { this.key = key; }

    /** The item of a menu key, null for one that no projector is asked about. */
    public static GameItem of(String key) {
        for (GameItem i : values()) if (i.key.equals(key)) return i;
        return null;
    }
}
