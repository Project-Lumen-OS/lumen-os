// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

/** One line of the check: the rule, what it found, and whether the install may go on. */
public final class Check {
    public static final int OK = 0, WARN = 1, FAIL = 2, INFO = 3;

    public final String id, text;
    public final int level;

    Check(String id, int level, String text) { this.id = id; this.level = level; this.text = text; }

    @Override public String toString() {
        return (level == OK ? "ok" : level == WARN ? "warn" : level == FAIL ? "FAIL" : "info") + " " + id + ": " + text;
    }
}
