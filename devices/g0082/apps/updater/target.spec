# The UpdateTarget of the Z9X (G0082): what the one updater app apps/updater is built with for this model
# (apps/updater/README.md, format and words). devices/g0082/app/LumenUpdater.layers writes the app's
# src/org/lumen/updater/Target.java from it (gen apps/updater/tools/UpdaterTarget.java). Data only.
doc The Z9X (G0082) facts of the shared updater (apps/core/lumen-updater, UpdateTarget): the ro.lumen.* properties,
doc wire id z9x, the published no-Google edition on the channel tag z9x with its beta file beside it, the Z9X install
doc guide, update_engine into the other slot behind the Z9X boot gate (tools/ota/image/lumen_ota_v1.sh).
channel_tag z9x
props ro.lumen
device z9x
versions legacy
channels fixed
note used only when ro.lumen.ota.manifest_url is missing or not https (every Lumen image sets it): the
note published edition's manifest on the fixed pre-release tag z9x, as the images from 1.0.8 on read it
note (releases/latest only up to 1.0.7). The tag holds no update-stable.json.
default_manifest update-public-nogms.json
note the beta channel of the published edition only (packages on the pre-release z9x-<version>)
beta update-public-nogms.json update-public-beta.json
fallback_file update-stable.json
guide docs/install/hidl/
dir app_data
install update_engine
checks z9x_gate
dsu_handover false
hide_without_device false
