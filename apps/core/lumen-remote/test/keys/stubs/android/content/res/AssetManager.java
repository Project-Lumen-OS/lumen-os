// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package android.content.res;

import java.io.ByteArrayInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/** Host stub: the app's assets as texts by path (KeysTest puts the device profile here). */
public class AssetManager {
    /** Not Android: the files of the fake app. */
    public final Map<String, String> files = new HashMap<>();

    public InputStream open(String path) throws IOException {
        String t = files.get(path);
        if (t == null) throw new FileNotFoundException(path);
        return new ByteArrayInputStream(t.getBytes(StandardCharsets.UTF_8));
    }
}
