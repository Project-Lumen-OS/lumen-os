// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.store;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.lumen.moduleapi.ModuleTrust;
import org.lumen.moduleapi.Signers;

/**
 * Who asks the catalog and what each module is on this unit (plain Java): the unit's facts from Lumen Core (its
 * codename, Lumen version code, Core API, UnitId), the build of a module the unit may see ({@link #pick}), and
 * what the Store offers for it ({@link #decide}): install, update, installed, refused (a package of that name signed by
 * someone else) or nothing. The Store installs a module or an app the image does not carry (Lumen
 * AirPlay, Lumen Play), never a preinstalled app that is absent, and never removes a required entry or a copy that came
 * with the image (an older image that still carries such an app gets its updates).
 */
public final class Access {
    private Access() {}

    /** The unit's facts (lumen-module-api CoreProtocol info). */
    public static final class Unit {
        public final String model;
        /**
         * The unit's UnitId as Lumen Core answers it (lumen-privacy UnitId: 4 hex digits; info key "unit"), what a build's
         * {@code units} name; "" while Core does not answer it.
         */
        public final String unitId;
        public final long lumenCode;
        public final int coreApi;
        /** Core versions the image's watchdog rolled back on this unit (CoreUpdate.PROP_REFUSED): never offered again. */
        public final Set<Long> refusedCore;
        /** The image carries the Core watchdog (CoreUpdate.WATCH_SCRIPT): without it no Core update is offered. */
        public final boolean coreWatch;
        /**
         * The ABIs the unit runs, best first (android.os.Build.SUPPORTED_ABIS): a build that names its ABIs shows only where one of them runs. Empty = not known (every build fits).
         */
        public final List<String> abis;
        /** The digests of the key of this image, the Store's own signer ({@link ModuleTrust}). Empty = not known (no package is a module by it). */
        public final Set<String> imageCerts;

        /**
         * {@code model}: the unit's Lumen codename, as the catalog names models (g0111, kd11cn). Lower case here: a
         * Core that answered the firmware model code (G0111) hid every build from every unit.
         */
        public Unit(String model, long lumenCode, int coreApi, Set<Long> refusedCore, boolean coreWatch, List<String> abis, String unitId, Set<String> imageCerts) {
            this.model = model == null ? "" : model.trim().toLowerCase(Locale.ROOT);
            this.lumenCode = Math.max(0, lumenCode);
            this.coreApi = coreApi;
            this.unitId = unitId != null && unitId.matches(Catalog.UNIT_ID) ? unitId : "";
            this.refusedCore = refusedCore == null ? Collections.emptySet() : Set.copyOf(refusedCore);
            this.coreWatch = coreWatch;
            this.abis = abis == null ? Collections.emptyList() : List.copyOf(abis);
            this.imageCerts = Signers.set(imageCerts);
        }

        /** A unit whose ABIs, UnitId and image key are not known. */
        public Unit(String model, long lumenCode, int coreApi, Set<Long> refusedCore, boolean coreWatch) {
            this(model, lumenCode, coreApi, refusedCore, coreWatch, null, null, null);
        }

        /** One without the watchdog of Lumen Core too. */
        public Unit(String model, long lumenCode, int coreApi) {
            this(model, lumenCode, coreApi, null, false);
        }
    }

    /** A package on the unit now (none: {@link #ABSENT}). */
    public static final class Installed {
        public final boolean present, system, enabled;
        public final long versionCode;
        public final Set<String> signers;

        public Installed(boolean present, long versionCode, Set<String> signers, boolean system) {
            this(present, versionCode, signers, system, true);
        }

        public Installed(boolean present, long versionCode, Set<String> signers, boolean system, boolean enabled) {
            this.enabled = enabled;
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
        return u.coreApi >= b.minCore && fitsButCore(b, u);
    }

    /** The build is for this unit but for its Lumen OS and its Core API (model, ABI, newest Lumen, the named units). */
    private static boolean fitsButCore(Catalog.Build b, Unit u) {
        if (!b.models.contains("*") && !b.models.contains(u.model)) return false;
        if (!runs(b, u)) return false;
        if (b.maxLumen > 0 && u.lumenCode > b.maxLumen) return false;
        return named(b, u);
    }

    /** The build names no unit, or names this one by its UnitId. */
    static boolean named(Catalog.Build b, Unit u) {
        return b.units.isEmpty() || b.units.contains(u.unitId);
    }

