// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package android.view;

/** Host stub: the key codes the keys package names (values of the Android 14 KeyEvent) and one key event. */
public class KeyEvent extends InputEvent {
    public static final int ACTION_DOWN = 0, ACTION_UP = 1, FLAG_FROM_SYSTEM = 0x8;
    public static final int KEYCODE_HOME = 3, KEYCODE_BACK = 4, KEYCODE_DPAD_UP = 19, KEYCODE_DPAD_DOWN = 20,
            KEYCODE_DPAD_LEFT = 21, KEYCODE_DPAD_RIGHT = 22, KEYCODE_DPAD_CENTER = 23, KEYCODE_VOLUME_UP = 24,
            KEYCODE_VOLUME_DOWN = 25, KEYCODE_POWER = 26, KEYCODE_ENTER = 66, KEYCODE_ESCAPE = 111,
            KEYCODE_NUMPAD_ENTER = 160, KEYCODE_VOLUME_MUTE = 164, KEYCODE_STB_POWER = 179;

    private final int action, code, repeat;
    private final boolean canceled;
    private int deviceId, flags, source;

    public KeyEvent(int action, int code) { this(action, code, 0, false); }

    public KeyEvent(long down, long when, int action, int code, int repeat, int meta, int deviceId, int scancode, int flags,
            int source) {
        this(action, code, repeat, false);
        this.deviceId = deviceId;
        this.flags = flags;
        this.source = source;
    }

    public int getDeviceId() { return deviceId; }

    public int getFlags() { return flags; }

    public int getSource() { return source; }

    /** Not Android: a repeat count and the canceled flag for the tests. */
    public KeyEvent(int action, int code, int repeat, boolean canceled) {
        this.action = action;
        this.code = code;
        this.repeat = repeat;
        this.canceled = canceled;
    }

    public int getAction() { return action; }

    public int getKeyCode() { return code; }

    public int getRepeatCount() { return repeat; }

    public boolean isCanceled() { return canceled; }
}
