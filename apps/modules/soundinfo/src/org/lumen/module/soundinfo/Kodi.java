// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.module.soundinfo;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

import org.lumen.control.vcontrol.Json;

/**
 * What Kodi plays, asked over its JSON-RPC (Kodi: Settings, Services, Control, "Allow remote control from applications
 * on this system": TCP on 127.0.0.1:9090, no password, this device only): the file, the playhead, the speed and the
 * sound track (its place among the file's sound tracks, codec, channels, bit rate). Three small requests a second at
 * most; no other player tells another app what file it plays.
 */
final class Kodi {
    static final int PORT = 9090;

    /** One request and its answer (the device: a socket to 127.0.0.1:PORT; the host test: a fake). */
    interface Wire {
        /** The answer to {@code request} (one JSON object), or null when Kodi does not answer. */
        String call(String request);
    }

    /** Kodi plays a file. */
    static final class Now {
        String file = "";
        double seconds;
        double speed;
        int audioIndex = -1;
        String codec = "";
        int channels;
        long bitrate;
    }

    /** Why there is no {@link Now}. */
    enum Missing { NO_ANSWER, NOT_PLAYING }

    private final Wire wire;
    private int id;
    Missing missing = Missing.NO_ANSWER;

    Kodi(Wire wire) { this.wire = wire; }

    /** What plays now, or null ({@link #missing} says why). */
    Now now() {
        Object players = call("Player.GetActivePlayers", null);
        if (players == null) {
            missing = Missing.NO_ANSWER;
            return null;
        }
        missing = Missing.NOT_PLAYING;
        Object result = at(players, "result");
        if (!(result instanceof List)) return null;
        double playerId = -1;
        for (Object p : (List<?>) result) {
            if ("video".equals(str(at(p, "type")))) playerId = num(at(p, "playerid"), -1);
        }
        if (playerId < 0) return null;
        int pid = (int) playerId;
        Object item = call("Player.GetItem", new Json.Obj().put("playerid", pid).put("properties", Arrays.asList("file")));
        String file = str(at(item, "result", "item", "file"));
        if (file == null || file.isEmpty()) return null;
        Object props = call("Player.GetProperties", new Json.Obj().put("playerid", pid)
                .put("properties", Arrays.asList("time", "speed", "currentaudiostream")));
        Object time = at(props, "result", "time");
        if (!(time instanceof Map)) return null;
        Now n = new Now();
        n.file = file;
        n.seconds = num(at(time, "hours"), 0) * 3600 + num(at(time, "minutes"), 0) * 60
                + num(at(time, "seconds"), 0) + num(at(time, "milliseconds"), 0) / 1000;
        n.speed = num(at(props, "result", "speed"), 0);
        Object a = at(props, "result", "currentaudiostream");
        n.audioIndex = (int) num(at(a, "index"), -1);
        String codec = str(at(a, "codec"));
        n.codec = codec == null ? "" : codec;
        n.channels = (int) num(at(a, "channels"), 0);
        n.bitrate = (long) num(at(a, "bitrate"), 0);
        return n;
    }

    private Object call(String method, Json.Obj params) {
        String req = new Json.Obj().put("jsonrpc", "2.0").put("id", ++id).put("method", method).put("params", params)
                .toString();
        String answer = wire.call(req);
        Object v = parse(answer);
        return v instanceof Map && ((Map<?, ?>) v).containsKey("result") ? v : null;
    }

    /** The value of a JSON text, null when it is not one whole value (lumen-control's reader refuses what it cannot read). */
    static Object parse(String text) {
        try {
            return Json.parse(text);
        } catch (Json.BadJson e) {
            return null;
        }
    }

    /** A path into a parsed value: map keys and list indexes; null when any step is missing. */
    static Object at(Object v, Object... path) {
        for (Object k : path) {
            if (k instanceof String && v instanceof Map) v = ((Map<?, ?>) v).get(k);
            else if (k instanceof Integer && v instanceof List && (Integer) k < ((List<?>) v).size() && (Integer) k >= 0) {
                v = ((List<?>) v).get((Integer) k);
            } else return null;
        }
        return v;
    }

    /** A number as the reader keeps it (its text), or {@code fallback}. */
    static double num(Object v, double fallback) {
        if (!(v instanceof Json.Num)) return fallback;
        try {
            return Double.parseDouble(((Json.Num) v).text);
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    static String str(Object v) { return v instanceof String ? (String) v : null; }

    /** A local file path SoundInfo can open (Kodi's own URLs, network shares and archives are not read). */
    static boolean localFile(String file) {
        return file != null && file.startsWith("/") && !file.contains("..");
    }
}
