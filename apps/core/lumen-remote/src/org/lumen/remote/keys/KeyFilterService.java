// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.remote.keys;

import android.accessibilityservice.AccessibilityService;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityEvent;

/**
 * Sees keys before the app in front, only while KeyFilter turns it on: a module hook first (KeyHook, a developer card
 * on screen), then a keyboard key with an app opens it (KeyBind.onFilterKey); every other key passes unchanged.
 */
public final class KeyFilterService extends AccessibilityService {
    @Override
    protected boolean onKeyEvent(KeyEvent event) {
        return KeyHook.take(event) || KeyBind.onFilterKey(this, event);
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {}

    @Override
    public void onInterrupt() {}
}
