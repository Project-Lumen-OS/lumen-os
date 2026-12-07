// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.jmgo.shark;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

/** The allow list and the wire codes are the data tables of vendors/jmgo/hal-tables/shark, row for row. */
class SharkCallTest {
    private static List<String[]> rows(String key) throws IOException {
        List<String[]> out = new ArrayList<>();
        for (String line : Files.readAllLines(Paths.get(System.getProperty(key)), StandardCharsets.UTF_8)) {
            if (line.isBlank() || line.startsWith("#")) continue;
            out.add(line.split("\t"));
        }
        return out;
    }

    @Test
    void everyCallIsARowOfFunctionsTsvInOrder() throws IOException {
        List<String> table = new ArrayList<>();
        for (String[] r : rows("shark.functions")) table.add(String.join(" ", r));
        List<String> calls = new ArrayList<>();
        for (SharkCall c : SharkCall.values()) calls.add(c.client + " " + c.method + " " + c.id + " " + c.wire.method);
        assertThat(calls).containsExactlyElementsIn(table).inOrder();
    }

    @Test
    void everyWireIsARowOfTransactionsTsv() throws IOException {
        List<String> table = new ArrayList<>();
        for (String[] r : rows("shark.transactions")) table.add(String.join(" ", r));
        List<String> wires = new ArrayList<>();
        for (SharkWire w : SharkWire.values()) wires.add(w.method + " " + w.code);
        assertThat(wires).containsExactlyElementsIn(table).inOrder();
    }

    @Test
    void everyCallGoesToModuleZeroAsStock() {
        assertThat(SharkCall.MODULE).isEqualTo(0);
    }

    @Test
    void aCallOnTheWrongWireIsRefused() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
            () -> Shark.require(SharkCall.DISPLAY_IS_ENABLE, SharkWire.PUT_INT));
        assertThat(e).hasMessageThat().isEqualTo("DISPLAY_IS_ENABLE is a getInt call, not putInt");
        Shark.require(SharkCall.DISPLAY_SET_ENABLE, SharkWire.PUT_INT);
    }
}
