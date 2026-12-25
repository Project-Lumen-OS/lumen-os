# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# descriptor.sh: what a model is, for shell scripts, through tools/devices/layered.py. A table of a model is named like a
# file of its own (devices/<code>/build.conf is [build] of devices/<code>/model.toml with its families).
#
#   G=<the tree>; . "$G/tools/devices/descriptor.sh"
#   desc_text FILE       the lines key=value of the table
#   desc_exists FILE     exit 0 when the model has the table
#   desc_unfold FILE     write the table to FILE: a test then edits it in its scratch copy of the tree as text (sed), and
#                        every reader takes the edited file
#
# The functions run the layered.py of the tree in G; FILE may lie in another tree (a scratch copy).
desc_py() { python3 -B "${G:?descriptor.sh: set G to the tree before sourcing}/tools/devices/layered.py" "$@"; }
desc_text() { desc_py "$1"; }
desc_exists() { desc_py --exists "$1"; }
desc_unfold() { desc_py --unfold "$1"; }
