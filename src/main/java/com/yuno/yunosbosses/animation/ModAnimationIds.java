package com.yuno.yunosbosses.animation;

import net.minecraft.util.Identifier;

/**
 * Common-safe animation and layer identifiers.
 * Kept separate from {@link ModAnimations} so server-side / common code
 * never triggers classloading of client-only Player Animation Library classes.
 */
public final class ModAnimationIds {
    private ModAnimationIds() {}

    // Action animation slot (for one-shot triggered animations like kicks and domain expansions)
    public static final Identifier ANIM_SLOT = Identifier.of("yunosbosses", "animation");
    // Continuous movement animation slot (for sprinting / running)
    public static final Identifier SPRINT_SLOT = Identifier.of("yunosbosses", "sprint_animation");

    // Animations
    public static final Identifier KICK_ANIM = Identifier.of("yunosbosses", "kick");
    public static final Identifier KICK_ANIM_2 = Identifier.of("yunosbosses", "kick_2");
    public static final Identifier DOMAIN_EXPANSION_SHRINE_ANIM = Identifier.of("yunosbosses", "domain_expansion");
    public static final Identifier RUN_ANIM = Identifier.of("yunosbosses", "run");
    public static final Identifier FLAME_ARROW_ANIM = Identifier.of("yunosbosses", "flame_arrow");
}
