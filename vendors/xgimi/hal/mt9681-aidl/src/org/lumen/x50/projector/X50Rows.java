// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuState;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.projector.game.GameState;

import java.util.Set;

/**
 * One section of the X50 adapter ({@link Mt9681Features}): reads its rows and writes its features with the stock
 * sequences, on the HAL thread unless noted. A section never sends a call for a feature of another section.
 */
abstract class X50Rows {
    final X50RowsEnv env;
    final Hal hal;
    final HdmiHal hdmi;
    final Mt9681Features.Host host;
    final Set<FeatureId> features;

    X50Rows(X50RowsEnv env) {
        this.env = env;
        this.hal = env.hal;
        this.hdmi = env.hdmi;
        this.host = env.host;
        this.features = env.features;
    }

    /** Puts its rows into a state that is being read. HAL thread. */
    void readRows(MenuState.Builder b) {}

    /** After a write of any section, with its answer. HAL thread. */
    void reported(FeatureId feature, String value, Result r) {}

    /** Writes {@code feature} and reads back, or null when the feature is not in this section. */
    abstract Result set(FeatureId feature, String value) throws Exception;

    /** Runs {@code action} and reads back, or null when it is not in this section. HAL thread. */
    Result run(FeatureId action) throws Exception { return null; }

    MenuState readNow() { return env.now.get(); }

    Result check(boolean ok) {
        MenuState after = readNow();
        return ok ? Result.done(after) : Result.failed(after);
    }

    /**
     * After a reset of the picture mode or of a colour page (164 ResetPictureToDefault, HAL thread), what the vendor's
     * reset leaves wrong (TITAN Noir Max beta25 logs, vendor 1.3.44): (1) in game mode the vendor refuses its own picture
     * reload ("Independent Game mode should NOT use this API"), so the stored values go back but the hardware keeps the
     * old ones: {@code inGame} runs then; (2) while the HDR screen page shows, the reset re-applies the screen metadata
     * per HDR type and leaves HDR10 with none, so SetScreenMetaData goes out again with the values it reads. A failed
     * read sends nothing. Returns true when the game mode ran.
     */
    boolean afterReset(GameRun inGame) {
        boolean game = false;
        try {
            game = GameState.running(hdmi.gameProp());                                    // DM 148
            if (game) inGame.run(hdmi.currentInputSource());                                // TV 4
        } catch (Exception e) {
            // the next page open reads what the vendor has
        }
        try {
            ColorHal c = env.color;
            if (c != null && features.contains(FeatureId.PICTURE_HDR_SCREEN_SIZE)
                    && ColorSequences.hdrPageShown(c.hdrType())) ColorSequences.screenAgain(c);   // TV 78, 186, 185
        } catch (Exception e) {
            // the size and gain rows read what the vendor has
        }
        return game;
    }

    /** What a reset does in game mode on HDMI {@code port}. */
    interface GameRun {
        void run(int port) throws Exception;
    }
}
