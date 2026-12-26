// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.imageanswers

/**
 * The free disk in MiB that a host has to have for one image: the trees, the archive and two images, of which more than 10 GiB were seen at a time. The first step
 * of an image asks for it, and the image workflow before it gives a job its place. packaging-tasks compiles this file too.
 */
const val IMAGE_DISK_MIB = 14336L

/** The same for a place that has nothing but the images and what lies between their steps, such as a tmpfs. The tree of the base and the packages are elsewhere then. Up to 5.8 GiB were seen. */
const val IMAGE_APART_MIB = 7168L
