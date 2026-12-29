// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.netapi

import org.lumen.control.Projector

/** A projector for the router's tests: features as a model's menu names them, every call recorded. */
class FakeProjector : Projector {
    val calls = mutableListOf<String>()
    val values = linkedMapOf("picture.mode" to "standard", "picture.iris" to "f2_8", "lamp" to "7", "eye" to "off",
        "settings.temperature" to "41")
    var outcome: Projector.Outcome = Projector.Outcome.DONE
    var picture: Boolean? = false
    var vol = intArrayOf(15, 5)
    var mute: Boolean? = false
    var keyOk = true
    var volumeOk = true
    var on = true
    var current: String? = "home"
    var feats = mutableListOf(
        Projector.Feature("picture.mode", Projector.CHOICE, listOf("standard", "cinema", "game"), 0, 0),
        Projector.Feature("picture.iris", Projector.CHOICE, listOf("f2_8", "f4", "f5_5"), 0, 0),
        Projector.Feature("lamp", Projector.SLIDER, emptyList(), 1, 10),
        Projector.Feature("eye", Projector.TOGGLE, emptyList(), 0, 0),
        Projector.Feature("keystone.ak_now", Projector.ACTION, emptyList(), 0, 0),
        Projector.Feature("focus.af_now", Projector.ACTION, emptyList(), 0, 0),
        Projector.Feature("zoom", Projector.SCREEN, emptyList(), 0, 0),
        Projector.Feature("settings.temperature", Projector.INFO, emptyList(), 0, 0),
    )

    override fun info() = linkedMapOf("model" to "M0001", "name" to "Test projector", "device" to "Living room", "build" to "1.0.9")
    override fun features() = feats
    /** How often the full device read ran (GET /v1/state does it, GET /v1/status must not). */
    var reads = 0
    /** What it has and does not say. */
    val unread = linkedSetOf<String>()
    var ready = true
    override fun ready() = ready
    override fun read(): Map<String, String> { reads++; return values }
    override fun reading(): Projector.Reading = Projector.Reading(read(), unread)
    override fun set(id: String, value: String): Projector.Outcome { calls += "set $id $value"; return outcome }
    override fun run(id: String): Projector.Outcome { calls += "run $id"; return outcome }
    override fun open(id: String): Projector.Outcome { calls += "open $id"; return outcome }
    override fun key(key: String, action: String): Boolean { calls += "key $key $action"; return keyOk }
    override fun volume() = vol
    override fun setVolume(step: Int): Boolean { calls += "volume $step"; return volumeOk }
    override fun muted() = mute
    override fun awake() = on
    override fun standby(): Projector.Outcome { calls += "standby"; return outcome }
    override fun pictureOff() = picture
    override fun pictureOff(off: Boolean): Projector.Outcome { calls += "picture off $off"; return outcome }
    override fun inputs() = listOf("home", "hdmi1", "hdmi2")
    override fun input() = current
    override fun input(input: String): Projector.Outcome { calls += "input $input"; return outcome }
    override fun autofocus(): Projector.Outcome { calls += "autofocus"; return outcome }
    override fun notice(what: String, arg: String) { calls += "notice $what $arg" }

    /** The stored lens positions; null: the unit keeps none. */
    var lens: Projector.LensMemory? = null
    var lensReadable = true
    var busy: String? = null
    /** The answer of a recall (it may block to play a slow lens). */
    var recall: (Int) -> Projector.Outcome = { outcome }
    /** True: the lens calls are the interface's own defaults (a projector that never heard of lens memory). */
    var stock = false
    override fun hasLensMemory() = if (stock) super.hasLensMemory() else lens != null
    override fun lensMemory(): Projector.LensMemory? = if (stock) super.lensMemory() else if (lensReadable) lens else null
    override fun lensBusy() = if (stock) super.lensBusy() else busy
    override fun lensRecall(id: Int): Projector.Outcome {
        if (stock) return super.lensRecall(id)
        synchronized(calls) { calls += "recall $id" }
        return recall(id)
    }

    /** The signal as Core's capability answers it; null: the unit has no signal reader. */
    var sig: Map<String, Any>? = null
    override fun signal(): Map<String, Any>? = if (stock) super.signal() else sig

    /** The motors this unit steps by command. */
    var motors: Set<String> = emptySet()
    /** The answer of a lens step (it may block to play a slow motor). */
    var step: (String, String, Int) -> Projector.Outcome = { _, _, _ -> outcome }
    override fun lensMotors(): Set<String> = if (stock) super.lensMotors() else motors
    override fun lensStep(motor: String, dir: String, steps: Int): Projector.Outcome {
        if (stock) return super.lensStep(motor, dir, steps)
        synchronized(calls) { calls += "step $motor $dir $steps" }
        return step(motor, dir, steps)
    }

    /** The four corners; null: the unit has no manual keystone by corners. */
    var keystone: Projector.Corners? = null
    var cornersReadable = true
    /** How often the vendor was asked where they stand. */
    var cornerReads = 0
    override fun hasCorners() = if (stock) super.hasCorners() else keystone != null
    override fun corners(): Projector.Corners? {
        if (stock) return super.corners()
        cornerReads++
        return if (cornersReadable) keystone else null
    }
    override fun cornerStep(corner: String, dir: String, steps: Int): Projector.Outcome {
        if (stock) return super.cornerStep(corner, dir, steps)
        synchronized(calls) { calls += "corner $corner $dir $steps" }
        return step(corner, dir, steps)
    }

    companion object {
        /** A picture whose top left corner has been moved. */
        fun corners() = Projector.Corners(3840, 2160, intArrayOf(24, 3839, 3839, 0), intArrayOf(5, 0, 2159, 2159))
    }
}
