package com.yuno.yunosbosses.entity.goal;

import com.yuno.yunosbosses.entity.character.FernEntity;
import com.yuno.yunosbosses.entity.goal.ability.BossAbility;
import com.yuno.yunosbosses.entity.goal.ability.DefensiveProjectileShieldAbility;
import com.yuno.yunosbosses.entity.goal.ability.MeleeAttackAbility;
import com.yuno.yunosbosses.entity.goal.ability.SpellCastAbility;
import com.yuno.yunosbosses.entity.goal.ability.fern.FernAerialBarrageAbility;
import com.yuno.yunosbosses.entity.goal.ability.fern.FernMeleeComboAbility;
import com.yuno.yunosbosses.entity.goal.ability.fern.FernStealthSnipeAbility;
import com.yuno.yunosbosses.spell.ModSpells;

public class FernAttackGoal extends AbstractBossAttackGoal {
    private final FernEntity fern;

    public FernAttackGoal(FernEntity fern, double speed) {
        super(fern, speed);
        this.fern = fern;

        // Ideal distance: 12.0 blocks (Long-Range Rapid-Fire Artillery & Sniper archetype)
        this.setIdealDistance(12.0);

        // 1. Reactive Defensive Barrier (fast 75-tick cooldown)
        this.registerAbility(new DefensiveProjectileShieldAbility(14.0, 0, 75, () -> ModSpells.DEFENSIVE_MAGIC));

        // 2. Close-Quarters 1-2 Alternating Punch Combo + Point-Blank Zoltraak Blast (0.0 to 3.5 blocks)
        this.registerAbility(new FernMeleeComboAbility());

        // 3. Stealth / Mana Concealment Snipe (Bushwhack teleport + Level 2/3 Charged Zoltraak)
        this.registerAbility(new FernStealthSnipeAbility());

        // 4. Aerial Hover Barrage (Flight Magic ascent + angled overhead Killing Magic Barrage)
        this.registerAbility(new FernAerialBarrageAbility());

        // 5. Signature Rapid-Fire Killing Magic Barrage (3.5 to 24.0 blocks) - Fast 9-tick windup, 12-tick recovery, 45-tick cooldown
        this.registerAbility(new SpellCastAbility(3.5, 24.0, 9, 12, 45, () -> ModSpells.KILLING_MAGIC_BARRAGE));

        // 6. Quick-Draw Zoltraak Beam (3.5 to 38.0 blocks) - Ultra-fast 8-tick windup, 11-tick recovery
        this.registerAbility(new SpellCastAbility(3.5, 38.0, 8, 11, () -> ModSpells.KILLING_MAGIC));
    }

    @Override
    protected void onAbilityStarted(BossAbility ability) {
        if (ability instanceof SpellCastAbility || ability instanceof DefensiveProjectileShieldAbility) {
            this.fern.triggerCastAnim();
        } else if (ability instanceof MeleeAttackAbility) {
            this.fern.triggerAttackAnim();
        }
    }
}
