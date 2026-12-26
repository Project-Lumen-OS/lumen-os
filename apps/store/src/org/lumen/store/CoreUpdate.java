// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.store;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.TreeSet;

/**
 * The rules of a Lumen Core update through the Store, plain Java:
 * <ul>
 * <li>Permissions: Android grants the update of a system app no privileged permission its factory copy did not request
 * (Android 14 PermissionManagerServiceImpl.shouldGrantPermissionByProtectionFlags), so a Core build that asks for any
 * permission the image's Core does not ask for would run without it. Such a build needs a new image: the Store refuses it
 * against the factory Core of the unit itself. Which published images can take a Core is worked out before a catalog is
 * made, by {@code ./gradlew :release:storeImages} with apps/store/core_permissions.tsv of each release.</li>
 * <li>Rollback: the image's watchdog (platform/image/lumen_core_watch.sh) takes an update away that does not report
 * healthy in time or keeps crashing, and writes its version into {@value #PROP_REFUSED}; the Store never offers that
 * version on that unit again.</li>
 * </ul>
 */
public final class CoreUpdate {
    private CoreUpdate() {}

    /** Versions of Core the watchdog rolled back on this unit: version codes separated by spaces. */
    public static final String PROP_REFUSED = "persist.lumen.core.refused";
    /** The last rollback: "PACKAGE VERSION_CODE REASON". */
    public static final String PROP_ROLLBACK = "persist.lumen.core.rollback";
    /** The watchdog script of the image: without it no Core update is offered (nothing would roll it back). */
    public static final String WATCH_SCRIPT = "/system/etc/lumen/lumen_core_watch.sh";

    /** The permissions {@code update} requests that {@code image} (the factory Core's request list) does not. */
    public static Set<String> newPermissions(Collection<String> update, Collection<String> image) {
        if (update == null) return Collections.emptySet();
        Set<String> out = new TreeSet<>();
        Set<String> have = image == null ? Collections.emptySet() : new LinkedHashSet<>(image);
        for (String p : update) if (p != null && !have.contains(p)) out.add(p);
        return out;
    }

    /** The version codes of {@value #PROP_REFUSED}; anything that is not a positive number is skipped. */
    public static Set<Long> refused(String prop) {
        if (prop == null) return Collections.emptySet();
        Set<Long> out = new TreeSet<>();
        for (String t : prop.trim().split("[\\s,]+")) {
            if (!t.matches("[0-9]{1,15}")) continue;
            long v = Long.parseLong(t);
            if (v > 0) out.add(v);
        }
        return out;
    }
}
