// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import org.lumen.areas.Bin;
import org.lumen.icons.IconStatus;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The check report on screen in plain words (2026-11-13: no engine words in front of people). The engine writes
 * one line per check into report.txt, "level TAB id TAB text" (Check.OK / WARN / FAIL / INFO), with the full technical
 * text for support. The screen shows only the mark of the level and the string resource this class names for the
 * check id; the engine text stays in report.txt, log.txt and the copy the app saves for help (InstallActivity).
 * Plain Java (no android.*), host-tested by CheckTextTest.
 */
final class CheckText {
    /** The resource of an OK / WARN / INFO line whose check this table does not know. */
    static final String OTHER = "det_other", OTHER_WARN = "det_other_warn";
    /** A failed check whose id has no plain reason of its own (chk_ strings, InstallActivity.reason). */
    static final String FAIL_OTHER = "chk_other";

    private static final String[][] TABLE = {
            {"0", "model", "det_model"},
            {"0", "revision", "det_revision"},
            {"3", "revision", "det_revision_info"},
            {"0", "product", "det_firmware"},
            {"1", "product", "det_firmware_warn"},
            {"0", "config", "det_firmware"},
            {"1", "config", "det_firmware_warn"},
            {"0", "dsu", "det_dsu"},
            {"1", "dsu", "det_dsu_warn"},
            {"0", "image", "det_image"},
            {"0", "orange", "det_orange"},
            {"0", "ab", "det_ab"},
            {"0", "misc", "det_misc"},
            {"0", "ota", "det_ota"},
            {"1", "ota", "det_ota_warn"},
            {"0", "leftover", "det_leftover"},
            {"3", "leftover", "det_leftover_info"},
            {"0", "source", "det_source"},
            {"1", "source", "det_source"},
            {"0", "super", "det_super"},
            {"0", "slots", "det_slots"},
            {"0", "slotset", "det_slotset"},
            {"0", "vbmeta", "det_vbmeta"},
            {"0", "blobs", "det_blobs"},
            {"0", "hal", "det_hal"},
            {"0", "gsi", "det_gsi"},
            {"1", "gsi", "det_gsi_warn"},
            {"0", "eye", "det_eye"},
            {"3", "power", "det_power"},
            {"3", "stick", "det_stick"},
            {"3", "erase", "det_erase"},
    };
    private static final Map<String, String> KEYS = new HashMap<>();

    static {
        for (String[] r : TABLE) KEYS.put(r[0] + ":" + r[1], r[2]);
    }

    private CheckText() {}

    /** One report line, or null when it is not "level TAB id TAB text" with a level 0..3. */
    static String[] parse(String line) {
        String[] f = line.split("\t", 3);
        return f.length == 3 && f[0].matches("[0-3]") ? f : null;
    }

    /** The mark of a level on screen (apps/core/lumen-icons): done, unusual, failed, a note. */
    static IconStatus mark(String level) {
        return switch (level) {
            case "0" -> IconStatus.DONE;
            case "1" -> IconStatus.WARN;
            case "2" -> IconStatus.FAILED;
            default -> IconStatus.INFO;
        };
    }

    /**
     * The lines on screen, each {level, string resource}, in report order: one line per text. Two checks of the
     * engine may say the same thing in plain words (the product and the config folder both read "XGIMI firmware: made
     * for this projector"), so a line whose text already stands is
     * left out, and an OK line gives way to the unusual line of the same subject ("could not be fully checked"). A
     * failed check always keeps its own line: it names its own cause.
     */
    static List<String[]> screen(String[] report) {
        List<String[]> out = new java.util.ArrayList<>();
        Map<String, Integer> at = new HashMap<>();
        for (String line : report) {
            String[] f = parse(line);
            if (f == null) continue;
            String k = key(f[0], f[1], f[2]);
            if ("2".equals(f[0])) { out.add(new String[]{f[0], k}); continue; }
            String subject = k.endsWith("_warn") ? k.substring(0, k.length() - 5) : k;
            Integer i = at.get(subject);
            if (i == null) {
                at.put(subject, out.size());
                out.add(new String[]{f[0], k});
            } else if ("1".equals(f[0]) && !"1".equals(out.get(i)[0])) {
                out.set(i, new String[]{f[0], k});                       // the unusual one says more
            }
        }
        return out;
    }

