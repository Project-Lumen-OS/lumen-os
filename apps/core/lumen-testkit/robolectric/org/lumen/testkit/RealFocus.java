// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.testkit;

import android.app.Activity;
import android.view.View;

import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.RealObject;
import org.robolectric.shadows.ShadowActivity;

/** For an app that asks {@link Activity#getCurrentFocus}: Robolectric's own activity answers with what a test has told it, this one with the view that has the focus. */
@Implements(Activity.class)
public class RealFocus extends ShadowActivity {
    @RealObject private Activity real;

    @Implementation @Override protected View getCurrentFocus() { return real.getWindow() == null ? null : real.getWindow().getCurrentFocus(); }
}
