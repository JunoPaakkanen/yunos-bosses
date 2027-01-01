package com.yuno.yunosbosses.item.custom;

import com.yuno.yunosbosses.component.ModEntityComponents;
import com.yuno.yunosbosses.component.SpellComponent;
import com.yuno.yunosbosses.effect.ModEffects;
import com.yuno.yunosbosses.spell.Spell;
import com.yuno.yunosbosses.util.SpellCastHelper;
import net.minecraft.component.type.TooltipDisplayComponent;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.consume.UseAction;
import net.minecraft.item.tooltip.TooltipType;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Formatting;
import net.minecraft.util.Hand;
import net.minecraft.world.World;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

public class StaffItem extends Item {
    private static class ChargingState {
        final Spell spell;
        float manaSpent;

        ChargingState(Spell spell, float initialManaSpent) {
            this.spell = spell;
            this.manaSpent = initialManaSpent;
        }
    }

    private static final Map<UUID, ChargingState> CHARGING_SPELLS = new ConcurrentHashMap<>();
    private static final Map<UUID, Float> ACTIVE_RELEASE_MANA_SPENT = new ConcurrentHashMap<>();

    // Properties
    private final float powerMultiplier;
    private final float refinementMultiplier;

    public StaffItem(Settings settings, float powerMultiplier, float refinementMultiplier) {
        super(settings);
        this.powerMultiplier = powerMultiplier;
        this.refinementMultiplier = refinementMultiplier;
    }

    public static boolean isChargingStaff(LivingEntity entity) {
        return entity != null && entity.isUsingItem() && entity.getActiveItem().getItem() instanceof StaffItem;
    }

    /**
     * Returns the total mana-equivalent cost already paid during a charged staff cast while
     * {@link #onStoppedUsing} is executing, or {@code null} for instant/non-staff casts.
     */
    public static Float getActiveReleaseManaSpent(UUID uuid) {
        return uuid != null ? ACTIVE_RELEASE_MANA_SPENT.get(uuid) : null;
    }

    public static void clearChargingSpell(UUID uuid) {
        if (uuid != null) {
            CHARGING_SPELLS.remove(uuid);
            ACTIVE_RELEASE_MANA_SPENT.remove(uuid);
        }
    }

    public static void clearState() {
        CHARGING_SPELLS.clear();
        ACTIVE_RELEASE_MANA_SPENT.clear();
    }

    @Override
    public void appendTooltip(ItemStack stack, TooltipContext context, TooltipDisplayComponent displayComponent, Consumer<Text> textConsumer, TooltipType type) {
        super.appendTooltip(stack, context, displayComponent, textConsumer, type);
        textConsumer.accept(Text.literal("Spell Power: " + String.format("%.1fx", this.powerMultiplier)).formatted(Formatting.GOLD));
        textConsumer.accept(Text.literal("Refinement: " + String.format("%.1fx", this.refinementMultiplier)).formatted(Formatting.DARK_PURPLE));
    }

    @Override
    public int getMaxUseTime(ItemStack stack, LivingEntity user) {
        return 72000; // Allows the staff to be held down indefinitely
    }

    @Override
    public UseAction getUseAction(ItemStack stack) {
        return UseAction.BOW; // Gives the player the charging animation
    }

    @Override
    public ActionResult use(World world, PlayerEntity user, Hand hand) {
        if (user.hasStatusEffect(ModEffects.FRAME_FREEZE)) {
            return ActionResult.FAIL;
        }

        ItemStack staff = user.getStackInHand(hand);
        if (world.isClient) return ActionResult.PASS;

        SpellComponent component = ModEntityComponents.SPELL_DATA.get(user);
        Spell active = component.getActiveSpell();

        if (active != null) {
            // --- INSTANT CAST SPELLS ---
            if (!active.canBeCharged(user)) {
                if (SpellCastHelper.tryCastSpell(active, world, user, staff)) {
                    // Success!
                    return ActionResult.SUCCESS;
                }
                // Not enough mana/health
                return ActionResult.FAIL;
            }

            // --- CHARGED SPELLS ---
            else {
                float initialManaCost = active.getManaCost(user);
                if (SpellCastHelper.canStartCasting(active, user)) {
                    CHARGING_SPELLS.put(user.getUuid(), new ChargingState(active, initialManaCost));
                    user.setCurrentHand(hand);
                    return ActionResult.CONSUME;
                }
            }
        }
        return ActionResult.FAIL;
    }

