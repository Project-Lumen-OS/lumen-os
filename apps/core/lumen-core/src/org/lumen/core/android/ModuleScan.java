// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core.android;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.util.Log;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

import org.lumen.core.ModuleMenuPlan;
import org.lumen.moduleapi.CoreProtocol;
import org.lumen.moduleapi.ModuleRows;
import org.lumen.moduleapi.ModuleTrust;
import org.lumen.moduleapi.Signers;

/**
 * The Store modules installed now: every package ModuleTrust takes (the Lumen module key, CoreGuard's list, or a module
 * the image carries, signed by its platform key) with a rows asset
 * (CoreProtocol.ROWS_ASSET) that parses. A package of another signer is never opened, a module whose rows file is bad
 * shows nothing (ModuleRows is fail-closed). Android lists a switched off package too: it is marked so (Entry.on). No UI: ModuleMenu turns the result into menu rows.
 */
final class ModuleScan {
    private static final String TAG = "LumenCore";
    /** A rows asset larger than this is not read. */
    static final int MAX_ROWS_BYTES = 16 * 1024;

    private ModuleScan() {}

    static List<ModuleMenuPlan.Entry> scan(Context c, Set<String> moduleCerts) {
        List<ModuleMenuPlan.Entry> out = new ArrayList<>();
        Set<String> imageCerts = Signers.set(CoreGuard.digests(c, c.getPackageName()));   // this image's platform key
        if (moduleCerts.isEmpty() && imageCerts.isEmpty()) return out;
        PackageManager pm = c.getPackageManager();
        List<PackageInfo> all = pm.getInstalledPackages(PackageManager.GET_SIGNING_CERTIFICATES);
        for (PackageInfo pi : all) {
            if (pi.packageName.equals(c.getPackageName())) continue;
            if (ModuleTrust.module(pi.packageName, CoreGuard.digests(pi.signingInfo), moduleCerts, imageCerts)) out.add(module(c, pi));
        }
        out.sort(Comparator.comparing(e -> e.pkg));
        return out;
    }

    /**
     * One module package (already known to be module-signed) and its rows: none when it declares none or a bad file
     * (it is still an installed module: its settings stay, it is not "removed").
     */
    private static ModuleMenuPlan.Entry module(Context c, PackageInfo pi) {
        String text, places = null;
        try {
            Context mc = c.createPackageContext(pi.packageName, 0);
            try (InputStream in = mc.getAssets().open(CoreProtocol.ROWS_ASSET)) {
                text = read(in);
            }
            places = places(mc);
        } catch (IOException | PackageManager.NameNotFoundException | RuntimeException e) {
            text = "";                                                // a module without menu rows
        }
        ModuleRows rows;
        try {
            if (text == null) throw new ModuleRows.Bad(0, "larger than " + MAX_ROWS_BYTES + " bytes");
            rows = ModuleRows.parse(text, places);
            if (rows.placesError() != null) Log.w(TAG, pi.packageName + ": places not taken, rows at their section's end, " + rows.placesError());
        } catch (ModuleRows.Bad e) {
            Log.w(TAG, pi.packageName + ": rows not shown, " + e.getMessage());
            rows = ModuleRows.none();
        }
        return new ModuleMenuPlan.Entry(pi.packageName, pi.getLongVersionCode(), rows, pi.applicationInfo == null || pi.applicationInfo.enabled);
    }

    /** The module's places asset (CoreProtocol.PLACES_ASSET), null when it has none or it is too large. */
    private static String places(Context mc) {
        try (InputStream in = mc.getAssets().open(CoreProtocol.PLACES_ASSET)) {
            return read(in);
        } catch (IOException | RuntimeException e) {
            return null;                                              // no places: the rows stand at their section's end
        }
    }

    private static String read(InputStream in) throws IOException {
        byte[] b = in.readNBytes(MAX_ROWS_BYTES + 1);
        return b.length > MAX_ROWS_BYTES ? null : new String(b, StandardCharsets.UTF_8);
    }
}
