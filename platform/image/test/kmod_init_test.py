#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""kmod_init_test.py: no request to the kernel module loader is lost, under a simulated init and with slow programs.

  python3 platform/image/test/kmod_init_test.py [REQUESTS]

platform/image/lumen_kmod.sh runs as init runs it: the triggers and the service come from lumen_kmod.rc itself, and init here
does what Android's does (system/core/init): one queue of property changes, one command at a time, `start` of a service that
runs is ignored, a oneshot that ended is "stopped". Every program that the loader starts takes 8 to 15 ms, as on a projector.
Requests come one after the other like Core's, each at another moment after the answer before it, 0 to 60 ms, so that many of
them meet a loader that is just ending. A request is lost when init has nothing left to do and there is no answer.

1. the images as they are: none is lost, each one is served once;
2. a planted fault, the rc without its mark for a request that came too late: requests are lost, so this test can see it;
3. the same rc, and a request without an answer is set again after half a second, as Core does it: each one is answered;
4. a loader that cannot run is not started without end.

KMOD_LOADER_SCRIPT and KMOD_LOADER_RC take the place of the two files, KMOD_SH=<host mksh> runs the loader with Android's
shell, KMOD_ONLY=1 runs only the first part. Exit 0 green, 1 red.
"""
import os
import random
import re
import shutil
import subprocess
import sys
import tempfile
import time
from collections import deque
from concurrent.futures import ThreadPoolExecutor

G = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", "..", ".."))
SCRIPT = os.environ.get("KMOD_LOADER_SCRIPT") or os.path.join(G, "platform/image/lumen_kmod.sh")
RC = os.environ.get("KMOD_LOADER_RC") or os.path.join(G, "platform/image/lumen_kmod.rc")
REQUESTS = int(sys.argv[1]) if len(sys.argv) > 1 else 520
UNITS = 10                      # projectors at a time, each with its own init
REQ, DONE, STATE = "sys.lumen.kmod.req", "sys.lumen.kmod.done", "init.svc.lumen_kmod"
AGAIN_S = 0.5                   # KernelModules.AGAIN_MS
LATEST_S = 0.060                # Core looks for an answer every 50 ms and writes the files of the next request
HANG_S = 60.0                   # only ends a hang
CORE = "/data/user/0/org.lumen.projector"
BANNER = "Linux version 5.15.0-test (a@b) #1 SMP PREEMPT"
# what the loader starts for these requests; a shell's own commands are no programs
PROGRAMS = "cat cut grep head ls mkdir mv rm sed sort stat tail touch wc".split()


def rc_parse(text):
    """The actions [(triggers, commands)] on properties and the command line of the service."""
    actions, argv, cur = [], None, None
    for line in text.splitlines():
        w = line.split()
        if not w or w[0].startswith("#"):
            continue
        if w[0] == "on":
            cur = []
            if w[1].startswith("property:"):
                pairs = [t[len("property:"):].split("=", 1) for t in w[1:] if t != "&&"]
                actions.append((pairs, cur))
        elif w[0] == "service":
            if w[1] != "lumen_kmod":
                raise SystemExit("FAIL a service that this test does not know: " + w[1])
            argv, cur = w[2:], None
        elif cur is not None:
            cur.append(w)
    return actions, argv


class Unit:
    """One projector: its properties, its init and the client that asks like Core."""

    def __init__(self, top, seed, script, rc, again):
        self.top, self.again = top, again
        self.rnd = random.Random(seed)
        self.root, self.props, self.bin = (os.path.join(top, d) for d in ("root", "props", "bin"))
        self.actions, argv = rc_parse(rc)
        if argv != ["/system/bin/sh", "/system/etc/lumen/lumen_kmod.sh"]:
            raise SystemExit("FAIL the service of the rc is %s" % argv)
        self.argv = [os.environ.get("KMOD_SH") or "sh", script]
        self.events, self.commands = deque(), deque()
        self.child, self.starts, self.answers = None, 0, {}
        self.folder = self.root + CORE + "/files/lumen_kmod"
        self.files()
        self.env = dict(os.environ, LUMEN_KMOD_ROOT=self.root, PATH=self.bin + ":" + os.environ["PATH"], LC_ALL="C")
        self.fifo = os.open(top + "/events", os.O_RDWR | os.O_NONBLOCK)
        self.rest = b""

    def files(self):
        for d in ("proc/sys/kernel/random", "dev/lumen_kmod", "data/lumen/kmod", "data/system", "system/etc/lumen", "sys/fs/pstore",
                  "sys/module/lumen_hdr/parameters"):
            os.makedirs(os.path.join(self.root, d))
        for d in (self.props, self.bin, self.folder):
            os.makedirs(d)
        os.mkfifo(self.top + "/events")
        sha = "a" * 64
        for name, text in {
                "proc/version": BANNER + "\n", "proc/sys/kernel/modules_disabled": "0\n", "dev/kmsg": "",
                "proc/sys/kernel/random/boot_id": "11111111-1111-1111-1111-111111111111\n",
                "proc/modules": "lumen_hdr 16384 0 - Live 0x0 (OE)\n", "dev/lumen_kmod/state": "lumen_hdr %s\n" % sha,
                "sys/module/lumen_hdr/parameters/mode": "0", "system/etc/lumen/kprofiles.tsv": "kernel\tktest\t%s\n" % BANNER,
                "data/system/packages.list": "org.lumen.projector %d 0 %s platform:targetSdkVersion=34 3003 0 34\n" % (os.getuid(), CORE),
        }.items():
            with open(os.path.join(self.root, name), "w") as f:
                f.write(text)
        for n, name in enumerate(PROGRAMS):
            real = shutil.which(name)
            if real:
                self.program(name, 'exec %s "$@"' % real, 8 + n % 8, 0)
        # a program links first and is taken down last: half of its time lies behind what it does
        self.program("getprop", 'cat "%s/$1" 2>/dev/null || :' % self.props, 6, 6)
        self.program("setprop", 'printf %%s "$2" > "%s/.$1.$$" && mv "%s/.$1.$$" "%s/$1" && printf \'%%s\\t%%s\\n\' "$1" "$2" > "%s/events"'
                     % (self.props, self.props, self.props, self.top), 6, 6)

    def program(self, name, does, before, after):
        """A program of the projector: a shell script with the host's own PATH that takes its time."""
        path = os.path.join(self.bin, name)
        nap = "%s 0.%03d\n"
        with open(path, "w") as f:
            f.write("#!/bin/sh\nPATH=%s\n" % os.environ["PATH"] + nap % (SLEEP, before) + does + "\n" + (nap % (SLEEP, after) if after else ""))
        os.chmod(path, 0o755)

    # ---- the property service

    def get(self, name):
        try:
            with open(os.path.join(self.props, name)) as f:
                return f.read()
        except FileNotFoundError:
            return ""

    def set(self, name, value):
        path = os.path.join(self.props, name)
        with open(path + ".new", "w") as f:
            f.write(value)
        os.rename(path + ".new", path)
        self.events.append((name, value))

    def hear(self):
        """What the loader has set since the last look, in its order."""
        try:
            while True:
                part = os.read(self.fifo, 65536)
                if not part:
                    break
                self.rest += part
        except BlockingIOError:
            pass
        *lines, self.rest = self.rest.split(b"\n")
        for line in lines:
            name, _, value = line.decode().partition("\t")
            self.events.append((name, value))
            if name == DONE:
                self.answers[value.split(" ")[0]] = self.answers.get(value.split(" ")[0], 0) + 1
        return bool(lines)

    # ---- init

    def fires(self, triggers, name, value):
        found = False
        for want, to in triggers:
            if want == name:
                if to not in ("*", value):
                    return False
                found = True
            else:
                now = self.get(want)
                if not (now if to == "*" else now == to):
                    return False
        return found

    def turn(self):
        """One turn of init's loop; False when it had nothing to do."""
        busy = self.hear()
        if self.child is not None and self.child.poll() is not None:
            self.hear()                                   # what it set before it ended came first
            self.child = None
            self.set(STATE, "stopped")
            return True
        while not self.commands and self.events:
            name, value = self.events.popleft()
            for triggers, commands in self.actions:
                if self.fires(triggers, name, value):
                    self.commands.extend(commands)
        if not self.commands:
            return busy
        w = self.commands.popleft()
        if w == ["start", "lumen_kmod"]:
            if self.child is None:
                self.starts += 1
                self.child = subprocess.Popen(self.argv, env=self.env, stdin=subprocess.DEVNULL)
                self.set(STATE, "running")
        elif w[0] == "setprop" and len(w) == 3:
            self.set(w[1], w[2])
        else:
            raise SystemExit("FAIL a command that this init does not know: " + " ".join(w))
        return True

    def quiet(self):
        return self.child is None and not self.events and not self.commands

    # ---- the client

    def ask(self, n):
        value = str(n)
        req = "%s-t%d" % ("param" if n % 2 else "state", n)
        lines = ["req " + req, "core 100", "profile ktest", "mode user"] + (["param lumen_hdr mode " + value] if n % 2 else [])
        for name, text in (("result", ""), ("req", "\n".join(lines) + "\n")):
            with open(self.folder + "/" + name + ".new", "w") as f:
                f.write(text)
            os.rename(self.folder + "/" + name + ".new", self.folder + "/" + name)
        self.set(REQ, req)
        return req

    def run(self, count, first):
        """(lost, asked again, wrong answers) of `count` requests, each at its own moment after the answer before it."""
        lost, repeated, wrong = 0, 0, []
        self.set("sys.boot_completed", "1")
        for n in range(1, count + 1):
            wait = ((first + n) * 0.6180339887 % 1.0) * LATEST_S       # every moment of the 60 ms, evenly
            until = time.monotonic() + wait
            while time.monotonic() < until:
                if not self.turn():
                    time.sleep(0.0005)
            req, sent = self.ask(n), time.monotonic()
            asked = sent
            while True:
                if self.turn():
                    continue
                done = self.get(DONE)
                if done.startswith(req + " "):
                    if done != req + " ok":
                        wrong.append(done)
                    break
                now = time.monotonic()
                if self.quiet() and not self.again:
                    lost += 1
                    break
                if self.again and now - asked >= AGAIN_S:
                    repeated += self.quiet()
                    self.set(REQ, req)
                    asked = now
                if now - sent > HANG_S:
                    wrong.append(req + " has no answer after %d s" % HANG_S)
                    return lost, repeated, wrong
                time.sleep(0.0005)
            if n % 2 and done == req + " ok" and open(self.root + "/sys/module/lumen_hdr/parameters/mode").read() != str(n):
                wrong.append(req + ": the parameter is not set")
        end = time.monotonic() + HANG_S
        while not self.quiet() and time.monotonic() < end:
            if not self.turn():
                time.sleep(0.0005)
        if not self.quiet():
            wrong.append("init has no rest after the last request")
        return lost, repeated, wrong

    def close(self):
        if self.child is not None:
            self.child.kill()
            self.child.wait()
        os.close(self.fifo)


