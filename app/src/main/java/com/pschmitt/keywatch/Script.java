// SPDX-License-Identifier: GPL-3.0-or-later
package com.pschmitt.keywatch;

import android.content.Context;
import android.util.Base64;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;

/**
 * The watcher script that runs as the shell user on the TV. It reads the remote's input device (found by name,
 * the /dev/input node changes between boots) and starts an app for the buttons listed in res/values/config.xml.
 * getevent does not end when the remote's device is replaced, it spins on the deleted one, so the script checks every
 * two seconds that its reader still has the current device open.
 * It keeps a lock, so a second start does nothing.
 */
final class Script {
    static final String PATH = "/data/local/tmp/keywatch.sh";
    static final String PID = "/data/local/tmp/keywatch.pid";

    private static final String ALIVE = "grep -q keywatch \"/proc/$(cat " + PID + " 2>/dev/null)/cmdline\" 2>/dev/null";

    private Script() {
    }

    /**
     * Prints "outdated" when the TV has no or another script; else starts the watcher unless it runs, and prints
     * "started" or "not running". For a running watcher it prints "alive" when it reads the remote, "no remote" when
     * it has nothing to read, and "unstuck" after stopping a reader of a deleted device (the watcher starts a new one).
     */
    static String checkCommand(String script) {
        return "case \"$(md5sum " + PATH + " 2>/dev/null)\" in " + md5(script) + "*) ;; *) echo outdated; exit;; esac; "
                + "if " + ALIVE + "; then "
                + "reader() { pgrep -x -P \"$(cat " + PID + ")\" getevent; }; "
                // there is none for a few seconds while the watcher changes to another device
                + "r=$(reader) || { sleep 6; r=$(reader); } || { echo no remote; exit; }; "
                + "if ls -l \"/proc/$r/fd\" 2>/dev/null | grep -q '/input/event.*(deleted)'; then kill \"$r\"; echo unstuck; exit; fi; "
                + "echo alive; exit; fi; "
                // setsid + the short sleep: the watcher must not be attached when this adb session closes
                + "setsid " + PATH + " > /dev/null 2>&1 < /dev/null & sleep 2; "
                + "if " + ALIVE + "; then echo started; else echo not running; fi";
    }

    /** Writes the script and stops the old watcher (and its children) so that the new one can start. */
    static String installCommand(String script) {
        String encoded = Base64.encodeToString(script.getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP);
        return "echo " + encoded + " | base64 -d > " + PATH + ".new && "
                + "mv " + PATH + ".new " + PATH + " && chmod 755 " + PATH + "; "
                + "p=$(cat " + PID + " 2>/dev/null); "
                + "if [ -n \"$p\" ]; then pkill -P $p; kill $p; fi";
    }

    private static String md5(String text) {
        try {
            StringBuilder hex = new StringBuilder();
            for (byte b : MessageDigest.getInstance("MD5").digest(text.getBytes(StandardCharsets.UTF_8))) {
                hex.append(String.format(Locale.US, "%02x", b));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    static String build(Context context) {
        return build(context.getResources().getStringArray(R.array.app_keys));
    }

    static String build(String[] appKeys) {
        StringBuilder cases = new StringBuilder();
        for (String entry : appKeys) {
            int colon = entry.indexOf(':');
            String scan = entry.substring(0, colon).trim();
            String pkg = entry.substring(colon + 1).trim();
            // both end up in a shell script: allow only what a scan code and a package name are made of
            if (!scan.matches("[0-9a-f]{8}") || !pkg.matches("[A-Za-z0-9_.]+")) {
                throw new IllegalArgumentException("bad app_keys entry: " + entry);
            }
            cases.append("                    ").append(scan).append(") launch ").append(pkg).append(" ;;\n");
        }
        return "#!/system/bin/sh\n"
                + "# Written by the KeyWatch app; edit res/values/config.xml there, not this file.\n"
                + "LOCK=" + PID + "\n"
                + "# After a reboot the pid in the lock file can belong to an unrelated process, so check its name too.\n"
                + "if [ -f \"$LOCK\" ] && grep -q keywatch \"/proc/$(cat \"$LOCK\")/cmdline\" 2>/dev/null; then\n"
                + "    exit 0\n"
                + "fi\n"
                + "echo $$ > \"$LOCK\"\n"
                + "\n"
                + "launch() {\n"
                + "    monkey -p \"$1\" -c android.intent.category.LEANBACK_LAUNCHER 1 > /dev/null 2>&1 &\n"
                + "}\n"
                + "\n"
                + "# Ends the reader $1 once $2 is no longer the device it has open: getevent itself never notices.\n"
                + "guard() {\n"
                + "    while sleep 2; do\n"
                + "        kill -0 \"$1\" 2>/dev/null || return\n"
                + "        for fd in /proc/\"$1\"/fd/*; do\n"
                + "            [ \"$fd\" -ef \"$2\" ] && continue 2\n"
                + "        done\n"
                + "        kill \"$1\"\n"
                + "        return\n"
                + "    done\n"
                + "}\n"
                + "\n"
                + "while :; do\n"
                + "    dev=$(getevent -pl 2>/dev/null | awk '/^add device/ {d = $4} /name:.*\"Google TV Remote Keyboard\"/ {print d; exit}')\n"
                + "    if [ -z \"$dev\" ]; then\n"
                + "        sleep 5\n"
                + "        continue\n"
                + "    fi\n"
                + "    scan=\"\"\n"
                + "    # the first line is the reader's pid\n"
                + "    sh -c 'echo \"reader $$\"; exec getevent \"$1\"' sh \"$dev\" 2>/dev/null | while read -r type code value; do\n"
                + "        case \"$type $code\" in\n"
                + "            \"reader \"*) guard \"$code\" \"$dev\" & ;;\n"
                + "            \"0004 0004\") scan=$value ;;\n"
                + "            \"0001 00f0\" | \"0001 01a7\")\n"
                + "                [ \"$value\" = \"00000001\" ] || continue\n"
                + "                case \"$scan\" in\n"
                + cases
                + "                esac\n"
                + "                ;;\n"
                + "        esac\n"
                + "    done\n"
                + "    sleep 1\n"
                + "done\n";
    }
}
