# The neutral UpdateTarget of the one updater app (apps/updater/README.md, format and words): every model whose image
# names its OTA facts in ro.lumen.ota.* properties (the HB, the X50 family and the RS models) builds the updater with it
# (apps/updater/LumenUpdater.layers writes the app's src/org/lumen/updater/Target.java from it, gen
# apps/updater/tools/UpdaterTarget.java). The one fact that is no image property, the wire ids whose payloads use
# compressed snapshots, comes from every devices/<code>/ota.conf with vabc=yes. Data only.
doc The neutral facts of the shared updater (apps/core/lumen-updater, UpdateTarget, docs/architecture/OTA_CLIENT.md):
doc the values come from the image's ro.lumen.* properties, one table is keyed by wire id (below). The HB (goat_elegant)
doc and the X50 family (g0111, g0100, h0061, h0062, h0063), like the RS models (RS30, RS 20, T10), ship it; their images differ only in their properties:
doc ro.lumen.ota.device (wire id, empty = no update and no settings row), ro.lumen.ota.manifest_url (the channel;
doc update-<device>-nogms.json and -test.json form a stable / beta pair, any other file is read alone),
doc ro.lumen.ota.guide, ro.lumen.version_code, and ro.lumen.ota.boot_gate (the boot gate the image carries and so
doc the install checks: lumen_ota = tools/devices/ota/image/lumen_ota.sh, the default; lumen_ota_v1 = the Z9X base's
doc gate tools/ota/image/lumen_ota_v1.sh). One fact is no image property, because the images already installed must
doc read it from an updater update: the wire ids whose payloads use compressed snapshots, as their vendor declares
doc (devices/<codename>/ota.conf vabc=yes, test/ota/run.sh compares).
props ro.lumen
device_from ro.lumen.ota.device
versions o1
channels pair
dir app_data
install update_engine
checks_from ro.lumen.ota.boot_gate lumen_gate
dsu_handover true
hide_without_device true
compressed_snapshots ota.conf
