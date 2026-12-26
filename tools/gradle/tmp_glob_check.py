#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""tmp_glob_check.py: no shell script globs a path under a mktemp dir it never checked.

A failed `X=$(mktemp -d ...)` leaves X empty, so "$X/dev/"* turns into /dev/* (endless character devices) and
chmod "$X/bin/"* into /bin/*. A mktemp line counts as checked when it has `||`, when the script ran `set -e` before
it at top level, or when the next line is `: "${X:?...}"`.
  python3 -B tools/gradle/tmp_glob_check.py [ROOT]      exit 0 when clean, else one line per hit
"""
import re
import subprocess
import sys

MKTEMP = re.compile(r'^(\s*)(?:local\s+|export\s+)?([A-Za-z_]\w*)=\$\(mktemp\b')
SET_E = re.compile(r'^set\s+-\w*e')
GLOB = re.compile(r'"?\$\{?([A-Za-z_]\w*)\}?(?:/[^"\s*;|&)]*)?"?/?"?\*')


def unchecked_vars(lines):
    out, set_e = {}, False
    for i, line in enumerate(lines):
        if SET_E.match(line):
            set_e = True
        m = MKTEMP.match(line)
        if not m:
            continue
        indent, var = m.groups()
        nxt = lines[i + 1] if i + 1 < len(lines) else ''
        ok = '||' in line or (set_e and not indent) or nxt.strip().startswith(': "${%s:?' % var)
        if not ok:
            out.setdefault(var, i + 1)
    return out


def hits(path, text):
    lines = text.split('\n')
    bad = unchecked_vars(lines)
    for i, line in enumerate(lines):
        if line.lstrip().startswith('#'):
            continue
        for m in GLOB.finditer(line):
            if m.group(1) in bad:
                yield '%s:%d: glob on %s from the unchecked mktemp at line %d' % (path, i + 1, m.group(1), bad[m.group(1)])


def main(root):
    files = subprocess.run(['git', '-C', root, 'ls-files', '*.sh', '*.bash'], capture_output=True, text=True,
                           check=True).stdout.split()
    found = [h for f in files for h in hits(f, open('%s/%s' % (root, f), errors='replace').read())]
    print('\n'.join(found) if found else 'tmp_glob_check: clean (%d scripts)' % len(files))
    return 1 if found else 0


if __name__ == '__main__':
    sys.exit(main(sys.argv[1] if len(sys.argv) > 1 else '.'))
