// SPDX-License-Identifier: GPL-3.0-or-later
package com.pschmitt.keywatch;

import java.util.HashSet;
import java.util.Set;

/**
 * Whether the buttons are handled right now, for the notification and the app's screen, and what an outage
 * writes to the log: each kind of error once and a line when it is over, so that it does not push out the
 * history before it.
 */
final class Health {
    enum State {
        CONNECTING("Connecting to the TV's adb. If the TV asks to allow USB debugging, choose \"Always allow\"."),
        WATCHING("Remote buttons are handled"),
        NO_ADB("Remote buttons are not handled: can't connect to the TV's adb. Check that network debugging is on "
                + "and allowed for this app."),
        NO_REMOTE("Remote buttons are not handled: the TV does not see the remote."),
        NO_WATCHER("Remote buttons are not handled: the watcher does not start.");

        final String text;

        State(String text) {
            this.text = text;
        }
    }

    // Error texts can hold changing details; past this many the outage is known well enough.
    private static final int MAX_ERRORS = 5;

    private final Set<String> logged = new HashSet<>();
    private volatile State state = State.CONNECTING;
    private long failingSince;
    private int failures;

    State state() {
        return state;
    }

    boolean failing() {
        return failures > 0;
    }

    /** Notes a failed check; returns the line to log, or null when it was logged before in this outage. */
    String failed(State now, String error, long nowMs) {
        if (failures++ == 0) failingSince = nowMs;
        state = now;
        return logged.size() < MAX_ERRORS && logged.add(error) ? error : null;
    }

    /** Notes a good check; returns the line to log after an outage, else null. */
    String ok(long nowMs) {
        state = State.WATCHING;
        if (failures == 0) return null;
        String line = "working again after " + Math.max(1, (nowMs - failingSince) / 60_000) + " min, "
                + failures + (failures == 1 ? " failed try" : " failed tries");
        failures = 0;
        logged.clear();
        return line;
    }
}
