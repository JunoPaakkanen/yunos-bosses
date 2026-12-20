package com.yuno.yunosbosses.util;

import com.yuno.yunosbosses.YunosBosses;

import java.util.ArrayList;
import java.util.List;

public class DelayedServerEffects {
    private static final List<DelayedTask> TASKS = new ArrayList<>();

    private record DelayedTask(int remainingTicks, Runnable action) {}

    public static void delay(int ticks, Runnable action) {
        if (action == null) return;
        TASKS.add(new DelayedTask(ticks, action));
    }

    public static void clear() {
        TASKS.clear();
    }

    public static void tick() {
        if (TASKS.isEmpty()) return;

        List<Runnable> ready = new ArrayList<>();
        for (int i = TASKS.size() - 1; i >= 0; i--) {
            DelayedTask task = TASKS.get(i);
            int nextTicks = task.remainingTicks - 1;

            if (nextTicks <= 0) {
                TASKS.remove(i);
                ready.add(task.action);
            } else {
                TASKS.set(i, new DelayedTask(nextTicks, task.action));
            }
        }

        for (Runnable action : ready) {
            try {
                action.run();
            } catch (Exception e) {
                YunosBosses.LOGGER.error("Error executing delayed server effect", e);
            }
        }
    }
}
