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
     * {@link #CAP_HDMI_AUDIO} (multichannel PCM in the HDMI inputs' EDID while eARC carries it). Level 4: {@link #CAP_ROWS}
     * (a module's own menu rows). Level 5: {@link #CAP_CONTROL} (the remote's and Lumen Home's requests for the image's
     * own apps: the network API app). Level 6: {@link #CAP_STEREO} (the projector's 3D mode and the HDMI receiver's 3D
     * facts) and {@link #ROWS_SET} (a module writes one of its own rows). Level 7: {@link #CAP_KMOD} (a module's own
     * kernel modules into the stock kernel through the image's root loader).
     */
    public static final int API = 7;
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
    /**
     * dble.off / back: the vendor's dynamic black off at runtime as a lease per module (the stored choice never
     * changes): DBLE comes back when the last holder lets go. {@link #KEY_OWNER} on off: the module drives the laser
     * itself and owns DBLE while it holds it (another module's off answers {@link #KEY_BUSY}). Every answer carries
     * {@link #KEY_DBLE_LEVEL}, the user's DBLE strength.
     */
    public static final String CAP_DBLE = "dble";
    /**
     * rows.value {@link #KEY_ID} (level 4): the value of one of the caller's own menu rows (ModuleRows), as the user set
     * it or its default; every change is also an event {@link #EV_FEATURE} "PACKAGE/ID=VALUE".
     */
    public static final String CAP_ROWS = "rows";
    /** rows.value: the caller's row's value. */
    public static final String ROWS_VALUE = "value";
    /**
     * rows.set {@link #KEY_ID} {@link #KEY_VALUE} (level 6): the caller writes one of its own rows (a value the row
     * has); the menu shows it, the run follows it and the change is an event, as when the user writes it (a 3D module
     * puts its row back to off when the vendor ended 3D).
     */
    public static final String ROWS_SET = "set";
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
    /**
     * control.VERB (level 5): what the remote and Lumen Home ask of the projector besides the menu's rows, for the
     * image's own apps only (signed by this image's platform key; a module-key caller is denied): the network API app
     * (apps/modules/netapi) answers its HTTP clients with these and the menu operations. Verbs {@link #CONTROL_KEY} ...
     * {@link #CONTROL_LENS_RECALL}; a verb that moves or switches answers like OP_SET (ok, or refused with
     * {@link #KEY_REASON}, timeout, not_ready, failed). No HAL call of its own: the menu engine's (lumen-menu MenuRemote).
     */
    public static final String CAP_CONTROL = "control";
    /** control.key {@link #KEY_ID} (a remote key name, lower case) {@link #KEY_VALUE} (click, down or up). */
    public static final String CONTROL_KEY = "key";
    /** control.volume: {@link #KEY_MAX}, {@link #KEY_VALUE} (current step) and {@link #KEY_ON} = muted (absent: unknown). */
    public static final String CONTROL_VOLUME = "volume";
    /** control.volume_set {@link #KEY_VALUE} (the step, an int): the remote's volume. */
    public static final String CONTROL_VOLUME_SET = "volume_set";
    /** control.awake: {@link #KEY_ON} true while the projector is on and awake. */
    public static final String CONTROL_AWAKE = "awake";
    /** control.standby: the sleep of the remote's power key. */
    public static final String CONTROL_STANDBY = "standby";
    /** control.picture_off: {@link #KEY_ON} true while Turn off screen holds the picture off; absent without that row. */
    public static final String CONTROL_PICTURE_OFF = "picture_off";
    /** control.picture_off_set {@link #KEY_ON}: Turn off screen on, or the picture back. */
    public static final String CONTROL_PICTURE_OFF_SET = "picture_off_set";
    /** control.inputs: {@link #KEY_IDS} "home" and the HDMI ports ("hdmi1" ...). */
    public static final String CONTROL_INPUTS = "inputs";
    /** control.input: {@link #KEY_VALUE} the input on screen (absent: unknown). */
    public static final String CONTROL_INPUT = "input";
    /** control.input_set {@link #KEY_VALUE}: the Source key's switch to that input. */
    public static final String CONTROL_INPUT_SET = "input_set";
    /** control.autofocus: the remote's focus key's autofocus. */
    public static final String CONTROL_AUTOFOCUS = "autofocus";
    /** control.notice {@link #KEY_ID} (pair_code, paired, paired_link) {@link #KEY_VALUE}: a short notice on screen. */
    public static final String CONTROL_NOTICE = "notice";
    /**
     * control.lens_memory: {@link #KEY_ON} true where the unit keeps stored lens positions; with them (absent when they
     * could not be read now) {@link #KEY_SLOTS}, {@link #KEY_NAMES}, {@link #KEY_CURRENT}, {@link #KEY_MOVING}.
     */
    public static final String CONTROL_LENS_MEMORY = "lens_memory";
    /** control.lens_busy: {@link #KEY_REASON} why no lens move may start now (absent: free). */
    public static final String CONTROL_LENS_BUSY = "lens_busy";
    /** control.lens_motors: {@link #KEY_NAMES} the motors moved by steps without a screen (focus, zoom, shift). */
    public static final String CONTROL_LENS_MOTORS = "lens_motors";
    /** control.lens_step {@link #KEY_ID} (motor) {@link #KEY_VALUE} (direction) {@link #KEY_STEPS}: blocks until it stopped. */
    public static final String CONTROL_LENS_STEP = "lens_step";
    /** control.lens_recall {@link #KEY_SLOT}: moves to a stored lens position; blocks until the vendor answered. */
    public static final String CONTROL_LENS_RECALL = "lens_recall";

    /**
     * stereo.VERB (level 6): the projector's 3D mode, on the models whose hardware shows 3D (the stock 3D row of the
     * menu, or a family's own runtime path where the stock hides it). Core owns the vendor calls, the stock refusals,
     * the read-back and the kill switch: the mode a module turned on goes off when it lets go, stops, dies or is removed
     * (and only while it is still the mode that module set: the user's own choice stays). Modes are the menu's 3D
     * tokens (lumen-menu ThreeDMode: sbs, tb, sbs_2d, tb_2d, frame_packing) and {@link #STEREO_OFF}.
     * Verbs {@link #STEREO_INFO} ... {@link #STEREO_RECEIVER}; Core posts {@link #EV_STEREO} on every change it sees.
     */
    public static final String CAP_STEREO = "stereo";
    /** stereo.info: {@link #KEY_OPTIONS} (the modes this unit takes), {@link #KEY_VALUE} (the mode now, absent:
     *  unknown), {@link #KEY_HELD} (this module set it), {@link #KEY_BUSY} (another module set it). */
    public static final String STEREO_INFO = "info";
    /** stereo.set {@link #KEY_VALUE}: a mode or off; refused with {@link #KEY_REFUSED} and {@link #KEY_REASON}. */
    public static final String STEREO_SET = "set";
    /** stereo.back: the mode this module set goes off (nothing happens when it no longer shows). */
    public static final String STEREO_BACK = "back";
    /**
     * stereo.receiver: what the HDMI receiver says about the input on screen, at most once per the limit receiver_ms:
     * {@link #KEY_PORT}, {@link #KEY_WIDTH}, {@link #KEY_HEIGHT}, {@link #KEY_INTERLACED} and {@link #KEY_STRUCTURE}
     * (the HDMI 3D_Structure the source announces in its Vendor Specific InfoFrame, -1 when it announces none); refused
     * where the image has no receiver bridge.
     */
    public static final String STEREO_RECEIVER = "receiver";
    /** The 2D mode of stereo.set and stereo.info. */
    public static final String STEREO_OFF = "off";
    /** stereo refusals (KEY_REASON) of Core's own; the menu's stock refusals come as the menu names them. */
    public static final String STEREO_NO_VIDEO = "no_video", STEREO_HDR = "hdr", STEREO_UHD = "uhd",
            STEREO_NOT_A_MODE = "mode", STEREO_VENDOR = "vendor", STEREO_NO_RECEIVER = "no_receiver",
            STEREO_NO_SIGNAL = "no_signal";

    /**
     * Level 7: the calling module's own kernel modules into the running stock kernel (the design notes
     * "Kernel modules"). The module declares its built kernel modules in {@link #KMOD_ASSET}; Core checks them (the
     * kernel's profile in the image's table, sha256, vermagic and module_layout against a stock vendor module, imports
     * only of the kernel and the Lumen port hub) and the image's root loader (lumen_kmod) loads them after the boot as
     * one transaction with rollback and a crash guard. Only modules signed by the Lumen module key; a refusal is
     * {@link #KEY_REFUSED} with {@link #KEY_REASON} (the KMOD_ reasons). Limits: {@link #KEY_PROFILE} (empty: this
     * kernel loads nothing), {@link #KEY_HUB_API} (the image's hub API major for it, 0 none).
     */
    public static final String CAP_KMOD = "kmod";
    /** kmod.info: {@link #KEY_PROFILE}, {@link #KEY_NAMES} (the caller's kernel modules for this kernel),
     *  {@link #KEY_STATES} (loaded, off, failed, blocked), {@link #KEY_REASONS} (per module, "" none), {@link #KEY_ON}
     *  (Core loads them after every boot), {@link #KEY_REASON} when this unit loads nothing. */
    public static final String KMOD_INFO = "info";
    /** kmod.load: the caller's kernel modules for this kernel in (the hub first); Core loads them after every boot. */
    public static final String KMOD_LOAD = "load";
    /** kmod.unload: the caller's kernel modules out (the hub too when nothing else needs it); none after a boot. */
    public static final String KMOD_UNLOAD = "unload";
    /** kmod.param {@link #KEY_NAME} {@link #KEY_KEY} {@link #KEY_VALUE}: a parameter the caller's kmod.rows declares, of
     *  a loaded module; Core keeps it and sets it again after each load. */
    public static final String KMOD_PARAM = "param";
    /** The loader's own verb (Core asks what is loaded); not a module's. */
    public static final String KMOD_STATE = "state";
    /** kmod refusals (KEY_REASON): the unit (no loader in the image, no profile row for this kernel, modules disabled,
     *  the loader's lock after crashes, no stock module to compare with, no answer), the caller (not a trusted module,
     *  no build for this kernel, a parameter it does not declare, a module not loaded), the file (missing, sha256, ELF,
     *  arch, struct module, module_layout, vermagic, name, licence, an import of a vendor module or namespace, the hub
     *  API, no hub of that API; "hub_" + a file reason for the image's hub) and the loader's own refusals and failures
     *  (blocked after a crash, taken, busy, oops, bug, unknown_symbol, disagrees, cfi, insmod, ...). */
    public static final String KMOD_NO_LOADER = "no_loader", KMOD_NO_PROFILE = "no_profile",
            KMOD_MODULES_DISABLED = "modules_disabled", KMOD_DISABLED = "disabled", KMOD_REFERENCE = "reference",
            KMOD_LOADER = "loader", KMOD_CALLER = "caller", KMOD_NO_BUILD = "no_build", KMOD_PARAM_KEY = "param",
            KMOD_NOT_LOADED = "not_loaded", KMOD_MISSING = "missing", KMOD_SHA = "sha", KMOD_ELF = "elf",
            KMOD_ARCH = "arch", KMOD_STRUCT_MODULE = "struct_module", KMOD_MODULE_LAYOUT = "module_layout",
            KMOD_VERMAGIC = "vermagic", KMOD_NAME = "name", KMOD_LICENSE = "license",
            KMOD_VENDOR_IMPORT = "vendor_import", KMOD_NAMESPACE = "namespace", KMOD_API = "api",
            KMOD_NO_HUB = "no_hub", KMOD_BLOCKED = "blocked";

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
    /** The projector's 3D mode changed (level 6): value = the mode now (CAP_STEREO tokens, or off). */
    public static final String EV_STEREO = "stereo";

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
    /** OP_INFO (level 5): the unit's product name (Build.MODEL) and the device name the user gave it. */
    public static final String KEY_NAME = "name";
    public static final String KEY_DEVICE = "device";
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
    /**
     * frames.stats: the dynamic black's own measures of the picture between the bars, subtitles included: the level of
     * the brightest 0.05 % by each pixel's brightest channel, the near-white pixels that are not warm (code 250 or more)
     * and the pixels counted for both.
     */
    public static final String KEY_PEAK = "peak";
    public static final String KEY_WHITE = "white";
    public static final String KEY_AREA = "area";
    /** frames answers: the frame's number (each call answers the first frame newer than the caller's last). */
    public static final String KEY_FRAME_SEQ = "seq";
    /** frames asks: answer the first frame newer than this number (the caller's own last; none: this session's last). */
    public static final String KEY_AFTER = "after";
    /** dble.off asks: the caller drives the laser itself and owns DBLE while it holds it (1). */
    public static final String KEY_OWNER = "owner";
    /** frames.info and every dble answer: the user's DBLE strength, {@link #DBLE_LOW}, {@link #DBLE_HIGH} or "" unknown. */
    public static final String KEY_DBLE_LEVEL = "dble_level";
    public static final String DBLE_LOW = "low", DBLE_HIGH = "high";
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
    /** control: a yes/no answer or ask (awake, muted, picture off, lens memory present). */
    public static final String KEY_ON = "on";
    /** control.lens_step: how many steps. */
    public static final String KEY_STEPS = "steps";
    /** control.lens_memory: the stored positions' ids (int[]); control.lens_recall: the one to move to (an int). */
    public static final String KEY_SLOTS = "slots";
    public static final String KEY_SLOT = "slot";
    /** control.lens_memory: the id the lens stands on (-1: none) and whether a move runs. */
    public static final String KEY_CURRENT = "current";
    public static final String KEY_MOVING = "moving";
    /** stereo.receiver: the HDMI input the receiver reads (the receiver's own port number). */
    public static final String KEY_PORT = "port";
    /** stereo.receiver: the signal is interlaced. */
    public static final String KEY_INTERLACED = "interlaced";
    /** stereo.receiver: the HDMI 3D_Structure the source announces (0 frame packing, 6 top and bottom, 8 side by side
     *  half, 3 side by side full ...), -1 when it announces none. */
    public static final String KEY_STRUCTURE = "structure";
    /** kmod: the running kernel's profile (kprofiles.tsv), the image's hub API for it, per module states and reasons. */
    public static final String KEY_PROFILE = "profile";
    public static final String KEY_HUB_API = "hub_api";
    public static final String KEY_STATES = "states";
    public static final String KEY_REASONS = "reasons";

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
    /** A module's kernel modules, an asset of its APK (lumen-core KmodRows grammar), the .ko files next to it. */
    public static final String KMOD_ASSET = "lumen_kmod/kmod.rows";
    /** The key of a row's value in the module's settings store in Core (settings.get "row.ID" reads it too). */
    public static final String ROW_KEY_PREFIX = "row.";

    /** The settings key of row {@code id}'s value. */
    public static String rowKey(String id) {
        return ROW_KEY_PREFIX + id;
    }

    /**
     * Level 5: the key of a running module's live line under its row {@code id} (settings.put NOTE_KEY_PREFIX + ID):
     * while the row is on, the menu shows that text under it instead of the row's summary (the network API app: its
     * pairing code and address); a module removes it when it stops, and Core ignores it while the row is off.
     */
    public static final String NOTE_KEY_PREFIX = "note.";

    public static String noteKey(String id) {
        return NOTE_KEY_PREFIX + id;
    }

    /** True when {@code op} names a family capability ("light.set"): its part before the separator. */
    public static String capabilityOf(String op) {
        if (op == null) return null;
        int i = op.indexOf(CAPABILITY_SEPARATOR);
        return i <= 0 || i == op.length() - 1 ? null : op.substring(0, i);
    }
}
