// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.ui;

import static com.google.common.truth.Truth.assertThat;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

/**
 * Who gets the menu key while a tool screen (manual focus, the corners of the keystone) is in front, and when the panels step aside for it. With
 * the real windows: WindowHostsTest.
 */
final class KeyToolsTest {
    private static final class Host implements KeyTools.Host {
        /** The hosts of the other tests of this process are asked too. */
        boolean on = true, tool, panel;
        final List<Boolean> asides = new ArrayList<>(), keys = new ArrayList<>();

        @Override public void aside(boolean a) { if (on) asides.add(a); }
        @Override public boolean panelOnScreen() { return on && panel; }
        @Override public boolean menuKey(boolean held) {
            if (!on || !tool) return false;
            keys.add(held);
            return true;
        }
    }

    private static final class Tool implements KeyTools.Tool {
        final List<Boolean> keys = new ArrayList<>();

        @Override public void onMenuKey(boolean held) { keys.add(held); }
    }

    private final Tool a = new Tool(), b = new Tool();

    @Test void withoutAToolTheKeyIsNotTaken() {
        assertThat(KeyTools.menuKey(false)).isFalse();
        assertThat(KeyTools.menuKey(true)).isFalse();
        assertThat(KeyTools.front()).isNull();
    }

    @Test void theToolInFrontHasTheKeyAndThePanelsStepAsideOnce() {
        Host h = new Host();
        KeyTools.addHost(h);
        KeyTools.shown(a);
        KeyTools.shown(a);
        assertThat(h.asides).containsExactly(true);
        assertThat(KeyTools.menuKey(false)).isTrue();
        assertThat(KeyTools.menuKey(true)).isTrue();
        assertThat(a.keys).containsExactly(false, true).inOrder();

        KeyTools.shown(b);                                     // a tool over a tool
        assertThat(KeyTools.menuKey(false)).isTrue();
        assertThat(b.keys).containsExactly(false);
        assertThat(a.keys).hasSize(2);
        KeyTools.gone(a);
        KeyTools.gone(new Tool());                             // it never came
        assertThat(KeyTools.front()).isSameInstanceAs(b);
        assertThat(h.asides).containsExactly(true);

        h.panel = true;                                        // a menu over the tool screen: the key closes that menu
        assertThat(KeyTools.menuKey(false)).isFalse();
        h.panel = false;
        h.tool = true;                                         // a panel that is a tool itself comes first
        assertThat(KeyTools.menuKey(true)).isTrue();
        assertThat(h.keys).containsExactly(true);
        assertThat(b.keys).hasSize(1);
        h.tool = false;

        KeyTools.gone(b);
        assertThat(h.asides).containsExactly(true, false).inOrder();
        assertThat(KeyTools.menuKey(false)).isFalse();
        h.on = false;
    }
}
