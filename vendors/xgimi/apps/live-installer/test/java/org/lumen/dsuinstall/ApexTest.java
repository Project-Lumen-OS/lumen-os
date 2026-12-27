// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import static com.google.common.truth.Truth.assertWithMessage;
import static org.lumen.dsuinstall.Installs.dir;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

/** An APEX of the stock, as a file and compressed. */
@ExtendWith(FreshFolder.class)
final class ApexTest {
    /** name from apex_manifest.pb, payload offset of a stored entry; .capex inflated */
    @Test
    void nameAndPayloadOfAnApex() throws Exception {
        File d = dir();
        byte[] payload = "payload bytes 1234567890".getBytes(StandardCharsets.US_ASCII);
        for (boolean capex : new boolean[] {false, true}) {
            File f = new File(d, capex ? "x.capex" : "x.apex");
            Files.write(f.toPath(), Scenario.apexZip("com.android.vndk.v34", payload, capex));
            assertWithMessage("name").that(Apex.nameOf(f)).isEqualTo("com.android.vndk.v34");
            Apex.Payload p = Apex.payload(f, d);
            byte[] got = new byte[(int) p.size()];
            try (java.io.RandomAccessFile r = new java.io.RandomAccessFile(p.file(), "r")) { r.seek(p.offset()); r.readFully(got); }
            assertWithMessage("payload bytes (capex " + capex + ")").that(Arrays.equals(got, payload)).isTrue();
        }
    }
}
