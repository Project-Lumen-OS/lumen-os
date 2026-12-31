// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.os.Handler;
import android.os.Looper;

import org.lumen.hdmiports.HdmiPort;
import org.lumen.hdmiports.HdmiPorts;
import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuSpec;
import org.lumen.menu.MenuState;
import org.lumen.menu.quick.ItemKind;
import org.lumen.menu.quick.QuickCatalog;
import org.lumen.menu.quick.QuickItem;
import org.lumen.ui.Newest;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * Each HDMI input as a tile of its own, by the name of the port and what is plugged in there: OK does what choosing it in the list of the inputs
 * does ({@link SourcePage}). The ports are read only for somebody who has such a tile or has the list of the editor open.
 */
final class InputTiles implements QuickSource {
    private static final String PREFIX = QuickCatalog.INPUT;
    private static final ExecutorService BG = Executors.newSingleThreadExecutor(r -> new Thread(r, "lumen-input-tiles"));
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    /** The last answer of the HDMI app, for the next menu: its first picture has the tiles then. */
    private static List<HdmiPort> known = List.of();

    private final MenuController menu;
    private final Card card;
    private final Map<Integer, TileIcon> icons = new HashMap<>();
    private final Newest reads = new Newest();
    /** The answer that the tiles of this menu are made of. Another menu may have heard a newer one. */
    private List<HdmiPort> ports = known;
    private boolean wanted, onScreen;
    private HdmiPorts.Watch watch;

    InputTiles(MenuController menu, Card card) {
        this.menu = menu;
        this.card = card;
    }

    @Override public List<QuickItem> items() {
        if (!menu.has(FeatureId.INPUT)) return List.of();
        return ports.stream().map(p -> QuickItem.of(PREFIX + p.port, ItemKind.SHORTCUT, MenuSpec.SOURCE, "hdmi " + p.port + " " + p.line())).toList();
    }

    private HdmiPort port(String id) {
        for (HdmiPort p : ports) if (id.equals(PREFIX + p.port)) return p;
        return null;
    }

    @Override public CharSequence title(String id) { return port(id).label; }

    @Override public TileIcon icon(String id) {
        return icons.computeIfAbsent(port(id).port, n -> TileIcon.of(() -> new PortIcon(menu.app, n)));
    }

    /** What is plugged in there, or that nothing is. The dot: it is on screen. */
    @Override public Face now(String id, MenuState st) {
        HdmiPort p = port(id);
        return new Face(p.title != null ? p.title : HdmiPorts.words(menu.app, p.state), null, onScreen(p, st), true, null, null);
    }

    private static boolean onScreen(HdmiPort p, MenuState st) { return st != null && (ModuleScreens.PORT + p.port).equals(st.get(FeatureId.INPUT)); }

    @Override public void press(String id) {
        HdmiPort p = port(id);
        if (menu.setupDone(id)) SourcePage.pick(menu.app, menu::closeThen, p.port, onScreen(p, menu.now()));
    }

    // ================================================================== asking the HDMI app

    @Override public void look(Set<String> ids, boolean every) {
        wanted = menu.has(FeatureId.INPUT) && (every || ids.stream().anyMatch(id -> id.startsWith(PREFIX)));
        if (wanted) read();
        follow();
    }

    @Override public void watch(boolean on) {
        onScreen = on;
        follow();
    }

    private void follow() {
        boolean now = wanted && onScreen;
        if (now && watch == null) watch = HdmiPorts.watch(menu.app, MAIN, this::read);
        else if (!now && watch != null) {
            watch.close();
            watch = null;
        }
    }

    private void read() {
        Consumer<List<HdmiPort>> answer = reads.only(this::heard);
        BG.execute(() -> {
            List<HdmiPort> now = HdmiPorts.read(menu.app);
            MAIN.post(() -> answer.accept(now));
        });
    }

    /** Null: the HDMI app did not answer, and what it said last stays. */
    private void heard(List<HdmiPort> now) {
        if (now == null) return;
        boolean others = !names(now).equals(names(ports));
        ports = known = now;
        if (others) card.replaced();
        else card.changed();
    }

    private static List<String> names(List<HdmiPort> ports) { return ports.stream().map(p -> p.port + " " + p.label).toList(); }
}
