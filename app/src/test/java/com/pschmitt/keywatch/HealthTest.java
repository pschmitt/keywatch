// SPDX-License-Identifier: GPL-3.0-or-later
package com.pschmitt.keywatch;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class HealthTest {
    private final Health health = new Health();

    @Test
    public void saysHandledOnlyAfterAGoodCheck() {
        assertEquals(Health.State.CONNECTING, health.state());
        assertNull(health.ok(0));
        assertEquals(Health.State.WATCHING, health.state());
        health.failed(Health.State.NO_ADB, "refused", 0);
        assertEquals(Health.State.NO_ADB, health.state());
    }

    @Test
    public void aLongOutageIsTwoLines() {
        int lines = 0;
        for (int i = 0; i < 1000; i++) {
            if (health.failed(Health.State.NO_ADB, "refused", i * 15_000L) != null) lines++;
        }
        assertEquals(1, lines);
        assertTrue(health.failing());
        assertEquals("working again after 250 min, 1000 failed tries", health.ok(1000 * 15_000L));
        assertFalse(health.failing());
        assertNull(health.ok(0));
    }

    @Test
    public void aDifferentErrorIsLoggedButNotWithoutLimit() {
        assertEquals("a", health.failed(Health.State.NO_ADB, "a", 0));
        assertEquals("b", health.failed(Health.State.NO_ADB, "b", 0));
        assertNull(health.failed(Health.State.NO_ADB, "a", 0));
        int lines = 0;
        for (int i = 0; i < 100; i++) if (health.failed(Health.State.NO_ADB, "error " + i, 0) != null) lines++;
        assertEquals(3, lines);
    }

    @Test
    public void theNextOutageIsLoggedAgain() {
        health.failed(Health.State.NO_ADB, "refused", 0);
        health.ok(0);
        assertEquals("refused", health.failed(Health.State.NO_ADB, "refused", 0));
    }
}
