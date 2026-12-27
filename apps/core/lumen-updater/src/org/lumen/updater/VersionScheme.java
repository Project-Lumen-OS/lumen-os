// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.updater;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** How a version name maps to the version code a manifest is compared by. */
public enum VersionScheme {
    /** x.y.z -> x*10000 + y*100 + z ("1.0" -> 10000). */
    LEGACY {
        @Override
        int code(String v) {
            Matcher m = NUMBERS.matcher(v == null ? "" : v.trim());
            return m.matches() ? number(m, 1) * 10000 + number(m, 2) * 100 + number(m, 3) : 0;
        }

        @Override
        String name(int mv) {
            return (mv / 10000) + "." + (mv / 100 % 100) + (mv % 100 != 0 ? "." + (mv % 100) : "");
        }
    },
    /**
     * Rule: x.y.z[-betaN|-rcN] -> x*1000000 + y*10000 + z*100 + n, n = N for betaN, 50+N for rcN, 99 for the
     * final. So 1.0.8-beta1 = 1000801, 1.0.8-rc2 = 1000852, 1.0.8 = 1000899 and a final is always newer than its
     * betas. A trial of one of them, 1.0.8-beta1-trial2, has the code below it, so the version itself is newer
     * (image-plan/contracts/version_codes.tsv). Anything else is 0 (never newer than an update).
     */
    O1 {
        @Override
        int code(String v) {
            Matcher m = NAME.matcher(v == null ? "" : v.trim());
            if (!m.matches()) return 0;
            int n = number(m, 5);
            if (m.group(4) == null) n = 99;
            else if (m.group(4).equals("rc")) n = n < 49 ? 50 + n : 0;
            else if (n > 49) n = 0;
            if (n == 0) return 0;
            return number(m, 1) * 1000000 + number(m, 2) * 10000 + number(m, 3) * 100 + n - (m.group(6) == null ? 0 : 1);
        }

        @Override
        String name(int code) {
            if (code <= 0) return "?";
            int n = code % 100;
            String v = (code / 1000000) + "." + (code / 10000 % 100) + "." + (code / 100 % 100);
            if (n == 99 || n == 0 || n == 50) return v;
            return n > 50 ? v + "-rc" + (n - 50) : v + "-beta" + n;
        }
    };

    /**
     * True for a beta or a release candidate: the version name ends in -betaN or -rcN (1.0.10-beta21,
     * 1.0.11-rc1, x50-1.0.10-beta4). The same on every model whatever the scheme, so betas with LEGACY codes
     * count too. So is a trial, whatever it tries: it waits for the version that comes after it. A final (1.0.10) and
     * an unreadable name are no prerelease.
     */
    static boolean prerelease(String version) {
        return version != null && version.trim().matches(".*[0-9]-(beta|rc|trial)[1-9][0-9]?");
    }

    /** x, x.y or x.y.z; what stands behind a fourth dot is not read. */
    private static final Pattern NUMBERS = Pattern.compile("(\\d{1,4})(?:\\.(\\d{1,4}))?(?:\\.(\\d{1,4}))?(?:\\..*)?");
    /** x.y.z with the mark of a beta or a candidate, and that of a trial: a build for the project's own projectors. */
    private static final Pattern NAME = Pattern.compile("(\\d{1,3})(?:\\.(\\d{1,2}))?(?:\\.(\\d{1,2}))?(?:-(beta|rc)([1-9]\\d?))?(-trial[1-9]\\d?)?");

    private static int number(Matcher m, int group) { return m.group(group) == null ? 0 : Integer.parseInt(m.group(group)); }

    /** The version code of a version name; 0 when it cannot be read. */
    abstract int code(String version);

    /** The version a code stands for, as the refusal text shows it. */
    abstract String name(int code);
}
