/* SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0 */
/* Host stand-ins of bionic's property and log calls for test/checkin_sim.sh: properties come from the file named
 * by $GP_PROPS (name=value lines, read on every call so the simulation can change them), a set is printed, log
 * lines go to stderr as "I LumenGmsProps: ...". */
#include <stdarg.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#include "android/log.h"
#include "sys/system_properties.h"

int __system_property_get(const char *name, char *value) {
    const char *path = getenv("GP_PROPS");
    FILE *f = path ? fopen(path, "r") : NULL;
    char line[256];
    size_t n = strlen(name);
    value[0] = 0;
    if (!f) return 0;
    while (fgets(line, sizeof(line), f)) {
        if (strncmp(line, name, n) || line[n] != '=') continue;
        snprintf(value, PROP_VALUE_MAX, "%s", line + n + 1);
        value[strcspn(value, "\n")] = 0;
    }
    fclose(f);
    return (int)strlen(value);
}

int __system_property_set(const char *name, const char *value) {
    printf("setprop %s '%s'\n", name, value);
    return 0;
}

int __android_log_print(int prio, const char *tag, const char *fmt, ...) {
    va_list ap;
    fprintf(stderr, "%c %s: ", prio == ANDROID_LOG_WARN ? 'W' : prio == ANDROID_LOG_ERROR ? 'E' : 'I', tag);
    va_start(ap, fmt);
    vfprintf(stderr, fmt, ap);
    va_end(ap);
    fputc('\n', stderr);
    return 1;
}
