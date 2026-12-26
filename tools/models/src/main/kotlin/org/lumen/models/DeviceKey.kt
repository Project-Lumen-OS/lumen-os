// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.models

/** Every key of the table [Model.DEVICE], in small letters there. One that is not [required] is left out by a model that has nothing to say. */
enum class DeviceKey(val required: Boolean = true) {
    /** Who made the firmware: a folder below vendors/. */
    VENDOR,
    /** Who sells the projector, if that is somebody else. */
    BRAND(false),
    /** What users see. */
    NAME,
    /** ro.boot.xgimi.modelname, or what the vendor has in its place (`model_prop` in its vendor.conf). A list, the main one first. */
    MODELS,
    /** `CODE:NAME,CODE:NAME`: the name of a code whose stock is another edition, as the stock has it (BluetoothDeviceName in xgimiconfig/CODE/system.ini). */
    MODEL_NAMES(false),
    /** ro.vendor.xgimi.product.name of the stock. The installer takes a projector that says another one for a unit with the firmware of a sister, so a model that can be installed for good needs it. */
    PRODUCT(false),
    /** `CODE:PRODUCT,CODE:PRODUCT`: the same of the other codes. */
    MODEL_PRODUCTS(false),
    /** ro.product.device. Several models of one build say the same. Without it the name of the folder. */
    FAMILY(false),
    /** ro.board.platform */
    PLATFORM,
    /** ro.boot.hardware */
    HARDWARE,
    /** What the programs of the system are built for, [Abi]. */
    ABI,
    /** ro.vndk.version of the stock. The image has the libraries for this vendor and for no other one. */
    VENDOR_SDK,
    /** The kernel of the stock by its name in `image/kprofiles.tsv` of the vendor, `none` if Lumen has no module for it. */
    KERNEL,
    /** ro.vendor.build.version.incremental of every supported stock. A list, the recommended one first. */
    VENDOR_FIRMWARE,
    /** How the service of the vendor for light, motors, picture and power is spoken to, [Transport]. */
    HAL_TRANSPORT,
    /** The adapter of the projector app: a folder `hal/<name>` of the vendor, and one of the `families` in its vendor.conf. */
    HAL_FAMILY,
    /** `APP:LIST`, each app that talks to that service with the file of its calls, or `none`. The rules of the packages (`./gradlew :image-plan:appRules`) read these files. */
    HAL_CALLS,
    /** The file of the calls that no app may send. */
    HAL_BANNED(false),
    /** `APP:LIST`, the exceptions of one app to them. */
    HAL_UNBANNED(false),
    /** The code table of the stock on AIDL. On HIDL the list of the calls names it itself. */
    HAL_CODES(false),
    /** Those of the other supported firmwares. A call is the same row in each of them, or it says which ones have it. */
    HAL_CODES_ALSO(false),
    /** Those of other interfaces beside this service, as the frame capture of MediaTek. */
    HAL_CODES_IFACE(false),
    /** The rule for the hashes that the stable AIDL interface may answer with, `rs30-old` is GmpfHash.RS30_OLD_RULE. The apps for that interface run on a model with this key alone. */
    GMPF_HASH(false),
    /** The service that looks for a person in front of the projector, if the vendor has one of its own for it. */
    PERSON_DETECTOR(false),
    IMAGE_FS,
    SLOTS,
    INSTALL_FLOW,
    OTA_ENGINE,
    /** The namespace of the properties of the image. */
    PROP_NAMESPACE,
    /** `{keys}` or a folder in it, see [Model.keys]. */
    KEYS_DIR,
    /** The update channels, a list, or `none`. */
    CHANNEL,
    /** The name in downloads and updates, small letters and digits. */
    INSTALLER_ID,
    /** `getvar product` of fastbootd. */
    FASTBOOT_PRODUCT,
    /** The one list of the apps of the image, in the order in which they are placed. */
    APPS,
    /** `none`: described from the official packages, and there is no image yet. */
    IMAGE(false),
    /** The DLP controller as its maker names it (TI DLPC8455), only from a published fact about the model: DlpType of the vendor names its driver, one for several chips. */
    DLP_CONTROLLER(false),
    /** `VERSIONCODE VERSIONNAME` of the phone remote of the stock (com.xgimi.vcontrol), which Lumen hides and answers for, then `CODE:VERSIONCODE:VERSIONNAME` for a code with another one. */
    PHONE_REMOTE(false),

    // These follow from others and go away with the last program that asks for them.
    CODENAME, OTA_WIRE_ID, OTA_CONF(false);

    val key = name.lowercase()

    companion object {
        /** What a value may have: no quote, no dollar and nothing else that a shell would take for its own. */
        internal val text = Regex("[A-Za-z0-9 ._:/~,-]*")
        internal val files = listOf(HAL_CODES, HAL_BANNED, HAL_CODES_ALSO, HAL_CODES_IFACE, HAL_CALLS, HAL_UNBANNED)
        internal val byApp = listOf(HAL_CALLS, HAL_UNBANNED)
    }
}
