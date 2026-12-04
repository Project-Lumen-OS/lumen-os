// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.plugtipcheck;

import android.app.Activity;
import android.os.Bundle;
import android.util.Log;
import android.view.KeyEvent;
import android.widget.TextView;

/** The screen below the tip (never shipped): logs every key it gets, "BELOW key <code> <action>". */
public final class Below extends Activity {
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        TextView t = new TextView(this);
        t.setText("Below");
        setContentView(t);
    }

    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        Log.i(Ctl.TAG, "BELOW key " + e.getKeyCode() + " " + e.getAction());
        return super.dispatchKeyEvent(e);
    }

    @Override protected void onResume() {
        super.onResume();
        Log.i(Ctl.TAG, "BELOW resumed");
    }

    @Override protected void onPause() {
        super.onPause();
        Log.i(Ctl.TAG, "BELOW paused");
    }
}
