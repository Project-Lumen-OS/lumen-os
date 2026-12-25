// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

import java.util.Collections;
import java.util.Map;

/**
 * Switches of released builds that another one took over, by the id they had. A menu that the user arranged keeps the old id
 * on disk, and a client of the network API or a Store module may know no other one. Each of them asked the opposite question:
 * what was on there is off in the switch of today, and the other way round.
 */
public final class FormerIds {
    /** settings.remote_quiet: "Don't ask to reconnect the remote" */
    public static final Map<String, FeatureId> ALL = Collections.singletonMap("settings.remote_quiet", FeatureId.SETTINGS_REMOTE_REMINDER);

    private FormerIds() {}

    /** The id today of the row that {@code id} names. */
    public static String now(String id) {
        FeatureId f = ALL.get(id);
        return f == null ? id : f.id;
    }

    /** The value of the switch of today for one of the former switch, or the other way round. */
    public static String turned(String value) {
        return "on".equals(value) ? "off" : "off".equals(value) ? "on" : value;
    }
}
