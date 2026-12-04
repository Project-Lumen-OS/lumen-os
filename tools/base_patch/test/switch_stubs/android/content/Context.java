// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package android.content;

import android.app.admin.DevicePolicyManager;
import android.content.res.TypedArray;
import android.util.AttributeSet;

/** Host stand-in for test/SwitchRowsTest.java (tools/base_patch/tvsettings_switch): only what the class uses. */
public class Context {
    public CharSequence getText(int id) { return "text" + id; }
    public String getString(int id) { return "string" + id; }
    public TypedArray obtainStyledAttributes(AttributeSet set, int[] attrs) { return new TypedArray(); }
    @SuppressWarnings("unchecked")
    public <T> T getSystemService(Class<T> c) { return c == DevicePolicyManager.class ? (T) new DevicePolicyManager() : null; }
}
