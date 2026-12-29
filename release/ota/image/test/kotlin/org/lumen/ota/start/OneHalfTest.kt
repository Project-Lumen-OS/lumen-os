// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ota.start

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.jupiter.api.Test
import org.lumen.areas.Lp
import org.lumen.areas.TwoAreas
import org.lumen.shell.Init
import org.lumen.shell.Projector
import org.lumen.shell.Rc
import org.lumen.shell.Tree
import org.lumen.shell.done
import org.lumen.shell.say

/**
 * A new version on a projector with one half, whose boot loader takes nothing back: the scripts of the new version itself count its starts and put the one before
 * back. The update is written by the root side of the updater, on partitions that are files, and each start maps what the first table of super names.
 */
class OneHalfTest {
    /** The projector, with the gate that lies in the system that runs. */
    private class Unit : AutoCloseable {
        val unit = Projector()
        val properties get() = unit.properties
        private val texts = (listOf("lumen_ota", "lumen_ota_hal", "lumen_ota_escape", "lumen_ota_finish", "lumen_escape").map { "/system/etc/lumen/$it.sh" to Tree.text("$IMAGE/$it.sh") } +
            listOf("lumen_ota", "lumen_escape", "lumen_areas").map { "/system/etc/init/$it.rc" to Tree.text("$IMAGE/$it.rc") } + ("/system/etc/lumen/ota_gate.conf" to Tree.text("devices/g0058/image/ota_gate.conf"))).toMap()
        val disk = TwoAreas(unit.root, "one", texts)
        private lateinit var init: Init
        private val changed = ArrayDeque<Pair<String, String>>()

        init {
            unit.program("setprop") { (name, value) -> properties[name] = value; changed += name to value; done }
            unit.program("pidof") { say("4242") }
            unit.program("blockdev") { done }
            unit.write("/proc/sysrq-trigger", "")
            properties += mapOf("ro.lumen.ota.gate" to "1", "ro.gsid.image_running" to "0", "init.svc.zygote" to "running", "init.svc.surfaceflinger" to "running", "init.svc.gmpf_main" to "running",
                "sys.system_server.start_count" to "1", "sys.lumen.blobs" to "ok")
        }

        operator fun get(name: String) = properties[name].orEmpty()
        val restart get() = this["sys.powerctl"]
        val ota get() = this["sys.lumen.ota"]
        val runs get() = disk.runs!!
        val note get() = disk.partition("misc").copyOfRange(56 shl 10, (56 shl 10) + 512).decodeToString().split(' ').drop(2).take(2).joinToString(" ")

        fun update(build: String) = assertThat(disk.update(build)).isNull()

        /** A start up to the end of the action [until], or to the restart that the gate asks for. */
        fun boot(until: String = "post-fs-data") {
            properties.keys.removeIf { it.startsWith("sys.lumen.") && it != "sys.lumen.blobs" || it == "sys.boot_completed" || it == "sys.powerctl" }
            changed.clear()
            disk.boot()
            init = Init(listOf("lumen_ota", "lumen_escape", "lumen_areas").map { Rc(unit.read("/system/etc/init/$it.rc")) }, properties, ::serve)
            for (stage in listOf("init", "post-fs-data")) {
                if (restart.isEmpty()) { init.trigger(stage); react() }
                if (stage == until) return
            }
        }

        fun complete() { init.set("sys.boot_completed", "1"); react() }
        fun ask(what: String) { init.set("sys.lumen.ota.request", what); react() }
        private fun react() { while (changed.isNotEmpty()) changed.removeFirst().let { (name, value) -> if (properties[name] == value) init.set(name, value) } }

        /** `exec` and `start` of init. The watches go on for minutes beside the rest, so a case starts them itself. */
        private fun serve(service: Rc.Service) {
            val word = Regex("/system/bin/sh /system/etc/lumen/lumen_ota.sh (\\S+)").matchEntire(service.command)?.groupValues?.get(1) ?: return
            if (word != "watch" && word != "info") gate(word)
        }

        fun gate(word: String) {
            val said = unit.run(unit.file("/system/etc/lumen/lumen_ota.sh"), word, with = mapOf("LUMEN_OTA_ROOT" to "${unit.root}")).said
            assertWithMessage("what $word prints").that(said).isEmpty()
        }

