// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.serialkeys;

import org.lumen.testkit.Check;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * rs232-keys: the serial port's "simulate key press" command (instruction 07 of the stock RS-232 command set) as stock
 * runs it. The vendor library (ConsoleControl::consoleSimulateRemoteControl) writes EV_KEY 0x104 + the parameter into
 * the keypad node "MTK TV KEYPAD" (3697:0002); the key layout of that node turns the scan code into the key. Checks:
 * every parameter of the stock table lands on the stock key in our Vendor_3697_Product_0002.kl; the codes of the
 * BTN_MOUSE range (0x110..0x11f, parameters 0C..15) reach the layout only through the base patch set inputreader
 * (AOSP's KeyboardInputMapper drops them first), so the family's base lists that set and the patch keeps its shape.
 * The guard over every base and every shipped layout is kt base-origin check (tools/kt ButtonRange).
 */
public final class SerialKeysTest {
    private static final Check CHECK = new Check("SerialKeysTest");

    /** consoleSimulateRemoteControl: scan code = parameter + 0x104 (the stock vendor library, `add r1, r1, #0x104`). */
    static final int OFFSET = 0x104;
    static final int BUTTON_FIRST = 0x110;
    static final int BUTTON_LAST = 0x11f;
    static final String SET = "inputreader";

    /** The stock command set's key parameters and the Android key each lands on in the image's layout. */
    static final Map<Integer, String> STOCK = new LinkedHashMap<>();
    static {
        STOCK.put(0x00, "STB_POWER");          // Power (KPPOWER)
        STOCK.put(0x08, "TV_INPUT");           // Source
        STOCK.put(0x09, "DPAD_UP");
        STOCK.put(0x0a, "DPAD_DOWN");
        STOCK.put(0x0b, "DPAD_RIGHT");
        STOCK.put(0x0c, "DPAD_LEFT");
        STOCK.put(0x0d, "DPAD_CENTER");        // OK
        STOCK.put(0x0e, "BACK");
        STOCK.put(0x0f, "SETTINGS");           // Setting (MOVE_HOME)
        STOCK.put(0x10, "HOME");
        STOCK.put(0x11, "VOLUME_UP");
        STOCK.put(0x12, "VOLUME_DOWN");
        STOCK.put(0x13, "FOCUS");              // AF
        STOCK.put(0x14, "TV_CONTENTS_MENU");   // MF
        STOCK.put(0x15, "VOLUME_MUTE");
    }

    static void ok(String what, boolean v) { CHECK.ok(what, v); }

    public static void main(String[] a) throws Exception {
        File gsi = new File(a[0]);
        Map<Integer, String> layout = layout(read(vendorFile(gsi, "image/keylayout/Vendor_3697_Product_0002.kl")));
        int inRange = 0;
        for (Map.Entry<Integer, String> e : STOCK.entrySet()) {
            int scan = OFFSET + e.getKey();
            ok(String.format("parameter %02X: scan code %d is %s in the keypad layout", e.getKey(), scan, e.getValue()),
                    e.getValue().equals(layout.get(scan)));
            if (scan >= BUTTON_FIRST && scan <= BUTTON_LAST) inRange++;
        }
        ok("parameters 0C..15 land in the BTN_MOUSE range (the ones the AOSP filter dropped)", inRange == 10);
        base(gsi);
        patch(gsi);
        parse();
        CHECK.done();
    }

    /** Every line that pins a base: its base pin names its table; that table's patches= lists the inputreader set. */
    static void base(File gsi) throws Exception {
        int lines = 0;
        File[] vs = new File(gsi, "vendors").listFiles(File::isDirectory);
        if (vs != null) for (File v : vs) {
            File[] ls = new File(v, "lines").listFiles(File::isDirectory);
            if (ls != null) for (File l : ls) {
                File t = new File(l, l.getName() + ".toml");
                String pin = t.isFile() ? value(read(t), "base_pin") : null;
                if (pin == null) continue;
                lines++;
                base(gsi, l.getName(), pin);
            }
        }
        ok("at least one line pins a base", lines > 0);
    }

    static void base(File gsi, String line, String pin) throws Exception {
        ok(line + ": the base pin is a file", new File(gsi, pin).isFile());
        String table = null;
        for (String l : read(new File(gsi, pin)).split("\n")) {
            String[] w = l.trim().split("\\s+");
            if (w.length == 3 && w[0].equals("source")) table = w[1];
        }
        ok(line + ": the base pin names the table it was built from", table != null);
        if (table == null) return;
        File toml = new File(gsi, table);
        toml = toml.isDirectory() ? (new File(toml, "model.toml").isFile() ? new File(toml, "model.toml")
                : new File(toml, toml.getName() + ".toml")) : toml;
        String patches = value(section(read(toml), "base"), "patches");
        ok(line + ": the base " + table + " builds the inputreader set", patches != null
                && java.util.Arrays.asList(patches.trim().split("\\s+")).contains(SET));
    }

    /** The patch opens only the BTN_MOUSE range, only on a device without a pointer, only for a code the layout maps. */
    static void patch(File gsi) throws Exception {
        File[] ps = new File(gsi, "lineage/patches/" + SET).listFiles((d, n) -> n.endsWith(".patch"));
        ok("the inputreader set has a patch", ps != null && ps.length > 0);
        StringBuilder b = new StringBuilder();
        if (ps != null) for (File p : ps) b.append(read(p));
        String p = b.toString();
        ok("the patch changes KeyboardInputMapper.cpp",
                p.contains("+++ b/frameworks/native/services/inputflinger/reader/mapper/KeyboardInputMapper.cpp"));
        String helper = "";
        int at = p.indexOf("+static bool isLayoutMappedButton(");
        if (at >= 0) {
            int end = p.indexOf("\n+}\n", at);
            helper = p.substring(at, end > at ? end : p.length());
        }
        ok("the patch adds the helper isLayoutMappedButton", !helper.isEmpty());
        ok("the range is BTN_MOUSE..BTN_JOYSTICK - 1", helper.contains("+    if (scanCode < BTN_MOUSE || scanCode >= BTN_JOYSTICK) {"));
        for (String c : new String[] {"CURSOR", "TOUCH", "TOUCH_MT", "TOUCHPAD"}) {
            ok("a pointer class keeps the filter: " + c, helper.contains("classes.test(InputDeviceClass::" + c + ")"));
        }
        ok("only a code the layout maps to a key", helper.contains("+    return deviceContext.mapKey(scanCode,")
                && helper.contains("&policyFlags) == OK &&") && helper.contains("keyCode != AKEYCODE_UNKNOWN;"));
        ok("process() takes such a code next to the AOSP ones", p.contains(
                "+            if (isSupportedScanCode(scanCode) || isLayoutMappedButton(getDeviceContext(), scanCode)) {"));
        ok("the AOSP filter itself is unchanged", !p.contains("-static bool isSupportedScanCode"));
        for (String t : new String[] {"Process_LayoutMappedButtonRangeOnDeviceWithoutPointer", "Process_KeypadDpadInButtonRange",
                "Process_UnmappedButtonRangeIsDropped", "Process_MappedDigitizerRangeStaysDropped",
                "Process_ButtonRangeOfPointerIsNoKey"}) {
            ok("the AOSP gtest " + t + " comes with the patch", p.contains(t + ") {"));
        }
    }

    /** The layout reader of this test: decimal and hex scan codes, comments, usage rows. */
    static void parse() {
        Map<Integer, String> m = layout("key 272 DPAD_LEFT\n# key 273 DPAD_CENTER\nkey 0x111 BACK  # x\nkey usage 0x0c0110 HOME\n");
        ok("the reader takes decimal and hex rows, skips comments and usage rows",
                m.size() == 2 && "DPAD_LEFT".equals(m.get(272)) && "BACK".equals(m.get(0x111)));
    }

    static Map<Integer, String> layout(String text) {
        Map<Integer, String> m = new LinkedHashMap<>();
        for (String line : text.split("\n")) {
            String[] w = line.replaceAll("#.*", "").trim().split("\\s+");
            if (w.length < 3 || !w[0].equals("key") || w[1].equals("usage")) continue;
            m.put(w[1].startsWith("0x") ? Integer.parseInt(w[1].substring(2), 16) : Integer.parseInt(w[1]), w[2]);
        }
        return m;
    }

    /** The text of a [name] table of a toml file (up to the next table). */
    static String section(String toml, String name) {
        StringBuilder b = new StringBuilder();
        boolean in = false;
        for (String line : toml.split("\n")) {
            String t = line.trim();
            if (t.startsWith("[")) in = t.equals("[" + name + "]");
            else if (in) b.append(line).append('\n');
        }
        return b.toString();
    }

    /** The quoted value of `key = '...'` (the last one in the text), null when there is none. */
    static String value(String toml, String key) {
        String v = null;
        for (String line : toml.split("\n")) {
            String t = line.trim();
            if (t.startsWith(key + " =") || t.startsWith(key + "=")) {
                int q = t.indexOf('\'');
                int e = t.lastIndexOf('\'');
                if (q >= 0 && e > q) v = t.substring(q + 1, e);
            }
        }
        return v;
    }

    /** The one vendors/<vendor>/REL of the tree (the vendor of the keypad and of the family). */
    static File vendorFile(File gsi, String rel) {
        File found = null;
        File[] vs = new File(gsi, "vendors").listFiles(File::isDirectory);
        if (vs != null) for (File v : vs) {
            File f = new File(v, rel);
            if (f.isFile()) {
                ok("one vendor folder has " + rel, found == null);
                found = f;
            }
        }
        ok("a vendor folder has " + rel, found != null);
        return found != null ? found : new File(gsi, "vendors/" + rel);
    }

    static String read(File f) throws Exception {
        return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
    }
}
