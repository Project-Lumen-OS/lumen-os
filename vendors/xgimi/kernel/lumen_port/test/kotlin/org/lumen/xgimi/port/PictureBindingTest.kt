// SPDX-License-Identifier: GPL-2.0
package org.lumen.xgimi.port

import java.nio.file.Path
import org.junit.jupiter.api.TestFactory
import org.junit.jupiter.api.io.TempDir
import org.lumen.shell.Native
import org.lumen.shell.Tree

/** A module sets the tone curve of the MT9681 through the hub (bind_mt9681.c), over stand-ins of the drivers of the stock: whatever happens, the picture of the stock comes back. The questions are in host_mt9681.c. */
class PictureBindingTest {
    @TempDir lateinit var place: Path

    @TestFactory fun thePicture() = Tree.copy(place, "platform/kernel/lumen_port", "vendors/xgimi/kernel/lumen_port").let {
        val (hub, binding) = "platform/kernel/lumen_port" to "vendors/xgimi/kernel/lumen_port"
        Native.checks(place, Native.compile(place, "host_mt9681", "-DLP_HOST", "-I$binding/test", "-I$binding", "-I$hub", "-O1", "-Wno-unused-parameter", "-Wno-unused-function", "-pthread",
            "$binding/test/host_mt9681.c", "$hub/lumen_port_core.c"))
    }
}
