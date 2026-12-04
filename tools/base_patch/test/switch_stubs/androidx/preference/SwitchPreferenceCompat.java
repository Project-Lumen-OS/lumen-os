// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package androidx.preference;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;
import android.widget.Checkable;

/** Host stand-in: binds like androidx 1.2 SwitchPreferenceCompat, which draws only the view of R.id.switchWidget. */
public class SwitchPreferenceCompat extends TwoStatePreference {
    public SwitchPreferenceCompat(Context context, AttributeSet attrs, int defStyleAttr, int defStyleRes) { super(context); }
    @Override
    public void onBindViewHolder(PreferenceViewHolder holder) {
        super.onBindViewHolder(holder);
        View v = holder.findViewById(R.id.switchWidget);
        if (v instanceof Checkable) ((Checkable) v).setChecked(isChecked());
    }
}
