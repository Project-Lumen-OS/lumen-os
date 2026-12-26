// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ota.start

import java.nio.ByteBuffer
import java.nio.ByteOrder.LITTLE_ENDIAN
import java.nio.file.Path
import java.util.zip.CRC32
import kotlin.io.path.exists
import kotlin.io.path.readBytes
import kotlin.io.path.writeBytes
import org.lumen.shell.Answer
import org.lumen.shell.done
import org.lumen.shell.say

/** What becomes of an update after its restart: written beside the old system, then merged into it. The numbers are those of the HAL. */
enum class Merge { NONE, UNKNOWN, SNAPSHOTTED, MERGING, CANCELLED }

/** What goes wrong with one call of the boot HAL. */
enum class Fault { REFUSED, ONE_LINE_MORE, OTHER_WORDS, NOT_DONE, DONE_WITH_OTHER_WORDS }

/**
 * The boot HAL of a projector and its bootloader. Both have the state of the two halves in [misc], in the form of AOSP (bootloader_control, 32 bytes at 0x800 with their
 * checksum), so it lasts from one start to the next. A script asks the HAL by `bootctl` of AOSP ([bootctl]) or by `service call` ([service]), whose answers are those of a Z9X.
 */
class BootHal(private val misc: Path, private val running: () -> Int?) {
    /** The calls that came through, by their names in bootctl: `set-active-boot-slot 0`. */
    val calls = mutableListOf<String>()
    val faults = mutableMapOf<String, Fault>()
    /** Every call of this HAL fails. */
    var broken = false
    /** There is no HAL. */
    var gone = false
    /** Only `service call` does not find it. */
    var noService = false
    /** It never answers, and the time limit of the script ends each call. */
    var hangs = false
    /** The half that the HAL takes for the running one, if it is wrong about it. */
    var mistaken: Int? = null
    /** What bootctl says to a call, in place of the HAL. */
    val said = mutableMapOf<String, Answer>()

    /** Half a or b: its priority, the tries that are left, and 1 if it is marked successful. */
    private data class Half(val priority: Int, val tries: Int, val marked: Boolean) {
        constructor(text: String) : this(text.split('/').map { it.toInt() })
        private constructor(all: List<Int>) : this(all[0], all[1], all[2] == 1)
        override fun toString() = "$priority/$tries/${if (marked) 1 else 0}"
    }
    private class State(val halves: List<Half>, val merge: Merge)

    private fun read(): State? {
        val block = ByteBuffer.wrap(misc.readBytes().copyOfRange(AT, AT + SIZE)).order(LITTLE_ENDIAN)
        if (block.getInt(4) != MAGIC || block.getInt(28) != checksum(block.array())) return null
        return State(listOf(12, 14).map { at -> (block.get(at).toInt() and 0xff).let { Half(it and 15, it shr 4 and 7, it shr 7 == 1) } }, Merge.entries[block.getShort(9).toInt() shr 6 and 7])
    }

    private fun write(state: State) {
        val block = ByteBuffer.allocate(SIZE).order(LITTLE_ENDIAN).putInt(4, MAGIC).put(8, 1).putShort(9, (2 or (state.merge.ordinal shl 6)).toShort())
        state.halves.forEachIndexed { i, half -> block.put(12 + 2 * i, (half.priority or (half.tries shl 4) or (if (half.marked) 128 else 0)).toByte()) }
        block.putInt(28, checksum(block.array()))
        val all = if (misc.exists()) misc.readBytes() else ByteArray(2 * AT)
        misc.writeBytes(all.also { block.array().copyInto(it, AT) })
    }

    private fun checksum(block: ByteArray) = CRC32().apply { update(block, 0, 28) }.value.toInt()

    /** Somebody else than the scripts changes a half ("14/2/1") or the merge: update_engine, vold, a loss of power. */
    fun change(a: String? = null, b: String? = null, merge: Merge? = null) {
        val old = if (misc.exists()) checkNotNull(read()) else State(List(2) { Half(0, 0, false) }, Merge.NONE)
        write(State(listOf(a, b).mapIndexed { i, new -> new?.let { Half(it) } ?: old.halves[i] }, merge ?: old.merge))
    }

    /** `a=15/2/1 b=14/3/0 NONE` */
    override fun toString(): String = read()?.run { "a=${halves[0]} b=${halves[1]} $merge" } ?: "no valid block"

    /** The checksum in misc is wrong. */
    fun spoil() = misc.writeBytes(misc.readBytes().also { it[AT + 28]++ })

