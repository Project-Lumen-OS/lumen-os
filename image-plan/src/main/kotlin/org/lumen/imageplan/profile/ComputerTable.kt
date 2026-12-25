// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.profile

import org.lumen.imageplan.PyText

/**
 * What the installer for a computer knows about its projector. It goes out with the releases of that one model, so it cannot look into the checkout and carries this file.
 * There is one such model at most among [models], the one whose status in the table [installer] is `computer_only`.
 */
internal class ComputerTable(models: List<TreeModel>) {
    private val model = models.filter { it[TreeModel.INSTALLER, "status"] == ONLY }.also { all ->
        if (all.size > 1) throw TreeRefused(all[1].own.file, "[${TreeModel.INSTALLER}] status $ONLY, and the installer for a computer is the one of ${all[0].id}")
    }.singleOrNull()

    /** The words of [key] in [table] as `VERSION:what follows`, the version in the way XGIMI writes it. */
    private fun versions(model: TreeModel, table: String, key: String): Map<String, String> =
        PyText.words(model.need(table, key)).associate { "V" + it.substringBefore(':').removePrefix("v") to it.substringAfter(':') }

    private fun rows(model: TreeModel): List<Pair<String, String>> {
        fun device(key: String) = model.need(TreeModel.DEVICE, key)
        fun refuse(what: String): Nothing = throw TreeRefused(model.own.file, what)
        val certificate = PyText.words(model.need(CATALOG, "certs")).first()
        if (!certificate.startsWith(FOLDER)) refuse("[$CATALOG] certs: the installer for a computer carries $certificate, so it lies below $FOLDER")
        val (files, sums) = versions(model, CATALOG, "restore_files") to versions(model, TreeModel.INSTALLER, "restore_md5")
        if (files.keys != sums.keys) refuse("[${TreeModel.INSTALLER}] restore_md5 is about ${sums.keys}, and [$CATALOG] restore_files about ${files.keys}")
        val space = device("prop_namespace")
        return listOf(
            "NAME" to device("name"), "MODEL" to model.codes.first(), "BOARD" to device("hardware"), "FB_PRODUCT" to device("fastboot_product"), "VENDOR_OK" to device("vendor_firmware"),
            "CERT" to certificate.removePrefix(FOLDER), "IMAGE_TOKEN" to model.need(TreeModel.FACTS, "slug"), "IMAGE_FS" to device("image_fs"),
            "VERSION_PROP" to "$space.version", "LUMEN_PROP" to "$space.device ${device("installer_id")}",
            "LOGICAL" to model.need(TreeModel.INSTALLER, "logical"), "SUPER_RESERVE" to model.need(TreeModel.INSTALLER, "super_reserve"),
            "RESTORE_BIN" to PyText.words(model.need(CATALOG, "restore_file")).first(), "RESTORE_MD5" to sums.entries.joinToString(" ") { (version, sum) -> "$sum:$version" },
            "RESTORE_URL" to files.entries.joinToString(" ") { (version, file) -> "$version:${file.substringAfter(':')}" },
        )
    }

    /** The file by its name in the checkout, none if no model needs a computer. */
    fun all(): Map<String, String> = model?.let { mapOf(FILE to HEAD + rows(it).joinToString("") { (key, value) -> "$key=$value\n" }) }.orEmpty()

    companion object {
        const val FILE = "installer/lib/projector.conf"
        private const val ONLY = "computer_only"
        private const val CATALOG = "catalog"
        private const val FOLDER = "installer/"
        private const val HEAD = "# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0\n# ${AppTables.NOTE}\n"
    }
}
