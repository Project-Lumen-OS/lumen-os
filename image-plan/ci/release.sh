#!/usr/bin/env bash
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# The programs of one stage of a release, after imageStage has let it in. They are those of tools/release, which a person starts by hand in the same order. The token
# that may write releases lies in LUMEN_PUBLISH_TOKEN_FILE on this one computer, and no workflow and no other job has it. imageStage refuses a stage that publishes
# where nobody has put one.
set -euo pipefail
cd -- "$(dirname -- "${BASH_SOURCE[0]}")/../.."
: "${LUMEN_STAGE:?}" "${LUMEN_RELEASES:?}" "${LUMEN_HANDOVER:?}" "${IMAGES:?}" "${LUMEN_REVISION:?}" "${GITHUB_OUTPUT:?}"
work=image-plan/build/image-run code=0
unset GH_TOKEN
if [[ $LUMEN_STAGE != take ]]; then GH_TOKEN=$(< "${LUMEN_PUBLISH_TOKEN_FILE:?}"); export GH_TOKEN; fi
python3 -B tools/release/stage.py "$LUMEN_STAGE" "$LUMEN_RELEASES" "$IMAGES" "$LUMEN_HANDOVER" "$LUMEN_REVISION" "$work/stage.md" || code=$?
if [[ -f $work/stage.md ]]; then for page in summary public; do cat "$work/stage.md" >> "$work/$page.md"; done; fi
if [[ $code == 3 ]]; then
  echo "waits=yes" >> "$GITHUB_OUTPUT"
  echo "::error::this stage waits for a signature. Start sign_job.py on the computer with the keys, and then this stage again. The approval stays good for the rest of its day"
fi
exit "$code"
