/*
 * Copyright (C) 2020 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.tv.settings.oemlink;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Bundle;
import android.view.accessibility.AccessibilityManager;

import androidx.fragment.app.Fragment;

import com.android.tv.settings.TvSettingsActivity;
import com.android.tv.settings.accessibility.AccessibilityFragment;
import com.android.tv.settings.accessibility.AccessibilityServiceFragment;

import java.util.List;

/** An OEM hook for starting accessibility settings directly. */
public class AccessibilitySettingsActivity extends TvSettingsActivity {
    /** Settings.ACTION_ACCESSIBILITY_DETAILS_SETTINGS (Android 12): one service's page, Intent.EXTRA_COMPONENT_NAME. */
    static final String ACTION_DETAILS = "android.settings.ACCESSIBILITY_DETAILS_SETTINGS";

    @Override
    protected Fragment createSettingsFragment() {
        // Lumen OS: an app opening its own service's page (ACTION_ACCESSIBILITY_DETAILS_SETTINGS) gets that page, the
        // switch and the service's settings, as AccessibilityServiceActivity builds it; anything else (and a service
        // that is not installed) the Accessibility page. TvSettings had no page for that action, so apps fell back to
        // the Settings root (user report 2026-12-01). The old TvSettings name system.AccessibilityActivity, which apps
        // written for Android TV 9 and 10 open by component (TorrServe), is an alias of this activity (manifest.json).
        AccessibilityServiceInfo service = requested(getIntent());
        if (service != null && service.getResolveInfo() != null && service.getResolveInfo().serviceInfo != null) {
            ServiceInfo si = service.getResolveInfo().serviceInfo;
            Bundle args = new Bundle();
            AccessibilityServiceFragment.prepareArgs(args, si.packageName, si.name, service.getSettingsActivityName(),
                    service.getResolveInfo().loadLabel(getPackageManager()).toString());
            return com.android.tv.settings.overlay.FlavorUtils.getFeatureFactory(this).getSettingsFragmentProvider()
                    .newSettingsFragment(AccessibilityServiceFragment.class.getName(), args);
        }
        return com.android.tv.settings.overlay.FlavorUtils.getFeatureFactory(
                this).getSettingsFragmentProvider()
                .newSettingsFragment(AccessibilityFragment.class.getName(), null);
    }

    /** The installed accessibility service an ACTION_ACCESSIBILITY_DETAILS_SETTINGS intent names, else null. */
    private AccessibilityServiceInfo requested(Intent in) {
        if (in == null || !ACTION_DETAILS.equals(in.getAction())) return null;
        // Android's contract is the flattened name as a string (Settings reads getStringExtra); a ComponentName
        // parcelable is taken too
        ComponentName cn;
        try {
            String flat = in.getStringExtra(Intent.EXTRA_COMPONENT_NAME);
            cn = flat != null ? ComponentName.unflattenFromString(flat)
                    : in.getParcelableExtra(Intent.EXTRA_COMPONENT_NAME, ComponentName.class);
        } catch (RuntimeException e) {
            return null;
        }
        if (cn == null) return null;
        AccessibilityManager am = getSystemService(AccessibilityManager.class);
        List<AccessibilityServiceInfo> installed = am == null ? null : am.getInstalledAccessibilityServiceList();
        if (installed == null) return null;
        for (AccessibilityServiceInfo info : installed) {
            if (info.getResolveInfo() != null && info.getResolveInfo().serviceInfo != null
                    && cn.equals(new ComponentName(info.getResolveInfo().serviceInfo.packageName,
                            info.getResolveInfo().serviceInfo.name))) {
                return info;
            }
        }
        return null;
    }
}
