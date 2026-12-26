LumenLineagePlatformOverlay (Lumen OS 1.0), apps/overlays/lineage-platform: the name of the system in the texts of LineageOS, and what the home key does.
res/ is made from system/framework/org.lineageos.platform-res.apk of the Android base, once for a base with other texts:
  tools/kt/kt lineage-overlay org.lineageos.platform-res.apk
then built with:  ./gradlew app -Papp=LumenLineagePlatformOverlay
