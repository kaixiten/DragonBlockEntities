package com.dragonblockentities.entity;

import java.util.UUID;
import com.dragonblockentities.DbeText;
import net.minecraft.command.CommandException;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityList;
import net.minecraft.entity.SharedMonsterAttributes;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.nbt.NBTTagCompound;

/** Executed on the game thread. Slot numbers are private to the issuing player. */
public final class PartyOrders {
    private PartyOrders() {}
    public static final String[] ACTIONS={"follow","stay","recall","dismiss","talk","revive","summon","withdraw"};
    // Do not inherit a legacy recruitment timer. Only a successful deployment writes this key.
    private static final String SUMMON_UNTIL="dbeSummonUntil";
    private static final int BASE_COOLDOWN_SECONDS=5*60;

    private static int cooldownSeconds(PartnerStory story) {
        return BASE_COOLDOWN_SECONDS*(story!=null && ("vegito".equals(story.id) || "gogeta".equals(story.id))?5:1);
    }

    private static int remaining(EntityPlayer player) {
        NBTTagCompound saved=player.getEntityData().getCompoundTag(EntityPlayer.PERSISTED_NBT_TAG);
        long left=saved.getLong(SUMMON_UNTIL)-System.currentTimeMillis();
        return (int)((Math.max(0L,left)+999)/1000);
    }

    private static CommandException problem(String text) { return new CommandException(DbeText.key(text)); }

    /** Privileged /dbeally creation for administrators, separate from a story recruitment. */
    public static void summon(EntityPlayer player,DbeMobEntity mob) {
        checkDeployment(player,mob.currentModelKey(),null,false);
        PartyBook book=PartyBook.get();
        int slot=PartyBook.free(book.row(player.getUniqueID()));
        if(slot==0) throw problem("command.dbeally.exists");
        spawn(player,mob,slot);
        book.record(mob);
    }

    private static void spawn(EntityPlayer player,DbeMobEntity mob,int slot) {
        mob.companion.party.slot=slot;
        mob.companion.bind(player);
        mob.forms.updatePartnerName(player);
        mob.setCanPickUpLoot(false);
        if(!mob.companion.placeNear(player) || !player.worldObj.spawnEntityInWorld(mob))
            throw problem("command.dbeally.blocked");
    }

    // Server game thread only. A request belongs to this login, not a GUI or a saved cooldown.
    private static final Map<EntityPlayer,Arrival> arrivals=new WeakHashMap<>();
    private static final class Arrival {
        final int slot;
        final String token,person;
        // Player updates can run more than once per server tick (movement packets).
        // Subtraction also handles an int tick-counter wrap during the short wait.
        final int started=net.minecraft.server.MinecraftServer.getServer().getTickCounter();
        int remaining() {
            return Math.max(0,15*20-(net.minecraft.server.MinecraftServer.getServer().getTickCounter()-started));
        }
        Arrival(int slot,NBTTagCompound entry) {
            this.slot=slot;
            token=entry.getString("id");
            person=PartyAccess.person(entry.getString("key"));
        }
    }
    private static String blocked(EntityPlayer player,String key,DbeMobEntity except,boolean waited) {
        String reason=PartyAccess.permission(player);
        if(reason!=null) return reason;
        String name=PartyAccess.person(key);
        if(PartyAccess.occupied(player,name,except,false)) return PartyAccess.DUPLICATE;
        // The first accepted countdown reserves its character. If two distant queues converge,
        // serialize actual arrivals on the game thread, so the second sees the first live mob.
        if(!waited) for(Map.Entry<EntityPlayer,Arrival> pending:arrivals.entrySet()) {
            EntityPlayer other=pending.getKey();
            if(other!=null && player!=other && name.equals(pending.getValue().person)
                    && other.isEntityAlive() && PartyAccess.canLead(other) && PartyAccess.nearby(player,other))
                return PartyAccess.DUPLICATE;
        }
        return null;
    }

    private static void checkDeployment(EntityPlayer player,String key,DbeMobEntity except,boolean waited) {
        String reason=blocked(player,key,except,waited);
        if(reason!=null) throw problem(reason);
    }

