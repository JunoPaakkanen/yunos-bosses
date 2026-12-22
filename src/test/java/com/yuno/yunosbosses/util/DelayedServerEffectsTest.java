package com.yuno.yunosbosses.util;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

public class DelayedServerEffectsTest {

    @Test
    public void actionDoesNotRunBeforeDelayTicksPass() {
        // Arrange
        int delayTicks = 10;
        AtomicBoolean actionRan = new AtomicBoolean(false);
        DelayedServerEffects.delay(delayTicks, () -> actionRan.set(true));

        // Act
        for (int i = 0; i < delayTicks - 1; i++) {
            DelayedServerEffects.tick();
        }

        // Assert
        assertFalse(actionRan.get(), "Action ran before delay ticks passed.");
    }

    @Test
    public void actionRunsOnlyAfterDelayTicksPass() {
        // Arrange
        int delayTicks = 10;
        AtomicBoolean actionRan = new AtomicBoolean(false);
        DelayedServerEffects.delay(delayTicks, () -> actionRan.set(true));

        // Act
        for (int i = 0; i < delayTicks; i++) {
            DelayedServerEffects.tick();
        }

        // Assert
        assertTrue(actionRan.get(), "Action did not run after delay ticks passed.");
    }

    @AfterEach
    public void cleanup() {
        DelayedServerEffects.clear();
    }
}
