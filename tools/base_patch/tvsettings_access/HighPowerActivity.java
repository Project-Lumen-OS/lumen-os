// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package com.android.tv.settings.device.apps.specialaccess;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;

import androidx.fragment.app.Fragment;

import com.android.tv.settings.TvSettingsActivity;
import com.android.tv.settings.overlay.FlavorUtils;

/**
 * Lumen OS: the Energy optimization page (Apps > Special app access) opened by an app's battery optimisation intent
 * (EmptyStubActivity passes it on, this activity is not exported). ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS with
 * package:NAME of an installed app that asks for it (REQUEST_IGNORE_BATTERY_OPTIMIZATIONS in its manifest, as Android
 * requires) shows that one app's switch ({@link HighPowerApp}); everything else shows the whole list ({@link HighPower}).
 */
public class HighPowerActivity extends TvSettingsActivity {
    static final String EXTRA_PACKAGE = "lumen_package";

    /** The intent that opens this page for an app's battery optimisation request {@code in} (its action and data). */
    public static Intent forRequest(Context c, Intent in) {
        Intent out = new Intent(c, HighPowerActivity.class);
        String pkg = requested(c, in);
        if (pkg != null) out.putExtra(EXTRA_PACKAGE, pkg);
        return out;
    }

    /** The package a REQUEST_IGNORE_BATTERY_OPTIMIZATIONS intent names, when it is installed and asks for it; else null. */
    static String requested(Context c, Intent in) {
        if (in == null || !Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS.equals(in.getAction())) return null;
        Uri d = in.getData();
        String pkg = d != null && "package".equals(d.getScheme()) ? d.getSchemeSpecificPart() : null;
        if (pkg == null || pkg.isEmpty()) return null;
        try {
            if (c.getPackageManager().checkPermission(android.Manifest.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, pkg)
                    != PackageManager.PERMISSION_GRANTED) {
                return null;
            }
            c.getPackageManager().getApplicationInfo(pkg, 0);
            return pkg;
        } catch (PackageManager.NameNotFoundException | RuntimeException e) {
            return null;
        }
    }

    @Override
    protected Fragment createSettingsFragment() {
        String pkg = getIntent() == null ? null : getIntent().getStringExtra(EXTRA_PACKAGE);
        Bundle args = null;
        String page = HighPower.class.getName();
        if (pkg != null) {
            args = new Bundle();
            args.putString(HighPowerApp.ARG_PACKAGE, pkg);
            page = HighPowerApp.class.getName();
        }
        return FlavorUtils.getFeatureFactory(this).getSettingsFragmentProvider().newSettingsFragment(page, args);
    }
}