SLEEP = shutil.which("sleep")
bad = []


def ok(name, cond, more=""):
    print(("ok   " if cond else "FAIL ") + name + (": " + more if more else ""), flush=True)
    if not cond:
        bad.append(name)


def campaign(rc, count, again=False):
    """`count` requests on UNITS projectors at a time: lost, asked again, wrong answers, served more than once."""
    top = tempfile.mkdtemp(prefix="kmod_init.")
    units = []
    try:
        each = -(-count // UNITS)
        units = [Unit(os.path.join(top, str(k)), k, SCRIPT, rc, again) for k in range(UNITS)]
        with ThreadPoolExecutor(UNITS) as pool:
            results = list(pool.map(lambda u: u[1].run(each, u[0] * each), enumerate(units)))
        twice = [req for u in units for req, n in u.answers.items() if n > 1]
        return each * UNITS, sum(r[0] for r in results), sum(r[1] for r in results), [w for r in results for w in r[2]], twice
    finally:
        for u in units:
            u.close()
        shutil.rmtree(top, ignore_errors=True)


def until_lost(rc, again=False):
    """Rounds of 200 requests until one of them was lost at first, five at most."""
    for _ in range(5):
        result = campaign(rc, 200, again)
        if result[1] or result[2] or result[3]:
            break
    return result


def without_mark(rc):
    """The rc as the first images had it: a request only starts the loader."""
    blocks = re.split(r"(?m)^(?=on |service )", rc)
    kept = [b for b in blocks if not b.startswith("on property:init.svc.lumen_kmod=stopped")]
    return "".join(kept), len(blocks) - len(kept)


def main():
    with open(RC) as f:
        rc = f.read()
    asked, lost, _, wrong, twice = campaign(rc, REQUESTS)
    ok("no request is lost", lost == 0, "%d of %d, %.1f %%" % (lost, asked, 100.0 * lost / asked))
    ok("each one is answered with ok", not wrong, "; ".join(wrong[:5]))
    ok("each one is served once", not twice, " ".join(twice[:5]))
    if not os.environ.get("KMOD_ONLY"):
        old, gone = without_mark(rc)
        ok("the rc starts the loader once more for a request that came too late", gone == 1)
        asked, lost, _, wrong, _ = until_lost(old)
        ok("planted fault, without that start requests are lost and this test sees it", lost > 0 and not wrong,
           "%d of %d, %.1f %%" % (lost, asked, 100.0 * lost / asked))
        asked, _, repeated, wrong, _ = until_lost(old, again=True)
        ok("without it, a request that is set again is answered", repeated > 0 and not wrong,
           "; ".join(["%d of %d were lost at first" % (repeated, asked)] + wrong[:5]))
        top = tempfile.mkdtemp(prefix="kmod_init.")
        broken = os.path.join(top, "loader")
        with open(broken, "w") as f:
            f.write("exit 1\n")
        u = Unit(os.path.join(top, "u"), 0, broken, rc, False)
        try:
            u.set("sys.boot_completed", "1")
            u.ask(1)
            end = time.monotonic() + 2
            while time.monotonic() < end and u.starts < 10:
                if not u.turn():
                    time.sleep(0.0005)
            # the end of the start and the request each ask for it, and the mark once more; how many of them meet a loader that runs is chance
            ok("a loader that cannot run is not started without end", u.quiet() and u.starts <= 3, "%d starts" % u.starts)
        finally:
            u.close()
            shutil.rmtree(top, ignore_errors=True)
    print("kmod_init_test: %s" % ("%d failed" % len(bad) if bad else "all green"))
    return 1 if bad else 0


if __name__ == "__main__":
    sys.exit(main())
