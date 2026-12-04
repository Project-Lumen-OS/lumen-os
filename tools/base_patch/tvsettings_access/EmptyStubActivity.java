/*
 * Copyright (C) 2016 The Android Open Source Project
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
 * limitations under the License
 */

package com.android.tv.settings;

import android.annotation.Nullable;
import android.content.Intent;
import android.os.Bundle;
import android.provider.Settings;
import android.util.Log;

import androidx.fragment.app.FragmentActivity;

import com.android.tv.settings.device.apps.specialaccess.HighPowerActivity;

public class EmptyStubActivity extends FragmentActivity {
    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // Lumen OS: the battery optimisation intents of Android 14 (an app asking to run in the background without
        // limits, or the list of those apps) open the Energy optimization page that TvSettings already has
        // (Apps > Special app access), instead of nothing: this stub took them and closed at once, and apps fell back
        // to the Settings root (user report 2026-12-01, "opens the Network page"). The other stub actions stay a no-op.
        Intent in = getIntent();
        String action = in == null ? null : in.getAction();
        if (Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS.equals(action)
                || Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS.equals(action)) {
            try {
                startActivity(HighPowerActivity.forRequest(this, in));
            } catch (RuntimeException e) {
                Log.w("EmptyStubActivity", "energy optimization page: " + e);
            }
        }
        finish();
    }
}
