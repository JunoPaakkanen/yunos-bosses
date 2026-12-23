package com.yuno.yunosbosses.spell;

import com.yuno.yunosbosses.YunosBosses;
import com.yuno.yunosbosses.spell.implementation.defensive.DefensiveMagic;
import com.yuno.yunosbosses.spell.implementation.defensive.SimpleDomain;
import com.yuno.yunosbosses.spell.implementation.defensive.SphereBarrierSpell;
import com.yuno.yunosbosses.spell.implementation.misc.AntiEscapeMagic;
import com.yuno.yunosbosses.spell.implementation.misc.AntiTeleportMagic;
import com.yuno.yunosbosses.spell.implementation.misc.AntiTotemMagic;
import com.yuno.yunosbosses.spell.implementation.misc.DomainExpansionShrine;
import com.yuno.yunosbosses.spell.implementation.misc.DomainExpansionTCMP;
import com.yuno.yunosbosses.spell.implementation.misc.ProjectionSorcery;
import com.yuno.yunosbosses.spell.implementation.misc.ReverseCursedTechnique;
import com.yuno.yunosbosses.spell.implementation.offensive.CuttingMagicReelseiden;
import com.yuno.yunosbosses.spell.implementation.offensive.Shrine;
import com.yuno.yunosbosses.spell.implementation.offensive.KillingMagic;
import com.yuno.yunosbosses.spell.implementation.offensive.KillingMagicBarrage;
import com.yuno.yunosbosses.spell.implementation.summon.SummonUselessChicken;
import com.yuno.yunosbosses.spell.implementation.summon.SummonVexSpell;
import net.minecraft.util.Identifier;

import java.util.Collection;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

public class ModSpells {
    public static final Map<Identifier, Spell> SPELLS = new HashMap<>();

    // Summon spells
    public static final Spell SUMMON_VEX_SPELL = registerSpell(new SummonVexSpell(Identifier.of("yunosbosses", "summonvexspell"), SpellRarity.RARE));
    public static final Spell SUMMON_USELESS_CHICKEN = registerSpell(new SummonUselessChicken(Identifier.of("yunosbosses", "summonuselesschicken"), SpellRarity.RARE));

    // Offensive spells
    public static final Spell KILLING_MAGIC = registerSpell(new KillingMagic(Identifier.of("yunosbosses", "killingmagic"), SpellRarity.COMMON));
    public static final Spell KILLING_MAGIC_BARRAGE = registerSpell(new KillingMagicBarrage(Identifier.of("yunosbosses", "killingmagicbarrage"), SpellRarity.COMMON));
    public static final Spell CUTTING_MAGIC_REELSEIDEN = registerSpell(new CuttingMagicReelseiden(Identifier.of("yunosbosses", "cuttingmagicreelseiden"), SpellRarity.UNCOMMON));
    public static final Spell SHRINE = registerSpell(new Shrine(Identifier.of("yunosbosses", "shrine"), SpellRarity.LEGENDARY));

    // Defensive spells
    public static final Spell DEFENSIVE_MAGIC = registerSpell(new DefensiveMagic(Identifier.of("yunosbosses", "defensivemagic"), SpellRarity.COMMON));
    public static final Spell SPHERE_BARRIER = registerSpell(new SphereBarrierSpell(Identifier.of("yunosbosses", "spherebarrier"), SpellRarity.UNCOMMON));
    public static final Spell SIMPLE_DOMAIN = registerSpell(new SimpleDomain(Identifier.of("yunosbosses", "simpledomain"), SpellRarity.RARE));

    // Miscellaneous spells
    public static final Spell REVERSE_CURSED_TECHNIQUE = registerSpell(new ReverseCursedTechnique(Identifier.of("yunosbosses", "reversecursedtechnique"), SpellRarity.SPECIAL));
    public static final Spell DOMAIN_EXPANSION_SHRINE = registerSpell(new DomainExpansionShrine(Identifier.of("yunosbosses", "domainexpansionshrine"), SpellRarity.LEGENDARY));
    public static final Spell DOMAIN_EXPANSION_TCMP = registerSpell(new DomainExpansionTCMP(Identifier.of("yunosbosses", "domainexpansiontcmp"), SpellRarity.LEGENDARY));
    public static final Spell PROJECTION_SORCERY = registerSpell(new ProjectionSorcery(Identifier.of("yunosbosses", "projectionsorcery"), SpellRarity.EPIC));
    public static final Spell ANTI_TELEPORT_MAGIC = registerSpell(new AntiTeleportMagic(Identifier.of("yunosbosses", "antiteleportmagic"), SpellRarity.SPECIAL));
    public static final Spell ANTI_TOTEM_MAGIC = registerSpell(new AntiTotemMagic(Identifier.of("yunosbosses", "antitotemmagic"), SpellRarity.SPECIAL));
    public static final Spell ANTI_ESCAPE_MAGIC = registerSpell(new AntiEscapeMagic(Identifier.of("yunosbosses", "antiescapemagic"), SpellRarity.SPECIAL));

    private static Spell registerSpell(Spell spell) {
        SPELLS.put(spell.getId(), spell);
        return spell;
    }

    public static Spell getSpell(Identifier id) {
        return SPELLS.getOrDefault(id, null);
    }

    public static void registerModSpells() {
        YunosBosses.LOGGER.info("Registering Mod Spells for " + YunosBosses.MOD_ID);
    }

    public static Collection<String> getSpellNames() {
        return SPELLS.keySet().stream()
                .map(Identifier::getPath)
                .sorted()
                .toList();
    }

    public static Spell getSpellByName(String name) {
        if (name == null || name.isBlank()) {
            return null;
        }
        String normalized = name.trim().toLowerCase(Locale.ROOT);
        Identifier id = Identifier.tryParse(normalized.contains(":") ? normalized : YunosBosses.MOD_ID + ":" + normalized);
        return id != null ? SPELLS.get(id) : null;
    }
}
