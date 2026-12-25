#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""image_tree.py: the names and the files of a finished system image, erofs by dump.erofs or ext4 by debugfs (both read only, no
mount), for image_policy.py, check_finished.py and tools/release/build_info.py."""
import os
import re
import stat
import subprocess
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import ota_conf  # noqa: E402
from erofs_ls import erofs_nodes  # noqa: E402

SMALL = 1 << 20   # a file of /etc or a property file up to this length is kept, because more than one check reads it


class Image:
    """kinds: {path: "file", "dir", "link" or "other"} of everything but the root. files: {path: its number} of the regular
    files. A path has no leading slash."""

    def __init__(self, path, nodes):
        self.path, self.kinds, self.files, self._kept = path, {}, {}, {}
        for name, kind, number in nodes:
            self.kinds[name] = kind
            if kind == "file":
                self.files[name] = number

    def read(self, name):
        if name in self._kept:
            return self._kept[name]
        data = self._content(name)
        if len(data) <= SMALL and ("/etc/" in name or name.endswith(".prop")):
            self._kept[name] = data
        return data

    def text(self, name):
        return self.read(name).decode("utf-8", "replace") if name in self.files else None

    def props(self):
        """the properties that are in force: of system, system_ext and product, and a later file wins"""
        out = {}
        for name in (x.lstrip("/") for x in ota_conf.PROP_FILES):
            if name in self.files:
                out.update(ota_conf.props_text(self.read(name)))
        return out

    def under(self, *parts):
        """the files below any folder of these names in /system and the partitions that lie in it"""
        roots = tuple("system/%s%s/" % (p, part) for p in ("", "product/", "system_ext/") for part in parts)
        return sorted(n for n in self.files if n.startswith(roots))


class Erofs(Image):
    def __init__(self, path, tool):
        self.tool = tool
        super().__init__(path, erofs_nodes(path, tool))

    def _content(self, name):
        r = subprocess.run([self.tool, "--cat", "--nid=%d" % self.files[name], self.path], capture_output=True)
        if r.returncode:
            raise RuntimeError("dump.erofs cannot read /%s" % name)
        return r.stdout


class Ext4(Image):
    # `ls -p` of debugfs: /inode/mode/uid/gid/name/size/, without a size for a directory
    LINE = re.compile(r"/(\d+)/([0-7]{6})/\d+/\d+/(.*)/\d*/")
    KINDS = {stat.S_IFREG: "file", stat.S_IFDIR: "dir", stat.S_IFLNK: "link"}

    def __init__(self, path, tool):
        self.tool = tool
        super().__init__(path, self._nodes(path))

    def _run(self, args, path, commands=None):
        # without this word debugfs hands its answer to a pager
        r = subprocess.run([self.tool] + args + [path], capture_output=True, input=commands, env=dict(os.environ, DEBUGFS_PAGER="__none__"))
        said = [x for x in r.stderr.decode("utf-8", "replace").splitlines() if x.strip() and not x.startswith("debugfs ")]   # its version
        if r.returncode or said:   # it ends with 0 also after an error
            raise RuntimeError("debugfs cannot read %s: %s" % (path, " ".join(said)[:200] or "code %d" % r.returncode))
        return r.stdout

    def _nodes(self, path):
        level = {2: ""}   # the root of every ext4 file system
        while level:
            answer = self._run(["-f", "-"], path, "".join("ls -p <%d>\n" % n for n in level).encode()).decode("utf-8", "surrogateescape")
            here, following, seen = None, {}, set()
            for line in answer.splitlines():
                m = re.fullmatch(r"debugfs: ls -p <(\d+)>", line)
                if m:
                    here = level[int(m.group(1))]
                    seen.add(int(m.group(1)))
                    continue
                m = self.LINE.fullmatch(line)
                if not m or here is None:
                    if line.strip():
                        raise RuntimeError("debugfs: unexpected line %r" % line[:200])
                    continue
                number, mode, name = int(m.group(1)), int(m.group(2), 8), m.group(3)
                if number == 0 or name in (".", ".."):   # 0 is an entry that is free, as all of lost+found
                    continue
                child, kind = (here + "/" + name).lstrip("/"), self.KINDS.get(stat.S_IFMT(mode), "other")
                if kind == "dir":
                    following[number] = child
                yield child, kind, number
            if seen != set(level):
                raise RuntimeError("debugfs did not answer for %d directories" % len(set(level) - seen))
            level = following

    def _content(self, name):
        return self._run(["-R", "cat <%d>" % self.files[name]], self.path)


def file_system(path):
    """erofs, ext4 or None, by the magic number of its superblock"""
    with open(path, "rb") as f:
        f.seek(1024)
        head = f.read(64)
    return "erofs" if head[:4] == b"\xe2\xe1\xf5\xe0" else "ext4" if head[56:58] == b"\x53\xef" else None


def open_image(path, dump=None):
    """dump: the dump.erofs of the caller, any other program is looked for by ota_conf.tool"""
    kind = file_system(path)
    if kind is None:
        raise RuntimeError("%s is neither erofs nor ext4" % path)
    return Erofs(path, dump or ota_conf.tool("dump.erofs")) if kind == "erofs" else Ext4(path, ota_conf.tool("debugfs"))
