// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package android.widget;

import android.view.View;

/** Host stand-in for test/SwitchRowsTest.java (tools/base_patch/tvsettings_switch): only what the class uses. */
public class Switch extends View implements Checkable {
    boolean on;
    public Switch(int id) { super(id); }
    public void setChecked(boolean checked) { on = checked; }
    public boolean isChecked() { return on; }
    public void toggle() { on = !on; }
}
