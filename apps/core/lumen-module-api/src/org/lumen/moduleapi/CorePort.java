// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.moduleapi;

import java.util.Map;

/**
 * One Lumen Core operation as a module sees it (CoreProtocol): the operation and its arguments in, the answer out
 * ({@link CoreProtocol#KEY_OK} and the result keys, or {@link CoreProtocol#KEY_ERROR}). On Android it is the Core's
 * provider (CoreClient.port); in host tests it is Core itself, so a module's code runs the same against both. Plain Java.
 */
public interface CorePort {
    /** One call; never null (a failed call answers ok = false). Blocks: never on a main thread. */
    Map<String, Object> call(String op, Map<String, Object> args);

    static boolean ok(Map<String, Object> r) {
        return r != null && Boolean.TRUE.equals(r.get(CoreProtocol.KEY_OK));
    }

    /** An int of an answer, {@code none} when missing. */
    static int i(Map<String, Object> r, String key, int none) {
        Object v = r == null ? null : r.get(key);
        return v instanceof Integer ? (Integer) v : v instanceof Long ? (int) (long) (Long) v : none;
    }

    /** A boolean of an answer, false when missing. */
    static boolean b(Map<String, Object> r, String key) {
        return r != null && Boolean.TRUE.equals(r.get(key));
    }
}
