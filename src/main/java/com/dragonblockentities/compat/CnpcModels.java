package com.dragonblockentities.compat;

import com.dragonblockentities.entity.DbeEntities;
import com.dragonblockentities.entity.DbeMobEntity;
import com.dragonblockentities.entity.FighterForms;
import com.dragonblockentities.entity.FormPressure;
import com.dragonblockentities.entity.SelectedFighter;
import com.dragonblockentities.entity.SelectedRoster;

import net.minecraft.entity.EntityLivingBase;
import noppes.npcs.entity.EntityCustomNpc;

/** CNPC owns the one real entity, its normal save packet and its cached display model. */
public final class CnpcModels {
    private static final String AI = "DbeCombatAI";
    private static final String NO_IDLE = "DbeDisableIdle";

    private CnpcModels() {}

    public static boolean hasFlight(EntityLivingBase entity) {
        if (!(entity instanceof EntityCustomNpc)) return false;
        // A display-only model leaves the host's movement settings alone.
        DbeMobEntity driver = combatModel(entity);
        return driver != null ? driver.hasFlightAbility() : ((EntityCustomNpc)entity).canFly();
    }

    public static DbeMobEntity combatModel(EntityLivingBase target) {
        if (!(target instanceof EntityCustomNpc)) return null;
        EntityCustomNpc npc = (EntityCustomNpc)target;
        return enabled(npc) ? model(npc) : null;
    }

    public static boolean nativeModel(EntityCustomNpc npc) {
        Class<?> type = npc.modelData == null ? null : npc.modelData.getEntityClass();
        return type != null && DbeMobEntity.class.isAssignableFrom(type);
    }

    public static DbeMobEntity model(EntityCustomNpc npc) {
        if (!nativeModel(npc)) return null;
        EntityLivingBase model = npc.modelData.getEntity(npc);
        return model instanceof DbeMobEntity ? (DbeMobEntity)model : null;
    }

    // NPC+ writes ModelData.extra both to its save and to new observers.
    // The displayed DBE entity is just a cache and can be replaced at any time.
    static boolean updateOutfit(EntityCustomNpc npc, DbeMobEntity driver, boolean killed) {
        if (killed) driver.setOutfitWear(0);
        else driver.rememberOutfit(npc.getHealth(),npc.getMaxHealth());
        return saveOutfit(npc,driver);
    }

    // A client can rebuild its preview from ModelData without a new spawn packet.
    static boolean saveOutfit(EntityCustomNpc npc, DbeMobEntity driver) {
        String tag=DbeMobEntity.OUTFIT_TAG;
        int stage=driver.outfitWear();
        if (npc.modelData.extra.getByte(tag)==stage) return false;
        // ModelData.copy can share the compound with another NPC.
        npc.modelData.extra=(net.minecraft.nbt.NBTTagCompound)npc.modelData.extra.copy();
        if (stage>0) npc.modelData.extra.setByte(tag,(byte)stage);
        else npc.modelData.extra.removeTag(tag);
        return true;
    }

    public static boolean enabled(EntityCustomNpc npc) {
        return nativeModel(npc) && npc.modelData.extra.getBoolean(AI);
    }

    public static void setCombat(EntityCustomNpc npc, boolean enable) {
        if (!nativeModel(npc)) return;
        if (enable) npc.modelData.extra.setBoolean(AI, true);
        else npc.modelData.extra.removeTag(AI);
    }

    public static boolean idleEnabled(EntityCustomNpc npc) {
        return nativeModel(npc) && !npc.modelData.extra.getBoolean(NO_IDLE);
    }

    public static void setIdle(EntityCustomNpc npc, boolean enable) {
        if (!nativeModel(npc) || idleEnabled(npc) == enable) return;
        // ModelData.copy() passes ExtraData through by reference. Detach it
        // before editing so the source NPC and its copy remain independent.
        npc.modelData.extra = (net.minecraft.nbt.NBTTagCompound)npc.modelData.extra.copy();
        if (enable) npc.modelData.extra.removeTag(NO_IDLE);
        else npc.modelData.extra.setBoolean(NO_IDLE, true);
    }