    /**
     * The unit runs the build's native code: one of its ABIs is the unit's. A build
     * without ABIs, or a unit whose ABIs are not known, fits.
     */
    static boolean runs(Catalog.Build b, Unit u) {
        return b.abis.isEmpty() || u.abis.isEmpty() || !Collections.disjoint(b.abis, u.abis);
    }

    /**
     * The newest build of {@code m} this unit may see, or null (a Core build: never one the watchdog rolled back here).
     * Two builds of one version (one per ABI): the one for the unit's best ABI.
     */
    public static Catalog.Build pick(Catalog.Module m, Unit u) {
        Catalog.Build best = null;
        for (Catalog.Build b : m.builds) {
            if (m.kind == Catalog.Kind.CORE && (!u.coreWatch || u.refusedCore.contains(b.versionCode))) continue;
            if (!visible(b, u)) continue;
            if (best == null || b.versionCode > best.versionCode
                    || (b.versionCode == best.versionCode && abiRank(b, u) < abiRank(best, u))) best = b;
        }
        return best;
    }

    /** The newest build that is for this unit of an entry that is shown, also when the unit has it already; null when there is none. */
    static Catalog.Build newest(Offer o, Unit u) {
        return o.state == State.HIDDEN ? null : o.build != null ? o.build : pick(o.module, u);
    }

    /** Where the build's best ABI stands in the unit's list (0 = its first); a build without ABIs ranks last. */
    static int abiRank(Catalog.Build b, Unit u) {
        for (int i = 0; i < u.abis.size(); i++) if (b.abis.contains(u.abis.get(i))) return i;
        return u.abis.size();
    }

    /**
     * The build of module {@code m} that only this unit's Core API keeps from it (its Lumen OS, model and named units fit),
     * the lowest {@code min_core} first, null when none: with a Core update in the catalog that answers that level, the
     * Store offers the Core update first ({@link #coreFirst}).
     */
    public static Catalog.Build needsCore(Catalog.Module m, Unit u) {
        Catalog.Build best = null;
        for (Catalog.Build b : m.builds) {
            if (u.coreApi >= b.minCore || u.lumenCode < b.minLumen || !fitsButCore(b, u)) continue;
            if (best == null || b.minCore < best.minCore || (b.minCore == best.minCore && b.versionCode > best.versionCode)) best = b;
        }
        return best;
    }

    /**
     * The oldest Lumen OS among the builds of {@code m} for this unit that only its Lumen OS keeps from it,
     * null when none: the Store greys the module and says which version it needs.
     */
    public static Catalog.Build needsOs(Catalog.Module m, Unit u) {
        Catalog.Build best = null;
        for (Catalog.Build b : m.builds) {
            if (u.lumenCode >= b.minLumen || !fits(b, u)) continue;
            if (best == null || b.minLumen < best.minLumen) best = b;
        }
        return best;
    }

    /**
     * NEEDS_OS: a module this unit's Lumen OS is too old for (shown greyed, no Install). NEEDS_CORE: a module only this
     * unit's Core API keeps back while the catalog has a Core update that answers it: its page offers the Core update
     * first. RESTART: a Core update staged, it takes effect at the next restart.
     */
    public enum State { HIDDEN, INSTALL, INSTALLED, UPDATE, REFUSED, NEEDS_OS, NEEDS_CORE, RESTART }

    /**
     * Why an installed entry of the catalog cannot be removed, shown on its page in place of Remove (stock: no uninstall
     * for a system app). BUILT_IN: an app of the image that is not an add-on (AirPlay). REQUIRED: a module the catalog
     * requires on this projector. Never for an add-on (a package of {@link ModuleTrust#PREINSTALLED_PREFIX}): add-ons are optional and come
     * from the Store, so one an image still carries (Turn off light on black frames, Dynamic laser) gets no reason line.
     */
    public enum Kept { NONE, BUILT_IN, REQUIRED }


    /** What the Store offers for one module. */
    public static final class Offer {
        public final Catalog.Module module;
        public final State state;
        /** INSTALL / UPDATE: the build to fetch; NEEDS_OS: the build whose min_os the line names; else null. */
        public final Catalog.Build build;
        /** Installed and not required, not part of the image: the user may remove it. */
        public final boolean removable;
        /** Installed, ours and not removable: why ({@link Kept#NONE} otherwise). */
        public final Kept kept;
        /** An installed module that the user may switch off and on, and whether it is off now. */
        public final boolean switchable, off;

