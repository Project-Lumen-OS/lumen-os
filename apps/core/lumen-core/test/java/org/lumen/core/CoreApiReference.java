// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.lumen.moduleapi.CoreProtocol;

/**
 * Writes the generated reference of Lumen Core's protocol (docs/architecture/LUMEN_CORE_API_REF.md): every
 * constant of lumen-module-api CoreProtocol by group, Core's own capabilities with the verbs and limits a "caps"
 * call answers, and the level that brought each operation (levels.tsv). CoreApiTest checks the file against it; a change of the protocol regenerates it (the test prints how).
 */
final class CoreApiReference {
    private CoreApiReference() {}

    static String render(Map<String, Object> caps, List<String> levels) throws IllegalAccessException {
        StringBuilder b = new StringBuilder();
        b.append("# Lumen Core API reference (generated)\n\n");
        b.append("Generated from `apps/core/lumen-module-api/src/org/lumen/moduleapi/CoreProtocol.java` and the `caps` answer of\n");
        b.append("Core's own capabilities by `apps/core/lumen-core/test/java/org/lumen/core/CoreApiTest.java`; do not edit by\n");
        b.append("hand. The design and the family capabilities: `docs/architecture/LUMEN_CORE_API.md`.\n\n");
        b.append("API level ").append(CoreProtocol.API).append(", oldest level answered ").append(CoreProtocol.API_MIN)
                .append(".\n");
        group(b, "Operations", "OP_");
        group(b, "Capabilities", "CAP_");
        group(b, "Events", "EV_");
        group(b, "Keys", "KEY_");
        group(b, "Errors", "ERR_");
        group(b, "Module side", "ACTION_", "ROWS_ASSET", "PROVIDER_SUFFIX", "METHOD_", "AUTHORITY", "PERMISSION",
                "HOST_PERMISSION");
        b.append("\n## Core's own capabilities (every model)\n\n| capability | verbs | limits |\n|---|---|---|\n");
        String[] names = (String[]) caps.get(CoreProtocol.KEY_NAMES);
        String[] verbs = (String[]) caps.get(CoreProtocol.KEY_VERBS);
        String[] limits = (String[]) caps.get(CoreProtocol.KEY_LIMITS);
        for (int k = 0; k < names.length; k++) {
            b.append("| `").append(names[k]).append("` | `").append(verbs[k].replace("|", ", ")).append("` | `")
                    .append(limits[k].isEmpty() ? "-" : limits[k]).append("` |\n");
        }
        b.append("\n## The level of each operation\n\nFrom `apps/core/lumen-module-api/levels.tsv`. A module needs the highest level of what it asks for. The build of lumen-modules\n");
        b.append("works it out of the finished classes.\n\n| level | operations |\n|---|---|\n");
        Map<Integer, List<String>> by = new TreeMap<>();
        for (String line : levels) {
            if (line.isBlank() || line.startsWith("#")) continue;
            String[] f = line.split("\t");
            by.computeIfAbsent(Integer.valueOf(f[1]), l -> new ArrayList<>()).add("`" + f[0] + "`");
            for (int k = 2; k < f.length; k++) {
                String[] key = f[k].split("=");
                by.computeIfAbsent(Integer.valueOf(key[1]), l -> new ArrayList<>()).add("`" + f[0] + "` with `" + key[0] + "`");
            }
        }
        by.forEach((level, ops) -> b.append("| ").append(level).append(" | ").append(String.join(", ", ops)).append(" |\n"));
        return b.toString();
    }

    private static void group(StringBuilder b, String title, String... prefixes) throws IllegalAccessException {
        List<String> rows = new ArrayList<>();
        for (Field f : CoreProtocol.class.getDeclaredFields()) {
            int m = f.getModifiers();
            if (!Modifier.isPublic(m) || !Modifier.isStatic(m) || !Modifier.isFinal(m)) continue;
            boolean match = false;
            for (String p : prefixes) match |= p.endsWith("_") ? f.getName().startsWith(p) : f.getName().equals(p);
            if (!match) continue;
            rows.add("| `" + f.getName() + "` | `" + f.get(null) + "` |");
        }
        rows.sort(null);
        b.append("\n## ").append(title).append("\n\n| constant | value |\n|---|---|\n");
        for (String r : rows) b.append(r).append('\n');
    }
}
