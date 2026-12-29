// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.voice;

/** What a command is. {@link #settled}: how long its words stand before it is done while the key is still held; below 0: it waits for the key. */
public enum CommandKind {
    OPEN_APP, VOLUME_UP(Commands.SETTLED_MS), VOLUME_DOWN(Commands.SETTLED_MS), VOLUME_SET(Commands.NUMBER_MS), MUTE(Commands.SETTLED_MS),
    UNMUTE(Commands.SETTLED_MS), PAUSE(Commands.SETTLED_MS), PLAY(Commands.SETTLED_MS), NEXT(Commands.SETTLED_MS), PREVIOUS(Commands.SETTLED_MS),
    FORWARD(Commands.NUMBER_MS), BACK(Commands.NUMBER_MS), PLAYING(Commands.SETTLED_MS), HOME(Commands.SETTLED_MS),
    SETTINGS(Commands.SETTLED_MS), SECTION(Commands.NUMBER_MS), SCREEN(Commands.SETTLED_MS), AUTOFOCUS(Commands.SETTLED_MS), KEYSTONE(Commands.SETTLED_MS),
    INPUT(Commands.SETTLED_MS), LIGHT_UP(Commands.SETTLED_MS), LIGHT_DOWN(Commands.SETTLED_MS), LIGHT_SET(Commands.NUMBER_MS), CHOICE(Commands.SETTLED_MS),
    EYE_ON(Commands.SETTLED_MS), EYE_OFF(Commands.SETTLED_MS), TIMER(Commands.NUMBER_MS), TIMER_OFF(Commands.SETTLED_MS), TIMER_LEFT(Commands.SETTLED_MS),
    /** The projector goes to sleep: only when the key is up, so that nobody is cut off by half a sentence. */
    SLEEP,
    TIME(Commands.SETTLED_MS), DATE(Commands.SETTLED_MS), WEATHER(Commands.SETTLED_MS), HELP(Commands.SETTLED_MS), SEARCH, YOUTUBE, UNKNOWN;

    final long settled;

    CommandKind() { this(-1); }

    CommandKind(long settled) { this.settled = settled; }
}