    static void cancelArrival(EntityPlayer player) { arrivals.remove(player); }
    static boolean hasArrivals() { return !arrivals.isEmpty(); }
    static void tickArrival(EntityPlayerMP player) {
        Arrival a=arrivals.get(player);
        if(a==null) return;
        if(!player.isEntityAlive() || player.playerNetServerHandler==null) {
            cancelArrival(player);
            return;
        }
        String reason=PartyAccess.permission(player);
        if(reason!=null) {
            cancelArrival(player);
            player.addChatMessage(PartyMessages.feedback(reason));
            return;
        }
        if(a.remaining()>0) return;
        cancelArrival(player);
        PartyBook book=PartyBook.get();
        NBTTagCompound entry=book.row(player.getUniqueID()).getCompoundTag(""+a.slot);
        if(!a.token.equals(entry.getString("id"))) return;
        try {
            player.addChatMessage(PartyMessages.feedback(summonMember(player,book,a.slot,entry,true,true)));
        } catch(CommandException e) {
            player.addChatMessage(PartyMessages.feedback(e.getMessage()));
        }
    }

    private static boolean custom(NBTTagCompound entry) {
        return entry.hasKey("DbeStoryPartner") && !entry.getBoolean("DbeStoryPartner");
    }

    private static String summonMember(EntityPlayer player,PartyBook book,int slot,NBTTagCompound entry,boolean lookIds,boolean waited) {
        if(!entry.getBoolean("pending")) throw problem("dbe.party.already_active");
        checkDeployment(player,entry.getString("key"),null,waited);
        if(remaining(player)>0) throw problem("dbe.party.cooling");
        if(arrivals.containsKey(player)) throw problem("dbe.party.en_route");
        // Resolve the current era and unlocked forms at deployment, without charging again.
        PartnerStory story=PartnerStory.forKey(entry.getString("key"));
        PartnerStory.Progress progress=story==null?null:story.resolve(player,null);
        boolean admin=custom(entry);
        if(!admin && progress==null) throw problem("dbe.party.story_unavailable");
        if(!waited && player instanceof EntityPlayerMP && PlayerMelee.inCombat((EntityPlayerMP)player)) {
            arrivals.put(player,new Arrival(slot,entry));
            return "dbe.party.arriving";
        }
        DbeMobEntity mob=SelectedRoster.create(admin?FighterForms.savedSpawn(entry):progress.base().key,player.worldObj);
        if(mob==null || mob.getProfile().trainer) throw problem("dbe.party.story_unavailable");
        if(admin) {
            mob.getEntityAttribute(SharedMonsterAttributes.maxHealth).setBaseValue(entry.getDouble("baseHp"));
            mob.getEntityAttribute(SharedMonsterAttributes.attackDamage).setBaseValue(entry.getDouble("baseAtk"));
        } else mob.forms.enlist(story,progress);
        mob.forms.resumeSettings(entry);
        if(admin) mob.forms.resumeCustom(entry);
        mob.companion.party.resume(entry);
        spawn(player,mob,slot);
        book.record(mob,entry);
        NBTTagCompound saved=player.getEntityData().getCompoundTag(EntityPlayer.PERSISTED_NBT_TAG);
        saved.setLong(SUMMON_UNTIL,System.currentTimeMillis()+cooldownSeconds(story)*1000L);
        player.getEntityData().setTag(EntityPlayer.PERSISTED_NBT_TAG,saved);
        return (lookIds || story==null?mob.currentModelKey():story.name)+" 已召唤";
    }

    static boolean bring(EntityPlayer player,DbeMobEntity original,boolean auto) {
        if(original==null || !original.companion.belongsTo(player) || original.isDead
                || original.ridingEntity!=null || original.riddenByEntity!=null
                || auto && original.companion.holdingPosition()) return false;
        if(blocked(player,original.currentModelKey(),original,false)!=null) return false;
        if(original.worldObj==player.worldObj) {
            if(auto) return true;
            if(!original.companion.placeNear(player)) return false;
            original.companion.setWaiting(false);
            PartyBook.get().record(original);
            return true;
        }
        // Retain the original until the destination has accepted the spawn.
        NBTTagCompound data=new NBTTagCompound();
        if(!original.writeToNBTOptional(data)) return false;
        data.setInteger("Dimension",player.dimension);
        Entity created=EntityList.createEntityFromNBT(data,player.worldObj);
        if(!(created instanceof DbeMobEntity)) return false;
        DbeMobEntity copy=(DbeMobEntity)created;
        if(!copy.companion.belongsTo(player) || !copy.companion.placeNear(player)) return false;
        copy.companion.setWaiting(false);
        if(!player.worldObj.spawnEntityInWorld(copy)) return false;
        original.companion.setWaiting(true);
        // Remove from the old world's chunk before it can be saved again.
        original.worldObj.removePlayerEntityDangerously(original);
        PartyBook.get().record(copy);
        return true;
    }

