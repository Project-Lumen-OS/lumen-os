#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""notes.py: the notes of the releases of this wave, out of one text source (changes/notes.toml, its header has the form).

    python3 -B tools/release/notes.py check                     the source against changes/, wave.tsv and both languages
    python3 -B tools/release/notes.py show CODENAME             what its release says, on the screen
    python3 -B tools/release/notes.py write CODENAME OUT_DIR    OUT_DIR/notes.md: Russian, a line of three dashes, English
                                                                OUT_DIR/changelog.json: {"en": ..., "ru": ...}, the text of the
                                                                updater, for a release with updates only

The version, the last beta and the way (updates or Lumen OS Live alone) come from wave.tsv, the names and the firmware versions from
the registry. A note is in a release when its family fits and when it is younger than the last beta of the model. A first beta has
nothing to compare with: it says what is inside, and what is told about this model alone.
"""
import json
import os
import re
import sys
import tomllib

sys.dont_write_bytecode = True
H = os.path.dirname(os.path.abspath(__file__))
G = os.path.dirname(os.path.dirname(H))
sys.path[:0] = [H, os.path.join(G, "tools", "devices")]
import devices  # noqa: E402
import model  # noqa: E402
import naming  # noqa: E402

SOURCE = os.path.join(G, "changes", "notes.toml")
LANGS = ("en", "ru")
KEYS = {"id", "day", "for", "had", "way", "from", "en", "ru", "short"}
CHANGELOG_LIMIT = 1400   # the update screen
LIVE_APP = "https://github.com/Project-Lumen-OS/lumen-installer/releases/latest"
GUIDE = "https://github.com/Project-Lumen-OS/lumen-os/blob/main/docs/install/%s.md"

FRAME = {
    "ru": {
        "title": "**Бета %s для %s.**", "live": " Только Lumen OS Live.",
        "ota_how": "На установленной Lumen OS бета приходит через интернет: «Обновление Lumen OS» в настройках. Обновление скачивается целиком, "
                   "ваши данные сохраняются.",
        "install": "Насовсем ставится на прошивку {maker} %s. Установка стирает всё на проекторе.",
        "start": "Lumen OS Live запускается с прошивкой {maker} %s.",
        "live_how": "Lumen OS Live запускается рядом с системой {maker} и ничего в ней не меняет: перезапустите проектор, и {maker} на месте. "
                    "Установки насовсем в этой бете нет.",
        "app": "Файлы отсюда скачивать не надо, приложение Lumen OS Live берёт их само: %s",
        "new": "Что нового с беты %s", "first": "Первая бета для этого проектора. Что внутри",
        "inside": ["Меню проектора с настройками, которые есть в системе {maker} этой модели.",
                   "Главный экран Lumen, «Файлы», клавиатура и повтор экрана с телефонов и Windows.",
                   "Lumen Store с дополнениями и приложениями: Lumen AirPlay, Lumen Play, «Управление по сети (бета)»."],
        "tested": "Новое пока проверено только тестами. Если что-то работает не так, отправьте отчёт из «Все настройки», «Общие», «Помощь».",
        "guide": "Как поставить, обновить и вернуть систему {maker}: %s", "or": " или ",
    },
    "en": {
        "title": "**Beta %s for %s.**", "live": " Lumen OS Live only.",
        "ota_how": "An installed Lumen OS gets this beta over the internet: Lumen OS update in the settings. The update is downloaded in full, "
                   "your data stays.",
        "install": "It can be installed for good on {maker} firmware %s. The install erases everything on the projector.",
        "start": "Lumen OS Live starts with {maker} firmware %s.",
        "live_how": "Lumen OS Live starts beside the system of {maker} and changes nothing in it: restart the projector and {maker} is back. "
                    "This beta cannot be installed for good.",
        "app": "You need not download the files here, the app Lumen OS Live gets them by itself: %s",
        "new": "What is new since beta %s", "first": "The first beta for this projector. What is inside",
        "inside": ["The menu of the projector with the settings that the system of {maker} has on this model.",
                   "Lumen Home, Files, the keyboard, and screen mirroring from phones and Windows.",
                   "Lumen Store with add-ons and apps: Lumen AirPlay, Lumen Play, Network control (beta)."],
        "tested": "What is new was checked by tests only so far. If something does not work, send a report from All settings, General, Help.",
        "guide": "How to install, update and go back to the system of {maker}: %s", "or": " or ",
    },
}
UPDATER = {"en": ("Lumen OS %s beta %s.", "The full update is downloaded, your data stays."),
           "ru": ("Lumen OS %s бета %s.", "Обновление скачивается целиком, ваши данные сохраняются.")}


def guide(c):
    """Find the canonical guide by the kind of system or HAL family, never by a release/model slug."""
    descriptor = devices.layered.effective(os.path.join(G, "devices", c, "device.conf"))
    family = (descriptor.get("hal_family") or "").removesuffix("-gmpf")
    page = "play6" if descriptor.get("slots") == "single" else family
    if page and all(os.path.isfile(os.path.join(G, "docs", "install", page, f"{lang}.md")) for lang in LANGS):
        return page
    return None


def source(path=SOURCE):
    with open(path, "rb") as f:
        return tomllib.load(f)


def wanted(note, families):
    """the models of a note's `for`"""
    out = []
    for w in note["for"].split():
        if w == "all":
            out += [m for ms in families.values() for m in ms.split()]
        elif w.startswith("-"):
            out = [m for m in out if m not in families.get(w[1:], w[1:]).split()]
        else:
            out += families.get(w, w).split()
    return set(out)


