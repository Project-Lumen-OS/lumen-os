// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.eyeguard;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.util.Log;
import android.widget.Toast;

/**
 * Tells the user (main thread). A blank notice (BLANKED, BLANKED_MASK) goes on the cover itself, once: the card of
 * {@link CoverActivity} ({@link CoverCard}), and no dialog over it (t13 live: dialog and cover line showed the same
 * text twice). Eye protection switched off by the user is no notice at all: stock keeps the picture on. FAILED (the cover
 * could not be put up) is a dialog, {@link NoticeActivity}: in the image the app is a persistent system app, which
 * Android lets start an activity from the background. Anywhere else (a test install in /data) background activity
 * starts are blocked, so the text goes into a long toast. The text says what happened and never that the person is
 * protected. BLANKED names why detection is not armed ({@link BlankCause}, {@link #causeRes}); one restart of the
 * detection program (DETECTOR_RESTARTED) has its own calm card: the picture comes back by itself, no restart asked.
 */
final class Notice {
    private static final String TAG = "LumenEye";
    static final String EXTRA_NOTICE = "notice";
    static final String EXTRA_REASON = "reason";
    static final String EXTRA_CAUSE = "cause";

    private Notice() {}

    static void show(Context app, GuardNotice n, NuiState why, BlankCause cause) {
        NuiKind k = why == null ? NuiKind.UNKNOWN : why.kind;
        BlankCause c = cause == null ? BlankCause.NONE : cause;
        Log.w(TAG, "notice " + n + " (" + why + ", cause " + c + ")");
        ApplicationInfo ai = app.getApplicationInfo();
        boolean persistentSystem = (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0
                && (ai.flags & ApplicationInfo.FLAG_PERSISTENT) != 0;
        if (n != GuardNotice.FAILED) {
            CoverActivity.say(text(app, n, k, c));
            if (persistentSystem) return;
        } else if (persistentSystem) {
            try {
                app.startActivity(new Intent(app, NoticeActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP)
                        .putExtra(EXTRA_NOTICE, n.name())
                        .putExtra(EXTRA_REASON, k.name())
                        .putExtra(EXTRA_CAUSE, c.name()));
                return;
            } catch (Throwable t) {
                Log.w(TAG, "notice activity: " + t);
            }
        }
        Toast.makeText(app, app.getString(R.string.eye_title) + ": " + text(app, n, k, c), Toast.LENGTH_LONG).show();
    }

    /** Main thread: the blank is over, close a blank or FAILED dialog that is still on screen (a toast just runs out). */
    static void dismissBlanked() {
        for (GuardNotice n : GuardNotice.values()) {
            if (NoticeActivity.dismissIf(n)) Log.i(TAG, "notice " + n + " dismissed");
        }
        CoverActivity.say(null);
    }

    static String text(Context c, GuardNotice n, NuiKind k, BlankCause cause) {
        switch (n) {
            case BLANKED: return cause == BlankCause.DETECTOR_RESTARTED ? c.getString(R.string.eye_blanked_restart)
                    : c.getString(R.string.eye_blanked, c.getString(causeRes(cause)));
            case BLANKED_MASK: return c.getString(R.string.eye_blanked_mask, c.getString(reasonRes(k)));
            default: return c.getString(R.string.eye_failed);
        }
    }

    /** The plain words for why detection is not armed (the BLANKED card). */
    static int causeRes(BlankCause cause) {
        switch (cause == null ? BlankCause.NONE : cause) {
            case NO_ANSWER: return R.string.eye_reason_no_answer;
            case LATE: return R.string.eye_reason_late;
            case RESTARTED: return R.string.eye_reason_restarted;
            case DETECTOR_MISSING: return R.string.eye_reason_detector_missing;
            case DETECTOR_UNSTEADY: return R.string.eye_reason_detector_unsteady;
            default: return R.string.eye_reason_detector;
        }
    }

    static int reasonRes(NuiKind k) {
        switch (k) {
            case MISSING: return R.string.eye_reason_missing;
            case BAD: return R.string.eye_reason_bad;
            case SETUP: return R.string.eye_reason_setup;
            case DOWN: return R.string.eye_reason_down;
            default: return R.string.eye_reason_not_running;
        }
    }
}
