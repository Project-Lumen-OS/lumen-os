# docs/repo/licences

The sources of LICENSE, NOTICE, TRADEMARKS.md, LICENSES/ and the licence sections of the two README files.
`python3 -B release/ota/licences.py root . --kind lumen-os` writes them, THIRD_PARTY_NOTICES.md too, from the rules in
`release/ota/licences.py` and the files that are really in the tree. Run it after a file of another author comes or goes.

- `PolyForm-Noncommercial-1.0.0.md`: the licence of our own code, verbatim from github.com/polyformproject/polyform-licenses,
  tag 1.0.0.
- `Apache-2.0.txt`, `ISC-Lucide.txt`: texts for `LICENSES/`.
- `NOTICE.<repository>.in`, `TRADEMARKS.md`, `readme.noncommercial.<language>.md`: templates. `{name}` fields come from
  `release/ota/licences.py`, and the README sections stand between the markers `licence:begin` and `licence:end`.
- `pending.tsv`: works whose author has not confirmed the licence yet.

`python3 -B release/ota/licences.py check .` names every file whose header does not fit its rule, and `fix .` writes the header of
our own licence into our own sources.
