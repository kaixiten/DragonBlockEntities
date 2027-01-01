package com.dragonblockentities.compat;

import com.dragonblockentities.entity.DbeMobEntity;
import com.dragonblockentities.lib.DbeLog;
import kamkeel.npcs.controllers.data.ability.Ability;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.util.DamageSource;
import noppes.npcs.controllers.data.PlayerData;
import noppes.npcs.entity.EntityNPCInterface;

/** Loaded by CnpcEvents only on an installation with CustomNPC+. */
final class CnpcHooks extends CnpcIntegration.Hooks {
    private boolean npcAbilities = true, playerAbilities = true, projectiles = true;

    @Override public boolean hasFlight(EntityLivingBase target) { return CnpcModels.hasFlight(target); }

    @Override public DbeMobEntity combatModel(EntityLivingBase target) { return CnpcModels.combatModel(target); }

    @Override public boolean heavyHit(Entity source) {
        if (!npcAbilities || !(source instanceof EntityNPCInterface)) return false;
        try {
            EntityNPCInterface npc = (EntityNPCInterface)source;
            Ability active = npc.abilities == null ? null : npc.abilities.getCurrentAbility();
            return active != null && "ability.cnpc.heavy_hit".equals(active.getTypeId());
        } catch (LinkageError incompatible) {
            npcAbilities = false;
            DbeLog.warn("Incompatible CustomNPC+ ability API, disabling the Heavy Hit hook", incompatible);
            return false;
        }
    }

    /** The returned action restores only the ability that was executing at the moment of contact. */
    @Override public Runnable ability(EntityPlayerMP player, DamageSource impact) {
        if (!playerAbilities) return null;
        try {
            PlayerData data = PlayerData.get(player);
            if (data == null || data.abilityData == null || !data.abilityData.isExecutingAbility()) return null;
            Ability ability = data.abilityData.getCurrentAbility();
            if (ability == null) return null;
            if (impact == null || !ability.isInterruptible() || !ability.canInterrupt(impact)) return () -> {};
            Runnable restore = () -> ability.setInterruptible(true);
            ability.setInterruptible(false);
            return restore;
        } catch (LinkageError incompatible) {
            playerAbilities = false;
            DbeLog.warn("Incompatible CustomNPC+ player ability API, disabling windup protection", incompatible);
            return null;
        }
    }

    @Override public boolean attack(Entity shot) {
        if (!projectiles) return false;
        try {
            return CnpcProjectiles.attack(shot);
        } catch (LinkageError incompatible) {
            disableProjectiles(incompatible);
            return false;
        }
    }

    @Override public Entity owner(Entity shot) {
        if (!projectiles) return null;
        try {
            return CnpcProjectiles.owner(shot);
        } catch (LinkageError incompatible) {
            disableProjectiles(incompatible);
            return null;
        }
    }

    @Override public <T extends CnpcIntegration.Ray> T projectile(
            Entity shot, CnpcIntegration.ProjectileFactory<T> factory) {
        if (!projectiles) return null;
        try {
            return CnpcProjectiles.read(shot, factory);
        } catch (LinkageError incompatible) {
            disableProjectiles(incompatible);
            return null;
        }
    }

    private void disableProjectiles(LinkageError error) {
        projectiles = false;
        DbeLog.warn("Incompatible CustomNPC+ projectile API, disabling its collision hook", error);
    }
}