    /** The bootloader takes the half with the highest priority, and a try of one that is not marked. Null if none can start. */
    fun start(): Int? {
        val state = checkNotNull(read())
        val (at, half) = state.halves.withIndex().filter { it.value.priority > 0 && (it.value.marked || it.value.tries > 0) }
            .maxWithOrNull(compareBy({ it.value.priority }, { it.value.marked }, { it.value.tries })) ?: return null
        if (!half.marked) write(State(state.halves.toMutableList().also { it[at] = half.copy(tries = half.tries - 1) }, state.merge))
        return at
    }

    /** What libboot_control does and answers: a number, yes or no, a word of the merge, Unit for something done, null for an error. */
    private fun ask(verb: String, slot: Int?): Any? {
        val fault = faults[verb]
        if (broken || fault == Fault.REFUSED) return null
        val state = read() ?: return null
        val now = mistaken ?: running() ?: return null
        fun change(does: (Int, Half) -> Half) { if (fault != Fault.NOT_DONE) write(State(state.halves.mapIndexed(does), state.merge)) }
        return when (verb) {
            "get-current-slot" -> now
            "get-active-boot-slot" -> if (state.halves[1 - now].priority > state.halves[now].priority) 1 - now else now
            "is-slot-bootable" -> state.halves[slot!!].tries != 0
            "is-slot-marked-successful" -> state.halves[slot!!].run { marked && tries != 0 }
            "get-snapshot-merge-status" -> state.merge
            "mark-boot-successful" -> change { at, half -> if (at == now) half.copy(tries = 1, marked = true) else half }
            "set-active-boot-slot" -> change { at, half -> if (at == slot) half.copy(priority = 15, tries = 6) else half.copy(priority = minOf(half.priority, 14)) }
            else -> error("no script asks for $verb")
        }
    }

    /** `bootctl VERB [SLOT]` (system/extras/bootctl): yes is "1" with exit 0, no is "0" with exit 70, and so is the exit of an error. */
    fun bootctl(args: List<String>): Answer {
        val verb = args[0]
        if (hangs) return Answer(124)
        calls += args.joinToString(" ")
        said[verb]?.let { return it }
        if (gone) return Answer(70, err = "Failed to get bootctl module.\n")
        if (faults[verb] == Fault.OTHER_WORDS) return say("maybe")
        val answer = when (val it = ask(verb, args.getOrNull(1)?.toInt())) {
            null -> Answer(70, err = if (read() == null) "Error: bootloader_control in misc is invalid\n" else "Error calling $verb\n")
            is Boolean -> if (it) say("1") else Answer(70, "0\n")
            is Unit -> if (faults[verb] == Fault.DONE_WITH_OTHER_WORDS) say("Done.") else done
            else -> say("$it".lowercase())
        }
        return if (faults[verb] == Fault.ONE_LINE_MORE) Answer(answer.exit, answer.out + "W libboot_control: misc read twice\n") else answer
    }

    /** `service call android.hardware.boot.IBootControl/default CODE [i32 SLOT]`: one line with the parcel, as it was measured. */
    fun service(args: List<String>): Answer {
        check(args.take(2) == listOf("call", HAL) && (args.size == 3 || args.size == 5 && args[3] == "i32")) { "service $args" }
        val verb = CODES.getValue(args[2])
        if (hangs) return Answer(124)
        if (gone || noService) return Answer(10, "service: Service $HAL does not exist\n")
        calls += (listOf(verb) + args.drop(4)).joinToString(" ")
        when (faults[verb]) {
            Fault.ONE_LINE_MORE -> return say("Result: Parcel(\n\t0x00000000: 00000000 00000001 00000000 00000000 '................'\n)")
            Fault.OTHER_WORDS -> return say("Result: Parcel(Error: 0xffffffe0 \"Broken pipe\")")
            else -> {}
        }
        fun value(number: Int) = "\t00000000 %08x   '........'".format(number)
        return say("Result: Parcel(" + when (val it = ask(verb, args.getOrNull(4)?.toInt())) {
            null -> "\tfffffff8 fffffffe 00000000   '............'"
            is Boolean -> value(if (it) 1 else 0)
            is Merge -> value(it.ordinal)
            is Int -> value(it)
            else -> if (faults[verb] == Fault.DONE_WITH_OTHER_WORDS) "\t00000000 00000000 00000000   '............'" else "\t00000000    '....'"
        } + ")")
    }

    private companion object {
        const val AT = 0x800
        const val SIZE = 32
        const val MAGIC = 0x42414342
        const val HAL = "android.hardware.boot.IBootControl/default"
        /** The numbers are the order of the methods in the AIDL. */
        val CODES = mapOf("1" to "get-active-boot-slot", "2" to "get-current-slot", "4" to "get-snapshot-merge-status", "6" to "is-slot-bootable", "7" to "is-slot-marked-successful",
            "8" to "mark-boot-successful", "9" to "set-active-boot-slot")
    }
}
