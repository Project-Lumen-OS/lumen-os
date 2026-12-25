// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

import java.util.Collections;
import java.util.Set;

/**
 * The picture mode now, the one reading of the vendor's answer for the menu, the signal card and the refusal rules. The
 * family's adapter makes it on its HAL thread. A mode that is neither the model's nor the user's is {@link Kind#OTHER} and
 * never passes for a mode of the user.
 */
public final class PictureNow {
    /** The state's token of the vendor's game picture, which no list offers. */
    public static final String GAME = "game";
    /** The state's token of a mode this model's table does not know. */
    public static final String OTHER = "other";
    /** The vendor's id of the game picture. */
    public static final int GAME_ID = 4;
    /** The AI mode and the last of its scenes: one mode for the user, the vendor side moves between them. */
    public static final int AI_ID = 10, AI_LAST = 17;

    public enum Kind { UNREAD, STOCK, USER, GAME, DOLBY, OTHER }

    /** The model's table of picture modes. */
    public interface Modes {
        /** The menu's token of a vendor id, null for an id the model does not have. */
        String token(int id);
    }

    public final Kind kind;
    /** What the menu state holds: null only for UNREAD, {@link #GAME}, {@link #OTHER}, custom_ID for a mode of the user. */
    public final String token;
    /** The vendor's answer, null when it did not answer. */
    public final Integer raw;

    private PictureNow(Kind kind, String token, Integer raw) {
        this.kind = kind;
        this.token = token;
        this.raw = raw;
    }

    /**
     * {@code raw} is the vendor's answer, {@code gameRuns} true while the game picture is on screen (some vendors go on
     * answering the user's mode then), {@code userIds} the ids of the stock list of user modes, {@code dolbyToken} the mode
     * of Dolby Vision while it plays, else null.
     */
    public static PictureNow of(Integer raw, boolean gameRuns, Modes modes, Set<Integer> userIds, String dolbyToken) {
        if (gameRuns || raw != null && raw == GAME_ID) return new PictureNow(Kind.GAME, GAME, raw);
        if (dolbyToken != null) return new PictureNow(Kind.DOLBY, dolbyToken, raw);
        if (raw == null) return new PictureNow(Kind.UNREAD, null, null);
        String stock = modes.token(plain(raw));
        if (stock != null) return new PictureNow(Kind.STOCK, stock, raw);
        if (userIds != null && userIds.contains(raw) && plain(raw) != AI_ID) return new PictureNow(Kind.USER, CustomModes.token(raw), raw);
        return new PictureNow(Kind.OTHER, OTHER, raw);
    }

    /** The mode the stock rules ask about: the game picture while it runs, else the vendor's answer. */
    public Integer effective() { return kind == Kind.GAME ? Integer.valueOf(GAME_ID) : raw; }

    /** A vendor id with every scene of the AI mode as the AI mode itself. */
    public static int plain(int raw) { return raw >= AI_ID && raw <= AI_LAST ? AI_ID : raw; }

    /**
     * May {@code id}, the vendor's answer to "make a new mode", be a mode of the user: none of the model's own, no scene of
     * the AI mode and not the game picture.
     */
    public static boolean free(int id, Modes modes) {
        return id >= 0 && of(id, false, modes, Collections.singleton(id), null).kind == Kind.USER;
    }

    @Override public String toString() { return kind + " " + token + " (" + raw + ")"; }
}
