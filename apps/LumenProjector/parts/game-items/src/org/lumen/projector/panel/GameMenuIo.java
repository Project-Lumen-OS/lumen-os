// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import org.lumen.hdmi.InputWindow;
import org.lumen.menu.FeatureId;
import org.lumen.menu.FeatureStore;
import org.lumen.projector.Ui;
import org.lumen.projector.game.GameHal;
import org.lumen.projector.game.GameItem;
import org.lumen.projector.game.GameRead;
import org.lumen.projector.game.GameState;
import org.lumen.projector.game.GameWrites;

import java.util.HashSet;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * The projector for the shared game menu (apps/core/lumen-gamemenu GameMenu.Io), one for every family that has it: it turns the
 * menu's values into the vendor's, and {@link GameWrites} does the rest. The answers come on the main thread.
 */
public final class GameMenuIo implements GameMenu.Io {
    /** What one family knows beside its calls. */
    public interface Unit {
        /** The user marked the device on this HDMI input as a console. */
        default boolean console(int port) { return false; }

        /** This unit's own stock files: VRR runs at top speed only; null: they do not say (GameMenu.Io.vrrTopSpeed). */
        default Boolean vrrTopSpeed() { return null; }

        /** The option of the row of the projector menu that is {@code i} too ({@link #ROWS}) for the vendor's {@code value}; null: it has none for it. */
        default String option(GameItem i, int value) { return null; }
    }

    /** The items that are a row of the projector menu too. */
    private static final Map<GameItem, FeatureId> ROWS = Map.of(GameItem.SPEED, FeatureId.GAME_SPEED, GameItem.ASPECT, FeatureId.PICTURE_ASPECT,
            GameItem.SUPER_RESOLUTION, FeatureId.PICTURE_SUPER_RES, GameItem.COLOR_SPACE, FeatureId.PICTURE_GAMUT);

    /** getDispColorSpace of the menu's colour spaces in the order of GameProfile.COLOUR_SPACES: native, BT.2020, Adobe RGB, DCI-P3, Rec.709. */
    static final int[] COLOR_SPACES = {4, 1, 7, 2, 3};

    private final GameWrites writes;
    private final Unit unit;
    private final Supplier<FeatureStore> store;

    /** {@code store}: the values of the projector menu, asked for on the main thread. */
    public GameMenuIo(GameWrites writes, Unit unit, Supplier<FeatureStore> store) {
        this.writes = writes;
        this.unit = unit;
        this.store = store;
    }

    @Override public void read(int port, Consumer<GameMenu.Snap> cb) { ask("game menu", h -> snap(h, port), s -> cb.accept(s == null ? new GameMenu.Snap() : s)); }

    @Override public void apply(String key, int value, int port, GameMenu.ApplyResult cb) {
        final GameItem i = GameItem.of(key);
        if (i == null) throw new IllegalArgumentException("the game menu has no item " + key);
        final int wire = wire(i, value);
        GameWrites.Done done = (h, back) -> {
            GameMenu.Snap after = h == null ? new GameMenu.Snap() : snap(h, port);
            boolean took = writes.took(i, wire, back);
            Ui.main().post(() -> {
                if (took) tell(i, wire);
                cb.done(back == GameWrites.NONE || back == GameWrites.NO_HDMI ? GmModel.BAD : shown(i, back), after);
            });
        };
        if (i == GameItem.SPEED) writes.speed(from -> wire, port, done);
        else writes.item(i, wire, port, done);
    }

    /**
     * Main thread: the user has set {@code i} to the vendor's {@code value}, which it reads now. What is a row of the projector menu is told to
     * everybody who reads that row. Any other item may have moved some behind their back: a style the values of the picture, the HDR item the
     * tone mapping.
     */
    private void tell(GameItem i, int value) {
        FeatureStore values = store.get();
        FeatureId row = ROWS.get(i);
        String option = row == null || !values.offers(row, FeatureStore.Origin.GAME_MENU) ? null : unit.option(i, value);
        if (option != null) values.wrote(row, option, FeatureStore.Origin.GAME_MENU);
        else values.stale();
    }

