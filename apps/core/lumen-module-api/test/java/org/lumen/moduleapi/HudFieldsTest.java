// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.moduleapi;

import static com.google.common.truth.Truth.assertThat;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

/**
 * HudFields: a module's fields reach the picture HUD only while the user's HUD is on (Core API level 9), again when
 * they change and before Core's keep runs out, and a Core below level 9 (hud.info unknown) never counts as on.
 */
public final class HudFieldsTest {
    private final List<String> calls = new ArrayList<>();
    private final List<String[]> puts = new ArrayList<>();
    private boolean level9 = true, hudOn = true, refuses;
    private final long[] now = {100_000};
    private String[] fields = {"fftb=FFTB IDLE"};

    private final CorePort core = (op, args) -> {
        calls.add(op);
        Map<String, Object> r = new HashMap<>();
        if (!level9) {
            r.put(CoreProtocol.KEY_OK, false);
            return r;
        }
        r.put(CoreProtocol.KEY_OK, true);
        if (op.equals("hud.put")) {
            puts.add((String[]) args.get(CoreProtocol.KEY_FIELDS));
            r.put(CoreProtocol.KEY_OK, !refuses);
        }
        r.put(CoreProtocol.KEY_ON, hudOn);
        return r;
    };

    private HudFields hud() {
        return new HudFields(core, () -> fields, () -> now[0]);
    }

    @Test
    public void putsOnlyWhileTheHudIsOn() {
        hudOn = false;
        HudFields h = hud();
        h.begin();
        assertThat(h.on()).isFalse();
        assertThat(h.step()).isFalse();
        assertThat(calls).containsExactly("hud.info");
        h.event(CoreProtocol.EV_HUD, "on");
        hudOn = true;
        assertThat(h.step()).isTrue();
        assertThat(puts.get(0)).asList().containsExactly("fftb=FFTB IDLE");
        h.event(CoreProtocol.EV_HUD, "off");
        assertThat(h.step()).isFalse();
        assertThat(puts).hasSize(1);
    }

    @Test
    public void againWhenChangedOrBeforeCoreForgets() {
        HudFields h = hud();
        h.begin();
        assertThat(h.on()).isTrue();
        assertThat(h.step()).isTrue();
        now[0] += 500;
        assertThat(h.step()).isFalse();                      // the same text, Core still keeps it
        fields = new String[] {"fftb=FFTB DARK"};
        assertThat(h.step()).isTrue();                       // changed: at once
        now[0] += HudFields.KEEP_MS;
        assertThat(h.step()).isTrue();                       // the same text again before Core's 2 s keep ends
        assertThat(HudFields.KEEP_MS).isLessThan(CoreProtocol.HUD_TTL_MS);
        assertThat(HudFields.PACE_MS).isAtMost(HudFields.KEEP_MS);
        assertThat(puts).hasSize(3);
    }

    @Test
    public void fieldsThatCoreRefusedArePutAgain() {
        refuses = true;
        HudFields h = hud();
        h.begin();
        assertThat(h.step()).isFalse();
        refuses = false;
        assertThat(h.step()).isTrue();
        assertThat(puts).hasSize(2);
    }

    @Test
    public void aCoreBelowLevelEightIsNeverOn() {
        level9 = false;
        HudFields h = hud();
        h.begin();
        assertThat(h.on()).isFalse();
        assertThat(h.step()).isFalse();
        assertThat(puts).isEmpty();
    }

    @Test
    public void noFieldsNoPut() {
        fields = null;
        HudFields h = hud();
        h.begin();
        assertThat(h.step()).isFalse();
        fields = new String[0];
        assertThat(h.step()).isFalse();
        assertThat(puts).isEmpty();
    }

    @Test
    public void coreSaysOffInItsAnswer() {
        HudFields h = hud();
        h.begin();
        hudOn = false;                                       // turned off between the event poll and the put
        assertThat(h.step()).isTrue();
        assertThat(h.on()).isFalse();
        assertThat(h.step()).isFalse();
    }
}
