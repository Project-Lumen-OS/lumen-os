// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package android.accessibilityservice;

import android.content.Context;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityEvent;

public abstract class AccessibilityService extends Context {
    protected boolean onKeyEvent(KeyEvent e) { return false; }

    public abstract void onAccessibilityEvent(AccessibilityEvent e);

    public abstract void onInterrupt();
}