        val log get() = unit.calls("log").joinToString("\n")
        override fun close() = unit.close()
    }

    private fun on(case: Unit.() -> kotlin.Unit) = Unit().use { it.case() }

    @Test fun `without an update the gate says where the system lies and writes nothing`() = on {
        val (sup, misc) = listOf("super", "misc").map(disk::partition)
        boot()
        assertThat(listOf(this["sys.lumen.half"], this["sys.lumen.slot"], ota, restart)).containsExactly("_b", "_b", "none", "").inOrder()
        complete()
        ask("probe")
        assertThat(listOf("hal", "active", "marked", "merge").map { this["sys.lumen.ota.$it"] }).containsExactly("ok", "_b", "1", "none").inOrder()
        assertThat(disk.partition("super").contentEquals(sup) && disk.partition("misc").contentEquals(misc)).isTrue()
    }

    @Test fun `a new version stays after its first complete start`() = on {
        boot()
        update("two")
        ask("probe")
        assertWithMessage("a finished update waits for its restart").that(listOf(this["sys.lumen.ota.active"], this["sys.lumen.slot"])).containsExactly("_a", "_b").inOrder()
        boot()
        assertThat(listOf(runs, ota, this["sys.lumen.half"], note)).containsExactly("two", "pending", "_a", "try 1").inOrder()
        ask("probe")
        assertThat(listOf("hal", "active", "marked").map { this["sys.lumen.ota.$it"] }).containsExactly("ok", "_a", "0").inOrder()
        complete()
        assertThat(listOf(ota, note, restart)).containsExactly("marked", "kept 0", "").inOrder()
        repeat(5) { boot(); assertThat(listOf(runs, ota, restart)).containsExactly("two", "none", "").inOrder() }
        // and the next one goes the other way
        update("three")
        boot()
        assertThat(listOf(runs, ota, this["sys.lumen.half"])).containsExactly("three", "pending", "_b").inOrder()
        complete()
        boot()
        assertThat(listOf(runs, ota)).containsExactly("three", "none").inOrder()
    }

    /** It dies right behind init, or later, or its Android never comes: the fourth start brings the one before. */
    @Test fun `three starts that do not complete are enough`() {
        for (until in listOf("init", "post-fs-data")) for (later in listOf(false, true)) on {
            if (later) { boot(); update("two"); boot(); complete() }
            val before = disk.starts()
            boot()
            update("next")
            for (n in 1..3) {
                boot(until)
                assertWithMessage("start $n until $until").that(listOf(runs, restart, note)).containsExactly("next", "", "try $n").inOrder()
            }
            boot(until)
            assertThat(restart).isEqualTo("reboot,lumen-ota-rollback")
            assertThat(disk.starts()).isEqualTo(before)
            assertWithMessage("should init not restart").that(unit.read("/proc/sysrq-trigger")).isEqualTo("b\n")
            boot()
            assertThat(listOf(runs, ota, restart)).containsExactly(before, "rolledback", "").inOrder()
            boot()
            assertThat(listOf(runs, ota, restart)).containsExactly(before, "none", "").inOrder()
            // the next update is one like any other
            update("after")
            boot()
            assertThat(listOf(runs, ota, note)).containsExactly("after", "pending", "try 1").inOrder()
        }
    }

    @Test fun `a new version whose services do not come is taken back at once`() = on {
        boot()
        update("two")
        boot()
        properties["init.svc.gmpf_main"] = "restarting"
        complete()
        assertThat(restart).isEqualTo("reboot,lumen-ota-rollback")
        properties["init.svc.gmpf_main"] = "running"
        boot()
        assertThat(listOf(runs, ota)).containsExactly("one", "rolledback").inOrder()
    }

    @Test fun `a start that hangs is taken back by the watch`() {
        on { boot(); update("two"); boot(); gate("watch"); assertThat(restart).isEqualTo("reboot,lumen-ota-rollback"); boot(); assertThat(runs).isEqualTo("one") }
        on { boot(); update("two"); boot(); properties["sys.system_server.start_count"] = "4"; gate("watch"); boot(); assertThat(listOf(runs, ota)).containsExactly("one", "rolledback").inOrder() }
    }

