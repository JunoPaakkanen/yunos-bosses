package com.yuno.yunosbosses.util;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import net.minecraft.util.math.Vec3d;

public class BeamManager {
    // List for active beams
    public static final List<ActiveBeam> ACTIVE_BEAMS = new ArrayList<>();

    public static void addBeam(UUID ownerUuid, Vec3d start, int range, int chargeTicks, int durationTicks, float radius, boolean useCustomStart, Vec3d direction) {
        ACTIVE_BEAMS.add(new ActiveBeam(ownerUuid, start, range, chargeTicks, durationTicks, radius, useCustomStart, direction));
    }

    // Legacy overload
    public static void addBeam(UUID ownerUuid, Vec3d start, int range, int maxTicks, boolean useCustomStart, Vec3d direction) {
        ACTIVE_BEAMS.add(new ActiveBeam(ownerUuid, start, range, 20, Math.max(1, maxTicks - 20), 0.4F, useCustomStart, direction));
    }

    public static void clear() {
        ACTIVE_BEAMS.clear();
    }

    public static void tick() {
        for (int i = ACTIVE_BEAMS.size() - 1; i >= 0; i--) {
            ActiveBeam beam = ACTIVE_BEAMS.get(i);

            beam.incrementAge();

            if (beam.isExpired()) {
                ACTIVE_BEAMS.remove(i);
            }
        }
    }
}
