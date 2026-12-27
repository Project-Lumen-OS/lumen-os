// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.store;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import org.lumen.moduleapi.ModuleRows;

/**
 * What a module says about itself: its menu rows (assets/lumen_module/rows.tsv, ModuleRows) with their titles and option
 * labels in the module's own translations, and whether Android can launch it (a Lumen app). Read on demand for the
 * passport and the page. A module that is not installed has the rows its catalog build names (format 3 {@code rows}),
 * without texts: the preview shows the row's control under the module's catalog name.
 */
final class ModulePackage {
    static final String ROWS = "lumen_module/rows.tsv";
    private static final int MAX = 64 * 1024;

    final ModuleRows rows;
    final Actions.Facts facts;
    private final Context pkgContext;
    private final String pkg;

    private ModulePackage(String pkg, Context pkgContext, ModuleRows rows, boolean launchable) {
        this.pkg = pkg;
        this.pkgContext = pkgContext;
        this.rows = rows;
        this.facts = pkgContext == null ? Actions.Facts.NONE : Actions.Facts.of(rows, launchable);
    }

    /** The module's package name. */
    String pkg() {
        return pkg;
    }

    /** The module of {@code card}: the installed package's rows, else its offered build's (no facts, no texts). */
    static ModulePackage of(Context c, Shelf.Card card) {
        return of(c, card.pkg(), ShowcaseView.installed(card), card.item.offer.build);
    }

    /** The installed {@code pkg}; when it is not installed or unreadable, the rows of {@code build} (null: none). */
    static ModulePackage of(Context c, String pkg, boolean installed, Catalog.Build build) {
        ModuleRows catalog = build == null ? ModuleRows.none() : build.rows;
        if (!installed) return new ModulePackage(pkg, null, catalog, false);
        Context pc;
        try {
            pc = c.createPackageContext(pkg, 0);
        } catch (PackageManager.NameNotFoundException | SecurityException e) {
            return new ModulePackage(pkg, null, catalog, false);
        }
        ModuleRows rows = ModuleRows.none();
        try (InputStream in = pc.getAssets().open(ROWS)) {
            rows = ModuleRows.parse(read(in));
        } catch (IOException e) {
            // no rows: a Lumen app (AirPlay) or a module without a menu row
        } catch (ModuleRows.Bad e) {
            Log.w(Engine.TAG, pkg + " rows: " + e.getMessage());
        }
        return new ModulePackage(pkg, pc, rows, launch(c, pkg) != null);
    }

    /** The first row (the one the passport shows), or null. */
    ModuleRows.Row row() {
        return RowPreview.row(rows, null);
    }

    /** True when the rows are the installed module's own (their titles and labels are its texts). */
    boolean own() {
        return pkgContext != null;
    }

    /** A string resource of the module by name, in its own translation; {@code fallback} when it has none. */
    String text(String res, String fallback) {
        if (pkgContext == null || res == null) return fallback;
        int id = pkgContext.getResources().getIdentifier(res, "string", pkg);
        if (id == 0) return fallback;
        try {
            return pkgContext.getResources().getString(id);
        } catch (RuntimeException e) {
            return fallback;
        }
    }

    /**
     * What the row shows at its end by default: the choice's label ("" before the module is installed: no texts yet,
     * the preview draws the options), the slider's value, "" for a switch or a screen.
     */
    String value(ModuleRows.Row r) {
        if (r.kind == ModuleRows.Kind.CHOICE) {
            String v = r.byDefault();
            return own() ? text(r.options.get(v), v) : "";
        }
        if (r.kind == ModuleRows.Kind.SLIDER) return r.byDefault();
        return "";
    }

    /** The intent that opens the module: its row's own screen, else Android's launch entry; null when neither. */
    Intent open(Context c) {
        ModuleRows.Row r = row();
        if (r != null && r.kind == ModuleRows.Kind.SCREEN) {
            return new Intent().setClassName(pkg, r.activity(pkg)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        }
        return launch(c, pkg);
    }

    /** {@link #open} leads into an app of its own, as its tile on Lumen Home does, and not to the screen of a row of the menu. */
    boolean isApp() {
        ModuleRows.Row r = row();
        return r == null || r.kind != ModuleRows.Kind.SCREEN;
    }

    private static Intent launch(Context c, String pkg) {
        PackageManager pm = c.getPackageManager();
        Intent i = pm.getLeanbackLaunchIntentForPackage(pkg);
        if (i == null) i = pm.getLaunchIntentForPackage(pkg);
        return i;
    }

    private static String read(InputStream in) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        for (int n; (n = in.read(buf)) > 0; ) {
            b.write(buf, 0, n);
            if (b.size() > MAX) throw new IOException("rows larger than " + MAX);
        }
        return new String(b.toByteArray(), StandardCharsets.UTF_8);
    }
}
