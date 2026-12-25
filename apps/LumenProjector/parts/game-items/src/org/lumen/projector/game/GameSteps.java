// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.game;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * How the stock of one family writes its game mode, as data for {@link GameWrites}: the items that it has with their values, and
 * the calls around a change of the speed. Each family makes one. Plain Java.
 */
public final class GameSteps {
    private static final int[] SWITCH = {0, 1};

    /** Around the calls of an item, on the HAL thread. */
    public interface After {
        void run(GameHal h) throws Exception;
    }

    private final int ports;
    private final Map<GameItem, int[]> reads = new EnumMap<>(GameItem.class), writes = new EnumMap<>(GameItem.class);
    private final Set<GameItem> proven = EnumSet.noneOf(GameItem.class);
    boolean allm, outputRate, contrastAgain, shift;
    boolean readsFirst, vrrOffFirst, stateAgain, cornerFirst, resends, restyles, ownValues;
    After afterHdr = h -> { };

    /** A projector with the HDMI ports 1 .. {@code ports}. */
    public GameSteps(int ports) { this.ports = ports; }

    // ------------------------------------------------------------------ the items

    /** It has {@code i}: the vendor's answers that count, and the values that Lumen sends. */
    public GameSteps item(GameItem i, int[] read, int[] write) {
        reads.put(i, read);
        writes.put(i, write);
        return this;
    }

    /** It has {@code i}, off and on. */
    public GameSteps item(GameItem i) { return item(i, SWITCH, SWITCH); }

    /** VRR, whose getter answers -1 for off too. */
    public GameSteps vrr() { return item(GameItem.VRR, new int[] {-1, 0, 1}, SWITCH); }

    /** The five styles of the game picture, whose getter answers -1 for the standard one too. */
    public GameSteps pictures() { return item(GameItem.PICTURE, new int[] {-1, 0, 1, 2, 3, 4}, new int[] {0, 1, 2, 3, 4}); }

    /** Game sounds from 190 (off) to {@code last}; the getter answers 0 for off too. */
    public GameSteps sounds(int last) {
        int[] write = new int[last - SOUND_OFF + 1], read = new int[write.length + 1];
        for (int i = 0; i < write.length; i++) read[i + 1] = write[i] = SOUND_OFF + i;
        return item(GameItem.SOUND, read, write);
    }

    /** {@code items} have been written on projectors: they need no answer before the first write, and one that fails may be tried again. */
    public GameSteps proven(GameItem... items) {
        for (GameItem i : items) proven.add(i);
        return this;
    }

    /** Its menu also reads whether the source asks for the game mode. */
    public GameSteps allm() { allm = true; return this; }

    /** While VRR runs, the frame counter shows the rate of the panel. */
    public GameSteps outputRate() { outputRate = true; return this; }

    /** Its styles have a dynamic contrast of their own, which goes on without the user's switch: the switch is sent again after them. */
    public GameSteps contrastAgain() { contrastAgain = true; return this; }

    /** The 21:9 and 32:9 picture can be moved up and down. */
    public GameSteps shift() { shift = true; return this; }

    /** After the calls of the HDR item. */
    public GameSteps afterHdr(After a) { afterHdr = a; return this; }

    // ------------------------------------------------------------------ the speed

    /** The speed is read first; the one that it has already is not sent. */
    public GameSteps readsFirst() { readsFirst = true; return this; }

    /** Leaving top speed switches VRR off before (stock GameModeFactory). */
    public GameSteps vrrOffFirst() { vrrOffFirst = true; return this; }

    /**
     * A running game mode is switched on again after a speed that the vendor took (stock GmTvManager.setGameModeOption,
     * display_gamemode_version 3).
     */
    public GameSteps stateAgain() { stateAgain = true; return this; }

    /** The keystone goes back before top speed (stock seTopSpeedGameMode), else once the vendor reads it (stock switchGameModeSpeed). */
    public GameSteps cornerFirst() { cornerFirst = true; return this; }

    /** VRR and the style go out again {@link GameWrites#AFTER_SPEED_MS} ms after a new speed (stock afterGameModeApi). */
    public GameSteps resends() { resends = true; return this; }

    /** VRR and the style go out again after every start of the game mode, whoever made it, and after a new picture ({@link GameKeep}). */
    public GameSteps restyles() { restyles = true; return this; }

    /**
     * The vendor keeps user values of the game picture (picture 4 in its field rules): once the user has set one in a game, no style is
     * sent over it ({@link GamePicture}).
     */
    public GameSteps ownValues() { ownValues = true; return this; }

    // ------------------------------------------------------------------ what follows from it

    /** getGamingSoundEffectMode: off. */
    static final int SOUND_OFF = 190;

    boolean port(int port) { return port >= 1 && port <= ports; }

    public int ports() { return ports; }

    public boolean has(GameItem i) { return reads.containsKey(i); }

    boolean proven(GameItem i) { return proven.contains(i); }

    /** The vendor's answer is one of this projector. */
    boolean reads(GameItem i, int raw) { return contains(reads.get(i), raw); }

    boolean writes(GameItem i, int value) { return contains(writes.get(i), value); }

    private static boolean contains(int[] a, int v) {
        if (a != null) for (int x : a) if (x == v) return true;
        return false;
    }

    /** What an answer means: some getters have a second one for off. */
    static int plain(GameItem i, int raw) {
        if ((i == GameItem.VRR || i == GameItem.PICTURE) && raw == -1) return 0;
        if (i == GameItem.SOUND && raw == 0) return SOUND_OFF;
        return raw;
    }
}
