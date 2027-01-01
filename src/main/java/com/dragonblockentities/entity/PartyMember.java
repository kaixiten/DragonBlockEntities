package com.dragonblockentities.entity;

import com.dragonblockentities.party.PartyStorage;
import java.util.UUID;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.SharedMonsterAttributes;
import net.minecraft.entity.ai.attributes.AttributeModifier;
import net.minecraft.entity.ai.attributes.IAttributeInstance;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.util.ChatComponentTranslation;
import com.dragonblockentities.DbeText;
import net.minecraft.util.DamageSource;
import net.minecraft.util.MathHelper;

/** Party progress is independent of form multipliers and the combat team's name. */
public final class PartyMember {
    private static final UUID PROGRESS=UUID.fromString("92a2d366-b8ed-4ddd-8240-6de665dc501e");
    // Keep the four followers from aiming for the same block.
    private static final double[] SIDE={-2,2,-4,4};
    private static final double[] BACK={2,2,4,4};
    final DbeMobEntity mob;
    int slot,exp,bond,down;
    int rest;
    private int chat, dataVersion;
    private boolean restored;
    int legacySlots;
    private int lastX=Integer.MIN_VALUE,lastZ;

    PartyMember(DbeMobEntity mob) { this.mob=mob; }
    private int index(){ return Math.max(0,slot-1); }
    double x(EntityLivingBase leader) {
        double a=Math.toRadians(leader.rotationYaw);
        return leader.posX+Math.cos(a)*SIDE[index()]+Math.sin(a)*BACK[index()];
    }
    double z(EntityLivingBase leader) {
        double a=Math.toRadians(leader.rotationYaw);
        return leader.posZ+Math.sin(a)*SIDE[index()]-Math.cos(a)*BACK[index()];
    }
    public int level() { return 1+exp/100; }
    public boolean downed() { return down>0; }
    String name() {
        SelectedRoster.Look look=SelectedRoster.get(mob.currentModelKey());
        return look==null?mob.currentModelKey():look.label;
    }
    void save(NBTTagCompound n) {
        PartyStorage.markCompanion(n, dataVersion);
        n.setInteger("DbeSlot",slot);
        n.setInteger("DbeXp",exp);
        n.setInteger("DbeBond",bond);
        n.setInteger("DbeDown",down);
        n.setInteger("DbeRest",rest);
        n.setInteger("DbeChat",chat);
    }
    void load(NBTTagCompound n) {
        dataVersion = PartyStorage.companionVersion(n);
        slot=MathHelper.clamp_int(n.getInteger("DbeSlot"),0,PartyBook.SIZE);
        exp=MathHelper.clamp_int(n.getInteger("DbeXp"),0,900);
        bond=MathHelper.clamp_int(n.getInteger("DbeBond"),0,100);
        down=MathHelper.clamp_int(n.getInteger("DbeDown"),0,600);
        rest=MathHelper.clamp_int(n.getInteger("DbeRest"),0,1200);
        chat=MathHelper.clamp_int(n.getInteger("DbeChat"),0,600);
        // Old companion orders marked player-provided armor with a guaranteed drop.
        legacySlots=0;
        NBTTagList chances=n.getTagList("DropChances",5);
        for(int i=1;i<=4 && i<chances.tagCount();i++)
            if(chances.func_150308_e(i)==2F) legacySlots|=1<<i;
        mob.setCanPickUpLoot(false);
        restored=false;
    }
    static double growthBonus(int xp) { return .025*(MathHelper.clamp_int(xp,0,900)/100); }
    private void scale(IAttributeInstance attribute) {
        AttributeModifier old=attribute.getModifier(PROGRESS);
        double bonus=growthBonus(exp);
        if(old!=null && Math.abs(old.getAmount()-bonus)<.00001) return;
        if(old!=null) attribute.removeModifier(old);
        if(bonus>0) attribute.applyModifier(new AttributeModifier(PROGRESS,"DBE partner training",bonus,2));
    }
    private void applyGrowth() {
        float ratio=mob.getHealth()/mob.getMaxHealth();
        scale(mob.getEntityAttribute(SharedMonsterAttributes.maxHealth));
        scale(mob.getEntityAttribute(SharedMonsterAttributes.attackDamage));
        mob.setHealth(ratio*mob.getMaxHealth());
    }
    void resume(NBTTagCompound entry) {
        if(!entry.hasKey("DbeXp")) return;
        load(entry);
        applyGrowth();
        restored=true;
        mob.setHealth(Math.max(1F,entry.getFloat("ratio")*mob.getMaxHealth()));
        mob.setOutfitWear(entry.getByte("wear"));
    }
    void train(int gain) {
        int before=level();
        exp=Math.min(900,exp+gain);
        bond=Math.min(100,bond+1);
        if(level()!=before) {
            applyGrowth();
            EntityPlayer player=mob.companion.owner();
            if(player!=null) player.addChatMessage(new ChatComponentTranslation("dbe.party.level_up",DbeText.fighter(mob.currentModelKey()),level()));
        }
    }
    void tick() {
        int x=MathHelper.floor_double(mob.posX)>>4,z=MathHelper.floor_double(mob.posZ)>>4;
        if(!restored || x!=lastX || z!=lastZ || mob.ticksExisted%100==0) {
            PartyBook book=PartyBook.get();
            if(book!=null) book.record(mob);
            lastX=x;lastZ=z;
            if(!restored) { applyGrowth(); restored=true; }
        }
        if(chat>0) chat--;
        if(rest>0) rest--;
        if(!downed()) return;
        mob.getNavigator().clearPathEntity();
        mob.motionX=mob.motionZ=0;
        if(--down==0) recover(false);
        else if(!mob.isActionLocked()) mob.startAction("death",down);
    }
    boolean collapse(DamageSource source) {
        if(source==DamageSource.outOfWorld || rest>0) return false;
        mob.setHealth(Math.min(1F,mob.getMaxHealth()));
        mob.deathTime=0;
        down=600;
        mob.companion.rescue.reset();
        mob.brain().stopCombat();
        mob.interruptForHit();
        mob.startAction("death",down);
        mob.extinguish();
        EntityPlayer player=mob.companion.owner();
        if(player!=null) player.addChatMessage(new ChatComponentTranslation("dbe.party.fallen",DbeText.fighter(mob.currentModelKey())));
        return true;
    }
    void recover(boolean helped) {
        down=0;
        rest=1200;
        if(helped) bond=Math.min(100,bond+5);
        mob.cancelAction();
        mob.setHealth(mob.getMaxHealth()*(helped?.4F+.002F*bond:.15F));
        mob.hurtResistantTime=30;
        mob.startAction("recover",8);
    }
    String talk(EntityPlayer player) {
        if(mob.companion.berserk()) return "正在失控，无法交谈。";
        if(chat==0) { bond=Math.min(100,bond+2); chat=600; }
        String key=name();
        boolean close=bond>=50;
        if(key.contains("贝吉塔")) return close?"别掉队。背后就交给我。":"哼，我可不会放慢速度。";
        if(key.contains("悟空")) return close?"下次也一起修炼吧！":"前面那股气，真让人兴奋啊！";
        if(key.contains("比克")) return close?"你去吧，这里有我。":"稳住呼吸，仔细感受周围的气。";
        if(key.contains("悟饭")) return "我会保护大家的！";
        if(key.contains("弗利萨")) return "呵呵，希望他们能让我稍微尽兴。";
        if(key.contains("布罗利")) return "……我能感觉到那股气。";
        if(key.contains("特兰克斯")) return "这次我一定要守住这里。";
        return close?"放心，我会一直跟着你。":mob.companion.holdingPosition()?"我在这里等你。":"随时可以出发。";
    }
}
