// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package androidx.preference;

import android.view.View;

import androidx.recyclerview.widget.RecyclerView;

/** Host stand-in for test/SwitchRowsTest.java (tools/base_patch/tvsettings_switch): only what the class uses. */
public class PreferenceViewHolder extends RecyclerView.ViewHolder {
    public PreferenceViewHolder(View itemView) { super(itemView); }
    public View findViewById(int id) { return itemView.findViewById(id); }
}