        Offer(Catalog.Module module, State state, Catalog.Build build, boolean removable) {
            this(module, state, build, removable, Kept.NONE);
        }

        Offer(Catalog.Module module, State state, Catalog.Build build, boolean removable, Kept kept) {
            this(module, state, build, removable, kept, false, false);
        }

        private Offer(Catalog.Module module, State state, Catalog.Build build, boolean removable, Kept kept, boolean switchable, boolean off) {
            this.switchable = switchable;
            this.off = off;
            this.module = module;
            this.state = state;
            this.build = build;
            this.removable = removable;
            this.kept = kept == null ? Kept.NONE : kept;
        }
    }

    /**
     * The offers the user may confirm now (no update installs without the user's
     * confirmation): INSTALL and UPDATE, a Core update included. The daily job only reads the catalog and counts these;
     * each one installs when the user presses Install or Update on its page, which shows the version, what is new and
     * the file's sha256 first ({@link #confirmLine}). A staged Core update (RESTART) waits for the restart, not for a
     * confirmation.
     */
    public static int waiting(List<Offer> offers) {
        int n = 0;
        for (Offer o : offers) if ((o.state == State.INSTALL || o.state == State.UPDATE) && o.build != null) n++;
        return n;
    }

    /**
     * The page whose button installs what {@code pressed} asks for: its own page, or for a module that waits for a newer
     * Lumen Core (NEEDS_CORE) the Core's page, so the user confirms the Core update with the Core's version, notes and
     * sha256 in front of him (never an install of another entry from a module's page). Null when the catalog offers no
     * such Core update.
     */
    public static Offer confirmPage(Offer pressed, List<Offer> offers) {
        if (pressed == null) return null;
        if (pressed.state != State.NEEDS_CORE) return pressed;
        return coreFor(pressed, offers);
    }

    /**
     * The sha256 of a build as its page shows it: eight groups of eight hex digits, so the user can compare it with the
     * published file's line by eye (a thin space between groups lets a narrow column wrap at a group). "" for no build.
     */
    public static String confirmLine(Catalog.Build b) {
        if (b == null || b.sha256 == null) return "";
        String h = b.sha256.toLowerCase(Locale.ROOT);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < h.length(); i += 8) {
            if (i > 0) sb.append('\u2009');
            sb.append(h, i, Math.min(h.length(), i + 8));
        }
        return sb.toString();
    }

    public static Offer decide(Catalog.Module m, Unit u, Installed in, String moduleKey) {
        if (m.kind == Catalog.Kind.CORE) return decideCore(m, u, in);
        Catalog.Build b = pick(m, u);
        String key = Signers.normalize(moduleKey);
        if (!in.present) {
            // a module or an app the Store installs is offered; a preinstalled app absent is never installed
            if (!m.installable()) return new Offer(m, State.HIDDEN, null, false);
            if (b == null) {
                Catalog.Build old = needsOs(m, u);
                return old != null ? new Offer(m, State.NEEDS_OS, old, false) : new Offer(m, State.HIDDEN, null, false);
            }
            return new Offer(m, State.INSTALL, b, false);
        }
        // a module by the signature that the package has here, as Core takes it: also when the catalog has no build for this unit to compare with
        boolean module = ModuleTrust.module(m.pkg, in.signers, Signers.set(Collections.singleton(key)), u.imageCerts);
        boolean ours = m.kind == Catalog.Kind.MODULE ? key != null && in.signers.contains(key)
                : b != null ? in.signers.contains(b.signer) : module || !m.pkg.startsWith(ModuleTrust.PREINSTALLED_PREFIX);
        if (!ours) return new Offer(m, State.REFUSED, null, false);
        // the user removes what the Store installed (never a copy of the image, never what the catalog requires here)
        boolean removable = m.installable() && !in.system && m.level != Catalog.Level.REQUIRED;
        Kept kept = removable ? Kept.NONE : kept(m, in);
        boolean update = b != null && b.versionCode > in.versionCode;
        // every module that the unit does not need, the ones of the image too, and the network control, which is an app for the catalog only (the key
        // of the model signs it); an app has its own switch in Android
        boolean switchable = module && m.level != Catalog.Level.REQUIRED;
        return new Offer(m, update ? State.UPDATE : State.INSTALLED, update ? b : null, removable, kept, switchable, switchable && !in.enabled);
    }

