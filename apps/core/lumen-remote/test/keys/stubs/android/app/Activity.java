// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package android.app;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.View;

import java.io.FileDescriptor;
import java.io.PrintWriter;

/** Host stub: compiles KeyBindActivity; the screen logic is tested through KeyScreen. */
public abstract class Activity extends Context {
    protected void onCreate(Bundle b) {}

    protected void onNewIntent(Intent i) {}

    protected void onResume() {}

    protected void onPause() {}

    public Intent getIntent() { return null; }

    public void setContentView(View v) {}

    public void finish() {}

    public void runOnUiThread(Runnable r) { r.run(); }

    public boolean dispatchKeyEvent(KeyEvent e) { return false; }

    public void dump(String prefix, FileDescriptor fd, PrintWriter w, String[] args) {}
}