    @Override
    public void usageTick(World world, LivingEntity user, ItemStack stack, int remainingUseTicks) {
        if (user.hasStatusEffect(ModEffects.FRAME_FREEZE)) {
            user.stopUsingItem();
            return;
        }
        if (world.isClient) return;

        ChargingState chargingState = CHARGING_SPELLS.get(user.getUuid());
        Spell active = ModEntityComponents.SPELL_DATA.get(user).getActiveSpell();
        if (chargingState == null || chargingState.spell != active) {
            CHARGING_SPELLS.remove(user.getUuid());
            user.stopUsingItem();
            return;
        }

        Spell chargingSpell = chargingState.spell;
        int ticksUsed = this.getMaxUseTime(stack, user) - remainingUseTicks;

        // After 1 second, start draining additional mana for "Overcharging"
        if (ticksUsed > 20) {
            if (user instanceof PlayerEntity player) {
                var mana = ModEntityComponents.MANA.get(player);
                if (mana.getMana() > 0) {
                    // Drain mana smoothly every tick (3% of base cost per tick) while mana remains
                    float drainRate = chargingSpell.getManaCost(user) * 0.03f;
                    if (SpellCastHelper.consumeManaOrHealth(player, drainRate, true)) {
                        chargingState.manaSpent += drainRate;
                    } else {
                        user.stopUsingItem();
                    }
                } else if (ticksUsed % 5 == 0) {
                    // Once mana is empty, apply health drain in discrete pulses every 5 ticks (0.25s)
                    float pulseCost = chargingSpell.getManaCost(user) * 0.15f;
                    if (SpellCastHelper.consumeManaOrHealth(player, pulseCost, true)) {
                        chargingState.manaSpent += pulseCost;
                    } else {
                        user.stopUsingItem();
                    }
                }
            } else {
                float drainRate = chargingSpell.getManaCost(user) * 0.03f;
                if (ModEntityComponents.MANA.get(user).useMana(drainRate)) {
                    chargingState.manaSpent += drainRate;
                } else {
                    // Out of mana! Force release the spell early.
                    user.stopUsingItem();
                }
            }
        }

        // TODO: In the future spawn particles here depending on the charge level
    }

    @Override
    public boolean onStoppedUsing(ItemStack stack, World world, LivingEntity user, int remainingUseTicks) {
        if (world.isClient) return false;

        ChargingState chargingState = CHARGING_SPELLS.remove(user.getUuid());
        if (chargingState != null) {
            // Calculate how long they held it
            int ticksUsed = this.getMaxUseTime(stack, user) - remainingUseTicks;
            int chargeLevel = calculateChargeLevel(ticksUsed);

            // Execute the final cast (even if forcefully stopped by Frame Freeze)
            ACTIVE_RELEASE_MANA_SPENT.put(user.getUuid(), chargingState.manaSpent);
            try {
                SpellCastHelper.castChargedSpell(chargingState.spell, world, user, stack, chargeLevel);
            } finally {
                ACTIVE_RELEASE_MANA_SPENT.remove(user.getUuid());
            }
            return true;
        }
        return false;
    }

    private int calculateChargeLevel(int ticksUsed) {
        if (ticksUsed < 40) return 1;       // Less than 2 seconds = Level 1
        if (ticksUsed < 100) return 2;      // 2 to 5 seconds = Level 2
        return 3;                           // 5+ seconds = Level 3
    }

    public float getPowerMultiplier() {
        return powerMultiplier;
    }

    public float getRefinementMultiplier() {
        return refinementMultiplier;
    }
}
