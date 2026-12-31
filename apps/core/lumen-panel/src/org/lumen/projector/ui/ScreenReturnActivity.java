// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.ui;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.util.ArrayList;
import java.util.List;

/**
 * The place under a screen of another app the menu opens (an Android settings page: System language, Date and time,
 * Wi-Fi, Android settings): BACK there comes back to the menu page and row it was opened from, as on stock,
 * where the newsettings activity sits under the Android page. This activity shows nothing: it starts the screen in its
 * own task and, when it is on top again (the screen finished), it leaves and the menu's way back runs. HOME or another
 * app over the screen leave it waiting unseen in the background; the next open clears that task. The device app
 * declares it (translucent, own task affinity, excluded from recents, every configuration change its own: a new
 * system language must not restart it and lose the way back). Main thread.
 */
public final class ScreenReturnActivity extends Activity {
    private static final String TAG = "LumenMenuReturn";
    /** After the screen is gone: the menu comes back once the window under it is in front again. */
    static final long BACK_DELAY_MS = 150;

    /** The screen and the way back of the start on its way, taken by onCreate. */
    private static List<Intent> nextWays;
    private static Runnable nextBack;
    /** The way back that waits under a screen now, null when none does. There is one task, so there is one: from the open until it ran, or until this activity went without it. */
    private static Runnable waiting;

    private List<Intent> ways;
    private Runnable back;
    private boolean started;

    /**
     * Opens the first of {@code ways} some app has, in a task of its own; {@code back} runs when that screen finished
     * (BACK), null = nothing. False when no way is there or nothing could start (the caller tells the user).
     */
    public static boolean open(Context c, List<Intent> ways, Runnable back) {
        List<Intent> there = new ArrayList<>();
        if (ways != null) for (Intent w : ways) if (w != null && w.resolveActivity(c.getPackageManager()) != null) there.add(w);
        if (there.isEmpty()) return false;
        nextWays = there;
        nextBack = back;
        try {
            c.startActivity(new Intent(c, ScreenReturnActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_CLEAR_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION));
            waiting = back;
            return true;
        } catch (RuntimeException e) {
            nextWays = null;
            nextBack = null;
            Log.w(TAG, "cannot start: " + e);
            return false;
        }
    }

    /** {@code back} waits under a screen that is open, whoever opened it and whatever else was on the screen since: what it leads to is still needed. */
    public static boolean leadsTo(Runnable back) { return back != null && waiting == back; }

    /** {@code back} has run, or nobody can come to it any more. */
    private static void over(Runnable back) { if (waiting == back) waiting = null; }

    /** The Android settings home (the menu's Android settings row on every model), BACK there runs {@code back}. */
    public static boolean androidSettings(Context c, Runnable back) {
        return open(c, java.util.Collections.singletonList(new Intent(android.provider.Settings.ACTION_SETTINGS)), back);
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        ways = nextWays;
        back = nextBack;
        nextWays = null;
        nextBack = null;
        if (ways == null) finish();                // restored with nothing to open: no screen, no way back
    }

    @Override protected void onResume() {
        super.onResume();
        if (ways == null) return;
        if (!started) {
            started = true;
            if (startScreen()) return;
            over(back);
            back = null;
            finish();
            return;
        }
        final Runnable r = back;                   // on top again: the screen above is gone
        back = null;
        ways = null;
        finish();
        overridePendingTransition(0, 0);
        if (r != null) new Handler(Looper.getMainLooper()).postDelayed(() -> {
            over(r);
            r.run();
        }, BACK_DELAY_MS);
    }

    /** The next open cleared this task while the user was elsewhere (HOME): nobody comes back here. */
    @Override protected void onDestroy() {
        over(back);
        super.onDestroy();
    }

    /** The screen in this task (its own task flag dropped), the next way when one does not start. */
    private boolean startScreen() {
        for (Intent w : ways) {
            try {
                Intent i = new Intent(w);
                i.setFlags(w.getFlags() & ~Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(i);
                return true;
            } catch (RuntimeException e) {
                Log.w(TAG, w + ": " + e);
            }
        }
        return false;
    }
}