def of_model(src, row):
    """the notes that the release of a row of wave.tsv has, in the order of the source. A first beta has only those that are about nobody but its family"""
    if row["last"] == "-":
        return [n for n in src["note"] if n["for"] in src["families"] and src["families"][n["for"]].split() == [row["model"]] and n.get("way", row["way"]) == row["way"]]
    return [n for n in src["note"] if row["model"] in wanted(n, src["families"]) and n["day"] > row["day"]
            and n.get("had", "") <= row["day"] and n.get("way", row["way"]) == row["way"]]


def beta(version):
    return re.fullmatch(r"(\d+\.\d+\.\d+)-beta(\d+)", version).groups()


def versions(row):
    """(the firmware on which the release may be started, the firmware on which it may be installed for good)"""
    import installer_index
    d = devices.get(G, row["model"])
    start, good = [], []
    for e in installer_index.entries():
        if e["model"] in d["models"] and e["status"] == "supported":
            start += [s["version"] for s in e["stock"]]
            good += [s["version"] for s in e["stock"] if s["install"]]
    key = lambda v: [int(x) for x in re.findall(r"\d+", v)]  # noqa: E731
    out = [sorted(set(x), key=key) for x in (start or d["vendor_firmware"], good)]
    return out if row["way"] == "ota" else [out[0], []]


def listed(vs, word):
    vs = [v.upper() for v in vs]
    return vs[0] if len(vs) == 1 else ", ".join(vs[:-1]) + word + vs[-1]


def text(src, row, lang):
    d = devices.get(G, row["model"])
    t = FRAME[lang]
    _, number = beta(row["next"])
    start, good = versions(row)
    live = row["way"] == "live"
    head = [t["title"] % (number, naming.brand_label(d)) + (t["live"] if live else ""), ""]
    if live:
        head += [t["live_how"] + " " + t["start"] % listed(start, t["or"])]
    else:
        head += [t["ota_how"], "", t["start"] % listed(start, t["or"]) + " " + t["install"] % listed(good, t["or"])]
    head += ["", t["app"] % LIVE_APP, ""]
    if row["last"] == "-":
        body = [t["first"]] + ["* " + x for x in t["inside"]] + ["* " + n[lang] for n in of_model(src, row)]
    else:
        body = [t["new"] % beta(row["last"])[1]] + ["* " + n[lang] for n in of_model(src, row)]
    lines = head + body + ["", t["tested"], "", t["guide"] % (GUIDE % "/".join(x for x in (guide(row["model"]), lang) if x))]
    return "\n".join(lines).replace("{maker}", d["name"].split()[0])


def markdown(src, row):
    return text(src, row, "ru") + "\n\n---\n\n" + text(src, row, "en") + "\n"


