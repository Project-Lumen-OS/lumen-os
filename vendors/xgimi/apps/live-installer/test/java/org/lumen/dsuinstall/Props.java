// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;

/** A projector of which only the properties are asked. */
final class Props {
    private Props() {}

    static Device of(String... pairs) {
        Map<String, String> props = new HashMap<>();
        for (int i = 0; i < pairs.length; i += 2) props.put(pairs[i], pairs[i + 1]);
        return (Device) Proxy.newProxyInstance(Props.class.getClassLoader(), new Class<?>[] {Device.class}, (self, method, args) -> {
            if (!method.getName().equals("prop")) throw new AssertionError("asked for " + method);
            return props.getOrDefault((String) args[0], "");
        });
    }
}
