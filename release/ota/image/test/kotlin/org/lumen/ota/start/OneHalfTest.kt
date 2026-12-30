// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ota.start

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.jupiter.api.Test
import org.lumen.areas.AreaNote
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
                "init.svc_debug_pid.zygote" to "300", "sys.lumen.blobs" to "ok", "odsign.verification.done" to "1")
            properties += Tree.text("devices/g0058/image/product_prop.txt").lines().filter { it.startsWith("ro.lumen.restart_word=") }.associate { it.substringBefore('=') to it.substringAfter('=') }
        }

        /** Zygote ends again and again, each time after [seconds]. Init says `restarting` and keeps the pid of the last one until the next. */
        fun zygoteDies(seconds: Int, times: Int = 60) = (1..times).forEach { n -> unit.later(n * seconds.toDouble()) { properties["init.svc_debug_pid.zygote"] = "${300 + n}" } }
        val seconds get() = unit.clock
        val starts get() = init.starts

        operator fun get(name: String) = properties[name].orEmpty()
        val restart get() = this["sys.powerctl"]
        val ota get() = this["sys.lumen.ota"]
        val runs get() = disk.runs!!
        /** What the boot loader reads at the begin of misc. */
        val word get() = disk.partition("misc").copyOf(64).decodeToString().substringBefore('\u0000')
        val note get() = disk.partition("misc").copyOfRange(56 shl 10, (56 shl 10) + 512).decodeToString().split(' ').drop(2).take(2).joinToString(" ")

        fun update(build: String) = assertThat(disk.update(build)).isNull()

        /** The installation out of Lumen OS Live: the table before is that of the maker, there are data, and the note says that it was the first one (SpareTest). */
        fun installed(starts: Int = 0) {
            val sup = disk.partition("super")
            fun table(slot: Int) = Lp.slotOffsets(Lp.geometry(sup), slot)[0].toInt().let { sup.copyOfRange(it, it + 65536) }
            val note = AreaNote.first(table(0), table(1))
            disk.partition("misc", disk.partition("misc").also { AreaNote(note.state(), starts, note.next(), note.before()).bytes().copyInto(it, AreaNote.OFFSET.toInt()) })
            data = ByteArray(8192) { 7 }
        }
        var data: ByteArray
            get() = disk.partition("userdata")
            set(bytes) = disk.partition("userdata", bytes)
        val emptied get() = data.take(4096).all { it == 0.toByte() } && data.drop(4096).all { it == 7.toByte() }

        /** A start up to the end of the action [until], or to the restart that the gate asks for. */
        fun boot(until: String = "post-fs-data") {
            properties.keys.removeIf { it.startsWith("sys.lumen.") && it != "sys.lumen.blobs" || it == "sys.system_server.start_count" || it == "sys.boot_completed" || it == "sys.powerctl" }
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
            assertThat(restart).isEqualTo(BACK)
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
        assertThat(restart).isEqualTo(BACK)
        properties["init.svc.gmpf_main"] = "running"
        boot()
        assertThat(listOf(runs, ota)).containsExactly("one", "rolledback").inOrder()
    }

    @Test fun `a start that hangs is taken back by the watch`() {
        on {
            boot(); update("two"); boot()
            // as on a Play 6 after a start: the boot loader leaves other bytes where the word was
            disk.partition("misc", disk.partition("misc").also { misc -> for (at in 0 until 50) misc[at] = (at * 37 + 91).toByte() })
            val begun = seconds
            gate("watch")
            assertThat(restart).isEqualTo(BACK)
            assertWithMessage("150 s, and the minute in which init should have restarted").that(seconds - begun).isEqualTo(210.0)
            assertThat(unit.read("/proc/sysrq-trigger")).isEqualTo("b\n")
            assertWithMessage("without a word the projector stays off").that(word).isEqualTo("boot-poweron")
            boot()
            assertThat(listOf(runs, ota)).containsExactly("one", "rolledback").inOrder()
        }
        // a request that stands there is not lost
        on {
            boot(); update("two"); boot()
            disk.partition("misc", disk.partition("misc").also { "boot-recovery".encodeToByteArray().copyInto(it) })
            gate("watch")
            assertThat(word).isEqualTo("boot-recovery")
        }
        on { boot(); update("two"); boot(); properties["sys.system_server.start_count"] = "4"; gate("watch"); boot(); assertThat(listOf(runs, ota)).containsExactly("one", "rolledback").inOrder() }
    }

    /** On 29 December 2026 a Play 6 got a version with a broken services.jar. Its system_server never counts a start, and nobody at the projector sees more than a dark picture. */
    @Test fun `a system_server that dies before it runs is taken back within a minute`() {
        for (later in listOf(5, 8, 14)) on {
            boot(); update("two"); boot()
            assertThat(this["sys.system_server.start_count"]).isEmpty()
            val begun = seconds
            zygoteDies(later)
            gate("watch")
            assertThat(restart).isEqualTo(BACK)
            assertWithMessage("one death every $later s").that(seconds - begun - 60).isAtMost(60.0)
            assertThat(log).contains("ROLLBACK (zygote restarted (4 starts)): slot _a -> _b")
            boot()
            assertThat(listOf(runs, ota)).containsExactly("one", "rolledback").inOrder()
        }
    }

    /** Init stands in post-fs-data, where odsign compiles or a command hangs: there is no /data, and nobody has said `pending`. */
    @Test fun `the watch goes from init on`() = on {
        boot(); update("two"); boot("init")
        assertThat(starts).contains("lumen_ota_watch")
        assertThat(ota).isEmpty()
        properties["odsign.verification.done"] = ""
        val begun = seconds
        gate("watch")
        assertThat(restart).isEqualTo(BACK)
        assertWithMessage("330 s for odsign, 150 s, and the minute for init").that(seconds - begun).isEqualTo(540.0)
        boot()
        assertThat(listOf(runs, ota)).containsExactly("one", "rolledback").inOrder()
    }

    /** A version with other boot classes: odsign compiles them at the first start, which then goes on as any other. */
    @Test fun `a start that compiles for minutes is a good one`() = on {
        boot(); update("two"); boot()
        properties["odsign.verification.done"] = ""
        unit.later(240.0) { properties["odsign.verification.done"] = "1" }
        unit.later(300.0) { properties["sys.boot_completed"] = "1" }
        gate("watch")
        assertThat(restart).isEmpty()
        complete()
        assertThat(ota).isEqualTo("marked")
    }

    @Test fun `the watch leaves a good version alone`() {
        // nothing is on trial
        on { boot(); val begun = seconds; gate("watch"); assertThat(seconds).isEqualTo(begun); assertThat(restart).isEmpty() }
        // slow, and zygote had to begin anew twice
        on {
            boot(); update("two"); boot()
            zygoteDies(20, times = 2)
            unit.later(140.0) { properties["sys.boot_completed"] = "1" }
            gate("watch")
            assertThat(restart).isEmpty()
            complete()
            assertThat(listOf(ota, note)).containsExactly("marked", "kept 0").inOrder()
            val begun = seconds
            properties -= "sys.boot_completed"
            gate("watch")
            assertWithMessage("it is judged").that(seconds).isEqualTo(begun)
        }
    }

    /** The boot loader of the Play 6 starts again after an empty reason and after one that begins with `shell`, and switches the projector off after any other one. */
    @Test fun `every restart has the word that the boot loader knows`() = on {
        assertThat(BACK).startsWith("reboot,shell,")
        boot(); update("two"); boot()
        // no way back: the last step of the model
        val sup = disk.partition("super")
        for (at in Lp.slotOffsets(Lp.geometry(sup), 1)) sup[at.toInt() + 60] = (sup[at.toInt() + 60] + 1).toByte()
        disk.partition("super", sup)
        gate("watch")
        assertWithMessage("the start may still complete").that(restart).isEmpty()
        gate("escape")
        assertThat(restart).isEqualTo("reboot,shell,lumen-ota-stuck")
    }

    /** The factory reset ends hard, so it leaves the word for the boot loader itself, and nothing behind the request changes. */
    @Test fun `a factory reset comes up again by itself`() {
        val command = Tree.text("devices/g0058/image/lumen_reset.rc").substringAfter("/system/bin/sh -c \"").substringBeforeLast('"').replace("\\\n", "").replace("$$", "$")
        fun ends(request: String): Pair<String, Boolean> = Unit().use { it.run {
            val misc = ByteArray(TwoAreas.MIB) { at -> if (at < 2048) 0 else 7 }.also { request.encodeToByteArray().copyInto(it) }
            disk.partition("misc", misc)
            val user = unit.write("/dev/block/by-name/userdata", "x".repeat(8192))
            unit.run(unit.write("/reset.sh", command.replace("/dev/block/by-name", "${unit.root}/dev/block/by-name").replace("/proc/sysrq-trigger", "${unit.root}/proc/sysrq-trigger")))
            val now = disk.partition("misc")
            if (request.isNotEmpty()) assertThat(unit.read("/proc/sysrq-trigger")).isEqualTo("b\n")
            assertThat(now.drop(2048)).isEqualTo(misc.drop(2048))
            now.copyOf(2048).decodeToString().trimEnd('\u0000') to (user.toFile().readBytes()[0] == 0.toByte())
        } }
        assertThat(ends("boot-recovery" + "\u0000".repeat(51) + "recovery\n--wipe_data\n")).isEqualTo("boot-poweron" to true)
        assertThat(ends("boot-recovery" + "\u0000".repeat(51) + "recovery\n--prompt_and_wipe_data\n")).isEqualTo("boot-poweron" to false)
        assertThat(ends("")).isEqualTo("" to false)
    }

    // ---- the first start after the installation out of Lumen OS Live

    @Test fun `the first start of an installation is a good one when it is complete`() = on {
        installed()
        boot()
        assertThat(listOf(runs, this["sys.lumen.half.state"], note, ota, restart)).containsExactly("one", "first", "first 1", "none", "").inOrder()
        assertWithMessage("no update waits for it").that(disk.update("two")!!.message).contains("has not proven itself yet")
        gate("watch")
        assertWithMessage("a first start has more time than an update").that(restart).isEmpty()
        complete()
        assertThat(listOf(note, this["sys.lumen.half.state"], restart)).containsExactly("kept 0", "", "").inOrder()
        assertThat(data.all { it == 7.toByte() }).isTrue()
        repeat(5) { boot(); complete(); assertThat(listOf(runs, note, restart)).containsExactly("one", "kept 0", "").inOrder() }
        update("two")
        boot()
        assertThat(listOf(runs, ota, note)).containsExactly("two", "pending", "try 1").inOrder()
    }

    /** The boot loader of such a projector takes nothing back, and the stick was the only way before. The data of Lumen OS are none for the system of the maker. */
    @Test fun `three first starts that do not complete bring the system of the maker back`() {
        for (until in listOf("init", "post-fs-data")) on {
            installed()
            for (n in 1..3) {
                boot(until)
                assertWithMessage("start $n until $until").that(listOf(runs, restart, note)).containsExactly("one", "", "first $n").inOrder()
            }
            assertThat(emptied).isFalse()
            boot(until)
            assertThat(listOf(restart, disk.starts(), "$emptied")).containsExactly(BACK, TwoAreas.STOCK, "true").inOrder()
        }
    }

    /** Fifteen minutes, or a system_server that dies again and again: whoever sees that asks for the way back, and the next start goes it before /data is mounted. */
    @Test fun `a first start that hangs brings the system of the maker back`() = on {
        installed()
        boot()
        gate("escape")
        assertThat(listOf(restart, note, "$emptied", runs)).containsExactly("reboot,shell,lumen-ota-stuck", "first 3", "false", "one").inOrder()
        assertWithMessage("should init not restart").that(unit.read("/proc/sysrq-trigger")).isEqualTo("b\n")
        boot()
        assertThat(listOf(restart, disk.starts(), "$emptied")).containsExactly(BACK, TwoAreas.STOCK, "true").inOrder()
    }

    /** At any byte of it: Lumen OS starts, with empty data at most, or the system of the maker with empty ones. Never the one with the data of the other. */
    @Test fun `a way back to the maker that is cut off goes on`() = on {
        installed(3)
        val (sup, misc) = listOf("super", "misc").map(disk::partition)
        boot("init")
        assertThat(disk.starts()).isEqualTo(TwoAreas.STOCK)
        val back = disk.partition("super")
        val (first, second) = Lp.slotOffsets(Lp.geometry(sup), 0).map { it.toInt() }
        fun half(of: ByteArray, copy: Int, bytes: Int) = of.also { back.copyInto(it, copy, copy, copy + bytes) }
        val cuts = listOf(0, 100, 700, 65536).map { half(sup.clone(), second, it) } + listOf(100, 700, 65536).map { half(half(sup.clone(), second, 65536), first, it) }
        for ((n, cut) in cuts.withIndex()) {
            disk.partition("super", cut)
            disk.partition("misc", misc)
            if (n == 0) data = ByteArray(8192) { 7 }
            var starts = 0
            while (disk.starts() != TwoAreas.STOCK && starts++ < 3) { assertWithMessage("cut $n").that(disk.starts()).isEqualTo("one"); boot("init") }
            assertWithMessage("cut $n").that(listOf(disk.starts(), "$emptied")).containsExactly(TwoAreas.STOCK, "true").inOrder()
        }
    }

    @Test fun `without the table of the maker, or with the switch, the data stay`() {
        fun stays(change: Unit.() -> kotlin.Unit) = on {
            installed(3)
            change()
            boot()
            assertThat(listOf(runs, restart, this["sys.lumen.half.state"], "$emptied")).containsExactly("one", "", "first", "false").inOrder()
            complete()
            assertThat(note).isEqualTo("kept 0")
        }
        stays { properties["ro.lumen.tostock"] = "0" }
        stays {
            val sup = disk.partition("super")
            for (at in Lp.slotOffsets(Lp.geometry(sup), 1)) sup[at.toInt() + 60] = (sup[at.toInt() + 60] + 1).toByte()
            disk.partition("super", sup)
        }
        // the switch is asked where a start hangs too
        on { installed(); properties["ro.lumen.tostock"] = "0"; boot(); gate("escape"); assertThat(listOf(restart, note)).containsExactly("", "first 1").inOrder() }
    }

    // ---- a start with the Google services that a user has added (GappsAddonTest: their reader counts such starts)

    /** Whoever sees that it hangs turns them off and restarts once. Without them a version that has started before is left alone, as ever. */
    @Test fun `a start that hangs with Google services goes on without them`() = on {
        boot()
        properties["ro.lumen.build_id"] = "build 1"
        unit.write("$GOOGLE/count", "1 _b\n")
        val (sup, misc) = listOf("super", "misc").map(disk::partition)
        gate("escape")
        assertThat(listOf(restart, unit.read("$GOOGLE/off").trimEnd(), "${unit.has("$GOOGLE/count")}")).containsExactly("reboot,shell,lumen-ota-stuck", "1 _b build 1", "false").inOrder()
        boot()
        gate("escape")
        assertThat(restart).isEmpty()
        assertThat(disk.partition("super").contentEquals(sup) && disk.partition("misc").contentEquals(misc)).isTrue()
    }

    /** The gate judges a new version first, and the one before has its Google services as it had them. */
    @Test fun `a new version that does not start with Google services is taken back with them`() = on {
        boot()
        update("two")
        boot()
        unit.write("$GOOGLE/count", "1 _a\n")
        gate("watch")
        assertThat(restart).isEqualTo(BACK)
        assertThat(unit.has("$GOOGLE/off")).isFalse()
        boot()
        assertThat(listOf(runs, ota)).containsExactly("one", "rolledback").inOrder()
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

    private companion object {
        const val IMAGE = "release/ota/image"
        const val BACK = "reboot,shell,lumen-ota-rollback"
        const val GOOGLE = "/data/lumen/gapps_state"
    }
}
