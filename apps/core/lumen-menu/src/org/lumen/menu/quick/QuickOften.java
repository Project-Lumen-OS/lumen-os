// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu.quick;

import org.lumen.menu.FeatureId;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * The short group at the top of the editor's list: what people put on the card most, only what this projector has and the card has not. The apps
 * have the group behind it to themselves.
 */
final class QuickOften {
    /** Lines of the group at most, and how many of them are for what has just left the card. */
    static final int MOST = 8, LEFT = 2;

    /** An id, or what ids begin with, and how many of them. */
    private record Often(String id, int most) {
        Often(FeatureId f) { this(f.id, 1); }

        boolean is(QuickItem i) { return id.endsWith(":") ? i.id.startsWith(id) : i.id.equals(id); }
    }

    private static final List<Often> LIST = List.of(new Often(FeatureId.NETWORK), new Often(FeatureId.THEME), new Often(QuickCatalog.INPUT, 3),
            new Often(FeatureId.SETTINGS_SLEEP_TIMER), new Often(FeatureId.SOUND_VOLUME), new Often(FeatureId.LAMP_OFF), new Often(FeatureId.MIRRORING));

    private QuickOften() {}

    /** {@code left}: what left the card, the last one first: one OK brings it back. */
    static List<QuickItem> of(QuickCatalog cat, QuickLayout menu, Collection<String> left) {
        List<QuickItem> out = new ArrayList<>();
        for (String id : left) if (out.size() < LEFT && cat.has(id) && !menu.has(id)) out.add(cat.get(id));
        for (Often o : LIST) {
            cat.items().stream().filter(i -> o.is(i) && !menu.has(i.id) && !out.contains(i)).limit(Math.min(o.most, MOST - out.size())).toList().forEach(out::add);
        }
        return out;
    }
}