    /** The vendor's value of the menu's; one that it does not have for a value off the menu's list. */
    private static int wire(GameItem i, int value) {
        switch (i) {
            case ASPECT: return GmModel.arWire(value);
            case SOUND: return GmModel.SND_OFF + value;
            case COLOR_SPACE: return value >= 0 && value < COLOR_SPACES.length ? COLOR_SPACES[value] : GameWrites.NONE;
            default: return value;
        }
    }

    /** What the menu takes for the vendor's {@code raw}: its own number for a colour space, else the vendor's. */
    private static int shown(GameItem i, int raw) {
        if (i != GameItem.COLOR_SPACE) return raw;
        for (int m = 0; m < COLOR_SPACES.length; m++) if (COLOR_SPACES[m] == raw) return m;
        return GmModel.BAD;
    }

    /** HAL thread. */
    private GameMenu.Snap snap(GameHal h, int port) {
        GameRead r = writes.read(h, port);
        GameMenu.Snap s = new GameMenu.Snap();
        s.opt = or(r.raw(GameItem.SPEED));
        s.running = r.running;
        s.width = r.width;
        s.height = r.height;
        s.frameCenti = r.rateCenti;
        s.hdr = r.hdr;
        s.allm = r.allm;
        s.sr = or(r.raw(GameItem.SUPER_RESOLUTION));
        s.ar = or(r.raw(GameItem.ASPECT));
        s.vrr = r.raw(GameItem.VRR);
        s.pic = r.raw(GameItem.PICTURE);
        s.dark = r.raw(GameItem.DARK);
        s.snd = r.raw(GameItem.SOUND);
        s.hdrMode = r.raw(GameItem.HDR);
        s.fs = r.raw(GameItem.FREE_SYNC);
        Integer cs = r.raw(GameItem.COLOR_SPACE);
        s.cs = cs == null ? null : shown(GameItem.COLOR_SPACE, cs);
        s.closed = new HashSet<>();
        for (GameItem i : r.closed) s.closed.add(i.key);
        return s;
    }

    private static int or(Integer raw) { return raw == null ? GmModel.BAD : raw; }

    @Override public void fullFrame(Consumer<Boolean> cb) { ask("keystone", GameHal::fullFrame, cb); }

    /** The HDMI port on the video window, 0 for none. */
    @Override public int activePort() { return InputWindow.get().port(); }

    @Override public int hdmiPorts() { return writes.steps().ports(); }

    @Override public boolean isConsolePort(int port) { return unit.console(port); }

    @Override public Boolean vrrTopSpeed() { return unit.vrrTopSpeed(); }

    @Override public void gameRunning(Consumer<Boolean> cb) { ask("game mode", h -> GameState.running(h.gameProp()), cb); }

    @Override public void fps(Consumer<Integer> cb) {
        final int port = activePort();
        ask("frame counter", h -> writes.fps(h, port), f -> cb.accept(f == null ? -1 : f));
    }

    @Override public void shift(int op, int port, int top, Consumer<int[]> cb) { ask("screen shift", h -> writes.shift(h, op, port, top), cb); }

    private interface Question<T> {
        T ask(GameHal h) throws Exception;
    }

    /** One job on the HAL thread; {@code cb} gets null when it failed. */
    private <T> void ask(String what, Question<T> q, Consumer<T> cb) {
        writes.lane().post(what, 0, h -> {
            T v = null;
            try {
                v = q.ask(h);
            } catch (Exception e) {
                writes.lane().log(what + ": " + e);
            }
            final T out = v;
            Ui.main().post(() -> cb.accept(out));
        }, () -> Ui.main().post(() -> cb.accept(null)));
    }
}
