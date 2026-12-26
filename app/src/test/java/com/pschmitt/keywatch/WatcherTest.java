// SPDX-License-Identifier: GPL-3.0-or-later
package com.pschmitt.keywatch;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.concurrent.TimeUnit;

/**
 * Runs the real watcher script with a fake getevent, whose remote is a plain file. Like the real one it keeps a
 * replaced device open and never ends by itself.
 */
public class WatcherTest {
    private static final String GETEVENT = "#!/bin/sh\n"
            + "if [ \"$1\" = -pl ]; then\n"
            + "    [ -e DIR/input/event6 ] || exit 0\n"
            + "    echo 'add device 1: DIR/input/event6'\n"
            + "    echo '  name:     \"Google TV Remote Keyboard\"'\n"
            + "    exit\n"
            + "fi\n"
            + "exec 4< \"$1\"\n"
            + "cat <&4\n"
            + "while :; do sleep 1; done\n";
    private static final String YOUTUBE = "0004 0004 000c0077\n0001 00f0 00000001\n0001 00f0 00000000\n";
    private static final String STAR = "0004 0004 000c0186\n0001 01a7 00000001\n0001 01a7 00000000\n";
    private static final String NETFLIX = "0004 0004 000c0078\n0001 00f0 00000001\n";

    private File dir;
    private String script;
    private Process watcher;

    @Before
    public void start() throws Exception {
        dir = Files.createTempDirectory("kw").toFile();
        assertTrue(new File(dir, "input").mkdir());
        executable("getevent", GETEVENT.replace("DIR", dir.getPath()));
        executable("monkey", "#!/bin/sh\necho \"$2\" >> " + dir + "/launched\n");
        script = Script.build(new String[] {"000c0077:youtube", "000c0186:jellyfin"})
                .replace("/data/local/tmp", dir.getPath());
        executable("keywatch.sh", script);
    }

    @After
    public void stop() throws Exception {
        if (watcher == null) return;
        sh("p=$(cat " + dir + "/keywatch.pid); pkill -P $p; kill $p");
        watcher.waitFor(5, TimeUnit.SECONDS);
    }

    @Test
    public void followsAReplacedRemote() throws Exception {
        remote(YOUTUBE + NETFLIX);
        run();
        waitFor("youtube");
        assertEquals("alive", check());

        remote(STAR);
        waitFor("youtube\njellyfin");
        assertEquals("alive", check());
    }

    @Test
    public void saysWhenThereIsNoRemote() throws Exception {
        run();
        waitForPid();
        assertEquals("no remote", check());
        remote(STAR);
        waitFor("jellyfin");
        assertEquals("alive", check());
    }

    @Test
    public void theAppsCheckStopsAReaderOfADeletedRemote() throws Exception {
        // a watcher like the one of 1.1, which does not look after its reader
        script = "#!/bin/sh\n# keywatch\necho $$ > " + dir + "/keywatch.pid\n"
                + "while :; do getevent " + dir + "/input/event6; sleep 1; done\n";
        executable("keywatch.sh", script);
        remote("");
        run();
        waitForPid();
        Thread.sleep(500);
        assertEquals("alive", check());
        remote("");
        assertEquals("unstuck", check());
        Thread.sleep(2000);
        assertEquals("alive", check());
    }

    /** Puts a new device in the place of the old one, as the TV does. */
    private void remote(String events) throws IOException {
        File device = new File(dir, "input/event6");
        File next = new File(dir, "next");
        Files.write(next.toPath(), events.getBytes(StandardCharsets.UTF_8));
        Files.deleteIfExists(device.toPath());
        assertTrue(next.renameTo(device));
    }

    private void run() throws IOException {
        // through sh: there is no /system/bin/sh here
        ProcessBuilder builder = new ProcessBuilder("sh", dir + "/keywatch.sh");
        builder.environment().merge("PATH", dir.getPath(), (path, mine) -> mine + ":" + path);
        watcher = builder.redirectErrorStream(true).redirectOutput(new File(dir, "output")).start();
    }

    private String check() throws Exception {
        return sh(Script.checkCommand(script).replace("/data/local/tmp", dir.getPath()));
    }

    private String sh(String command) throws Exception {
        Process process = new ProcessBuilder("sh", "-c", command).redirectErrorStream(true).start();
        return new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
    }

    private void waitForPid() throws Exception {
        for (int i = 0; i < 50 && !new File(dir, "keywatch.pid").exists(); i++) Thread.sleep(100);
    }

    private void waitFor(String launched) throws Exception {
        File file = new File(dir, "launched");
        String now = "";
        for (int i = 0; i < 150; i++) {
            if (file.exists()) now = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8).trim();
            if (now.equals(launched)) return;
            Thread.sleep(100);
        }
        assertEquals(launched, now);
    }

    private void executable(String name, String text) throws IOException {
        File file = new File(dir, name);
        Files.write(file.toPath(), text.getBytes(StandardCharsets.UTF_8));
        assertTrue(file.setExecutable(true));
    }
}