    /** The power goes while the table is put back, at any byte of it: a whole system starts, and in the end it is the one before. */
    @Test fun `a way back that is cut off goes on`() = on {
        boot()
        update("two")
        repeat(3) { boot("init") }
        val (sup, misc) = listOf("super", "misc").map(disk::partition)
        boot("init")
        val (back, told) = listOf("super", "misc").map(disk::partition)
        val (first, second) = Lp.slotOffsets(Lp.geometry(sup), 0).map { it.toInt() }
        fun half(of: ByteArray, copy: Int, bytes: Int) = of.also { back.copyInto(it, copy, copy, copy + bytes) }
        val cuts = listOf(100, 700, 65536).map { half(sup.clone(), second, it) } + listOf(100, 700, 65536).map { half(half(sup.clone(), second, 65536), first, it) }
        for ((n, cut) in cuts.withIndex()) {
            disk.partition("super", cut)
            disk.partition("misc", misc)
            var starts = 0
            do { boot("init"); starts++; assertWithMessage("cut $n").that(runs).isAnyOf("one", "two") } while (restart.isNotEmpty() && starts < 4)
            assertWithMessage("cut $n, after $starts starts").that(runs).isEqualTo("one")
            boot()
            assertWithMessage("cut $n").that(listOf(runs, restart)).containsExactly("one", "").inOrder()
        }
        assertThat(told.contentEquals(misc)).isFalse()
    }

    /** The table before is gone, or the disk does not take it: the new version goes on trying, and nothing restarts it for ever. */
    @Test fun `without a way back nothing is written and nothing restarts`() = on {
        boot()
        update("two")
        val sup = disk.partition("super")
        for (at in Lp.slotOffsets(Lp.geometry(sup), 1)) sup[at.toInt() + 60] = (sup[at.toInt() + 60] + 1).toByte()
        disk.partition("super", sup)
        repeat(6) { boot(); assertThat(listOf(runs, restart)).containsExactly("two", "").inOrder() }
        assertThat(disk.partition("super").contentEquals(sup)).isTrue()
        for (said in listOf("there is no way back", "rollback NOT possible")) assertThat(log).contains(said)
        // it starts after all
        complete()
        assertThat(ota).isEqualTo("marked")
    }

    @Test fun `an update that the user takes back, or that never came to its table, leaves no trace`() {
        on {
            boot()
            update("two")
            assertThat(disk.undo()).isNull()
            boot()
            assertThat(listOf(runs, ota, note)).containsExactly("one", "none", "kept 0").inOrder()
        }
        on {
            boot()
            disk.disk = TwoAreas.Disk { partition, off, data -> if (partition == "misc") disk.cut(partition, off, data, data.size); data }
            try { disk.update("two") } catch (_: TwoAreas.PowerCut) {}
            disk.disk = TwoAreas.Disk { _, _, data -> data }
            assertThat(note).isEqualTo("try 0")
            boot()
            assertThat(listOf(runs, ota, note, restart)).containsExactly("one", "none", "kept 0", "").inOrder()
        }
    }

    @Test fun `what early leaves alone`() {
        fun quiet(change: Unit.() -> kotlin.Unit) = on {
            boot()
            update("two")
            change()
            val (sup, misc) = listOf("super", "misc").map(disk::partition)
            repeat(5) { gate("early") }
            assertThat(disk.partition("super").contentEquals(sup) && disk.partition("misc").contentEquals(misc)).isTrue()
            assertThat(restart).isEmpty()
        }
        quiet { properties["ro.gsid.image_running"] = "1" }
        quiet { properties["ro.lumen.ota.gate"] = "0" }
        quiet { disk.partition("misc", ByteArray(TwoAreas.MIB)) }
        quiet { disk.partition("misc", ByteArray(TwoAreas.MIB) { 'x'.code.toByte() }) }
        quiet { disk.partition("super", ByteArray(TwoAreas.SUPER)) }
    }

    private companion object { const val IMAGE = "release/ota/image" }
}
