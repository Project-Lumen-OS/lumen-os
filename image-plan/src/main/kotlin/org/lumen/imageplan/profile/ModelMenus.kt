// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.profile

import org.lumen.imageplan.ProjectorMenu
import org.lumen.models.Model
import org.lumen.models.ModelRefused

/** The menu of each model, read once. [read] gives a file of the checkout. */
internal class ModelMenus(private val read: (String) -> String?) {
    private val known = HashMap<String, ProjectorMenu.Rows?>()

    /** Null for a model that has no menu of its own. */
    fun of(model: Model): ProjectorMenu.Rows? = known.getOrPut(model.id) {
        val own = "devices/${model.id}/menu.json"
        if (read(own) == null) null else ProjectorMenu.rows(own) { name -> (read(name) ?: throw ModelRefused(name, "is not there")).encodeToByteArray() }
    }
}
