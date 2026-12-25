# The neutral UpdateTarget of the one updater app (apps/updater/README.md, format and words): every model whose image
# names its OTA facts in ro.lumen.ota.* properties (the HB, the X50 family and the RS models) builds the updater with it
# (apps/updater/LumenUpdater.layers writes the app's src/org/lumen/updater/Target.java from it, gen
# the word gen updater-target of the recipe). The one fact that is no image property, the wire ids whose payloads use
# compressed snapshots, comes from the table [ota] of every model with vabc=yes. Data only.
doc The neutral facts of the shared updater (apps/core/lumen-updater, UpdateTarget, tools/release/README.md):
doc the values come from the image's ro.lumen.* properties, one table is keyed by wire id (below). The HB (goat_elegant)
doc and the X50 family (g0111, g0100, h0061, h0062, h0063), like the RS models (RS30, RS 20, T10), ship it; their images differ only in their properties:
doc ro.lumen.ota.device (wire id, empty = no update and no settings row), ro.lumen.ota.manifest_url (the channel;
doc update-<device>-nogms.json and -test.json form a stable / beta pair, any other file is read alone),
doc ro.lumen.ota.guide and ro.lumen.version_code. One fact is no image property, because the images already installed must
doc read it from an updater update: the wire ids whose payloads use compressed snapshots, as their vendor declares
doc (devices/<codename>/ota.conf vabc=yes, test/ota/run.sh compares).
props ro.lumen
device_from ro.lumen.ota.device
versions o1
channels pair
dir app_data
install update_engine
checks lumen_gate
dsu_handover true
hide_without_device true
compressed_snapshots ota.conf
