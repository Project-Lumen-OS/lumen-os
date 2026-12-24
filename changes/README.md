# Notes of the next release, one file per change

A branch that changes what users see adds `changes/<branch>.md`: one or more lines `- ...` in plain English, as in
`CHANGELOG-next.md` (which models, what changed, "Checked by tests, not yet on a projector" where true). Never edit
`CHANGELOG-next.md` itself: every branch wrote at the top of the same list there, so two branches always conflicted at
landing. Its own file never conflicts. `python3 -B tools/release/changes.py show` prints the notes of the next release
(these files newest first, then the list in `CHANGELOG-next.md`); the release runs `changes.py fold` once, which moves
them into `CHANGELOG-next.md` and deletes them. `changes.py check` keeps every file a list.
