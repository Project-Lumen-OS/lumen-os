// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.netapi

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
    override fun read(): Map<String, String> = values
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
}
