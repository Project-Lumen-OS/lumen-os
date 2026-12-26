/* SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0 */
/* gmsprops_check FILE...: checks Google sign-in helper data files exactly as the projector reads them and prints
 * the processes and the property table (DroidGuard's extras included). Run it on every data file before it is
 * signed and published (IdentityTest runs it on the image copy). Exit 1 when any file is refused. Host tool. */
#include <stdio.h>
#include <stdlib.h>

#include "gmsprops_conf.h"

int main(int argc, char **argv) {
    static char buf[GP_FILE_MAX + 2];
    static struct gp_table t;
    int bad = 0;
    for (int a = 1; a < argc; a++) {
        FILE *f = fopen(argv[a], "rb");
        if (!f) { printf("%s: cannot open\n", argv[a]); bad = 1; continue; }
        size_t n = fread(buf, 1, sizeof(buf), f);
        fclose(f);
        char err[128];
        if (gp_parse(buf, n, &t, err, sizeof(err))) { printf("%s: REFUSED: %s\n", argv[a], err); bad = 1; continue; }
        printf("%s: ok, serial %ld, %d properties%s\n", argv[a], t.serial, t.count, t.count ? "" : " (changes nothing)");
        for (int p = 0; p < GP_NPROC; p++)
            if (t.procs & (1u << p)) printf("  process %s%s\n", GP_PROCS[p], p == GP_DROIDGUARD ? " (+3 extras)" : "");
        for (int i = 0; i < t.count; i++) printf("  %s=%s\n", t.items[i].name, t.items[i].value);
    }
    return bad || argc < 2;
}