    /**
     * Lumen Core (kind core): only ever an update of the image's own Core app, in place, by the same signer. Absent, or
     * present but not a system app (not the image's), it is never touched; an update needs the image's watchdog and is
     * never a version the watchdog rolled back on this unit ({@link #pick}); like every update it installs only when the
     * user confirms it on the Core's page ({@link #waiting}), and the watchdog still rolls back an unhealthy one.
     */
    static Offer decideCore(Catalog.Module m, Unit u, Installed in) {
        if (!in.present) return new Offer(m, State.HIDDEN, null, false);
        if (!in.system) return new Offer(m, State.REFUSED, null, false);
        Catalog.Build b = pick(m, u);
        if (b != null && !in.signers.contains(b.signer)) return new Offer(m, State.REFUSED, null, false);
        if (b != null && b.versionCode > in.versionCode) return new Offer(m, State.UPDATE, b, false, Kept.BUILT_IN);
        return new Offer(m, State.INSTALLED, null, false, Kept.BUILT_IN);
    }

    /**
     * The offers with Core first: a module that only this unit's Core API keeps back becomes
     * NEEDS_CORE when the catalog offers a Core update that answers its {@code min_core}; its page then offers that Core
     * update. A staged Core update ({@code staged}: version codes of Core updates waiting for the restart, by package)
     * shows as RESTART whatever the catalog offers by now: Android takes no second one before the restart. Its build is there only if it is the
     * staged version. Order kept.
     */
    public static List<Offer> coreFirst(List<Offer> offers, Unit u, Map<String, Long> staged) {
        int answered = 0;                      // the highest Core API that a Core update on offer brings
        List<Offer> out = new ArrayList<>(offers.size());
        for (Offer o : offers) {
            if (o.module.kind == Catalog.Kind.CORE && (o.state == State.UPDATE || o.state == State.INSTALLED)) {
                Long waiting = staged == null ? null : staged.get(o.module.pkg);
                if (waiting != null) {
                    boolean same = o.build != null && waiting == o.build.versionCode;
                    o = new Offer(o.module, State.RESTART, same ? o.build : null, false, Kept.BUILT_IN);
                } else if (o.state == State.UPDATE) {
                    answered = Math.max(answered, o.build.coreApi);
                }
            }
            out.add(o);
        }
        for (int i = 0; i < out.size(); i++) {
            Offer o = out.get(i);
            if (!o.module.installable() || o.state != State.HIDDEN) continue;
            Catalog.Build need = needsCore(o.module, u);
            if (need != null && answered >= need.minCore) out.set(i, new Offer(o.module, State.NEEDS_CORE, need, false));
        }
        return out;
    }

    /** The Core update the Store installs first for a NEEDS_CORE module, or null. */
    public static Offer coreFor(Offer needsCore, List<Offer> offers) {
        if (needsCore == null || needsCore.state != State.NEEDS_CORE) return null;
        Offer best = null;
        for (Offer o : offers) {
            if (o.module.kind != Catalog.Kind.CORE || o.state != State.UPDATE || o.build.coreApi < needsCore.build.minCore) continue;
            if (best == null || o.build.coreApi > best.build.coreApi) best = o;
        }
        return best;
    }

    /**
     * A downloaded Core build (after {@link #check}): it requests exactly the permissions its catalog row names, and none
     * the unit's factory Core does not request (Android would not grant them to an update). Null = it may be staged.
     */
    public static String checkCore(Catalog.Build b, Set<String> requested, Set<String> factory) {
        if (requested == null || factory == null) return "permissions";
        return requested.equals(b.permissions) && CoreUpdate.newPermissions(requested, factory).isEmpty() ? null : "permissions";
    }

    /** Why an installed entry that is not removable stays ({@link Kept}). */
    static Kept kept(Catalog.Module m, Installed in) {
        if (m.pkg.startsWith(ModuleTrust.PREINSTALLED_PREFIX)) return m.kind == Catalog.Kind.MODULE && !in.system && m.level == Catalog.Level.REQUIRED
                ? Kept.REQUIRED : Kept.NONE;
        if (m.installable() && !in.system) return m.level == Catalog.Level.REQUIRED ? Kept.REQUIRED : Kept.NONE;
        return Kept.BUILT_IN;                  // a preinstalled app, or a copy an image carries (in.system)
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
