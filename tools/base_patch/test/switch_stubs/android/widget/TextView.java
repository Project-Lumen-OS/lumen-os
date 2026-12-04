// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package android.widget;

import android.view.View;

/** Host stand-in for test/SwitchRowsTest.java (tools/base_patch/tvsettings_switch): only what the class uses. */
public class TextView extends View {
    public CharSequence text;
    public TextView(int id) { super(id); }
    public void setText(CharSequence t) { text = t; }
}
