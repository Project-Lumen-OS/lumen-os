# The UpdateTarget of the Play 6 (G0058): what the one updater app apps/updater is built with for this model
# (apps/updater/README.md, format and words). devices/g0058/app/Play6Updater.layers writes the app's
# src/org/lumen/updater/Target.java from it (gen apps/updater/tools/UpdaterTarget.java); its manifest is
# AndroidManifest.xml beside this file (system uid and RECOVERY for /cache and the BCB). Data only.
doc The Play 6 (G0058) facts of the shared updater (apps/core/lumen-updater, UpdateTarget): the ro.lumen.*
doc properties, wire id play6, the play6 channel (no beta channel), the general install guide, a whole recovery
doc package on /cache installed by XGIMI's recovery after a restart (it trusts the Lumen certificate after the
doc one-time step, tools/play6/recovery_trust.py).
props ro.lumen
device play6
versions legacy
channels fixed
note a fixed release tag whose assets each Play 6 release replaces (never the Z9X "latest" release)
default_manifest play6/update-play6.json
fallback_file update-play6.json
guide docs/install/
dir cache
install recovery
checks recovery
dsu_handover false
hide_without_device false
