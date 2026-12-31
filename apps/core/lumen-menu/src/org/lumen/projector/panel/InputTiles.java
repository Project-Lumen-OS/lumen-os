// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import org.lumen.hdmiports.HdmiPort;
import org.lumen.hdmiports.HdmiPorts;
import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuSpec;
import org.lumen.menu.MenuState;
import org.lumen.menu.quick.ItemKind;
import org.lumen.menu.quick.QuickCatalog;
import org.lumen.menu.quick.QuickItem;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Each HDMI input as a tile of its own, by the name of the port and what is plugged in there: OK does what choosing it in the list of the inputs
 * does ({@link InputPorts}). The ports are read only for somebody who has such a tile or has the list of the editor open.
 */
final class InputTiles implements QuickSource {
    private static final String PREFIX = QuickCatalog.INPUT;
    /** The last answer of the HDMI app, for the next menu: its first picture has the tiles then. */
    private static InputPorts.Now known = new InputPorts.Now(List.of(), null);

    private final MenuController menu;
    private final Card card;
    private final Map<Integer, TileIcon> icons = new HashMap<>();
    private final InputPorts ports;
    /** The answer that the tiles of this menu are made of. Another menu may have heard a newer one. */
    private InputPorts.Now now = known;
    private boolean wanted, onScreen;

    InputTiles(MenuController menu, Card card) {
        this.menu = menu;
        this.card = card;
        this.ports = new InputPorts(menu.app, this::heard);
    }

    @Override public List<QuickItem> items() {
        if (!menu.has(FeatureId.INPUT)) return List.of();
        return now.all().stream().map(p -> QuickItem.of(PREFIX + p.port, ItemKind.SHORTCUT, MenuSpec.SOURCE, "hdmi " + p.port + " " + p.line())).toList();
    }

    private HdmiPort port(String id) {
        for (HdmiPort p : now.all()) if (id.equals(PREFIX + p.port)) return p;
        return null;
    }

    @Override public CharSequence title(String id) { return port(id).label; }

    @Override public TileIcon icon(String id) {
        return icons.computeIfAbsent(port(id).port, n -> TileIcon.of(() -> new PortIcon(menu.app, n)));
    }

    /** What is plugged in there, or that nothing is. The dot: it is on screen. */
    @Override public Face now(String id, MenuState st) {
        HdmiPort p = port(id);
        return new Face(p.title != null ? p.title : HdmiPorts.words(menu.app, p.state), null, now.onScreen(p.port), true, null, null);
    }

    @Override public void press(String id) { if (menu.setupDone(id)) InputPorts.choose(menu.app, menu::closeThen, port(id).port); }

    // ================================================================== asking the HDMI app

    @Override public void look(Set<String> ids, boolean every) {
        wanted = menu.has(FeatureId.INPUT) && (every || ids.stream().anyMatch(id -> id.startsWith(PREFIX)));
        if (wanted) ports.read();
        follow();
    }

    @Override public void settled(Runnable then) { ports.settled(then); }

    @Override public void watch(boolean on) {
        onScreen = on;
        follow();
    }

    private void follow() { ports.follow(wanted && onScreen ? ports::read : null); }

    /** What the HDMI app said last stays while it does not answer. */
    private void heard(InputPorts.Now said) {
        if (said.all() == null) return;
        boolean others = !names(said.all()).equals(names(now.all()));
        now = known = said;
        if (others) card.replaced();
        else card.changed();
    }

    private static List<String> names(List<HdmiPort> ports) { return ports.stream().map(p -> p.port + " " + p.label).toList(); }
}