    public static String order(EntityPlayer player,String action,int slot,String expected) {
        return order(player,action,slot,expected,false);
    }

    /** Legacy callers keep their original result. Player-facing feedback
     * carries the exact look ID, since several outfits share a source label. */
    public static String orderFeedback(EntityPlayer player,String action,int slot,String expected) {
        return order(player,action,slot,expected,true);
    }

    private static String order(EntityPlayer player,String action,int slot,String expected,boolean lookIds) {
        if(!player.isEntityAlive() || slot<0 || slot>PartyBook.SIZE) throw problem("command.dbeally.usage");
        UUID owner=player.getUniqueID();
        PartyBook book=PartyBook.get();
        NBTTagCompound row=book.row(owner);
        if("recall".equals(action)) {
            String reason=PartyAccess.permission(player);
            if(reason!=null) throw problem(reason);
        }
        if(slot==0) {
            if(!"follow".equals(action) && !"stay".equals(action) && !"recall".equals(action) && !"dismiss".equals(action))
                throw problem("请指定伙伴编号 1 到 4");
            int ok=0,failed=0,waiting=0;
            for(int i=1;i<=PartyBook.SIZE;i++) if(row.hasKey(""+i)) {
                if(!"dismiss".equals(action) && row.getCompoundTag(""+i).getBoolean("pending")) {
                    waiting++;
                    continue;
                }
                try { order(player,action,i,null); ok++; }
                catch(CommandException e){ failed++; }
            }
            if(ok+failed==0) throw problem(waiting>0?"dbe.party.summon_first":"command.dbeally.none");
            return "已执行 "+ok+" 人"+(failed==0?"":"，另有 "+failed+" 人未能执行，请单独召回");
        }
        NBTTagCompound entry=row.getCompoundTag(""+slot);
        if(!entry.hasKey("id")) throw problem("command.dbeally.none");
        if(expected!=null && !expected.equals(entry.getString("id"))) throw problem("队伍已变化，请重新选择");
        if("summon".equals(action)) return summonMember(player,book,slot,entry,lookIds,false);
        if(entry.getBoolean("pending")) {
            if(!"dismiss".equals(action)) throw problem("dbe.party.summon_first");
            Arrival a=arrivals.get(player);
            if(a!=null && a.slot==slot) cancelArrival(player);
            book.dismissPending(owner,slot);
            return entry.getString("key")+" 已离队";
        }
        DbeMobEntity mob=PartyBook.resolve(owner,entry,"recall".equals(action) || "withdraw".equals(action));
        if(mob==null) throw problem("伙伴所在区块未加载，请召回");
        PartyMember p=mob.companion.party;
        String speaker=lookIds?mob.currentModelKey():p.name();
        if("withdraw".equals(action)) {
            if(!mob.isEntityAlive() || mob.ridingEntity!=null || mob.riddenByEntity!=null) throw problem("command.dbeally.blocked");
            book.withdraw(mob,slot);
            return speaker+" 已收回";
        }
        if("recall".equals(action)) {
            checkDeployment(player,mob.currentModelKey(),mob,false);
            if(!bring(player,mob,false)) throw problem("command.dbeally.blocked");
            return speaker+" 已召回";
        }
        if("stay".equals(action) || "follow".equals(action)) {
            boolean wait="stay".equals(action);
            if(!wait && mob.worldObj!=player.worldObj) throw problem("请先召回异世界的伙伴");
            mob.companion.setWaiting(wait);
            book.record(mob);
            return speaker+(wait?" 原地待命":" 开始跟随");
        }
        if("dismiss".equals(action)) {
            if(mob.worldObj!=player.worldObj) throw problem("请先召回异世界的伙伴");
            mob.companion.setWaiting(true);
            book.forget(mob);
            mob.setDead();
            return speaker+" 已离队";
        }
        if(mob.worldObj!=player.worldObj || mob.getDistanceSqToEntity(player)>16 || !player.canEntityBeSeen(mob))
            throw problem("请靠近伙伴，距离不超过 4 格");
        if("revive".equals(action)) {
            if(!p.downed()) throw problem("伙伴没有倒地");
            p.recover(true);
            return speaker+" 已获救";
        }
        if(p.downed()) throw problem("请先救援伙伴");
        if(!"talk".equals(action)) throw problem("command.dbeally.usage");
        String line=speaker+"　"+p.talk(player);
        for(int i=1;i<=PartyBook.SIZE;i++) {
            if(i==slot) continue;
            DbeMobEntity other=PartyBook.resolve(owner,row.getCompoundTag(""+i),false);
            if(other==null || other.companion.berserk() || other.worldObj!=player.worldObj || other.companion.waiting()
                    || other.getDistanceSqToEntity(mob)>64 || other.getAttackTarget()!=null) continue;
            other.faceEntity(mob,60,45);
            String name=other.companion.party.name();
            String reply=name.contains("贝吉塔") && p.name().contains("悟空")?"别命令我，卡卡罗特！":
                name.contains("悟空") && p.name().contains("贝吉塔")?"好啊，贝吉塔！":"我来照应你。";
            line+="\n"+(lookIds?other.currentModelKey():name)+"　"+reply;
            break;
        }
        return line;
    }

