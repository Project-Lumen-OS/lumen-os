// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.rf3d;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;

/** The name under which init runs the vendor's Bluetooth service: out of the init files and the properties of the projector, for every vendor calls it as he likes. Plain Java. */
final class InitServices {
    private static final List<String> STOCK = List.of("android.hardware.bluetooth-service", "android.hardware.bluetooth@");

    private InitServices() {}

    /**
     * @param files    the texts of the .rc files
     * @param property what a property of the projector says, "" without one
     * @return null when there is not exactly one that it can be
     */
    static String bluetooth(List<String> files, UnaryOperator<String> property) {
        Map<String, String> running = new LinkedHashMap<>();
        for (String file : files) for (String line : file.split("\n")) {
            String[] words = line.trim().split("\\s+");
            if (words.length < 3 || !words[0].equals("service")) continue;
            String program = words[2].substring(words[2].lastIndexOf('/') + 1);
            if (program.contains("bluetooth") && program.contains("service") && !program.contains("audio") && property.apply("init.svc." + words[1]).equals("running")) running.put(words[1], program);
        }
        if (running.size() > 1) running.values().removeIf(program -> STOCK.stream().noneMatch(program::startsWith));
        return running.size() == 1 ? running.keySet().iterator().next() : null;
    }
}
