// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.imageanswers

/**
 * The free disk in MiB that a host has to have for one image: the trees, the archive and two images, of which more than 10 GiB were seen at a time. The first step
 * of an image asks for it, and the image workflow before it gives a job its place. packaging-tasks compiles this file too.
 */
const val IMAGE_DISK_MIB = 14336L