    /** The string resource that shows this line on screen; never the engine text itself. */
    static String key(String level, String id, String text) {
        if ("2".equals(level)) return failKey(id, text);
        if ("google".equals(id)) return googleKey(text);
        if ("ota".equals(id) && "1".equals(level) && text.contains("was being prepared")) return "det_ota_replaced";
        String k = KEYS.get(level + ":" + id);
        if (k != null) return k;
        return "1".equals(level) ? OTHER_WARN : OTHER;
    }

    /** Behind a refusal for want of space: what is needed and what is there. {@link #room} finds it again for the screen. */
    static String needs(long bytes, long free) { return "; needs " + Bin.mib(bytes) + " MiB, " + (Math.max(free, 0) >> 20) + " MiB free"; }

    /** The end of a refusal for want of space that the same install without Google services does not have. */
    static final String WITHOUT_GOOGLE = "; it fits without Google services";

    private static final Pattern NEEDS = Pattern.compile("; needs (\\d+) MiB, (\\d+) MiB free");

    /** The two numbers of {@link #needs} in a line of the report, for the text chk_need; null when it has none. */
    static String[] room(String text) {
        Matcher m = NEEDS.matcher(text);
        return m.find() ? new String[] {m.group(1), m.group(2)} : null;
    }

    /** A failed check in plain words: chk_ID of the strings, the Google ones by their cause. */
    static String failKey(String id, String text) {
        if ("google".equals(id)) {
            if (text.contains("not downloaded")) return "chk_google_missing";
            if (text.contains("allow-listed") || text.contains("bytes") || text.contains("sha256")) return "chk_google_bad";
            if (text.contains("cannot add")) return "google_fixed_off";
            if (text.contains("cannot be left out")) return "google_fixed_on";
            if (text.contains("update channel")) return "chk_google_channel";
            return "chk_google";
        }
        if ("report".equals(id)) return "chk_internal";
        // one half: the recovery would do it at the next restart, and nothing of it is running yet, as with the merge of an update that chk_ota tells about
        if ("ota".equals(id) && text.contains("waits for the next restart")) return "chk_ota_waits";
        // super: no room for Lumen OS (no free piece big enough, a group over its limit) is a different cause from a
        // table this check cannot read or does not know; the screen names which one it is
        if ("super".equals(id) && (text.contains("no free region") || text.contains(" would hold "))) return "chk_super_room";
        return "chk_" + id;
    }

    /**
     * Why this projector may not install, as a string name (InstallActivity.gateText): refuse = not supported, dry with
     * stock versions of this model that do install = update the XGIMI system first, dry without any = a trial only,
     * anything else = check only.
     */
    static String gateKey(String gate, List<String> liveVersions) {
        if ("refuse".equals(gate)) return "gate_refuse";
        if (!"dry".equals(gate)) return "plan_only";
        return liveVersions.isEmpty() ? "gate_trial" : "gate_dry";
    }

    /**
     * The rule an install failure names (Engine.Failure.step), in a fixed order: new ones only at the end. The last three:
     * the space of the system, of the codec files or of the Google services keeps other bytes than it was given.
     */
    static final List<String> FAILS = Arrays.asList("check", "verify", "leftover", "unbootable", "backup", "slots",
            "table", "activate", "guard", "write", "plan", "system", "google", "io", "stale",
            "lumen_dsu_system", "lumen_dsu_blobs", "lumen_dsu_gapps");

    /**
     * A neutral code for a failure screen, no engine words (review F5): the number of the step it stopped at in steps
     * (Engine.STEPS) and of the failing rule in FAILS, 00 when unknown. "07-14" = writing Lumen OS, a read or write error.
     */
    static String helpCode(List<String> steps, String step, String fail) {
        return String.format(Locale.ROOT, "%02d-%02d", steps.indexOf(step) + 1, FAILS.indexOf(fail) + 1);
    }

    private static String googleKey(String text) {
        if (text.contains("inside this image")) return "det_google_inside";
        return text.startsWith("Google services: yes") ? "det_google_yes" : "det_google_no";
    }
}
