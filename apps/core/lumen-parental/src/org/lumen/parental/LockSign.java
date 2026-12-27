// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.parental;

/**
 * What every app of Lumen may know of the child lock at once, without waiting for Lumen Home: a short text in Android's settings
 * ({@link #SETTING}), which Home alone writes and Android keeps from every app that is not of the system. It has no password in it, no use of the
 * day, and of the parent's picks only the inputs, for an app reads the settings of Android.
 *
 * <p>It can only say yes. Whatever is not certain in it, a text of another form, a new start of Android that Home has not seen yet, a pick that is
 * an app, is a question to Home ({@link ParentalClient#door}). Plain Java; the rule is that of {@link ParentalRules}, asked over the text.
 */
public final class LockSign {
    /** Its name in Settings.Global. */
    public static final String SETTING = "lumen_child_lock";
    /** The lock is being changed: ask Home. */
    public static final String ASK = "ask\n";
    private static final String BOOT = "boot=", UNLOCKED = "unlocked=1", LIMIT = "limit=1";

    private LockSign() {}

    /**
     * {@code boot}: this start of Android; {@code unlocked}: the password of the power on was typed since; {@code limit}: the time of the session or
     * of the day is used up.
     */
    public static String of(ParentalState s, String boot, boolean unlocked, boolean limit) {
        if (!s.lockOn) return "lock=0\n";
        StringBuilder b = new StringBuilder("lock=1\n");
        for (String l : s.encode().split("\n")) {
            if (l.startsWith("range=") || l.startsWith("child=") || l.startsWith("boot_pin=") || l.startsWith("boot_child=")) b.append(l).append('\n');
        }
        StringBuilder inputs = new StringBuilder();
        for (String a : s.allowed) if (a.startsWith(ParentalRules.INPUT_PREFIX)) inputs.append(inputs.length() == 0 ? "" : ",").append(a);
        b.append("allowed=").append(inputs).append('\n').append(BOOT).append(boot).append('\n');
        if (unlocked) b.append(UNLOCKED).append('\n');
        if (limit) b.append(LIMIT).append('\n');
        return b.toString();
    }

    /** {@code key} may be opened now, at the start of Android {@code boot}. False: ask Home. */
    public static boolean open(String sign, String boot, String key) {
        if (has(sign, "lock=0")) return true;
        if (!has(sign, "lock=1")) return false;
        ParentalState s = ParentalSettings.read(sign);
        boolean fresh = !has(sign, BOOT + boot);
        if (fresh) ParentalRules.boot(s);
        return !ParentalRules.asks(s, key, s.bootPin && (fresh || !has(sign, UNLOCKED)), limited(sign));
    }

    /** The time is used up: what was let in before has to ask again. */
    public static boolean limited(String sign) { return has(sign, LIMIT) || has(sign, "ask"); }

    private static boolean has(String sign, String line) { return sign != null && ("\n" + sign).contains("\n" + line + "\n"); }
}
