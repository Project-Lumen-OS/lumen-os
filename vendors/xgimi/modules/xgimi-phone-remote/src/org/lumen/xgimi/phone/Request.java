// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.xgimi.phone;

import com.google.gson.Gson;
import com.google.gson.JsonParseException;
import java.util.Map;

/**
 * One message of the phone, the stock's com.xgimi.common.entity.VcontrolCmd with the fields that Lumen answers. Gson fills them by their names, as it does in the stock: an int takes a number or a text
 * with one, a String also a number or a boolean. A message that the stock could not fill in is {@link #parse} null, for the stock drops it without a reply.
 */
public final class Request {
    private static final Gson GSON = new Gson();

    int action;
    String msgid;
    ControlCmd controlCmd;
    /** The stock takes only the texts of it, see {@link #commonString}. */
    Map<String, Object> commonCmd;
    /** What the phone answers to a code. */
    Status status;
    /** Nobody asks for it. It is here because a message with another thing in its place gets no reply. */
    AuthCode authCode;

    static final class ControlCmd {
        int mode, type, time;
        String data;
    }

    static final class Status {
        int state;
    }

    static final class AuthCode {
        int authState;
        String phoneUid;
    }

    /** The message of a packet or a frame body. */
    public static Request parse(String text) {
        try {
            return GSON.fromJson(text, Request.class);
        } catch (JsonParseException e) {
            return null;
        }
    }

    /** A text of commonCmd. The stock ignores a value of another type. */
    String commonString(String key) {
        return commonCmd != null && commonCmd.get(key) instanceof String text ? text : null;
    }
}
