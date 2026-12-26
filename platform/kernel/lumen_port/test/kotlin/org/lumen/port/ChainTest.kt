// SPDX-License-Identifier: GPL-2.0
package org.lumen.port

import java.nio.file.Path
import org.junit.jupiter.api.TestFactory
import org.junit.jupiter.api.io.TempDir
import org.lumen.shell.Native
import org.lumen.shell.Tree

/** Several modules of the Store want to change the same thing in the kernel: the hub (lumen_port_core.c) asks them in their order, and one that fails or goes away harms nobody. The questions are in host_chain.c. */
class ChainTest {
    @TempDir lateinit var place: Path

    @TestFactory fun theHub() = Tree.copy(place, "platform/kernel/lumen_port").let {
        val hub = "platform/kernel/lumen_port"
        Native.checks(place, Native.compile(place, "host_chain", "-DLP_HOST", "-I$hub", "-O1", "-Wno-unused-parameter", "-pthread", "$hub/test/host_chain.c", "$hub/lumen_port_core.c"))
    }
}
