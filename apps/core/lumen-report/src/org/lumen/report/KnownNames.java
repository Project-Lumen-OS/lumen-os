// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.report;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The names of networks and devices that the system has stored, from the log helper (names.txt of image/lumen_report.sh, "&lt;wifi|bluetooth&gt;
 * &lt;name&gt;"). Android gives an app without a system permission no saved network, and nobody a paired device while Bluetooth is off, so the
 * helper reads the files of the system. They only go into the {@link Scrubber}, never into a report. Plain Java.
 */
public final class KnownNames {
    static final String FILE = "names.txt";
    private static final Pattern ENTITY = Pattern.compile("&(?:#(\\d{1,7})|#x([0-9a-fA-F]{1,6})|(\\w{2,4}));");

    private KnownNames() {}

    public static void feed(String text, Scrubber scrubber) {
        if (text == null) return;
        for (String line : text.split("\n")) {
            if (line.startsWith("wifi ")) scrubber.addLiteral(plain(line.substring(5)), "wifi");
            else if (line.startsWith("bluetooth ")) scrubber.addLiteral(line.substring(10), "bt-device");
        }
    }

    /** The text of an XML element. */
    private static String plain(String xml) {
        if (xml.indexOf('&') < 0) return xml;
        Matcher m = ENTITY.matcher(xml);
        StringBuffer sb = new StringBuffer();                 // Lumen Installer has a copy, and Android 10 takes no other here
        while (m.find()) m.appendReplacement(sb, Matcher.quoteReplacement(letter(m)));
        return m.appendTail(sb).toString();
    }

    private static String letter(Matcher m) {
        if (m.group(3) == null) {
            int c = m.group(1) != null ? Integer.parseInt(m.group(1)) : Integer.parseInt(m.group(2), 16);
            return Character.isValidCodePoint(c) ? new String(Character.toChars(c)) : m.group();
        }
        switch (m.group(3)) {
            case "quot": return "\"";
            case "apos": return "'";
            case "amp": return "&";
            case "lt": return "<";
            case "gt": return ">";
            default: return m.group();
        }
    }
}