    static boolean startTransformation(EntityCustomNpc npc,String order) {
        DbeMobEntity mob=model(npc);
        if(mob==null || !npc.isEntityAlive() || npc.modelData.extra.hasKey("DbeNext")) return false;
        String from=mob.getProfile().registryName;
        String next=com.dragonblockentities.entity.FighterForms.destination(from,order);
        if(next==null) return false;
        npc.modelData.extra.setString("DbeNext",next);
        npc.modelData.extra.setBoolean("DbeChain","chain".equals(order));
        npc.modelData.extra.setLong("DbeUntil",npc.worldObj.getTotalWorldTime()+com.dragonblockentities.entity.FighterForms.DURATION);
        return true;
    }

    static int chargingTicks(EntityCustomNpc npc) {
        if (!nativeModel(npc) || !npc.modelData.extra.hasKey("DbeNext")) return 0;
        long left = npc.modelData.extra.getLong("DbeUntil") - npc.worldObj.getTotalWorldTime();
        if (left <= 0 || left > FighterForms.DURATION) return 0;
        DbeMobEntity mob = model(npc);
        return mob == null || FighterForms.releasing(mob.forms.key(), npc.modelData.extra.getString("DbeNext"))
                ? 0 : (int)left;
    }

    static void advanceTransformation(EntityCustomNpc npc) {
        if(!nativeModel(npc) || !npc.modelData.extra.hasKey("DbeNext")) return;
        if(npc.worldObj.getTotalWorldTime()<npc.modelData.extra.getLong("DbeUntil")) {
            if(chargingTicks(npc)>0) FormPressure.pulse(npc,npc.stats.getAttackStrength(),npc.getMaxHealth());
            return;
        }
        String next=npc.modelData.extra.getString("DbeNext");
        String cue=npc.modelData.extra.getString("DbeExpression");
        boolean chain=npc.modelData.extra.getBoolean("DbeChain");
        if(!select(npc,next)) return;
        if(!cue.isEmpty()) npc.modelData.extra.setString("DbeExpression",cue);
        if(chain) startTransformation(npc,"chain");
        ((noppes.npcs.api.entity.ICustomNpc)noppes.npcs.scripted.NpcAPI.Instance().getIEntity(npc)).updateClient();
    }

    public static boolean select(EntityCustomNpc npc, String key) {
        SelectedRoster.Look look = SelectedRoster.get(key);
        if (look == null) return false;
        Class<? extends DbeMobEntity> type = look.variant ? SelectedFighter.class : null;
        if (!look.variant) {
            for (DbeEntities.Entry entry : DbeEntities.entries()) {
                if (entry.profile.registryName.equals(look.key)) {
                    type = entry.entityClass;
                    break;
                }
            }
        }
        if (type == null) return false;
        boolean enabled = enabled(npc);
        boolean idle = !nativeModel(npc) || idleEnabled(npc);
        int wear = nativeModel(npc) ? npc.modelData.extra.getByte(DbeMobEntity.OUTFIT_TAG) : 0;
        // CNPC writes Class.getCanonicalName() and reloads with Class.forName().
        // SagaRoster's nested classes therefore cannot round-trip as their own class.
        if (type.isMemberClass()) type = SelectedFighter.class;
        npc.modelData.setEntityClass(type);
        npc.modelData.extra.removeTag("DbeNext");
        npc.modelData.extra.removeTag("DbeUntil");
        npc.modelData.extra.removeTag("DbeChain");
        if (type == SelectedFighter.class) npc.modelData.extra.setString("DbeLook", look.key);
        if (wear>0 && wear<=4) npc.modelData.extra.setByte(DbeMobEntity.OUTFIT_TAG,(byte)wear);
        setCombat(npc, enabled);
        setIdle(npc, idle);
        npc.updateHitbox();
        return true;
    }
}
