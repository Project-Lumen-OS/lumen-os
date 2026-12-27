// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.moduleapi;

import android.R;
import android.app.Activity;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

/** The plain screen of a module that a row of its opens, in the look of the device: a column of lines, from the top. */
public abstract class ModuleScreen extends Activity {
    private LinearLayout column;
    private int pad;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        TypedValue padding = new TypedValue();
        getTheme().resolveAttribute(R.attr.dialogPreferredPadding, padding, true);
        pad = TypedValue.complexToDimensionPixelSize(padding.data, getResources().getDisplayMetrics());
        column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setGravity(Gravity.TOP);
        column.setPadding(pad, pad, pad, pad);
        setContentView(column, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    /** {@code view} below what is there. */
    protected final <V extends View> V add(V view) {
        column.addView(view);
        return view;
    }

    protected final TextView title(CharSequence text) { return line(text, R.style.TextAppearance_DeviceDefault_Large, 0, 0); }

    /** What the screen says of now, with some room around it. */
    protected final TextView status(CharSequence text) { return line(text, R.style.TextAppearance_DeviceDefault_Medium, pad / 2, pad / 2); }

    /** A paragraph. */
    protected final TextView text(CharSequence text) { return line(text, R.style.TextAppearance_DeviceDefault_Small, pad / 2, 0); }

    private TextView line(CharSequence text, int look, int above, int below) {
        TextView v = add(new TextView(this));
        v.setText(text);
        v.setTextAppearance(look);
        v.setPadding(0, above, 0, below);
        return v;
    }
}
