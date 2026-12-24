LumenLineagePlatformOverlay (Lumen OS 1.0), apps/overlays/lineage-platform.
AndroidManifest.xml and res/ are GENERATED from the base image's
system/framework/org.lineageos.platform-res.apk by the generator beside them:
  python3 gen_lineage_rro.py <aapt2> org.lineageos.platform-res.apk .
then built with:  ./gradlew app -Papp=LumenLineagePlatformOverlay
