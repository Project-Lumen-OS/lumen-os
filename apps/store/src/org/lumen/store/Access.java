// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.store;

import java.util.Collections;
import java.util.Set;

import org.lumen.moduleapi.Signers;

/**
 * Who asks the catalog and what each module is on this unit (plain Java): the unit's facts from Lumen Core (its
 * codename, Lumen version code, Core API, serial hash), the build of a module the unit may see ({@link #pick}), and
 * what the Store offers for it ({@link #decide}): install, update, installed, refused (a package of that name signed by
 * someone else) or nothing. The Store never installs an app it does not find preinstalled, and never removes a
 * required module or one that came with the image.
 */
public final class Access {
    private Access() {}

    /** The unit's facts (lumen-module-api CoreProtocol info). */
    public static final class Unit {
        public final String model, serialSha256;
        public final long lumenCode;
        public final int coreApi;

        public Unit(String model, long lumenCode, int coreApi, String serialSha256) {
            this.model = model == null ? "" : model;
            this.lumenCode = Math.max(0, lumenCode);
            this.coreApi = coreApi;
            String s = Signers.normalize(serialSha256);
            this.serialSha256 = s == null ? "" : s;
        }
    }

    /** A package on the unit now (none: {@link #ABSENT}). */
    public static final class Installed {
        public final boolean present, system;
        public final long versionCode;
        public final Set<String> signers;

        public Installed(boolean present, long versionCode, Set<String> signers, boolean system) {
            this.present = present;
            this.versionCode = versionCode;
            this.signers = signers == null ? Collections.emptySet() : Signers.set(signers);
            this.system = system;
        }
    }

    public static final Installed ABSENT = new Installed(false, 0, null, false);

    /** True when the unit may see the build: model, Lumen version code range, Core API, the named units. */
    public static boolean visible(Catalog.Build b, Unit u) {
        if (!b.models.contains("*") && !b.models.contains(u.model)) return false;
        if (u.lumenCode < b.minLumen) return false;
        if (b.maxLumen > 0 && u.lumenCode > b.maxLumen) return false;
        if (u.coreApi < b.minCore) return false;
        return b.serials.isEmpty() || (!u.serialSha256.isEmpty() && b.serials.contains(u.serialSha256));
    }

    /** The newest build of {@code m} this unit may see, or null. */
    public static Catalog.Build pick(Catalog.Module m, Unit u) {
        Catalog.Build best = null;
        for (Catalog.Build b : m.builds) {
            if (visible(b, u) && (best == null || b.versionCode > best.versionCode)) best = b;
        }
        return best;
    }

    public enum State { HIDDEN, INSTALL, INSTALLED, UPDATE, REFUSED }

    /** What the Store offers for one module. */
    public static final class Offer {
        public final Catalog.Module module;
        public final State state;
        /** INSTALL / UPDATE: the build to fetch; else null. */
        public final Catalog.Build build;
        /** Installed and not required, not part of the image: the user may remove it. */
        public final boolean removable;
        /** The Store does it on its own (a required module missing, an update of an installed one). */
        public final boolean automatic;

        Offer(Catalog.Module module, State state, Catalog.Build build, boolean removable, boolean automatic) {
            this.module = module;
            this.state = state;
            this.build = build;
            this.removable = removable;
            this.automatic = automatic;
        }
    }

    public static Offer decide(Catalog.Module m, Unit u, Installed in, String moduleKey) {
        Catalog.Build b = pick(m, u);
        String key = Signers.normalize(moduleKey);
        if (!in.present) {
            if (b == null || m.kind == Catalog.Kind.APP) return new Offer(m, State.HIDDEN, null, false, false);
            return new Offer(m, State.INSTALL, b, false, m.level == Catalog.Level.REQUIRED);
        }
        boolean ours = m.kind == Catalog.Kind.MODULE ? key != null && in.signers.contains(key)
                : b == null || in.signers.contains(b.signer);
        if (!ours) return new Offer(m, State.REFUSED, null, false, false);
        boolean removable = m.kind == Catalog.Kind.MODULE && !in.system && m.level != Catalog.Level.REQUIRED;
        if (b != null && b.versionCode > in.versionCode) return new Offer(m, State.UPDATE, b, removable, true);
        return new Offer(m, State.INSTALLED, null, removable, false);
    }

    /**
     * A downloaded APK may be installed only when it is exactly the catalog's build: the file's sha256 and size, then
     * Android's reading of it (package, version code, signer).
     */
    public static String check(Catalog.Module m, Catalog.Build b, String fileSha256, long fileSize, String pkg, long versionCode,
            Set<String> signers) {
        if (!b.sha256.equals(Signers.normalize(fileSha256)) || b.size != fileSize) return "file";
        if (!m.pkg.equals(pkg)) return "package";
        if (b.versionCode != versionCode) return "version";
        if (signers == null || !Signers.set(signers).contains(b.signer)) return "signer";
        return null;
    }
}
