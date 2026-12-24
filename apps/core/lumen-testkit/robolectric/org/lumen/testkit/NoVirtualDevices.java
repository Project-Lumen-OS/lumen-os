// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.testkit;

import android.companion.virtual.VirtualDeviceManager;

import org.robolectric.annotation.Implements;

/**
 * For a Robolectric test that opens a window on Android 14: Robolectric's own stand-in for the virtual devices names a
 * class of a later Android and cannot be loaded there. Android's code itself says that there are none, which is right.
 */
@Implements(VirtualDeviceManager.class)
public class NoVirtualDevices {
}
