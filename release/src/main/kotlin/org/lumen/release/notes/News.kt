// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.notes

import org.lumen.ci.imagerun.ImageForm
import org.lumen.ci.imagerun.Kind
import org.lumen.imageplan.Registry
import org.lumen.models.Models
import org.lumen.release.Guides
import org.lumen.release.Wave
import org.lumen.release.need

/**
 * A question before images are made, a part of `releaseKnown`: whether a beta has something to say to the users of each of its models. Right behind a release nothing is new for its models, and that is no
 * fault of the tree. It is one of a press that names them again.
 */
internal class News(private val registry: Registry, private val models: Models, private val guides: Guides, private val file: (commit: String, name: String) -> String?) {
    /** Refuses the form [raw] of a beta if it has a model for which nothing is new at [commit]. */
    fun check(raw: String, commit: String) {
        // The step behind this one says what is wrong with a form, and what an earlier run has begun was asked then.
        val form = try { ImageForm.read(raw, registry) } catch (_: IllegalArgumentException) { return }
        if (form.kind != Kind.BETA || form.images != null) return
        val wave = Wave.read(file(commit, Wave.FILE) ?: return)
        val notes = Notes.read(file(commit, Notes.FILE) ?: return, models, wave, guides)
        // A model that somebody holds back is left out anyway.
        val (told, silent) = form.declared(registry).mapNotNull { wave[it.id] }.filter { it.decision != null }.partition { it.last == null || notes.of(it).isNotEmpty() }
        need(silent.isEmpty()) {
            "Nothing is new for ${silent.joinToString(", ") { "${it.model} since ${it.last}" }}. " +
                if (told.isEmpty()) "What such a beta brings has to stand in ${Notes.FILE} first" else "Press again with the models ${told.joinToString(" ") { it.model }}, or write into ${Notes.FILE} what is new for the others"
        }
    }
}
