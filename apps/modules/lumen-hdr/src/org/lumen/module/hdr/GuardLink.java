// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.module.hdr;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The module's side of the guard (assets/lumen_hdr/lumen_hdr_guard.sh): two small files in its private files dir.
 * want = "<200|340|off> <token>" (written atomically: temp file + rename), state = what the guard last reported.
 */
final class GuardLink {
    static final String WANT = "want", STATE = "state", OFF = "off";
    static final String[] LEVELS = {"200", "340"};

    final File dir;
    private long seq;

    GuardLink(File dir) { this.dir = dir; }

    /** Asks the guard for a level (200, 340) or off; returns the request token. */
    String request(String level) throws IOException {
        if (!OFF.equals(level) && !known(level)) throw new IllegalArgumentException(level);
        String token = System.currentTimeMillis() + "." + (++seq);
        File state = new File(dir, STATE);
        if (!state.exists()) Files.write(state.toPath(), new byte[0]);   // the guard writes only into this file
        File tmp = new File(dir, WANT + ".tmp");
        Files.write(tmp.toPath(), (level + " " + token + "\n").getBytes(StandardCharsets.US_ASCII));
        Files.move(tmp.toPath(), new File(dir, WANT).toPath(), StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE);
        return token;
    }

    /** The level last asked for (off when none). */
    String wanted() {
        try {
            String[] w = new String(Files.readAllBytes(new File(dir, WANT).toPath()), StandardCharsets.US_ASCII)
                    .trim().split("\\s+");
            return known(w[0]) ? w[0] : OFF;
        } catch (IOException e) {
            return OFF;
        }
    }

    static boolean known(String level) {
        for (String l : LEVELS) if (l.equals(level)) return true;
        return false;
    }

    /** The guard's last report, or an empty state. */
    State read() {
        File f = new File(dir, STATE);
        try {
            return parse(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8), f.lastModified());
        } catch (IOException e) {
            return parse("", 0);
        }
    }

    static State parse(String text, long mtime) {
        State s = new State(mtime);
        for (String line : text.split("\n")) {
            int eq = line.indexOf('=');
            if (eq > 0) s.v.put(line.substring(0, eq).trim(), line.substring(eq + 1).trim());
        }
        return s;
    }

    static final class State {
        final Map<String, String> v = new LinkedHashMap<>();
        final long mtime;

        State(long mtime) { this.mtime = mtime; }

        String get(String k) {
            String s = v.get(k);
            return s == null ? "" : s;
        }

        /** A complete report of a guard (the last line arrived). */
        boolean complete() { return "1".equals(get("guard")) && "1".equals(get("end")); }

        /** Written by a guard of this boot (a restart ends every guard; its file stays behind). */
        boolean thisBoot(long bootWallMs) { return complete() && mtime >= bootWallMs; }

        boolean answered(String token) { return complete() && token.equals(get("token")); }

        boolean loaded() { return "1".equals(get("loaded")); }

        boolean on() { return loaded() && "1".equals(get("enable")); }

        /** The screen peak in force, in nits (200, 340), or 0. */
        int panelNits() {
            try {
                return Integer.parseInt(get("panel")) / 10;
            } catch (NumberFormatException e) {
                return 0;
            }
        }

        /** HDR10 video on screen right now (the module's live read: 1 = HDR10). */
        boolean hdr10() { return "1".equals(get("hdr")); }

        /** The Lumen curve is in the picture path right now. */
        boolean curveActive() { return "1".equals(get("pq")); }

        String err() { return get("err"); }
    }
}
