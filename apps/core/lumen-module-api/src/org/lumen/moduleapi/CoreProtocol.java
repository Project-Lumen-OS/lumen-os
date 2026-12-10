// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.moduleapi;

/**
 * The wire of Lumen Core (apps/core/lumen-core): one ContentProvider call on authority {@link #AUTHORITY} (the
 * projector app's LumenCoreProvider) carries the operation as the method and a Bundle of arguments as the extras; the
 * answer is a Bundle with {@link #KEY_OK} and either the result keys or {@link #KEY_ERROR}. The provider is exported
 * under {@link #PERMISSION} (signature|knownSigner: the projector's own platform key and the Lumen module key), checks
 * that permission on every call (a provider's call() is not checked by Android) and the caller's signer again itself.
 * No binder or parcel code of its own: the projector app of a stable AIDL family keeps its one HAL transport
 * (tools/devices/check_aidl_hal.py). Plain constants: the same file is compiled into the projector app, Lumen Store
 * and every module.
 */
public final class CoreProtocol {
    private CoreProtocol() {}

    /** The Core API level this file describes; a module names the lowest it needs in the catalog (min_core). */
    public static final int API = 1;
    /** The Core's provider authority (the one projector app of the image; a second provider of it cannot install). */
    public static final String AUTHORITY = "org.lumen.core";
    /** Needed to call the Core: signature|knownSigner (the projector's platform key, the Lumen module key). */
    public static final String PERMISSION = "org.lumen.permission.CORE";
    /**
     * Held only by the platform-signed apps of the image (the projector app, Lumen Store): a module protects its row
     * provider with it, so only the menu reads and writes a module's rows.
     */
    public static final String HOST_PERMISSION = "org.lumen.permission.MODULE_HOST";

    // ---- operations
    /** Unit facts: model, Lumen version, serial hash, Core API, capabilities. Every caller. */
    public static final String OP_INFO = "info";
    /** The menu's features of this unit (ids, kinds, options, ranges). Modules. */
    public static final String OP_FEATURES = "features";
    /** The value of one feature ({@link #KEY_ID}), or of every readable feature without an id. Modules. */
    public static final String OP_READ = "read";
    /** Writes a feature: {@link #KEY_ID} + {@link #KEY_VALUE}, after the menu's stock refusals. Modules. */
    public static final String OP_SET = "set";
    /** Runs an action feature ({@link #KEY_ID}). Modules. */
    public static final String OP_RUN = "run";
    /** Opens a screen feature ({@link #KEY_ID}) as its menu row does. Modules. */
    public static final String OP_OPEN = "open";
    /** Prefix of the operations a family capability serves (capability name + "." + verb, e.g. "light.set"). */
    public static final char CAPABILITY_SEPARATOR = '.';

    // ---- keys
    public static final String KEY_OK = "ok";
    public static final String KEY_ERROR = "error";
    /** REFUSED: why, as the menu names it. */
    public static final String KEY_REASON = "reason";
    public static final String KEY_ID = "id";
    public static final String KEY_VALUE = "value";
    /** OP_READ without an id: parallel arrays of ids and values. */
    public static final String KEY_IDS = "ids";
    public static final String KEY_VALUES = "values";
    /** OP_FEATURES: parallel arrays (ids, kinds, options joined by '|', min, max). */
    public static final String KEY_KINDS = "kinds";
    public static final String KEY_OPTIONS = "options";
    public static final String KEY_MIN = "min";
    public static final String KEY_MAX = "max";
    /** OP_INFO keys. */
    public static final String KEY_API = "api";
    public static final String KEY_MODEL = "model";
    public static final String KEY_LUMEN = "lumen";
    /** OP_INFO: the Lumen version code of the image (ro.lumen.version_code), the catalog's min/max_lumen_code. */
    public static final String KEY_LUMEN_CODE = "lumen_code";
    public static final String KEY_SERIAL_SHA256 = "serial_sha256";
    public static final String KEY_CAPABILITIES = "capabilities";

    // ---- errors (KEY_ERROR)
    /** The caller is not signed by a key the Core trusts for this operation. */
    public static final String ERR_DENIED = "denied";
    public static final String ERR_UNKNOWN_OP = "unknown_op";
    public static final String ERR_BAD_ARGS = "bad_args";
    /** The projector app has not started its menu engine yet. */
    public static final String ERR_NOT_READY = "not_ready";
    public static final String ERR_REFUSED = "refused";
    public static final String ERR_FAILED = "failed";
    public static final String ERR_TIMEOUT = "timeout";

    // ---- the module side
    /** A module's menu rows, an asset of its APK (ModuleRows grammar). */
    public static final String ROWS_ASSET = "lumen_module/rows.tsv";
    /** Authority suffix of a module's row provider: {@code <package>.lumen_module}. */
    public static final String PROVIDER_SUFFIX = ".lumen_module";
    /** ContentProvider.call methods of the row provider: arg = the row id, extras {@link #KEY_VALUE} for set. */
    public static final String METHOD_GET = "get";
    public static final String METHOD_SET = "set";

    /** The row provider authority of a module package. */
    public static String authority(String pkg) {
        return pkg + PROVIDER_SUFFIX;
    }

    /** True when {@code op} names a family capability ("light.set"): its part before the separator. */
    public static String capabilityOf(String op) {
        if (op == null) return null;
        int i = op.indexOf(CAPABILITY_SEPARATOR);
        return i <= 0 || i == op.length() - 1 ? null : op.substring(0, i);
    }
}
