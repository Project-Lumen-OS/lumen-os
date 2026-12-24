// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.tracks.resume

import java.time.Instant

/** Private, canonical JSON v2: only statically named fields and validated ASCII tokens. */
internal object JournalCodec {
    const val MAX_BYTES = 8192
    private val field = Regex("""  "([a-z0-9_]+)": ("[A-Za-z0-9._:+-]+"|null|2|true),?""")

    fun encode(s: JournalState): String {
        fun quoted(value: Any?): String = if (value == null) "null" else "\"$value\""
        val f = linkedMapOf("version" to "2", "dry_run" to "true")
        fun set(key: String, value: Any?) { f[key] = quoted(value) }
        set("commit_sha", s.key.commitSha)
        set("inputs_sha256", s.key.inputsSha256)
        set("model", s.key.model)
        set("stock_version", s.key.stockVersion)
        set("mode", s.key.mode)
        set("tag", s.key.tag)
        set("updated_at_utc", s.updatedAt)
        set("status", s.status)
        set("last_confirmed_step", s.lastConfirmedStep)
        set("lease_worker", s.lease?.worker)
        set("lease_token", s.lease?.token)
        set("lease_expires_at_utc", s.lease?.expiresAt)
        set("apk_id", s.apk?.id)
        set("apk_sha256", s.apk?.sha)
        set("image_id", s.image?.id)
        set("image_sha256", s.image?.sha)
        set("image_input_apk_sha256", s.image?.apkSha)
        for ((key, receipt) in listOf("sign" to s.sign, "tag" to s.tag, "publish" to s.publish)) {
            set("${key}_simulation_id", receipt?.reservation?.id)
            set("${key}_simulation_image_sha256", receipt?.reservation?.imageSha256)
            set("${key}_simulation_state", receipt?.let { if (it.confirmed) "CONFIRMED" else "PENDING" })
        }
        return f.entries.joinToString(",\n", "{\n", "\n}\n") { (key, value) -> "  \"$key\": $value" }
    }

    fun decode(text: String): JournalState {
        val lines = text.split('\n')
        require(lines.first() == "{" && lines.takeLast(2) == listOf("}", ""))
        val fields = mutableMapOf<String, String>()
        for (line in lines.drop(1).dropLast(2)) {
            val (key, value) = requireNotNull(field.matchEntire(line)).destructured
            require(fields.put(key, value) == null)
        }
        fun optional(key: String): String? {
            val raw = fields.getValue(key)
            if (raw == "null") return null
            require(raw.startsWith('"') && raw.endsWith('"'))
            return raw.substring(1, raw.length - 1)
        }
        fun get(key: String): String = requireNotNull(optional(key))
        fun receipt(key: String, kind: Simulation): Receipt? = optional("${key}_simulation_id")?.let { id ->
            val phase = get("${key}_simulation_state")
            require(phase == "CONFIRMED" || phase == "PENDING")
            Receipt(LocalReservation(kind, id, get("${key}_simulation_image_sha256")), phase == "CONFIRMED")
        }
        val state = JournalState(
            key = RunKey(get("commit_sha"), get("inputs_sha256"), get("model"), get("stock_version"), get("mode"), get("tag")),
            updatedAt = Instant.parse(get("updated_at_utc")),
            status = Status.valueOf(get("status")),
            lease = optional("lease_worker")?.let { Lease(it, get("lease_token"), Instant.parse(get("lease_expires_at_utc"))) },
            apk = optional("apk_id")?.let { Artifact(ArtifactKind.APK, it, get("apk_sha256"), null) },
            image = optional("image_id")?.let {
                Artifact(ArtifactKind.IMAGE, it, get("image_sha256"), get("image_input_apk_sha256"))
            },
            sign = receipt("sign", Simulation.SIGN),
            tag = receipt("tag", Simulation.TAG),
            publish = receipt("publish", Simulation.PUBLISH),
        )
        // Reject unknown/partial schemas, noncanonical time, and invalid version/flag/separators.
        require(encode(state) == text)
        return state
    }
}
