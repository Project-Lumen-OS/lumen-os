// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.modules;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.function.Function;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

import org.lumen.about.XgimiFacts;
import org.lumen.projector.model.ModelMenu;

/**
 * How strong the vendor's dynamic black works on this unit, the user's stock setting where the firmware has one
 * ("low" or "high", "" unknown), for Lumen Core's "frames.info" and "dble" answers (dble_level): ClipGuard's DBLE model
 * is measured for both (High gamma 2.15 / rise 1.3 s, Low gamma 1.08 / rise 2.6 s).
 *
 * <p>Stock, per family (xgimiconfig/MODEL/dlp/dynamicBlack.ini of each firmware):
 * <ul>
 * <li>X50 Ultra, Ultra Max, TITAN on v1.3.38 and v1.3.44: the user's level row (stock dynamic_black_level,
 *     PictureViewModel reads DisplayManager 175: 3 = high, anything else low; GmpfFirmware.DYNAMIC_BLACK_LEVEL), the ini
 *     has no force_level;</li>
 * <li>the same models on v1.2.54 / v1.2.64 / v1.2.99, RS30 Ultra Max Flagship G0155, MIRA 4K and 4K Pro: type 2 with
 *     force_level = 1, low, no row;</li>
 * <li>RS30 Ultra Flagship G0169, RS30 Pro Flagship G0171: type 2 with force_level = 3, high, no row;</li>
 * <li>RS30 Ultra Highlight G0170, the RS30 old line G0114 / G0115 / G0124 / G0125, AURA 3 Max G0104: type 3, another
 *     dynamic black than the measured one: unknown. The row of four steps of the AURA 3 Max says nothing here
 *     ({@link #of}).</li>
 * </ul>
 * So the level row is read where the firmware offers it (the transport's firmware guard refuses 175 everywhere else),
 * then the unit's own ini ({@link #vendorIni}) decides. Read at most once per {@link #CACHE_MS}. Plain Java.
 */
public final class DbleStrength implements Supplier<String> {
    public static final String LOW = "low", HIGH = "high", UNKNOWN = "";
    /** The level codes of DisplayManager 173 / 175 and of the ini's force_level. */
    static final int LEVEL_LOW = 1, LEVEL_HIGH = 3;
    /** The dynamic black type the levels belong to (type 3 has none). */
    static final int TYPE_LEVELS = 2;
    static final long CACHE_MS = 1000L;
    /** The vendor's dynamic black file in a model's config folder (XgimiFacts.CONFIG_ROOT + model). */
    static final String INI = "/dlp/dynamicBlack.ini";

    /** The firmware's level row (DisplayManager 175), throwing where the firmware has none. */
    public interface Row {
        int level() throws Exception;
    }

    private final Row row;
    private final Supplier<String> ini;
    private final LongSupplier clock;
    private String iniText;
    private String last = UNKNOWN;
    private long at = Long.MIN_VALUE;

    /** @param ini the vendor's dynamicBlack.ini text, null when it cannot be read ({@link #vendorIni}) */
    public DbleStrength(Row row, Supplier<String> ini, LongSupplier clock) {
        this.row = row;
        this.ini = ini;
        this.clock = clock;
    }

    /** For a unit of {@code model}: the level row of the dynamic black page is the only one that was measured. */
    static DbleStrength of(String model, DimHal hal, LongSupplier clock) {
        Row row = !ModelMenu.of(model).blackSteps() ? hal::dynamicBlackLevel : () -> { throw new UnsupportedOperationException("another dynamic black"); };
        return new DbleStrength(row, () -> vendorIni(model), clock);
    }

    @Override public synchronized String get() {
        long now = clock.getAsLong();
        if (at != Long.MIN_VALUE && now - at < CACHE_MS) return last;
        at = now;
        try {
            last = row.level() == LEVEL_HIGH ? HIGH : LOW;               // stock: 3 = high, anything else low
        } catch (Exception e) {
            if (iniText == null) {
                String t = ini.get();
                iniText = t == null ? "" : t;
            }
            last = forced(iniText);
        }
        return last;
    }

    /** The vendor's dynamicBlack.ini of the unit's {@code model} (its stock config folder), null when unreadable. */
    public static String vendorIni(String model) {
        return vendorIni(model, DbleStrength::read);
    }

    /** The same through {@code file} (a path's text, null when it cannot be read); null for an unknown model. */
    public static String vendorIni(String model, Function<String, String> file) {
        return model == null || model.isEmpty() ? null : file.apply(XgimiFacts.CONFIG_ROOT + model + INI);
    }

    private static String read(String path) {
        try {
            return new String(Files.readAllBytes(Paths.get(path)), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;
        }
    }

    /** The level the vendor's dynamicBlack.ini forces: "low" (1), "high" (3), "" when it forces none or is not type 2. */
    public static String forced(String ini) {
        if (value(ini, "type") != TYPE_LEVELS) return UNKNOWN;
        int f = value(ini, "force_level");
        return f == LEVEL_HIGH ? HIGH : f == LEVEL_LOW ? LOW : UNKNOWN;
    }

    /** One integer key of the ini ("key = value;", # comments), -1 when absent or not a number. */
    public static int value(String ini, String key) {
        if (ini == null) return -1;
        for (String line : ini.split("\n")) {
            int hash = line.indexOf('#');
            String l = (hash >= 0 ? line.substring(0, hash) : line).trim();
            int eq = l.indexOf('=');
            if (eq <= 0 || !l.substring(0, eq).trim().equals(key)) continue;
            String v = l.substring(eq + 1).trim();
            if (v.endsWith(";")) v = v.substring(0, v.length() - 1).trim();
            try {
                return Integer.parseInt(v);
            } catch (NumberFormatException e) {
                return -1;
            }
        }
        return -1;
    }
}
