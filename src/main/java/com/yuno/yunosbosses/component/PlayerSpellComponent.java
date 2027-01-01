package com.yuno.yunosbosses.component;

import com.mojang.serialization.Codec;
import com.yuno.yunosbosses.effect.ModEffects;
import com.yuno.yunosbosses.item.ModItems;
import com.yuno.yunosbosses.item.custom.StaffItem;
import com.yuno.yunosbosses.spell.ModSpells;
import com.yuno.yunosbosses.spell.Spell;
import com.yuno.yunosbosses.spell.implementation.misc.ProjectionSorcery;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.attribute.EntityAttributeInstance;
import net.minecraft.entity.attribute.EntityAttributeModifier;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.storage.ReadView;
import net.minecraft.storage.WriteView;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Vec3d;
import org.ladysnake.cca.api.v3.component.tick.ServerTickingComponent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class PlayerSpellComponent implements SpellComponent, ServerTickingComponent {
    private Spell activeSpell;
    private final List<Spell> knownSpells = new ArrayList<>();
    private boolean canChangeSpell = true;

    // Store the player that owns this component
    private final LivingEntity player;

    // Spell Loadout data
    private int maxSpellSlots = 3; // 3 slots by default, can be increased later
    private Spell[] equippedSpells = new Spell[10]; // Hard cap of 10

    // Unlocks
    private boolean openDomainUnlocked = false;

    // Timer tracking for alt cast windows
    private final Map<Identifier, Integer> activeAltCasts = new HashMap<>();

    // Timer tracking for spell cooldowns
    private final Map<Identifier, Integer> spellCooldowns = new HashMap<>();

    // Projection Sorcery memory
    private List<Vec3d> projectionImages = new ArrayList<>();
    private int projectionIndex = 0;
    private int projectionSpeedStacks = 0;
    private int speedStackDecayTimer = 0;
    private static final Identifier PROJECTION_SPEED_MODIFIER = Identifier.of("yunosbosses", "projection_speed_modifier");

    // Spell Meters (Generic)
    private final Map<Identifier, Integer> spellMeters = new HashMap<>();

    // Constructor to grab the player
    public PlayerSpellComponent(LivingEntity player) {
        this.player = player;
    }

    // Logic methods

    @Override
    public int getMaxSpellSlots() {
        return this.maxSpellSlots;
    }

    @Override
    public void setMaxSpellSlots(int slots) {
        this.maxSpellSlots = Math.min(slots, 10);
        ModEntityComponents.SPELL_DATA.sync(this.player);
    }

    @Override
    public Spell getEquippedSpell(int slot) {
        if (slot >= 0 && slot < this.maxSpellSlots) {
            return this.equippedSpells[slot];
        }
        return null;
    }

    @Override
    public void setEquippedSpell(int slot, Spell spell) {
        if (slot >= 0 && slot < this.maxSpellSlots) {
            // Innate technique spells can ONLY be equipped in slot 0 (Innate Technique slot)
            if (spell != null && spell.isInnateTechnique() && slot != 0) {
                return;
            }

            Spell oldSpell = this.equippedSpells[slot];
            this.equippedSpells[slot] = spell;

            boolean wasActive = (oldSpell != null && this.activeSpell != null && (oldSpell == this.activeSpell || oldSpell.getId().equals(this.activeSpell.getId())));

            // If the swapped out spell was active, make the newly swapped spell active
            if (wasActive) {
                if (spell != null) {
                    this.activeSpell = spell;
                } else {
                    // If the active spell was unequipped, cycle to the next equipped spell (or null)
                    this.activeSpell = null;
                    for (int i = 0; i < this.maxSpellSlots; i++) {
                        if (this.equippedSpells[i] != null) {
                            this.activeSpell = this.equippedSpells[i];
                            break;
                        }
                    }
                }
            } else if (this.activeSpell == null && spell != null) {
                // Set as the active spell if the player has none selected
                this.activeSpell = spell;
            }
            ModEntityComponents.SPELL_DATA.sync(this.player);
        }
    }

    @Override
    public Spell[] getEquippedSpells() {
        return this.equippedSpells;
    }

    @Override
    public Spell getActiveSpell() {
        // If the active spell is null or no longer equipped (and spell change is allowed), fallback to the first equipped spell
        if (this.activeSpell == null || (this.canChangeSpell && !isSpellEquipped(this.activeSpell))) {
            this.activeSpell = null;
            for (int i = 0; i < this.maxSpellSlots; i++) {
                if (this.equippedSpells[i] != null) {
                    this.activeSpell = this.equippedSpells[i];
                    break;
                }
            }
        }
        return this.activeSpell;
    }

    @Override
    public void setActiveSpell(Spell spell) {
        this.activeSpell = spell;
        ModEntityComponents.SPELL_DATA.sync(this.player);
    }

    @Override
    public List<Spell> getKnownSpells() {
        return this.knownSpells;
    }

    @Override
    public void learnSpell(Spell spell) {
        if (!knownSpells.contains(spell)) {
            knownSpells.add(spell);

            // Find the first empty slot within unlocked maxSpellSlots
            for (int i = 0; i < this.maxSpellSlots; i++) {
                if (this.equippedSpells[i] == null) {
                    // Innate technique spells can only auto-equip into slot 0
                    if (spell.isInnateTechnique() && i != 0) {
                        continue;
                    }
                    this.equippedSpells[i] = spell;
                    break; // Stop immediately after equipping into the first empty slot
                }
            }

            // Set as the active spell if no active spell exists
            if (this.activeSpell == null) {
                this.activeSpell = spell;
            }

            ModEntityComponents.SPELL_DATA.sync(this.player);
        }
    }

    @Override
    public void cycleSpell() {
        if (!canChangeSpell()) return;

        // Collect equipped spells into an active list
        List<Spell> activeLoadout = new ArrayList<>();
        for (int i = 0; i < this.maxSpellSlots; i++) {
            if (this.equippedSpells[i] != null) {
                activeLoadout.add(this.equippedSpells[i]);
            }
        }

        // If no spells are equipped, reset active spell
        if (activeLoadout.isEmpty()) {
            this.activeSpell = null;
            ModEntityComponents.SPELL_DATA.sync(this.player);
            return;
        }

        // Find the current position in the active loadout
        int currentIndex = activeLoadout.indexOf(this.activeSpell);

        // If the active spell is null or not equipped, select the first equipped spell
        if (currentIndex == -1) {
            this.activeSpell = activeLoadout.getFirst();
        } else {
            // Cycle to the next equipped spell in the sequence
            int nextIndex = (currentIndex + 1) % activeLoadout.size();
            this.activeSpell = activeLoadout.get(nextIndex);
        }

        ModEntityComponents.SPELL_DATA.sync(this.player);
    }

    // Component Data Serialization (CCA / Minecraft ReadView & WriteView)

    @Override
    public void readData(ReadView readView) {
        // Read learned spells
        this.knownSpells.clear();
        readView.getOptionalTypedListView("KnownSpells", Identifier.CODEC).ifPresent(list -> {
            for (Identifier id : list) {
                Spell spell = ModSpells.getSpell(id);
                if (spell != null) {
                    this.knownSpells.add(spell);
                }
            }
        });

        // Read active spell
        this.activeSpell = null;
        readView.read("ActiveSpellId", Identifier.CODEC).ifPresent(id -> {
            this.activeSpell = ModSpells.getSpell(id);
        });

        // Read active alt casts
        this.activeAltCasts.clear();
        readView.read("ActiveAltCasts", Codec.unboundedMap(Identifier.CODEC, Codec.INT)).ifPresent(this.activeAltCasts::putAll);

        // Read active spell cooldowns
        this.spellCooldowns.clear();
        readView.read("SpellCooldowns", Codec.unboundedMap(Identifier.CODEC, Codec.INT)).ifPresent(this.spellCooldowns::putAll);

        // Read max slots
        this.maxSpellSlots = readView.getInt("MaxSpellSlots", 3);

        // Read equipped spells loadout
        this.equippedSpells = new Spell[10];
        readView.getOptionalListReadView("EquippedSpells").ifPresent(list -> {
            for (ReadView slotTag : list) {
                int slot = slotTag.getInt("Slot", -1);
                slotTag.read("SpellId", Identifier.CODEC).ifPresent(id -> {
                    if (slot >= 0 && slot < 10) {
                        Spell spell = ModSpells.getSpell(id);
                        if (spell != null) {
                            if (spell.isInnateTechnique() && slot != 0) {
                                return; // Do not load innate technique in invalid slots
                            }
                            this.equippedSpells[slot] = spell;
                        }
                    }
                });
            }
        });

        // Read Projection Sorcery speed stacks
        this.projectionSpeedStacks = readView.getInt("ProjectionSpeedStacks", 0);

        // Read spell meters
        this.spellMeters.clear();
        readView.read("SpellMeters", Codec.unboundedMap(Identifier.CODEC, Codec.INT)).ifPresent(this.spellMeters::putAll);
        if (!this.spellMeters.containsKey(ModSpells.PROJECTION_SORCERY.getId())) {
            int oldFrame = readView.getInt("FrameMeter", 0);
            if (oldFrame > 0) {
                this.spellMeters.put(ModSpells.PROJECTION_SORCERY.getId(), oldFrame);
            }
        }

        // Read Open Domain unlock
        this.openDomainUnlocked = readView.getBoolean("OpenDomainUnlocked", false);
    }

    @Override
    public void writeData(WriteView writeView) {
        // Persist the known spells
        var knownSpellsAppender = writeView.getListAppender("KnownSpells", Identifier.CODEC);
        for (Spell spell : this.knownSpells) {
            if (spell != null) {
                knownSpellsAppender.add(spell.getId());
            }
        }

        // Persist the active spell
        if (this.activeSpell != null) {
            writeView.put("ActiveSpellId", Identifier.CODEC, this.activeSpell.getId());
        }

        // Persist the active alt casts
        if (!this.activeAltCasts.isEmpty()) {
            writeView.put("ActiveAltCasts", Codec.unboundedMap(Identifier.CODEC, Codec.INT), this.activeAltCasts);
        }

        // Persist the active spell cooldowns
        if (!this.spellCooldowns.isEmpty()) {
            writeView.put("SpellCooldowns", Codec.unboundedMap(Identifier.CODEC, Codec.INT), this.spellCooldowns);
        }

        // Persist max slots
        writeView.putInt("MaxSpellSlots", this.maxSpellSlots);

        // Persist equippedSpells loadout
        WriteView.ListView equippedList = writeView.getList("EquippedSpells");
        for (int i = 0; i < this.maxSpellSlots; i++) {
            Spell spell = this.equippedSpells[i];
            if (spell != null) {
                WriteView slotTag = equippedList.add();
                slotTag.putInt("Slot", i);
                slotTag.put("SpellId", Identifier.CODEC, spell.getId());
            }
        }

        // Persist Projection Sorcery data
        writeView.putInt("ProjectionSpeedStacks", this.projectionSpeedStacks);

        // Persist spell meters
        if (!this.spellMeters.isEmpty()) {
            writeView.put("SpellMeters", Codec.unboundedMap(Identifier.CODEC, Codec.INT), this.spellMeters);
        }
        writeView.putInt("FrameMeter", getMeter(ModSpells.PROJECTION_SORCERY));

        // Persist Open Domain unlock
        writeView.putBoolean("OpenDomainUnlocked", this.openDomainUnlocked);
    }

    @Override
    public void setCanChangeSpell(boolean value) {
        this.canChangeSpell = value;
    }

    @Override
    public boolean canChangeSpell() {
        return this.canChangeSpell;
    }

    @Override
    public boolean isSpellEquipped(Spell spell) {
        if (spell == null) return false;
        for (int i = 0; i < this.maxSpellSlots; i++) {
            Spell equippedSpell = this.equippedSpells[i];
            if (equippedSpell != null && equippedSpell.getId().equals(spell.getId())) {
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean unlockedOpenDomain() {
        return this.openDomainUnlocked;
    }

    @Override
    public void unlockOpenDomain() {
        this.openDomainUnlocked = true;
        ModEntityComponents.SPELL_DATA.sync(this.player);
    }

    @Override
    public boolean hasAltCastWindow(Spell spell) {
        return this.activeAltCasts.getOrDefault(spell.getId(), 0) > 0;
    }

    @Override
    public int getAltCastTicks(Spell spell) {
        return this.activeAltCasts.getOrDefault(spell.getId(), 0);
    }

    @Override
    public void startAltCastWindow(Spell spell, int ticks) {
        this.activeAltCasts.put(spell.getId(), ticks);
        ModEntityComponents.SPELL_DATA.sync(this.player);
    }

    @Override
    public void clearAltCastWindow(Spell spell) {
        this.activeAltCasts.remove(spell.getId());
        ModEntityComponents.SPELL_DATA.sync(this.player);
    }

    @Override
    public int getSpellCooldown(Spell spell) {
        return spellCooldowns.getOrDefault(spell.getId(), 0);
    }

    @Override
    public void setSpellCooldown(Spell spell, int ticks) {
        if (ticks <= 0) {
            spellCooldowns.remove(spell.getId());
            return;
        }
        spellCooldowns.put(spell.getId(), ticks);
    }

    @Override
    public void clearSpellCooldown(Spell spell) {
        spellCooldowns.remove(spell.getId());
    }

    @Override
    public boolean isSpellOnCooldown(Spell spell) {
        return getSpellCooldown(spell) > 0;
    }

    @Override
    public List<Vec3d> getProjectionImages() {
        return this.projectionImages;
    }

    @Override
    public void setProjectionImages(List<Vec3d> images) {
        this.projectionImages = images;
    }

    @Override
    public int getProjectionIndex() {
        return this.projectionIndex;
    }

    @Override
    public void setProjectionIndex(int index) {
        this.projectionIndex = index;
    }

    private boolean isKimonoFloorActive() {
        return this.player.getEquippedStack(EquipmentSlot.CHEST).isOf(ModItems.KIMONO)
                && isSpellEquipped(ModSpells.PROJECTION_SORCERY);
    }

    private int getDecayFloor() {
        if (isKimonoFloorActive() && this.projectionSpeedStacks >= 2) {
            return 2;
        }
        return 0;
    }

    @Override
    public void addSpeedStack() {
        // Cap speed stacks at 15
        if (this.projectionSpeedStacks < 15) {
            this.projectionSpeedStacks++;
        }
        this.speedStackDecayTimer = 60;
        updateSpeedAttribute(); // Update the speed attribute
        ModEntityComponents.SPELL_DATA.sync(this.player);
    }

    public void updateSpeedAttribute() {
        EntityAttributeInstance speedAttribute = this.player.getAttributeInstance(EntityAttributes.MOVEMENT_SPEED);
        if (speedAttribute == null) return;

        // Remove any old modifier first
        speedAttribute.removeModifier(PROJECTION_SPEED_MODIFIER);

        // If stacks exist, apply the speed modifier
        if (this.projectionSpeedStacks > 0) {
            double boostValue = this.projectionSpeedStacks * 0.3; // 30% per stack

            EntityAttributeModifier modifier = new EntityAttributeModifier(
                    PROJECTION_SPEED_MODIFIER,
                    boostValue,
                    EntityAttributeModifier.Operation.ADD_MULTIPLIED_BASE
            );
            speedAttribute.addTemporaryModifier(modifier);
        }
    }

    @Override
    public int getSpeedStacks() {
        return this.projectionSpeedStacks;
    }

    @Override
    public void setSpeedStacks(int stacks) {
        int floor = getDecayFloor();
        this.projectionSpeedStacks = Math.min(Math.max(stacks, floor), 15);
        this.speedStackDecayTimer = 0;
        updateSpeedAttribute();
        ModEntityComponents.SPELL_DATA.sync(this.player);
    }

    // Generic Meter Implementation
    @Override
    public int getMeter(Spell spell) {
        if (spell == null) return 0;
        return this.spellMeters.getOrDefault(spell.getId(), 0);
    }

    @Override
    public void setMeter(Spell spell, int value) {
        if (spell == null) return;
        this.spellMeters.put(spell.getId(), clamp(value));
        ModEntityComponents.SPELL_DATA.sync(this.player);
    }

    @Override
    public void addMeter(Spell spell, int value) {
        if (spell == null) return;
        setMeter(spell, getMeter(spell) + value);
    }

    @Override
    public void incrementMeter(Spell spell) {
        if (spell == null) return;
        addMeter(spell, 1);
    }

    @Override
    public int clamp(int newValue) {
        if (newValue > 100) return 100;
        return Math.max(newValue, 0);
    }

    @Override
    public void serverTick() {
        boolean[] needsSync = {false};

        // Ticks down the alt cast windows
        this.activeAltCasts.entrySet().removeIf(entry -> {
            int newTime = entry.getValue() - 1;
            entry.setValue(newTime);

            // If the timer hits 0 (Alt cast spell expired)
            if (newTime <= 0) {
                // FAILURE CONDITION (Projection Sorcery)
                if (entry.getKey().equals(ModSpells.PROJECTION_SORCERY.getId())) {
                    // Check if the player had images left
                    if (this.projectionIndex < ProjectionSorcery.IMAGE_COUNT) {
                        // Get the player and apply the penalty
                        this.player.addStatusEffect(new StatusEffectInstance(ModEffects.FRAME_FREEZE, 40, 0, false, false, true));
                        // Set speed stacks to decay floor (retains 2 if kimono + projection sorcery active and earned >= 2, otherwise 0)
                        this.projectionSpeedStacks = getDecayFloor();
                        updateSpeedAttribute();
                    }
                    // Clean up the projection images
                    this.projectionImages.clear();
                    this.projectionIndex = 0;
                } else if (entry.getKey().equals(ModSpells.KILLING_MAGIC_BARRAGE.getId())) {
                    this.spellMeters.remove(ModSpells.KILLING_MAGIC_BARRAGE.getId());
                }

                needsSync[0] = true;
                // Clear the alt cast window when the time runs out
                return true;
            }
            return false; // Keep counting down
        });

        // Ticks down the spell cooldowns
        this.spellCooldowns.entrySet().removeIf(entry -> {
            int next = entry.getValue() - 1;
            if (next <= 0) {
                needsSync[0] = true;
                return true; // finished, delete from map
            }
            entry.setValue(next);
            return false; // keep counting down
        });

        int targetFloor = getDecayFloor();

        if (this.speedStackDecayTimer > 0) {
            this.speedStackDecayTimer--;
            if (this.speedStackDecayTimer <= 0 && this.projectionSpeedStacks > targetFloor) {
                this.projectionSpeedStacks--; // Lose one stack
                // Update the speed attribute
                updateSpeedAttribute();

                if (this.projectionSpeedStacks > targetFloor) {
                    this.speedStackDecayTimer = 30; // The next stack decays in 1.5 seconds
                }
                needsSync[0] = true;
            }
        } else if (this.projectionSpeedStacks > targetFloor) {
            // When Kimono is unequipped, spell is removed, or stacks are above floor without a decay timer running
            this.speedStackDecayTimer = 60;
        }

        // If a timer expired naturally or stacks updated, sync the component to the client
        if (needsSync[0]) ModEntityComponents.SPELL_DATA.sync(this.player);

        // Delegate high-speed pass-by ramming to ProjectionSorcery
        if (this.player instanceof PlayerEntity playerEntity) {
            ProjectionSorcery.handleHighSpeedRam(playerEntity, this.projectionSpeedStacks);
        }
    }

    @Override
    public void resetCombatState() {
        StaffItem.clearChargingSpell(this.player.getUuid());
        this.projectionSpeedStacks = 0;
        this.speedStackDecayTimer = 0;
        this.spellMeters.clear();
        this.projectionImages.clear();
        this.projectionIndex = 0;
        this.activeAltCasts.clear();
        this.spellCooldowns.clear();
        this.canChangeSpell = true;
        updateSpeedAttribute();
        ModEntityComponents.SPELL_DATA.sync(this.player);
    }
}
