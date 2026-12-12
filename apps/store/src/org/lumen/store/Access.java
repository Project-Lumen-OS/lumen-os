// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.store;

import java.util.Collections;
import java.util.Locale;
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

        /**
         * {@code model}: the unit's Lumen codename, as the catalog names models (g0111, kd11cn). Lower case here: a
         * Core that answered the firmware model code (G0111, Lumen 1.0.10-beta32) hid every build from every unit.
         */
        public Unit(String model, long lumenCode, int coreApi, String serialSha256) {
            this.model = model == null ? "" : model.trim().toLowerCase(Locale.ROOT);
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
        return u.lumenCode >= b.minLumen && fits(b, u);
    }

    /** The build is for this unit but for its Lumen OS (model, newest Lumen, Core API, the named units). */
    private static boolean fits(Catalog.Build b, Unit u) {
        if (!b.models.contains("*") && !b.models.contains(u.model)) return false;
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

    /**
     * The oldest Lumen OS among the builds of {@code m} for this unit that only its Lumen OS keeps from it (format 2:
     * {@code min_os}), null when none: the Store greys the module and says which version it needs.
     */
    public static Catalog.Build needsOs(Catalog.Module m, Unit u) {
        Catalog.Build best = null;
        for (Catalog.Build b : m.builds) {
            if (b.minOs.isEmpty() || u.lumenCode >= b.minLumen || !fits(b, u)) continue;
            if (best == null || b.minLumen < best.minLumen) best = b;
        }
        return best;
    }

    /** NEEDS_OS: a module this unit's Lumen OS is too old for (shown greyed, no Install). */
    public enum State { HIDDEN, INSTALL, INSTALLED, UPDATE, REFUSED, NEEDS_OS }

    /**
     * Why an installed entry of the catalog cannot be removed, shown on its page in place of Remove (stock: no uninstall
     * for a system app). BUILT_IN: an app of the image that is not an add-on (AirPlay). REQUIRED: a module the catalog
     * requires on this projector. Never for an add-on (a package of {@link #ADD_ON}): add-ons are optional and come
     * from the Store, so one an image still carries (Turn off light on black frames, Dynamic laser) gets no reason line.
     */
    public enum Kept { NONE, BUILT_IN, REQUIRED }

    /** The package namespace of the add-ons (the modules), as lumen-core ModuleTrust.PREINSTALLED_PREFIX. */
    static final String ADD_ON = "org.lumen.module.";

    /** What the Store offers for one module. */
    public static final class Offer {
        public final Catalog.Module module;
        public final State state;
        /** INSTALL / UPDATE: the build to fetch; NEEDS_OS: the build whose min_os the line names; else null. */
        public final Catalog.Build build;
        /** Installed and not required, not part of the image: the user may remove it. */
        public final boolean removable;
        /** The Store does it on its own (a required module missing, an update of an installed one). */
        public final boolean automatic;
        /** Installed, ours and not removable: why ({@link Kept#NONE} otherwise). */
        public final Kept kept;

        Offer(Catalog.Module module, State state, Catalog.Build build, boolean removable, boolean automatic) {
            this(module, state, build, removable, automatic, Kept.NONE);
        }

        Offer(Catalog.Module module, State state, Catalog.Build build, boolean removable, boolean automatic, Kept kept) {
            this.module = module;
            this.state = state;
            this.build = build;
            this.removable = removable;
            this.automatic = automatic;
            this.kept = kept == null ? Kept.NONE : kept;
        }
    }

    public static Offer decide(Catalog.Module m, Unit u, Installed in, String moduleKey) {
        Catalog.Build b = pick(m, u);
        String key = Signers.normalize(moduleKey);
        if (!in.present) {
            if (b == null && m.kind == Catalog.Kind.MODULE) {
                Catalog.Build old = needsOs(m, u);
                if (old != null) return new Offer(m, State.NEEDS_OS, old, false, false);
            }
            if (b == null || m.kind == Catalog.Kind.APP) return new Offer(m, State.HIDDEN, null, false, false);
            return new Offer(m, State.INSTALL, b, false, m.level == Catalog.Level.REQUIRED);
        }
        boolean ours = m.kind == Catalog.Kind.MODULE ? key != null && in.signers.contains(key)
                : b == null || in.signers.contains(b.signer);
        if (!ours) return new Offer(m, State.REFUSED, null, false, false);
        boolean removable = m.kind == Catalog.Kind.MODULE && !in.system && m.level != Catalog.Level.REQUIRED;
        Kept kept = removable ? Kept.NONE : kept(m, in);
        if (b != null && b.versionCode > in.versionCode) return new Offer(m, State.UPDATE, b, removable, true, kept);
        return new Offer(m, State.INSTALLED, null, removable, false, kept);
    }

    /** Why an installed entry that is not removable stays ({@link Kept}). */
    static Kept kept(Catalog.Module m, Installed in) {
        if (m.pkg.startsWith(ADD_ON)) return m.kind == Catalog.Kind.MODULE && !in.system && m.level == Catalog.Level.REQUIRED
                ? Kept.REQUIRED : Kept.NONE;
        return m.kind == Catalog.Kind.APP || in.system ? Kept.BUILT_IN : Kept.NONE;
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
