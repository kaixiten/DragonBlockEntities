package com.dragonblockentities.entity;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.nbt.NBTTagCompound;

/** Only called by the server tick. Clients can choose a roster key, never stats or progress. */
final class Recruitment {
    private static NBTTagCompound status(NBTTagCompound out,String text) {
        out.setString("status",text);
        return out;
    }

    static NBTTagCompound evaluate(EntityPlayerMP player,String key,boolean submit,int quote) {
        NBTTagCompound out=new NBTTagCompound();
        out.setString("recruitKey",key);
        if(!PartyAccess.enabled) {
            out.setBoolean("disabled",true);
            return status(out,"服务器已关闭伙伴招募和召唤");
        }
        SelectedRoster.Look look=SelectedRoster.get(key);
        if(look==null || !key.equals(look.key)) return status(out,"无效角色");
        PartnerStory story=PartnerStory.forKey(key);
        PartnerStory.Progress progress=story==null?null:story.resolve(player,out);
        if(progress==null || !out.hasKey("mission")) return status(out,out.hasKey("sideGoal")?"支线未匹配":"暂无对应主线");
        String base=out.getString("partnerKey");
        MobProfile profile=MobProfiles.byName().get(base);
        if(profile==null || profile.trainer) return status(out,"不可招募");
        NBTTagCompound saved=player.getEntityData().getCompoundTag(EntityPlayer.PERSISTED_NBT_TAG);
        double attack=CombatMind.activePower(player);
        double body=CombatMind.bodyLimit(player,saved);
        double playerPower=(attack>0?attack:CombatMind.fallbackPower(player))*(body>0?body:player.getMaxHealth());
        RecruitTerms.Stats stats=progress.rates.baseFor(base);
        double fullHp=stats==null?profile.maxHealth:stats.hp;
        double atk=stats==null?profile.attackDamage:stats.atk;
        out.setDouble("partnerHp",fullHp);
        out.setDouble("partnerAtk",atk);
        if(stats!=null && stats.mission>0) out.setInteger("statMission",stats.mission);
        if(stats!=null && !stats.reference.isEmpty()) out.setString("statReference",stats.reference);
        double required=Math.max(1D,atk)*Math.max(1D,fullHp);
        boolean enough=Double.isFinite(playerPower) && playerPower>=required;
        out.setInteger("percent",enough?Math.max(100,(int)(100*Math.sqrt(playerPower/required))):
                Math.min(99,(int)(100*Math.sqrt(Math.max(0,playerPower)/required))));
        out.setBoolean("berserk",RecruitTerms.berserk(base));
        String refusal=progress.rates.check(saved,out,progress);
        out.setInteger("quote",RecruitTerms.quote(out));
        if(progress.available.isEmpty()) return status(out,out.hasKey("sideGoal")?"请先完成支线":"请先完成主线");
        PartyBook book=PartyBook.get();
        if(book==null) return status(out,"队伍尚未就绪");
        NBTTagCompound row=book.row(player.getUniqueID());
        for(int i=1;i<=PartyBook.SIZE;i++) {
            if(row.hasKey(""+i) && story==PartnerStory.forKey(row.getCompoundTag(""+i).getString("key")))
                return status(out,"已在队伍中");
        }
        if(refusal!=null) return status(out,refusal);
        if(!enough) return status(out,"综合实力不足");
        if(PartyBook.free(row)==0) return status(out,"队伍已满");
        if(!submit) {
            out.setBoolean("ready",true);
            return status(out,"可以招募");
        }
        if(quote!=out.getInteger("quote")) return status(out,"条件变化，请再确认");
        // A roster slot is independent of chunks, spawn clearance and the summon timer.
        book.reserve(player.getUniqueID(),base);
        RecruitTerms.charge(saved,out);
        player.getEntityData().setTag(EntityPlayer.PERSISTED_NBT_TAG,saved);
        out.setBoolean("joined",true);
        return status(out,"已加入队伍");
    }

    private Recruitment() {}
}
