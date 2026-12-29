# The UpdateTarget of the Play 6 (G0058): what the one updater app apps/updater is built with for this model
# (apps/updater/README.md, format and words). devices/g0058/app/LumenUpdater.layers writes the app's
# src/org/lumen/updater/Target.java from it (gen updater-target). It is the neutral one of apps/updater but for the way of an
# install: this projector has one half, so its image itself writes the system that does not run. Data only.
doc The facts of the shared updater (apps/core/lumen-updater, UpdateTarget) for a projector with one half, the Play 6:
doc everything out of the image's ro.lumen.ota.* properties as on most models, and an install by the root side of the
doc image into the area that does not run (ViaAreas, module lumen-areas).
props ro.lumen
device_from ro.lumen.ota.device
versions o1
channels pair
dir app_data
install areas
checks areas
dsu_handover true
hide_without_device true
