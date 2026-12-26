// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.xgimi.serial;

/**
 * The projector's serial ID, group A..Z and number 0..20 as the stock page offers them (tree serial_port_control_id_group
 * "A - Z", serial_port_control_id_number "0 - 20"), kept by the vendor as "group,number" (V3SystemManager.getConsoleID).
 */
public final class SerialId {
    static final int MAX_NUMBER = 20;
    static final String DEFAULT_GROUP = "A";

    public final String group;
    public final int number;

    public SerialId(String group, int number) {
        this.group = group;
        this.number = number;
    }

    public static boolean valid(String group, int number) {
        return group != null && group.length() == 1 && group.charAt(0) >= 'A' && group.charAt(0) <= 'Z'
                && number >= 0 && number <= MAX_NUMBER;
    }

    /** The vendor's "group,number"; null when the text is not one (the row then shows no value). */
    public static SerialId parse(String text) {
        if (text == null) return null;
        String[] p = text.trim().split(",");
        if (p.length != 2) return null;
        try {
            SerialId id = new SerialId(p[0].trim(), Integer.parseInt(p[1].trim()));
            return valid(id.group, id.number) ? id : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** The menu's options: the tokens a..z (shown as the letters A..Z) and 0..20. */
    public static String[] groups() {
        String[] g = new String[26];
        for (int i = 0; i < g.length; i++) g[i] = String.valueOf((char) ('a' + i));
        return g;
    }

    /** The vendor letter of a menu token (a -> A), null for anything else. */
    public static String group(String token) {
        if (token == null || token.length() != 1) return null;
        char c = Character.toUpperCase(token.charAt(0));
        return c >= 'A' && c <= 'Z' ? String.valueOf(c) : null;
    }

    /** The menu token of a vendor letter (A -> a). */
    public static String token(String group) { return group.toLowerCase(java.util.Locale.ROOT); }

    public static String[] numbers() {
        String[] n = new String[MAX_NUMBER + 1];
        for (int i = 0; i < n.length; i++) n[i] = Integer.toString(i);
        return n;
    }
}
