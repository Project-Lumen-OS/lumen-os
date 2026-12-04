// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package com.android.tv.settings.device.apps.specialaccess;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Bundle;

import androidx.preference.PreferenceScreen;

import com.android.settingslib.fuelgauge.PowerAllowlistBackend;
import com.android.tv.settings.R;
import com.android.tv.settings.SettingsPreferenceFragment;
import com.android.tv.settings.widget.SwitchWithSoundPreference;

/**
 * Lumen OS: the Energy optimization switch of one app, the page an app's ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS
 * opens ({@link HighPowerActivity}). The same switch, texts and allowlist calls as that app's row in
 * {@link HighPower}: on = Android optimises the app's energy use, off = the app may run in the background without
 * limits (the device idle allowlist); an app the system itself allowlists shows its row grey.
 */
public class HighPowerApp extends SettingsPreferenceFragment {
    static final String ARG_PACKAGE = "lumen_package";

    private PowerAllowlistBackend mBackend;
    private SwitchWithSoundPreference mRow;
    private String mPackage;
    private int mUid = -1;

    @Override
    public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
        final Context themed = getPreferenceManager().getContext();
        final PreferenceScreen screen = getPreferenceManager().createPreferenceScreen(themed);
        screen.setTitle(R.string.high_power_apps);
        mBackend = PowerAllowlistBackend.getInstance(getContext());
        mPackage = getArguments() == null ? null : getArguments().getString(ARG_PACKAGE);
        mRow = new SwitchWithSoundPreference(themed);
        mRow.setKey(mPackage);
        mRow.setTitle(mPackage);
        final PackageManager pm = getContext().getPackageManager();
        try {
            ApplicationInfo ai = pm.getApplicationInfo(mPackage, 0);
            mUid = ai.uid;
            mRow.setTitle(ai.loadLabel(pm));
            mRow.setIcon(ai.loadIcon(pm));
        } catch (PackageManager.NameNotFoundException | RuntimeException e) {
            mRow.setEnabled(false);
        }
        mRow.setOnPreferenceChangeListener((pref, value) -> {
            if ((Boolean) value) {
                mBackend.removeApp(mPackage);
            } else {
                mBackend.addApp(mPackage);
            }
            update();
            return true;
        });
        screen.addPreference(mRow);
        setPreferenceScreen(screen);
        update();
    }

    @Override
    public void onResume() {
        super.onResume();
        mBackend.refreshList();
        update();
    }

    private void update() {
        if (mPackage == null || mUid < 0) {
            mRow.setSummary(R.string.high_power_system);
            return;
        }
        if (mBackend.isSysAllowlisted(mPackage)) {
            mRow.setChecked(false);
            mRow.setEnabled(false);
            mRow.setSummary(R.string.high_power_system);
            return;
        }
        final boolean allowlisted = mBackend.isAllowlisted(mPackage, mUid);
        mRow.setEnabled(true);
        mRow.setChecked(!allowlisted);
        mRow.setSummary(allowlisted ? R.string.high_power_on : R.string.high_power_off);
    }
}
