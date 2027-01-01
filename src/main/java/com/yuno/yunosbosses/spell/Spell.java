package com.yuno.yunosbosses.spell;

import com.yuno.yunosbosses.YunosBosses;
import com.yuno.yunosbosses.component.SpellComponent;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.world.World;
import net.minecraft.util.Identifier;

import java.util.List;

public abstract class Spell {
    private final Identifier id;
    private final boolean canCastWithoutStaff;
    private final Identifier iconTexture;
    private final SpellRarity rarity;
    private final boolean isInnateTechnique;

    public Spell(Identifier id, SpellRarity rarity) {
        this(id, false, rarity, false);
    }

    public Spell(Identifier id, boolean canCastWithoutStaff, SpellRarity rarity) {
        this(id, canCastWithoutStaff, rarity, false);
    }

    public Spell(Identifier id, SpellRarity rarity, boolean isInnateTechnique) {
        this(id, false, rarity, isInnateTechnique);
    }

    public Spell(Identifier id, boolean canCastWithoutStaff, SpellRarity rarity, boolean isInnateTechnique) {
        this.id = id;
        this.canCastWithoutStaff = canCastWithoutStaff;
        this.rarity = rarity;
        this.isInnateTechnique = isInnateTechnique;
        this.iconTexture = Identifier.of(YunosBosses.MOD_ID, "textures/gui/spells/" + id.getPath() + ".png");
    }

    // Default cast method
    public abstract void cast(World world, LivingEntity caster, ItemStack staff);

    // Used for casting spells with charge levels
    public void cast(World world, LivingEntity caster, ItemStack staff, int chargeLevel) {
        this.cast(world, caster, staff);
    }

    public abstract Text getName();

    public abstract boolean canBeCharged();

    public boolean canBeCharged(LivingEntity caster) {
        return canBeCharged();
    }

    public float getManaCost(LivingEntity caster) {
        return 10.0F;
    }

    public int getCooldownTicks(LivingEntity caster) {
        return 0;
    }

    public Text getManaCostTooltip(PlayerEntity player) {
        float cost = getManaCost(player);
        return Text.literal("Mana Cost: " + formatManaValue(cost)).formatted(Formatting.AQUA);
    }

    public void appendVariantTooltips(PlayerEntity player, List<Text> tooltip) {
        // Override in subclasses with special cast variants or passives
    }

    protected static String formatManaValue(float value) {
        if (value == (int) value) {
            return String.valueOf((int) value);
        }
        return String.format("%.1f", value);
    }

    public Identifier getId() {
        return id;
    }

    public Identifier getIconTexture() {
        return iconTexture;
    }

    public boolean canCastWithoutStaff() { return canCastWithoutStaff; }

    public SpellRarity getRarity() { return rarity; }

    public boolean isInnateTechnique() { return isInnateTechnique; }

    // Innate Technique HUD Display Data
    public InnateHudData getLeftInnateHudData(PlayerEntity player, SpellComponent component) {
        return null;
    }

    public InnateHudData getRightInnateHudData(PlayerEntity player, SpellComponent component) {
        return null;
    }
}
