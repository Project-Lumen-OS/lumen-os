// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.game;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.lumen.projector.panel.StockSteps;
import org.lumen.x50.projector.Mt9681Steps;

/** What a game mode gets back after the vendor put its own values on: what, in which order, how often. */
public final class GameKeepTest {
    private static final int GAME = 16, HDR = 13;
    private final GameVendor.Lane lane = new GameVendor.Lane();
    private final GameVendor vendor = new GameVendor(lane);

    private GameKeep of(GameSteps steps) { return new GameKeep(new GameWrites(lane, steps, GameVendor::styles), h -> { vendor.calls.add("levels"); return "levels"; }); }

    private static void pick(int mode) {
        GameHdr.install(new GameHdr.Store() {
            @Override public int load() { return mode; }
            @Override public void save(int m) {}
        });
    }

    @AfterEach
    void noStore() {
        GameHdr.install(null);
        GamePicture.install(null);
    }

    private List<String> after(long ms) {
        lane.run(ms);
        List<String> out = vendor.calls();
        out.removeIf(c -> c.endsWith("?"));
        return out;
    }

    @Test
    void theStyleThenTheLevelsThenTheHdrPick() {
        pick(GameHdr.HGIG);
        vendor.has.put("mapping", 1);
        vendor.has.put("pic", 2);
        GameKeep k = of(Mt9681Steps.steps());
        k.onTvEvent(GAME, "0,1,0");
        assertThat(after(199)).isEmpty();
        assertThat(after(5_000)).containsExactly("vrr=0", "pic=2", "contrast=0", "levels", "mapping=0", "hgig=1").inOrder();
    }

    @Test
    void manyEventsMakeOnePassAndItsEchoesNone() {
        GameKeep k = of(Mt9681Steps.steps());
        for (int i = 0; i < 5; i++) {
            k.onTvEvent(GAME, "0,1,0");
            after(50);
        }
        assertThat(after(300)).containsExactly("vrr=0", "pic=0", "contrast=0", "levels").inOrder();
        k.onTvEvent(HDR, "Hdrtype:1");
        assertWithMessage("an echo").that(after(1_000)).isEmpty();
        k.started();
        assertThat(after(1_000)).containsExactly("vrr=0", "pic=0", "contrast=0", "levels").inOrder();
    }

    /** Only these projectors get VRR and the style again; the others have the tone mapping alone, and nothing is asked without a pick. */
    @Test
    void aGmpfProjectorIsAskedOnlyForWhatTheUserPicked() {
        GameKeep k = of(StockSteps.hidl());
        k.onTvEvent(GAME, "0,1,0");
        lane.run(5_000);
        assertThat(vendor.calls()).isEmpty();
        pick(GameHdr.MAPPING);
        k.onTvEvent(GAME, "0,1,0");
        assertThat(after(5_000)).containsExactly("levels", "mapping=1").inOrder();
        k.onTvEvent(GAME, "0,1,0");
        assertWithMessage("it is there").that(after(5_000)).containsExactly("levels");
        pick(GameHdr.HGIG);
        k.onTvEvent(GAME, "0,1,0");
        assertWithMessage("no such value here").that(after(5_000)).containsExactly("levels");
    }

    @Test
    void theHeldLevelsAloneAreAReason() {
        Set<String> held = new HashSet<>(Set.of(GamePicture.heldKey(2, 1, "memc")));
        GamePicture.install(new GamePicture.Store() {
            @Override public int get(String key) { return 1; }
            @Override public void put(String key, int value) {}
            @Override public Set<String> keys() { return held; }
        });
        GameKeep k = of(StockSteps.aidl());
        k.onTvEvent(HDR, "Hdrtype:1");
        assertThat(after(5_000)).containsExactly("levels");
        vendor.has.put("source", 0);
        k.onTvEvent(HDR, "Hdrtype:0");
        assertWithMessage("the apps").that(after(5_000)).isEmpty();
    }
}
