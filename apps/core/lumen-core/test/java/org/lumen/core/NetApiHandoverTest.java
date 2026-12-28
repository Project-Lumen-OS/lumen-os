// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

import static com.google.common.truth.Truth.assertThat;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.lumen.moduleapi.CoreProtocol;
import org.lumen.moduleapi.ModuleTrust;
import org.lumen.control.Projector;

/**
 * The network API's switch and paired clients move once from the projector app's old preferences into the network API
 * app's store in Core (NetApiHandover): a user who had it on keeps it on with the same controllers paired; a user who
 * never turned it on, or already chose a value for the app's row, is not touched.
 */
public final class NetApiHandoverTest {
    static final class Store implements ModuleSettings.Store {
        final Map<String, Map<String, String>> byPkg = new HashMap<>();

        @Override public Map<String, String> all(String pkg) { return new HashMap<>(byPkg.getOrDefault(pkg, new HashMap<>())); }

        @Override public boolean put(String pkg, String key, String value) {
            byPkg.computeIfAbsent(pkg, k -> new LinkedHashMap<>()).put(key, value);
            return true;
        }

        @Override public boolean remove(String pkg, String key) {
            Map<String, String> m = byPkg.get(pkg);
            return m != null && m.remove(key) != null;
        }
    }

    static final String ROW = CoreProtocol.rowKey(Projector.ROW);

    @Test void nothingOldMovesNothing() {
        Store s = new Store();
        assertThat(NetApiHandover.move(new HashMap<>(), s)).isFalse();
        assertThat(NetApiHandover.move(null, s)).isFalse();
        assertThat(s.byPkg).isEmpty();
    }

    @Test void onWithClientsMovesTheSwitchTheCodeAndTheClients() {
        Store s = new Store();
        Map<String, Object> old = new HashMap<>();
        old.put(Projector.OLD_ON, true);
        old.put(Projector.OLD_PIN, "482913");
        old.put(Projector.OLD_CLIENTS, "aa|Home Assistant|1700000000000\nbb|Crestron|1700000000001|link");
        assertThat(NetApiHandover.move(old, s)).isTrue();
        Map<String, String> app = s.all(Projector.MODULE);
        assertThat(app).containsEntry(ROW, "on");
        assertThat(app).containsEntry(Projector.HANDOVER_PIN, "482913");
        assertThat(app).containsEntry(Projector.HANDOVER_CLIENTS, old.get(Projector.OLD_CLIENTS));
    }

    @Test void offKeepsTheRowAtItsDefault() {
        Store s = new Store();
        Map<String, Object> old = new HashMap<>();
        old.put(Projector.OLD_ON, false);
        old.put(Projector.OLD_PIN, "111111");
        assertThat(NetApiHandover.move(old, s)).isTrue();
        assertThat(s.all(Projector.MODULE)).doesNotContainKey(ROW);
        assertThat(s.all(Projector.MODULE)).containsEntry(Projector.HANDOVER_PIN, "111111");
    }

    @Test void aRowTheUserAlreadySetIsNeverRewritten() {
        Store s = new Store();
        s.put(Projector.MODULE, ROW, "off");
        Map<String, Object> old = new HashMap<>();
        old.put(Projector.OLD_ON, true);
        assertThat(NetApiHandover.move(old, s)).isTrue();
        assertThat(s.all(Projector.MODULE)).containsEntry(ROW, "off");
    }

    @Test void emptyOrTooLongValuesAreLeftOut() {
        Store s = new Store();
        Map<String, Object> old = new HashMap<>();
        old.put(Projector.OLD_PIN, "");
        StringBuilder big = new StringBuilder();
        while (big.length() <= ModuleSettings.MAX_VALUE) big.append("x");
        old.put(Projector.OLD_CLIENTS, big.toString());
        assertThat(NetApiHandover.move(old, s)).isTrue();
        assertThat(s.all(Projector.MODULE)).isEmpty();
        old.put(Projector.OLD_CLIENTS, big.substring(1));                            // as long as the store takes
        assertThat(NetApiHandover.move(old, s)).isTrue();
        assertThat(s.all(Projector.MODULE)).containsExactly(Projector.HANDOVER_CLIENTS, big.substring(1));
    }

    @Test void theAppIsAModuleTheImageCarries() {
        // Core takes the app as a preinstalled module (ModuleTrust's namespace), so its row and its run are Core's
        assertThat(Projector.MODULE).startsWith(ModuleTrust.PREINSTALLED_PREFIX);
    }

    @Test void theLiveLineUnderTheRowShowsOnlyWhileTheRowIsOn() throws Exception {
        Store s = new Store();
        org.lumen.moduleapi.ModuleRows rows = org.lumen.moduleapi.ModuleRows.parse(
                "row\tgeneral\tnetwork_control\ttoggle\tlumen_m_netapi\nsummary\tnetwork_control\tlumen_m_netapi_info\n"
                + "default\tnetwork_control\toff\nrun\tnetwork_control\n");
        ModuleRowValues v = new ModuleRowValues(s, pkg -> rows, (k, x) -> { });
        org.lumen.moduleapi.ModuleRows.Row row = rows.row(Projector.ROW);
        assertThat(v.note(Projector.MODULE, row)).isNull();                          // off, nothing written
        s.put(Projector.MODULE, CoreProtocol.noteKey(Projector.ROW), "Pairing code 123456. Address 192.0.2.9");
        assertThat(v.note(Projector.MODULE, row)).isNull();                          // a stale line while off: ignored
        assertThat(v.set(Projector.MODULE, row, "on")).isTrue();
        assertThat(v.note(Projector.MODULE, row)).isEqualTo("Pairing code 123456. Address 192.0.2.9");
        s.put(Projector.MODULE, CoreProtocol.noteKey(Projector.ROW), "");
        assertThat(v.note(Projector.MODULE, row)).isNull();                          // empty: the summary
    }
}