def changelog(src, row):
    """what the update screen shows: one line of short words"""
    version, number = beta(row["next"])
    return {lang: " ".join([UPDATER[lang][0] % (version, number)] + [n["short"][i] for n in of_model(src, row) if "short" in n] + [UPDATER[lang][1]])
            for i, lang in enumerate(LANGS)}


def problems(src, wave, changed):
    """what is wrong with the source. changed: the names of the files of changes/"""
    out, ids, told = [], set(), set()
    placed = [m for ms in src["families"].values() for m in ms.split()]
    out += ["[families]: %s stands %d times" % (m, placed.count(m)) for m in wave if placed.count(m) != 1]
    for n in src["note"]:
        what = "note %s" % n.get("id", "?")
        if set(n) - KEYS or {"id", "day", "for", "en", "ru"} - set(n) or n["id"] in ids:
            out.append("%s: id, day, for, en and ru, each id once, and no other key than %s" % (what, " ".join(sorted(KEYS))))
            continue
        ids.add(n["id"])
        told |= set(n.get("from", "").split())
        out += ["%s: %s is no family and no model" % (what, w) for w in n["for"].replace("-", " ").split() if w != "all" and w not in src["families"] and w not in placed]
        for k in ("day", "had"):
            if k in n and not re.fullmatch(r"20\d\d-\d\d-\d\d", n[k]):
                out.append("%s: %s is no day" % (what, k))
        if n.get("way", "ota") not in ("ota", "live"):
            out.append("%s: way is ota or live" % what)
        if "short" in n and len(n["short"]) != 2:
            out.append("%s: short has the English words and the Russian ones" % what)
        for t in (n["en"], n["ru"], *n.get("short", [])):
            if "\u2014" in t or "\u2013" in t or "\n" in t or not t.endswith("."):
                out.append("%s: one line that ends with a full stop, without a dash as punctuation: %s" % (what, t[:60]))
        if not re.search("[а-яё]", n["ru"]) or re.search("[а-яё]", n["en"]):
            out.append("%s: en is English and ru is Russian" % what)
    left = src.get("left_out", {})
    out += ["changes/%s is in no note and not in [left_out]" % c for c in sorted(set(changed) - told - set(left))]
    out += ["there is no changes/%s" % c for c in sorted((told | set(left)) - set(changed))]
    out += ["changes/%s is told and left out" % c for c in sorted(told & set(left))]
    for m, row in wave.items():
        if not beta(row["next"]):
            continue
        if row["last"] != "-" and not of_model(src, row):
            out.append("%s: nothing is new since %s" % (m, row["last"]))
        if row["way"] == "ota":
            out += ["%s: the text for the updater has %d characters, room is for %d" % (m, len(t), CHANGELOG_LIMIT)
                    for t in changelog(src, row).values() if len(t) >= CHANGELOG_LIMIT]
    return out


def main(argv):
    if not argv or argv[0] not in ("check", "show", "write") or len(argv) != {"check": 1, "show": 2, "write": 3}[argv[0]]:
        print(__doc__, file=sys.stderr)
        return 2
    src, wave = source(), naming.wave()
    if argv[0] == "check":
        changed = [n for n in os.listdir(os.path.join(G, "changes")) if n.endswith(".md") and n != "README.md"]
        errs = problems(src, wave, changed)
        for e in errs:
            print("notes: " + e)
        print("notes: %d notes for %d models, %s" % (len(src["note"]), len(wave), "RED" if errs else "OK"))
        return 1 if errs else 0
    if argv[1] not in wave:
        print("notes: %s has no row in wave.tsv" % argv[1], file=sys.stderr)
        return 1
    row = wave[argv[1]]
    if argv[0] == "show":
        print(markdown(src, row))
        if row["way"] == "ota":
            print(json.dumps(changelog(src, row), ensure_ascii=False, indent=1))
        return 0
    os.makedirs(argv[2], exist_ok=True)
    with open(os.path.join(argv[2], "notes.md"), "w", encoding="utf-8") as f:
        f.write(markdown(src, row))
    if row["way"] == "ota":
        with open(os.path.join(argv[2], "changelog.json"), "w", encoding="utf-8") as f:
            f.write(json.dumps(changelog(src, row), ensure_ascii=False, indent=1) + "\n")
    print("NOTES_OK %s %s" % (argv[1], model.facts(argv[1], row["next"])["TAG"]))
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