    public static NBTTagCompound snapshot(EntityPlayer player) {
        NBTTagCompound result=new NBTTagCompound();
        result.setInteger("summonSeconds",remaining(player));
        result.setBoolean("disabled",!PartyAccess.enabled);
        String gate=PartyAccess.permission(player);
        if(gate!=null) result.setString("summonBlock",gate);
        Arrival a=arrivals.get(player);
        if(a!=null) {
            result.setInteger("arrivalSlot",a.slot);
            result.setInteger("arrivalSeconds",(a.remaining()+19)/20);
        }
        UUID owner=player.getUniqueID();
        NBTTagCompound row=PartyBook.get().row(owner);
        for(int i=1;i<=PartyBook.SIZE;i++) {
            NBTTagCompound entry=row.getCompoundTag(""+i);
            if(!entry.hasKey("id")) continue;
            NBTTagCompound data=new NBTTagCompound();
            data.setString("id",entry.getString("id"));
            data.setString("key",entry.getString("key"));
            if(entry.getBoolean("pending")) {
                PartnerStory story=PartnerStory.forKey(entry.getString("key"));
                PartnerStory.Progress current=story==null?null:story.resolve(player,null);
                data.setBoolean("pending",true);
                String reason=blocked(player,entry.getString("key"),null,false);
                if(reason!=null) data.setString("summonBlock",reason);
                data.setString("state","待召唤");
                data.setInteger("cooldownSeconds",cooldownSeconds(story));
                int xp=entry.getInteger("DbeXp");
                double growth=1+PartyMember.growthBonus(xp);
                data.setInteger("xp",xp);
                data.setInteger("bond",entry.getInteger("DbeBond"));
                data.setFloat("ratio",entry.hasKey("ratio")?entry.getFloat("ratio"):1F);
                data.setByte("wear",entry.getByte("wear"));
                if(custom(entry)) {
                    FighterForms.previewCustom(entry,data,growth);
                } else if(current!=null) {
                    String key=current.base().key;
                    data.setString("key",key);
                    data.setBoolean("berserk",RecruitTerms.berserk(key));
                    MobProfile profile=MobProfiles.byName().get(key);
                    RecruitTerms.Stats stats=current.rates.baseFor(key);
                    if(profile!=null && !profile.trainer) {
                        data.setFloat("previewHp",(float)((stats==null?profile.maxHealth:stats.hp)*growth));
                        data.setInteger("attack",(int)((stats==null?profile.attackDamage:stats.atk)*growth));
                    }
                }
                result.setTag(""+i,data);
                continue;
            }
            data.setInteger("dim",entry.getInteger("dim"));
            data.setByte("wear",entry.getByte("wear"));
            DbeMobEntity mob=PartyBook.resolve(owner,entry,false);
            if(mob!=null) {
                PartyMember p=mob.companion.party;
                data.setInteger("xp",p.exp);
                data.setInteger("bond",p.bond);
                data.setInteger("down",p.down);
                data.setInteger("rest",p.rest);
                data.setFloat("hp",mob.getHealth());
                data.setByte("wear",(byte)mob.outfitWear());
                data.setFloat("max",mob.getMaxHealth());
                data.setInteger("attack",(int)mob.getEntityAttribute(SharedMonsterAttributes.attackDamage).getAttributeValue());
                data.setBoolean("hold",mob.companion.holdingPosition());
                data.setString("key",mob.currentModelKey());
                data.setBoolean("berserk",mob.companion.berserk());
                data.setString("state",p.downed()?"倒地":mob.companion.waiting()?"待命":mob.companion.berserk()?"失控":mob.getAttackTarget()!=null?"交战":"跟随");
            } else data.setString("state","远方");
            result.setTag(""+i,data);
        }
        return result;
    }
}
