#!/usr/bin/env bash
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# Which versions of each model are out, asked of the public repository: the only place that knows it. Everybody may ask. TOKEN is that of the job: with it GitHub
# answers more questions in an hour than to somebody unknown. The tasks behind this step read the table, see ImageInputs.kt.
# With a form for images in LUMEN_IMAGE_FORM it also refuses a commit that does not know yet which Lumen Core the Store has brought out for these models, see StoreCodes.
set -euo pipefail
cd -- "$(dirname -- "${BASH_SOURCE[0]}")/../.."
table=${RUNNER_TEMP:?}/known.tsv
# A stage of a release has the models of main beside it.
GH_TOKEN=${TOKEN:-} ./image-plan/ci/step.sh :release:releaseKnown "-Pto=$table" ${LUMEN_TABLES:+"-Ptree=$LUMEN_TABLES"}
echo "LUMEN_KNOWN_RELEASES=$table" >> "${GITHUB_ENV:?}"
