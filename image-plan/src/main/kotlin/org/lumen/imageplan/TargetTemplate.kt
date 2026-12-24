package org.lumen.imageplan

// Literal fragments statically transcribed from the pinned PolyForm generator; no invocation.
internal object TargetTemplate {
    const val head = "// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0\npackage org.lumen.updater;\n\n/**\n"
    const val docBlank = " *\n"
    const val docPrefix = " * "
    const val docSuffix = "\n"
    const val classHead = " */\nfinal class Target {\n    private Target() {}\n\n"
    const val channelPrefix = "    static final String CHANNEL = UpdateTarget.DOWNLOADS + \""
    const val channelSuffix = "/\";\n\n"
    const val buildHead = "    static final UpdateTarget SPEC = new UpdateTarget.Builder()\n"
    const val buildTail = "            .build();\n}\n"
    const val notePrefix = "            // "
    const val callPrefix = "            "
    const val downloadChannelPrefix = "CHANNEL + \""
    const val downloadChannelSuffix = "\""
    const val downloadDefaultPrefix = "UpdateTarget.DOWNLOADS + \""
    const val downloadDefaultSuffix = "\""
    val calls = mapOf(
        "props" to ".props(\"%s\")",
        "device" to ".device(\"%s\")",
        "device_from" to ".deviceFrom(\"%s\")",
        "versions" to ".versions(VersionScheme.%s)",
        "channels" to ".channels(ChannelRule.%s)",
        "default_manifest" to ".defaultManifest(%s)",
        "beta" to ".beta(\"%s\", %s)",
        "fallback_file" to ".fallbackFile(\"%s\")",
        "guide" to ".guide(UpdateTarget.PROJECT_URL + \"/blob/main/%s\")",
        "dir" to ".dir(OtaDir.%s)",
        "install" to ".install(InstallKind.%s)",
        "checks" to ".checks(InstallChecks.%s)",
        "checks_from" to ".checksFrom(\"%s\", InstallChecks.%s)",
        "dsu_handover" to ".dsuHandover(%s)",
        "hide_without_device" to ".hideWithoutDevice(%s)",
        "compressed_snapshots" to ".compressedSnapshots(%s)",
    )
}
