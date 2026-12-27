// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.xgimi.phone;

import com.google.gson.Gson;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Stock FeedbackInfo as Gson writes it: its own fields by name, then the base class field agreement; a field without a value left out. The order stands here and
 * not in a class with these fields, because each Android decides by itself in which order it shows them.
 */
final class Feedback {
    private static final Gson GSON = new Gson();

    private final Map<String, Object> fields = new LinkedHashMap<>();

    Feedback(int action, String msgid, Map<String, Object> agreement) {
        fields.put("action", action);
        fields.put("deviceInfo", null);
        fields.put("endScreenCapTime", 0);
        fields.put("extraInfo", null);
        fields.put("msgid", msgid);
        fields.put("startScreenCapTime", 0);
        fields.put("status", null);
        fields.put("type", 0);
        fields.put("agreement", agreement);
    }

    Feedback deviceInfo(Map<String, Object> d) {
        fields.put("deviceInfo", d);
        return this;
    }

    Feedback extraMessage(String message) {
        fields.put("extraInfo", Map.of("message", message));
        return this;
    }

    Feedback state(boolean ok) {
        fields.put("status", Map.of("state", ok ? 1 : 0));
        return this;
    }

    String json() { return GSON.toJson(fields); }
}
