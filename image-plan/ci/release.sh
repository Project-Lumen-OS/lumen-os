#!/usr/bin/env bash
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# One stage of a release, after imageStage has let it in: the task releaseStage, whose steps a person can start by hand in the same order. The token that may write releases lies in
# LUMEN_PUBLISH_TOKEN_FILE on this one computer. The step reads it there itself, so it is in no environment, and no workflow and no other job has it. imageStage refuses a stage that
# publishes where nobody has put one. A rehearsal has neutral images, and says only what would be started.
set -euo pipefail
cd -- "$(dirname -- "${BASH_SOURCE[0]}")/../.."
: "${LUMEN_STAGE:?}" "${LUMEN_RELEASES:?}" "${LUMEN_HANDOVER:?}" "${IMAGES:?}" "${LUMEN_REVISION:?}" "${GITHUB_OUTPUT:?}"
work=image-plan/build/image-run code=0
unset GH_TOKEN
rm -f "$work/stage.waits"
call=(:release:releaseStage "-Pstage=$LUMEN_STAGE" "-Preleases=$LUMEN_RELEASES" "-Pimages=$IMAGES" "-Phandover=$LUMEN_HANDOVER" "-Pcommit=$LUMEN_REVISION" "-Preport=$work/stage.md" "-Pwaits=$work/stage.waits")
if [[ -n ${LUMEN_IMAGE_INPUTS:-} ]]; then call=(:image-plan:imageStandIn -PimageStage=yes); fi
./image-plan/ci/step.sh "${call[@]}" || code=$?
if [[ -f $work/stage.md ]]; then for page in summary public; do cat "$work/stage.md" >> "$work/$page.md"; done; fi
if [[ -f $work/stage.waits ]]; then
  echo "waits=yes" >> "$GITHUB_OUTPUT"
  echo "::error::this stage waits for a signature. Start signer.jar on the computer with the keys, and then this stage again. The approval stays good for the rest of its day"
fi
exit "$code"
