package com.yuno.yunosbosses.spell.implementation.misc;

import com.yuno.yunosbosses.component.ModEntityComponents;
import com.yuno.yunosbosses.domain.clash.DomainClashManager;
import com.yuno.yunosbosses.sound.ModSounds;
import com.yuno.yunosbosses.spell.Spell;
import com.yuno.yunosbosses.spell.SpellRarity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Identifier;
import net.minecraft.world.World;

import java.util.List;

public class ReverseCursedTechnique extends Spell {

    private static final float NORMAL_HEAL_AMOUNT = 7.0F;
    private static final int COOLDOWN_TICKS = 50; // 2.5 seconds

    public ReverseCursedTechnique(Identifier id, SpellRarity rarity) { super(id, true, rarity); }

    @Override
    public float getManaCost(LivingEntity caster) {
        boolean isTransformed = ModEntityComponents.TRANSFORMATION_DATA.get(caster).isTransformed();
        if (isTransformed) {
            return ModEntityComponents.MANA.get(caster).getMaxMana();
        }
        return 50.0F;
    }

    @Override
    public int getCooldownTicks(LivingEntity caster) {
        return COOLDOWN_TICKS;
    }

    @Override
    public Text getManaCostTooltip(PlayerEntity player) {
        return Text.literal("Mana Cost: 50").formatted(Formatting.AQUA);
    }

    @Override
    public void appendVariantTooltips(PlayerEntity player, List<Text> tooltip) {
        tooltip.add(Text.literal("\u2022 Normal Cast: ").formatted(Formatting.GOLD)
                .append(Text.literal("Restores 7 HP").formatted(Formatting.GRAY)));
        tooltip.add(Text.literal("\u2022 Sneak Cast (in Burnout): ").formatted(Formatting.GOLD)
                .append(Text.literal("Resets Technique Burnout, inflicts Brain Damage (max 5)").formatted(Formatting.GRAY)));
    }

    @Override
    public void cast(World world, LivingEntity caster, ItemStack staff) {
        if (!world.isClient) {
            // If transformed
            var transformationComponent = ModEntityComponents.TRANSFORMATION_DATA.get(caster);
            if (transformationComponent.isTransformed()) {
                // Heal the caster to full health
                caster.heal(caster.getMaxHealth());

                // Reverse transformation
                transformationComponent.setTransformed(false);

                // Allow changing spells
                var spellComponent = ModEntityComponents.SPELL_DATA.get(caster);
                spellComponent.setCanChangeSpell(true);
                ModEntityComponents.SPELL_DATA.sync(caster);

                // Play voice line
                caster.getWorld().playSound(null, caster.getX(), caster.getY(), caster.getZ(),
                        ModSounds.HONORED_ONE, SoundCategory.NEUTRAL, 1.0f, 1.0f + (caster.getRandom().nextFloat() * 0.2f - 0.1f));

                // Allow mana regeneration
                var manaComponent = ModEntityComponents.MANA.get(caster);
                manaComponent.setManaRegen(0.25F);
                ModEntityComponents.MANA.sync(caster);

                if (world instanceof ServerWorld serverWorld) {
                    // Spawn particles
                    serverWorld.spawnParticles(
                            ParticleTypes.HAPPY_VILLAGER,
                            caster.getX(), caster.getY() + 1.0, caster.getZ(),
                            20, 0.5, 0.5, 0.5, 0.1
                    );

                    // Play sound
                    serverWorld.playSound(null, caster.getX(), caster.getY(), caster.getZ(),
                            SoundEvents.ENTITY_PLAYER_LEVELUP, SoundCategory.PLAYERS,
                            1.0f, 1.0f);
                }
            } else if (DomainClashManager.hasBurnout(caster.getUuid()) && caster.isSneaking()) {
                // Sneak cast while in technique burnout
                int currentBrainDamage = transformationComponent.getBrainDamage();

                if (currentBrainDamage >= 5) {
                    // Brain is too severely damaged to reset Technique Burnout
                    if (caster instanceof PlayerEntity player) {
                        player.sendMessage(Text.literal("\u00a74Your brain is too damaged to reset Technique Burnout!\u00a7r"), true);
                    }
                    if (world instanceof ServerWorld serverWorld) {
                        caster.damage(serverWorld, caster.getDamageSources().magic(), 6.0F);
                        caster.addStatusEffect(new StatusEffectInstance(StatusEffects.NAUSEA, 140, 1));
                        caster.addStatusEffect(new StatusEffectInstance(StatusEffects.WEAKNESS, 140, 1));
                        serverWorld.spawnParticles(ParticleTypes.DAMAGE_INDICATOR,
                                caster.getX(), caster.getEyeY(), caster.getZ(),
                                12, 0.3, 0.2, 0.3, 0.1);
                        serverWorld.playSound(null, caster.getX(), caster.getY(), caster.getZ(),
                                SoundEvents.ENTITY_WARDEN_HEARTBEAT, SoundCategory.PLAYERS, 1.5f, 0.7f);
                    }
                    return;
                }

                // Destroy and then heal the brain to refresh technique burnout
                DomainClashManager.removeBurnout(caster.getUuid());

                // Consequently, the caster suffers long-lasting brain damage
                int newBrainDamage = currentBrainDamage + 1;
                transformationComponent.setBrainDamage(newBrainDamage);

                if (caster instanceof PlayerEntity player) {
                    String warning = newBrainDamage >= 5
                            ? "\u00a74Technique Burnout reset! CRITICAL Brain Damage (5/5) \u2014 Domain Expansion locked!\u00a7r"
                            : "\u00a7cTechnique Burnout reset! Brain Damage: " + newBrainDamage + "/5\u00a7r";
                    player.sendMessage(Text.literal(warning), true);
                }

                if (world instanceof ServerWorld serverWorld) {
                    serverWorld.spawnParticles(ParticleTypes.DAMAGE_INDICATOR,
                            caster.getX(), caster.getEyeY(), caster.getZ(),
                            4 + newBrainDamage * 2, 0.25, 0.15, 0.25, 0.08);
                    serverWorld.playSound(null, caster.getX(), caster.getY(), caster.getZ(),
                            SoundEvents.ENTITY_WARDEN_HEARTBEAT, SoundCategory.PLAYERS, 1.2f, 1.0f - (newBrainDamage * 0.08f));

                    // Escalating hemorrhage symptoms at higher brain damage levels
                    if (newBrainDamage >= 3) {
                        float hemorrhageDamage = (newBrainDamage - 2) * 2.0F;
                        caster.damage(serverWorld, caster.getDamageSources().magic(), hemorrhageDamage);
                        caster.addStatusEffect(new StatusEffectInstance(StatusEffects.NAUSEA, 60 + (newBrainDamage - 3) * 40, 0));
                    }
                }

            } else {
                // Normal cast
                caster.heal(NORMAL_HEAL_AMOUNT);
            }
        }
    }

    @Override
    public Text getName() {
        return Text.translatable("yunosbosses.spell.reverse_cursed_technique");
    }

    @Override
    public boolean canBeCharged() {
        return false;
    }
}
