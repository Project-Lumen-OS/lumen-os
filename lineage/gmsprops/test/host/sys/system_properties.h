/* SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0 */
/* Host stand-in of bionic's sys/system_properties.h for test/checkin_sim.sh (host_stubs.c reads $GP_PROPS). */
#ifndef LUMEN_HOST_SYSTEM_PROPERTIES_H
#define LUMEN_HOST_SYSTEM_PROPERTIES_H

#define PROP_VALUE_MAX 92

int __system_property_get(const char *name, char *value);
int __system_property_set(const char *name, const char *value);

#endif
