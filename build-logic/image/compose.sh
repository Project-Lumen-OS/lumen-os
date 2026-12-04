#!/bin/bash
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
# The one composer of every model, on its build host: the image builder with the staged descriptor (in/build.conf
# names the model, its steps file and what its host needs), staged by tools/build/build.py run (tools/image/compose.sh
# from the Mac; the Play 6 lineage-builder container runs it as bash /work/in/compose.sh).
#   bash ~/<remote_dir>/in/compose.sh VERSION [the variant options of the model's build.conf] [--dry-run]
# LUMEN_CODENAME, when set, must name the staged model. Environment: LUMEN_IMAGE_DIR (default: the folder above in/),
# BUILD_ID, SOURCE_DATE_EPOCH and the host inputs the model's descriptor names.
exec python3 -I "$(dirname "$0")/build.py" compose "$@"
