#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""Mutants of Lumen Home's own requests under "No contact with Lumen servers" (UrlHttp: the Gallery's photos, ArtDownload:
the art of every card, their wiring in GalleryJob / ImageLoader and the recipe): each must turn test/net red.
python3 test/net/mutate.py"""
import os, shutil, subprocess, sys, tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
APP = os.path.normpath(os.path.join(HERE, '..', '..'))
ROOT = os.path.normpath(os.path.join(APP, '..', '..'))
H = 'src/org/lumen/home/'
UH, AD, IL, GJ = H + 'photos/UrlHttp.java', H + 'img/ArtDownload.java', H + 'img/ImageLoader.java', H + 'photos/GalleryJob.java'
KEY = '            for (int i = 0; i + 1 < headers.length; i += 2) c.setRequestProperty(headers[i], headers[i + 1]);\n'

MUTANTS = [
    ('photos: the switch is not asked', UH, 'return UrlHttp.this.allowed.test(u.toString());', 'return true;'),
    ('photos: the key goes to every hop', UH, 'return ParallelDownload.request(opener, url, c -> { }, c -> {\n' + KEY + '        }, null);',
     'return ParallelDownload.request(opener, url, c -> {\n' + KEY + '        }, c -> { }, null);'),
    ('photos: no key at all', UH, 'return ParallelDownload.request(opener, url, c -> { }, c -> {\n' + KEY + '        }, null);',
     'return ParallelDownload.request(opener, url, c -> { }, c -> { }, null);'),
    ('photos: no User-Agent', UH, '            c.setRequestProperty("User-Agent", USER_AGENT);\n', ''),
    ('art: the switch is not asked at a hop', AD, '&& allowed.test(upgrade.apply(u.toString()));', ';'),
    ('art: the host of its own way is not asked', AD, 'if (!allowed.test(first)) {', 'if (false) {'),
    ('art: any scheme', AD, 'return ("http".equals(p) || "https".equals(p)) && allowed.test', 'return allowed.test'),
    ('art: no upgrade to https', AD, 'return url.regionMatches(true, 0, "http://", 0, 7) ? "https://" + url.substring(7) : url;', 'return url;'),
    ('art: the loader does not ask the switch', IL, 'ArtDownload.get(url, u -> NoContact.allows(mApp, u), TMDB,', 'ArtDownload.get(url, u -> true, TMDB,'),
    ('photos: the job does not ask the switch', GJ, 'new UrlHttp(u -> org.lumen.privacy.NoContact.allows(c, u))', 'new UrlHttp(u -> true)'),
    ('the recipe lacks the one request', 'app.layers', 'module    lumen-download\n', ''),
]


def tree(tmp):
    root = os.path.join(tmp, 'r')
    app = os.path.join(root, 'apps', 'home')
    for rel in ('src', os.path.join('test', 'net')):
        shutil.copytree(os.path.join(APP, rel), os.path.join(app, rel))
    shutil.copy(os.path.join(APP, 'app.layers'), app)
    os.symlink(os.path.join(ROOT, 'apps', 'core'), os.path.join(root, 'apps', 'core'))   # read only: the shared modules
    return app


def run(app):
    r = subprocess.run(['sh', os.path.join(app, 'test/net/run.sh')], capture_output=True, text=True)
    return r.returncode, r.stdout + r.stderr


def main():
    tmp = tempfile.mkdtemp(prefix='home_net_mut_')
    try:
        rc, out = run(tree(tmp))
    finally:
        shutil.rmtree(tmp, ignore_errors=True)
    if rc != 0:
        print('BASELINE RED: ' + out[-1200:])
        sys.exit(1)
    killed, survived, total = 0, [], 0
    for m in MUTANTS:
        name, rel, old, new = m[:4]
        total += 1
        tmp = tempfile.mkdtemp(prefix='home_net_mut_')
        try:
            app = tree(tmp)
            target = os.path.normpath(os.path.join(app, rel))
            text = open(target, encoding='utf-8').read()
            if text.count(old) != 1:
                print('BROKEN %s: anchor found %d times' % (name, text.count(old)))
                survived.append(name)
                continue
            open(target, 'w', encoding='utf-8').write(text.replace(old, new))
            rc, out = run(app)
            if rc != 0:
                killed += 1
                print('killed   %s' % name)
            else:
                survived.append(name)
                print('SURVIVED %s' % name)
        finally:
            shutil.rmtree(tmp, ignore_errors=True)
    print('home net gate mutants: %d of %d killed' % (killed, total))
    sys.exit(0 if not survived else 1)


if __name__ == '__main__':
    main()
