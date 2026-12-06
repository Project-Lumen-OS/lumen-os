// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package android.content;

/** Host stub for test/power SleepRuleTest: what power/SleepRule and the shared receiver stubs use. */
public class Context {
    public static final int RECEIVER_EXPORTED = 2;
    public Intent sticky;
    private final ContentResolver mResolver = new ContentResolver();

    public ContentResolver getContentResolver() { return mResolver; }

    public Intent registerReceiver(BroadcastReceiver r, IntentFilter f, int flags) { return sticky; }
}
