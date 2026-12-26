// SPDX-License-Identifier: GPL-3.0-or-later
package com.pschmitt.keywatch;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/** Runs the check in a real shell, with the TV's paths moved to a temporary directory. */
public class ScriptTest {
    private static final String WATCHER = "#!/bin/sh\necho $$ > DIR/keywatch.pid\nDIR/getevent &\nsleep 30\n";

    private String check(File dir, String script) throws Exception {
        String command = Script.checkCommand(script).replace("/data/local/tmp", dir.getPath());
        Process process = new ProcessBuilder("sh", "-c", command).redirectErrorStream(true).start();
        return new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
    }

    @Test
    public void startsTheWatcherOnceAndNoticesAnotherScript() throws Exception {
        File dir = Files.createTempDirectory("kw").toFile();
        String script = WATCHER.replace("DIR", dir.getPath());
        assertEquals("outdated", check(dir, script));
        File reader = new File(dir, "getevent");
        Files.write(reader.toPath(), "#!/bin/sh\nsleep 30\n".getBytes(StandardCharsets.UTF_8));
        reader.setExecutable(true);

        File file = new File(dir, "keywatch.sh");
        Files.write(file.toPath(), script.getBytes(StandardCharsets.UTF_8));
        file.setExecutable(true);
        assertEquals("started", check(dir, script));
        assertEquals("alive", check(dir, script));
        assertEquals("outdated", check(dir, script + "# newer\n"));

        String pid = new String(Files.readAllBytes(new File(dir, "keywatch.pid").toPath())).trim();
        new ProcessBuilder("kill", pid).start().waitFor();
        Files.write(file.toPath(), "#!/bin/sh\nexit 1\n".getBytes(StandardCharsets.UTF_8));
        assertEquals("not running", check(dir, "#!/bin/sh\nexit 1\n"));
    }
}
