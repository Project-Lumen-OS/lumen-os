// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.ui;

import android.content.Context;

/**
 * Title + switch; the menu draws it (MenuRowFrame). CENTER asks the listener for the opposite state; the row then shows "pending"
 * (dimmed switch) until the owner calls {@link #setChecked(Boolean)} with the value read back from
 * the HAL (or the old value on failure). A null state = unknown (switch hidden, "—" shown).
 * LEFT/RIGHT do nothing (stock: switches toggle on OK only).
 */
public class ToggleRow extends Row {
    public interface OnToggle { void onToggle(ToggleRow row, boolean wanted); }

    private Boolean checked;
    private boolean pending;
    private OnToggle listener;

    public ToggleRow(Context c, CharSequence title, OnToggle l) {
        super(c, title);
        listener = l;
    }

    /** Main thread. Clears the pending state. */
    public ToggleRow setChecked(Boolean v) {
        checked = v;
        pending = false;
        invalidate();
        return this;
    }

    public Boolean isChecked() { return checked; }

    public boolean isPending() { return pending; }

    public ToggleRow setPending(boolean p) { pending = p; invalidate(); return this; }

    @Override
    protected boolean onActivate() {
        if (checked == null || pending || listener == null) return checked != null;
        pending = true;
        invalidate();
        listener.onToggle(this, !checked);
        return true;
    }
}
