package com.dragonblockentities.entity;

import net.minecraft.nbt.NBTTagCompound;

/** DBE-owned state only. Vanilla/DBC fields are handled first by the entity superclass. */
final class EntityPersistence {
    private EntityPersistence() {}

    static void write(DbeMobEntity mob, NBTTagCompound nbt) {
        nbt.setString("DbeCombatTeam", mob.combatTeam());
        nbt.setShort("Anger", (short)mob.angerLevel());
        mob.companion.save(nbt);
        mob.squad.save(nbt);
        mob.ki.save(nbt);
        nbt.setInteger("DbeCounterEnergy", mob.counterEnergy.amount());
        nbt.setString("DbeAuraStyle", mob.auraStyle().name());
        mob.forms.save(nbt);
        mob.powers.save(nbt);
        int wear = mob.outfitWear();
        if (wear > 0) nbt.setByte(DbeMobEntity.OUTFIT_TAG, (byte)wear);
        else nbt.removeTag(DbeMobEntity.OUTFIT_TAG);
    }

    static void read(DbeMobEntity mob, NBTTagCompound nbt) {
        mob.setCombatTeam(nbt.getString("DbeCombatTeam"));
        mob.companion.load(nbt);
        mob.squad.load(nbt);
        mob.ki.load(nbt);
        if (nbt.hasKey("DbeCounterEnergy", 99)) mob.counterEnergy.restore(nbt.getInteger("DbeCounterEnergy"));
        mob.angerLevel = mob.companion.bound() ? 0 : nbt.getShort("Anger");
        mob.forms.load(nbt);
        mob.powers.load(nbt);

        // NPC+ also loads sparse ModelData.extra. Resolve the actual form before
        // its aura and repair policy. Only full entity saves contain body health.
        AuraStyle saved = AuraStyle.parse(nbt.getString("DbeAuraStyle"));
        mob.setAuraStyle(mob.resolveAura(legacyAura(mob.forms.key(), saved)));
        mob.setOutfitWear(nbt.getByte(DbeMobEntity.OUTFIT_TAG));
        if (nbt.hasKey("HealF", 99) || nbt.hasKey("Health", 99)) {
            mob.rememberOutfit(mob.getHealth(), mob.getMaxHealth());
        }
    }

    /** Only these four look/style pairs were written incorrectly through preview.163. */
    private static AuraStyle legacyAura(String key, AuraStyle saved) {
        if (saved == AuraStyle.SUPER_SAIYAN && ("dbchd_kale2".equals(key)
                || "dbc_kefla2".equals(key) || "dbchd_dbsbrolybuffssj".equals(key))) return AuraStyle.BASE;
        if (saved == AuraStyle.BLUE && "legacy_gokussjbk".equals(key)) return AuraStyle.BASE;
        return saved;
    }
}
