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

    /**
     * The Core API level this file describes; a module names the lowest it needs in the catalog (min_core). Level 2
     *: the capability query ({@link #OP_CAPS}), sessions with a death token (the
     * kill switch), the light under Core's per-model limits, frame statistics, module settings and events. Level 3:
     * {@link #CAP_HDMI_AUDIO} (multichannel PCM in the HDMI inputs' EDID while eARC carries it).
     */
    public static final int API = 3;
    /** The oldest level this Core still answers: a level 1 module (frames.level, dble.off / dble.back) keeps working. */
    public static final int API_MIN = 1;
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
    /**
     * Every capability of this unit with its verbs and limits (parallel arrays {@link #KEY_NAMES}, {@link #KEY_VERBS}
     * joined by '|', {@link #KEY_LIMITS} as "key=value;key=value"). What a module may ask on THIS model. Modules.
     */
    public static final String OP_CAPS = "caps";
    /** Prefix of the operations a family capability serves (capability name + "." + verb, e.g. "light.set"). */
    public static final char CAPABILITY_SEPARATOR = '.';

    // ---- capabilities (level 2). Core's own (every model): session, settings, events; light when the family has a
    // light it may dim; the family's: frames, dble, signal, sensors (caps says which this unit has)
    /** session.open {@link #KEY_TOKEN} (a Binder of the module): Core watches it and undoes everything the module holds
     *  the moment its process dies; session.close. */
    public static final String CAP_SESSION = "session";
    /** settings.get / put / remove / all: a small store per module kept by Core ({@link #KEY_KEY}, {@link #KEY_VALUE}). */
    public static final String CAP_SETTINGS = "settings";
    /** events.poll {@link #KEY_SINCE}: what happened since that sequence number (names and values below). */
    public static final String CAP_EVENTS = "events";
    /** light.info / user / dim / off / on / back / state: the light under Core's limits (floor, ceiling = the user's own
     *  light, write rate, lease); everything the module holds comes back when it stops calling, dies or is removed. */
    public static final String CAP_LIGHT = "light";
    /** frames.info / stats / lit / level: statistics of the frame on screen, never the frame itself. */
    public static final String CAP_FRAMES = "frames";
    /** dble.off / back: the vendor's dynamic black off at runtime as a lease (the stored choice never changes). */
    public static final String CAP_DBLE = "dble";
    /** served.value {@link #KEY_ID}: the value of a row a module serves, as the family last set it (the preset). */
    public static final String CAP_SERVED = "served";
    /** signal.info: the input signal now (source, resolution, refresh, HDR type, 3D). */
    public static final String CAP_SIGNAL = "signal";
    /** sensors.read: temperatures and fans the family reads. */
    public static final String CAP_SENSORS = "sensors";
    /**
     * hdmi_audio.info / pcm / back (level 3): the HDMI inputs' EDID says LPCM 5.1 or 7.1 ({@link #KEY_CHANNELS} 6 or 8)
     * while the sound output is HDMI eARC with the link up; Core refuses it without eARC, takes it back when eARC
     * goes, when the module stops, dies or is removed, and changes nothing else in the EDID.
     */
    public static final String CAP_HDMI_AUDIO = "hdmi_audio";

    // ---- event names (events.poll)
    /** Android went to sleep ("off") or woke ("on"). */
    public static final String EV_SCREEN = "screen";
    /** The input source is about to change (Core already gave the light back). */
    public static final String EV_SOURCE = "source";
    /** A menu feature changed: value = "ID=VALUE". */
    public static final String EV_FEATURE = "feature";
    /** The picture mode changed: value = the mode token. */
    public static final String EV_PICTURE_MODE = "picture_mode";
    /** The signal changed (format, HDR, refresh): value = a short description. */
    public static final String EV_SIGNAL = "signal";
    /** Core took the light back from its holders (value = why). */
    public static final String EV_LIGHT_BACK = "light_back";

    /** The service action a module that runs while its served row is on implements; Core binds it while it may run. */
    public static final String ACTION_RUN = "org.lumen.module.action.RUN";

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
    /** OP_INFO: the oldest Core level still answered. */
    public static final String KEY_API_MIN = "api_min";
    /** Every answer: the sequence number of Core's latest event (a module polls events only when it moved). */
    public static final String KEY_EVENT_SEQ = "event_seq";
    /** OP_CAPS: names, verbs ('|'), limits ("k=v;k=v"). */
    public static final String KEY_NAMES = "names";
    public static final String KEY_VERBS = "verbs";
    public static final String KEY_LIMITS = "limits";
    /** session.open: the module's Binder (an IBinder), the only non-plain value the door takes. */
    public static final String KEY_TOKEN = "token";
    /** settings: the key, and all keys. */
    public static final String KEY_KEY = "key";
    public static final String KEY_KEYS = "keys";
    /** events.poll: since, the latest sequence, the events' sequence numbers (long[] as String "a,b"), names, values. */
    public static final String KEY_SINCE = "since";
    public static final String KEY_SEQ = "seq";
    public static final String KEY_SEQS = "seqs";
    /** light: per mille of the light's full scale (dim asks, Core answers what it wrote). */
    public static final String KEY_PERMILLE = "permille";
    /** light.user: the user's own light on the same scale. */
    public static final String KEY_USER = "user";
    /** light.dim: the ask was outside the limits and Core wrote the nearest allowed value. */
    public static final String KEY_CLAMPED = "clamped";
    /** light / dble: the ask came faster than the limit allows; nothing written this time. */
    public static final String KEY_LIMITED = "limited";
    /** light / dble: another holder has it (priority: off over dim). */
    public static final String KEY_BUSY = "busy";
    /** light.state: the light must stay the user's now (HDR, 3D, game, the light off, the vendor's dynamic black). */
    public static final String KEY_PAUSED = "paused";
    /** light.state: this module holds the light (dimmed or off). */
    public static final String KEY_HELD = "held";
    /** light.state: the user's own Turn off screen holds the light off. */
    public static final String KEY_USER_OFF = "user_off";
    /** frames.stats: mean luma, the bright end, the picture rows between bars, the luma histogram, scene pixels. */
    public static final String KEY_MEAN = "mean";
    public static final String KEY_HIGH = "high";
    public static final String KEY_TOP = "top";
    public static final String KEY_BOTTOM = "bottom";
    public static final String KEY_HIST = "hist";
    public static final String KEY_PIXELS = "pixels";
    /** frames.stats asks: the bar luma and the subtitle band left out (per mille). */
    public static final String KEY_BAR = "bar";
    public static final String KEY_SUBTITLE = "subtitle";
    /** frames.lit asks: the black level, the noise ceiling and the pixels allowed; answers the lit pixel count. */
    public static final String KEY_BLACK = "black";
    public static final String KEY_NOISE_MAX = "noise_max";
    public static final String KEY_ALLOWANCE = "allowance";
    public static final String KEY_LIT = "lit";
    /** frames.level (level 1): the brightest 0.05 %. */
    public static final String KEY_LEVEL = "level";
    /** frames.info: the capture size. */
    public static final String KEY_WIDTH = "width";
    public static final String KEY_HEIGHT = "height";
    /** hdmi_audio.pcm asks and every hdmi_audio answer says: LPCM channels the inputs advertise (2 = stock). */
    public static final String KEY_CHANNELS = "channels";
    /** hdmi_audio: the sound output is HDMI eARC with the link up now. */
    public static final String KEY_EARC = "earc";
    /** hdmi_audio: the path received PCM takes on this family ("dsp": the vendor's own sound path). */
    public static final String KEY_ROUTE = "route";
    /** hdmi_audio: the inputs that read the changed EDID since it was bound. */
    public static final String KEY_PORTS = "ports";
    /** hdmi_audio.pcm: not done, {@link #KEY_REASON} says why (no_earc, busy, edid, bridge, channels). */
    public static final String KEY_REFUSED = "refused";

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
    /** A limit of the Core (settings size, a session without a token). */
    public static final String ERR_LIMIT = "limit";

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
