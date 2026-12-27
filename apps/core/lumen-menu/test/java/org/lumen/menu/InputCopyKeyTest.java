// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

import static com.google.common.truth.Truth.assertThat;

import java.util.Set;
import java.util.function.Consumer;

import org.junit.jupiter.api.Test;

/** Which picture modes can be copied between the inputs: one that was read, that a list names, and that keeps the user's values. */
public final class InputCopyKeyTest {
    /** A device that is never asked: the key comes from the state alone. */
    private static final ProjectorFeatures NOBODY = new ProjectorFeatures() {
        @Override public Set<FeatureId> implemented() { return Set.of(); }
        @Override public boolean ready() { return false; }
        @Override public void read(Consumer<MenuState> cb) { throw new AssertionError("no read"); }
        @Override public void set(FeatureId f, String value, Consumer<Result> cb) { throw new AssertionError("no write"); }
        @Override public void run(FeatureId action, Consumer<Result> cb) { throw new AssertionError("no action"); }
        @Override public boolean open(FeatureId screen, Runnable onClosed) { throw new AssertionError("no screen"); }
    };

    private static InputCopy copy(boolean intoGame) {
        MenuProfile p = MenuProfile.parse("{\"schema\": 1, \"device\": \"t\", \"model\": \"T0001\", \"features\": {"
                + "\"picture.mode\": {\"options\": [\"standard\"]}, \"picture.inputs\": {}, \"picture.inputs.copy\": {}"
                + (intoGame ? ", \"picture.inputs.game\": {}" : "") + "}, \"keys\": {\"gear_short\": \"quick_menu\", \"gear_long\": \"none\"}, "
                + "\"game_menu\": {\"enabled\": false}}");
        assertThat(p.problems()).isEmpty();
        return new InputCopy(NOBODY, p, new InputCopy.Store() {
            @Override public String load() { return ""; }
            @Override public void save(String text, Consumer<Boolean> kept) { throw new AssertionError("nothing is stored"); }
        });
    }

    private static MenuState state(String mode) {
        return MenuState.builder().put(FeatureId.PICTURE_MODE, mode).put(FeatureId.GAME_MODE, "off").format(HdrFormat.SDR).build();
    }

    @Test
    void aModeThatWasNotReadIsCopiedNowhere() {
        InputCopy c = copy(true);
        assertThat(c.key(state(null))).isNull();
        assertThat(c.canGame(state(null))).isFalse();
        assertThat(c.key(null)).isNull();
        assertThat(c.key(state("standard"))).isEqualTo("standard|SDR");
        assertThat(c.canGame(state("standard"))).isTrue();
    }

    @Test
    void aModeThatNoListNamesIsCopiedNowhere() {
        assertThat(copy(true).key(state(PictureNow.OTHER))).isNull();
        assertThat(copy(true).canGame(state(PictureNow.OTHER))).isFalse();
    }

    @Test
    void theGamePictureIsNotCopiedIntoItself() {
        assertThat(copy(true).canGame(state(PictureNow.GAME))).isFalse();
    }
}
