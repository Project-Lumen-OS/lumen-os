// SPDX-License-Identifier: GPL-2.0
package org.lumen.hdr

import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.writeText
import org.junit.jupiter.api.TestFactory
import org.junit.jupiter.api.io.TempDir
import org.lumen.kt.hdr.LumenHdr
import org.lumen.shell.Native
import org.lumen.shell.Tree

/** Lumen HDR as a client of the kernel hub (kernel/lumen_hdr_main.c): when it gives a curve and when that of the vendor stays. The questions are in client_host.c, which plays the hub. */
class HubClientTest {
    @TempDir lateinit var place: Path

    @TestFactory fun theClient() = Tree.copy(place, "platform/kernel/lumen_port", KERNEL).let {
        val heads = place.resolve("heads/linux").createDirectories()
        for (name in listOf("module", "kernel", "mutex", "kobject", "sysfs", "jiffies", "string", "build_bug")) heads.resolve("$name.h").writeText("#include \"client_shim.h\"\n")
        place.resolve("$KERNEL/lumen_hdr_tables.h").writeText(LumenHdr.tables())
        Native.checks(place, Native.compile(place, "client_host", "-Iheads", "-I$KERNEL/test", "-I$KERNEL", "-Iplatform/kernel/lumen_port", "-O1", "-Wno-unused-function", "-pthread",
            "$KERNEL/test/client_host.c", "$KERNEL/lumen_hdr_curve.c", "-lm"))
    }

    private companion object {
        const val KERNEL = "vendors/xgimi/modules/lumen-hdr-mt9681/kernel"
    }
}
