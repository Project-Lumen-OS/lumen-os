# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# descriptor.sh: the descriptors of the device registry for shell scripts, through tools/devices/layered.py (the one
# reader). A descriptor keeps its old file name (devices/<code>/build.conf, vendors/<v>/lines/<l>/<l>.build.conf, a
# model's cast.conf); its text lives in the folder's TOML file (devices/<code>/model.toml, <family>.toml), and a
# key=value file of that name wins over it (the fixtures of tests). Never cat, grep or test -f a descriptor directly.
#
#   G=<the tree>; . "$G/tools/devices/descriptor.sh"
#   desc_text FILE       FILE's own key=value text (as the old file read)
#   desc_lines FILE      the effective key=value lines of FILE, its family files resolved
#   desc_exists FILE     exit 0 when FILE or its table exists
#   desc_sources FILE    the files that hold FILE and every family file it builds on (what a copy of it must take)
#   desc_unfold FILE     write FILE's own text to FILE when only its table holds it: a test then edits one kind of a
#                        model in its scratch copy of the tree as text (sed), and every reader takes the edited file
#
# The functions run the layered.py of the tree in G (or DESC_TREE when set); FILE may lie in another tree (a scratch
# copy, a staged folder).
desc_py() { python3 -B "${DESC_TREE:-${G:?descriptor.sh: set G to the tree before sourcing}}/tools/devices/layered.py" "$@"; }
desc_text() { desc_py --text "$1"; }
desc_lines() { desc_py "$1"; }
desc_exists() { desc_py --exists "$1"; }
desc_sources() { desc_py --sources "$1"; }
desc_unfold() { desc_py --unfold "$1"; }
