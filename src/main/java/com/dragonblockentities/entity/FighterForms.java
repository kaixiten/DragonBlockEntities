package com.dragonblockentities.entity;

import com.dragonblockentities.party.PartyStorage;
import java.io.File;
import java.util.UUID;
import net.minecraft.entity.SharedMonsterAttributes;
import net.minecraft.entity.ai.attributes.AttributeModifier;
import net.minecraft.entity.ai.attributes.IAttributeInstance;
import net.minecraft.entity.ai.attributes.ServersideAttributeMap;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.AxisAlignedBB;
import net.minecraftforge.common.config.Configuration;

/** Changes appearance and two attributes in place. The registered profile always denotes the spawn identity. */
public final class FighterForms {
    public static final int DURATION = 24;
    public static final int FINISH_TICKS = 25;
    // The next charge starts one tick after the inter-stage countdown reaches zero.
    public static final int CHAIN_INTERVAL = 13;
    private static final String[][] PATHS = {
        {"goku","goku_ssj","goku_ssj2","goku_ssj3","goku_god","goku_blue","goku_sign","goku_ui"},
        {"frieza","legacy_hsfls"},
        {"vegeta","vegeta_ssj","legacy_vegetassjg","vegeta_blue","vegeta_evolved","vegeta_ego"},
        {"legacy_gohanhighschool","legacy_gohanssjhighschool","ultimate_gohan","beast_gohan"},
        {"piccolo","legacy_piccolo2","legacy_piccolo3","legacy_piccolo4"},
        {"legacy_brolyzbase","legacy_brolyzssj","broly"},
        {"legacy_cooler","legacy_coolerfifthform"},
        {"legacy_goten","legacy_gotenssj"},
        {"legacy_gotenks","legacy_gotenksssj","legacy_gotenksssj3"},
        {"legacy_gokuarmor","legacy_gokuarmorssj"},
        {"legacy_gokuyardrat","legacy_gokuyardratssj"},
        {"legacy_gokusuper","legacy_gokusuperssj","legacy_gokusuperssjb"},
        {"legacy_vegeta2","legacy_vegeta2ssj","legacy_vegeta2ssj2"},
        {"legacy_vegetasuper","legacy_vegetasuperssj","legacy_vegetasuperssjb"},
        {"legacy_gtgoku","legacy_gtgokussj","legacy_gtgokussj2","legacy_gtgokussj3"},
        {"legacy_gtgokuchild","legacy_gtgokudssjchil","legacy_gtgokussj2child","legacy_gtgokussj3child","gt_goku_ssj4"},
        {"legacy_gtvegeta","legacy_gtvegetassj","legacy_gtvegetassj2","gt_vegeta_ssj4"},
        {"legacy_gtvegeta2","legacy_gtvegeta2ssj","legacy_gtvegeta2ssj2"},
        {"legacy_xenogohan","legacy_xenogohanssj","legacy_xenogohanssj2","legacy_xenogohanssj3","legacy_xenogohanssj4"},
        {"legacy_futuregohan","legacy_futuregohan2ssj"},
        {"legacy_gogeta","legacy_gogetassj","legacy_gogetassjb"},
        {"bojack","bojacksuper"}
    };
    private static final UUID HP = UUID.fromString("dfaec585-c10d-4b40-8761-b23450e61be1");
    private static final UUID ATK = UUID.fromString("c6b0e7c7-5d01-4492-a156-2dd3c07a6a25");
    private static final int[] THRESHOLDS = {85,70,55,40,28,17,8};
    private static double healthStep=1.10, attackStep=1.12;
    private static boolean revert=true, defaultAuto;
    public static boolean wear=true, effects=true, shake=true;
    public static void configure(File dir) {
        Configuration cfg=new Configuration(new File(dir,"dbe-forms.cfg"));
        cfg.load();
        PartyAccess.enabled=cfg.getBoolean("allowRecruitAndSummon","companions",true,
                "Server: allow NPC recruitment and summoning. Set false to disable both. Existing slots and cooldowns are kept.");
        revert=cfg.getBoolean("allowRevert","forms",true,"Allow stepping down or returning to the natural form.");
        defaultAuto=cfg.getBoolean("autoTransform","forms",false,"Advance when hurt in combat. Per-mob overrides via /dbeform auto or off.");
        healthStep=cfg.getFloat("healthStep","forms",1.10F,1,2,"Max health factor per stage relative to spawn. Keeps the remaining fraction.");
        attackStep=cfg.getFloat("attackStep","forms",1.12F,1,2,"Attack factor per stage relative to spawn.");
        int max=99;
        for(int i=0;i<THRESHOLDS.length;i++) {
            int v=cfg.getInt("advanceTo"+(i+2),"thresholds",THRESHOLDS[i],1,99,"Remaining HP percent to advance to this stage.");
            THRESHOLDS[i]=max=Math.min(v,max);
        }
        wear=cfg.getBoolean("battleDamage","visual",true,"Show progressive injuries and fatigue.");
        effects=cfg.getBoolean("effects","visual",true,"Show transformation sparks and loose gravel.");
        shake=cfg.getBoolean("shake","visual",true,"Brief local camera vibration near a transformation.");
        if(cfg.hasChanged()) cfg.save();
    }

    private static String[] path(String key) {
        for(String[] line:PATHS) if(index(line,key)>=0) return line;
        return null;
    }
    private static int index(String[] line,String key) {
        for(int i=0;i<line.length;i++) if(line[i].equals(key)) return i;
        return -1;
    }
    // Frieza's first three stages limit his power. Keep their existing indices
    // for saved forms, NPCs, sequential commands and health thresholds.
    private static String naturalForm(String[] line) {
        return line == PATHS[1] ? "frieza" : line[0];
    }

    public static boolean releasing(String from, String target) {
        String[] line = path(from);
        return line != null && naturalForm(line).equals(target) && index(line, from) > index(line, target);
    }

    public static String destination(String from,String order) {
        String[] line=path(from);
        if(line==null) return null;
        int i=index(line,from), n=index(line,order);
        if("next".equals(order)||"chain".equals(order)) n=i+1;
        if("prev".equals(order)) n=i-1;
        if("base".equals(order)) n=index(line,naturalForm(line));
        return n<0 || n>=line.length || n==i || n<i && !revert || SelectedRoster.get(line[n])==null ? null : line[n];
    }

    private final DbeMobEntity mob;
    private String pending;
    private boolean chain;
    private int delay, lastSize=-1;
    private byte automatic=-1;
    FighterForms(DbeMobEntity mob) { this.mob=mob; }

    private PartnerStory partner;
    private PartnerStory.Progress unlocked;
    private String savedBase;
    private int nextReview;
    private AuraStyle hostedAura;

    private PartnerStory story() {
        if(!EntitySync.story(state())) return null;
        if(partner==null) partner=PartnerStory.forKey(original());
        return partner;
    }

    void enlist(PartnerStory person,PartnerStory.Progress progress) {
        partner=person;
        unlocked=progress;
        savedBase=progress.base().key;
        write(EntitySync.withSlot(state(),progress.base().slot,true));
        storyStats(0);
        mob.setHealth(mob.getMaxHealth());
    }

    void updatePartnerName(EntityPlayer owner) {
        if(partner!=null) mob.setCustomNameTag("§b"+owner.getCommandSenderName()+" · "+partner.name);
    }

    // On old saves, wait for the actual owner and the server's mission bundle. An
    // offline owner cannot grant new forms. Never respawn a follower just to age it.
    private void review() {
        EntityPlayer owner=mob.companion.owner();
        unlocked=owner==null?null:partner.resolve(owner,null);
        if(unlocked==null) return;
        PartnerStory.Node base=unlocked.base();
        int current=unlocked.index(key());
        if(base.key.equals(savedBase) && current>=0 && EntitySync.story(state())) {
            storyStats(current);
            return;
        }
        if(!fits(SelectedRoster.get(base.key))) { unlocked=null; return; }
        MobProfile profile=MobProfiles.byName().get(base.key);
        if(profile==null) { unlocked=null; return; }
        if(pending!=null) {
            pending=null;
            mob.cancelAction();
        }
        chain=false;
        mob.getEntityAttribute(SharedMonsterAttributes.movementSpeed).setBaseValue(profile.movementSpeed);
        storyStats(0);
        savedBase=base.key;
        write(EntitySync.withSlot(EntitySync.shape(state()),base.slot,true));
        mob.setAuraStyle(SelectedRoster.get(base.key).aura);
        resize();
        updatePartnerName(owner);
        PartyBook book=PartyBook.get();
        if(book!=null) book.record(mob);
    }

    private String permitted(String order) {
        if(partner==null) return destination(key(),order);
        if(unlocked==null) return null;
        PartnerStory.Node node=unlocked.destination(key(),order,revert);
        return node==null?null:node.key;
    }

    private boolean release(String next) {
        return partner==null ? releasing(key(),next) : next.equals(savedBase);
    }

    private int state() { return EntitySync.form(mob.getDataWatcher()); }
    private void write(int value) { EntitySync.writeForm(mob.getDataWatcher(),value); }
    private int actionFrame() { return mob.getDataWatcher().getWatchableObjectInt(EntitySync.ACTION_ID); }
    private String original() { return mob.getProfile().registryName; }
    public String key() {
        if (atlasForm!=null) return atlasForm;
        PartnerStory story=story();
        if(story!=null) {
            PartnerStory.Node node=story.node(EntitySync.slot(state()));
            return node==null?original():node.key;
        }
        int n=EntitySync.slot(state())-1;
        String spawn=original();
        if(n<0) return spawn;
        String[] line=path(spawn);
        return line!=null && n<line.length ? line[n] : spawn;
    }
    private int preview;
    private String previewTarget;
    private String atlasForm;
    private int finishTick=-1;

    public boolean friezaLine() { return index(PATHS[1],original())>=0; }

    // The atlas and NPC+ can replace the entire model. Give a newly created
    // display actor the same post-change clock as a mob that changes in place.
    public void previewFinish() {
        if (mob.worldObj.isRemote && friezaLine()) finishTick=mob.ticksExisted;
    }
    public int previewFinishAge() { return finishTick<0 ? -1 : mob.ticksExisted-finishTick; }

    public void atlasFinish(boolean show) {
        if (!mob.worldObj.isRemote) return;
        atlasForm=show ? destination(original(),"next") : null;
        if (atlasForm!=null) previewFinish();
        else finishTick=-1;
    }
    public void previewWindup(int ticks) {
        previewWindup(ticks,null);
    }
    public void previewWindup(int ticks,String target) {
        if(!mob.worldObj.isRemote) return;
        preview=Math.min(DURATION,Math.max(0,ticks));
        previewTarget=preview>0 ? target : null;
    }
    public int remaining() { return preview>0 ? preview : EntitySync.windup(state()); }

    // The release action reserves the same time for the hair and pose transition
    // without starting a charge clip. NPC+ and the atlas use local previews.
    static final String RELEASE = "form_release";
    public boolean returningToBase() {
        if (preview > 0) return releasing(key(), previewTarget != null ? previewTarget : auraTarget());
        return mob.isActionLocked() && RELEASE.equals(mob.getCurrentAction());
    }

    // Neither form action has throw/press aim. Send stage+1 during either so a
    // direct jump or a revert doesn't play the next sequential transformation.
    public boolean followingStage() {
        return preview==0 && friezaLine() && remaining()>0 && EntitySync.following(actionFrame());
    }
    public String gokuMotion() {
        String target=gokuTarget();
        return target!=null && index(PATHS[0],target)<index(PATHS[0],key()) ? PATHS[0][0] : target;
    }
    /** A step down shares the release pose but keeps its own destination hair and face. */
    public String gokuTarget() {
        PartnerStory story=story();
        if(story!=null) return "goku".equals(story.id) ? storyTarget(story) : null;
        return target(PATHS[0]);
    }
    public String auraTarget() {
        PartnerStory story=story();
        return story==null ? target(path(key())) : storyTarget(story);
    }
    private String storyTarget(PartnerStory story) {
        if(remaining()==0) return null;
        if(preview>0 && previewTarget!=null) return previewTarget;
        PartnerStory.Node node=story.node(EntitySync.target(actionFrame(),friezaLine()));
        return node==null?null:node.key;
    }
    private String target(String[] line) {
        if(line==null || remaining()==0) return null;
        int from=index(line,key());
        if(from<0) return null;
        int to=preview>0 ? index(line,previewTarget) : EntitySync.target(actionFrame(),line==PATHS[1])-1;
        if(to<0 || to>=line.length) {
            if(from+1==line.length) return null;
            to=from+1; // atlas or older server
        }
        return line[to];
    }

    public float size() { return EntitySync.scale(state()); }
    public void scale(float scale) {
        if(!(scale>=.5F && scale<=2)) throw new IllegalArgumentException("DBE scale");
        int code=Math.round(scale*20);
        write(EntitySync.withScale(state(),code));
        resize();
    }
    void resize() {
        int shape=EntitySync.shape(state());
        if(shape==lastSize) return;
        if(shape!=0 || lastSize>0) {
            SelectedRoster.Look look=SelectedRoster.get(key());
            if(look!=null) mob.fitForm(look.width*size(),look.height*size());
        }
        lastSize=shape;
    }

    public boolean request(String order) {
        if(mob.worldObj.isRemote || !mob.isEntityAlive() || partner==null && path(original())==null) return false;
        if(partner!=null) review();
        if("auto".equals(order) || "off".equals(order)) {
            automatic=(byte)("auto".equals(order)?1:0);
            chain=false;
            return true;
        }
        String next=permitted(order);
        if(next==null || pending!=null || !begin(next,"chain".equals(order))) return false;
        chain="chain".equals(order);
        return true;
    }

    private boolean begin(String next, boolean sequential) {
        String actionName = release(next) ? RELEASE : "ki_focus";
        if(mob.isCasting() || mob.isActionLocked() || mob.strikeCommitted() || mob.beingThrown()
                || mob.reaction.occupied() || !mob.startAction(actionName,DURATION+1)) return false;
        pending=next;
        int target, count, slot;
        if(partner!=null) {
            target=unlocked.index(next);
            count=unlocked.available.size();
            slot=unlocked.available.get(target).slot;
        } else {
            String[] line=path(original());
            target=index(line,next);
            count=line.length;
            slot=target+1;
        }
        int hint=EntitySync.formHint(slot,friezaLine(),sequential && target+1<count);
        if(hint!=0) mob.getDataWatcher().updateObject(EntitySync.ACTION_ID,actionFrame()|hint);
        write(EntitySync.withWindup(state(),DURATION));
        return true;
    }

    // The press action owns the arms, pitch and aim bits throughout a clash.
    // Commit one legal stage in place without replacing it with a charge clip.
    boolean pushSpirit() {
        if (mob.worldObj.isRemote || mob.contest == null || automatic == 0 || pending != null
                || !mob.isEntityAlive() || mob.isCasting() || mob.reaction.occupied()
                || !mob.isActionLocked() || !"ki_press_ball".equals(mob.getCurrentAction())
                || !SpiritBomb.natural(key())) return false;
        if (partner != null) {
            // Recheck the actual owner here, including a logout or progress rollback
            // between the last periodic review and this press.
            EntityPlayer owner = mob.companion.owner();
            PartnerStory.Progress progress = owner == null ? null : partner.resolve(owner, null);
            if (progress == null || progress.available.isEmpty() || !key().equals(progress.base().key)) return false;
            unlocked = progress;
        }
        String next = permitted(partner == null ? "next" : "goku_ssj");
        AuraStyle previous = mob.auraStyle();
        if (next == null || !apply(next)) return false;
        if (mob.combatHost != null) hostedAura = previous;
        chain = false;
        delay = 40;
        mob.auraBurst(12);
        mob.playSound("jinryuudragonbc:DBC3.force", .65F, 1.12F);
        return true;
    }

    void detachHost() {
        // A CNPC model is only a combat driver. Never edit the saved NPC model.
        if (hostedAura == null) return;
        change(original());
        mob.setAuraStyle(hostedAura);
        hostedAura = null;
    }

    void tick() {
        if(mob.worldObj.isRemote) {
            resize();
            return;
        }
        if(!mob.isEntityAlive()) return;
        if(partner!=null && (mob.ticksExisted>=nextReview || pending!=null && remaining()==1)) {
            review();
            nextReview=mob.ticksExisted+20;
        }
        if(pending!=null) {
            int left=remaining()-1;
            boolean release = release(pending);
            boolean cancelled = (release ? !returningToBase() : !mob.gatheringKi())
                    || partner!=null && (unlocked==null || unlocked.index(pending)<0);
            if (!cancelled && !release) FormPressure.pulse(mob, CombatMind.attack(mob), CombatMind.health(mob));
            write(EntitySync.withWindup(state(),cancelled?0:left));
            if(left>0 && !cancelled) return;
            if(cancelled || !apply(pending)) chain=false;
            else if(!release) mob.auraBurst(12);
            pending=null;
            delay=chain?CHAIN_INTERVAL-1:40;
            return;
        }
        if(delay>0) { delay--; return; }
        if(!chain && (!(automatic<0?partner!=null || defaultAuto:automatic==1) || mob.getAttackTarget()==null || mob.ticksExisted%5!=0)) return;
        String from=key(),next=permitted("next");
        if(next==null) { chain=false; return; }
        int step=partner==null?index(path(from),from):unlocked.index(from);
        if(chain || mob.getHealth()*100<=mob.getMaxHealth()*THRESHOLDS[Math.min(step,THRESHOLDS.length-1)]) begin(next,chain);
    }

    private boolean fits(SelectedRoster.Look look) {
        float w=look.width*size(),h=look.height*size();
        double x=mob.posX,y=mob.boundingBox.minY,z=mob.posZ;
        if((w>mob.width || h>mob.height) && !mob.worldObj.getCollidingBoundingBoxes(mob,
                AxisAlignedBB.getBoundingBox(x-w/2,y,z-w/2,x+w/2,y+h,z+w/2)).isEmpty()) return false;
        return true;
    }
    private boolean apply(String target) {
        SelectedRoster.Look look=SelectedRoster.get(target);
        if(!fits(look)) return false;
        change(target);
        mob.setAuraStyle(look.aura);
        return true;
    }
    // A mission form already includes its transformation bonus. Only an unmapped
    // form uses the generic multiplier. Keep training as its own UUID modifier.
    private static final class StageStats {
        final double hp, atk, hpFactor, atkFactor;

        StageStats(PartnerStory.Progress progress, int index) {
            PartnerStory.Node base=progress.base();
            int anchor=index;
            RecruitTerms.Stats stats=null;
            // Extrapolate unlisted stages from the last measured transformation.
            while(anchor>0 && (stats=progress.rates.form(progress.available.get(anchor).key))==null) anchor--;
            if(stats==null) stats=progress.rates.baseFor(base.key);
            MobProfile profile=MobProfiles.byName().get(base.key);
            hp=stats==null?profile.maxHealth:stats.hp;
            atk=stats==null?profile.attackDamage:stats.atk;
            int steps=progress.statStep(index)-progress.statStep(anchor);
            hpFactor=Math.pow(healthStep,steps);
            atkFactor=Math.pow(attackStep,steps);
        }
    }

    double spiritAttack() {
        IAttributeInstance live=mob.getEntityAttribute(SharedMonsterAttributes.attackDamage);
        // A regular NPC (including a CNPC combat driver) uses its current ATK,
        // regardless of its profile's form line or any forms it previously wore.
        if(partner==null || !mob.companion.bound()) return live.getAttributeValue();
        EntityPlayer owner=mob.companion.owner();
        PartnerStory.Progress progress=owner==null?null:partner.resolve(owner,null);
        if(progress==null || progress.available.isEmpty()) return live.getAttributeValue();

        // Apply the same stats, training, modifiers and attribute cap as actual
        // transformations. Never mutate the partner, its health or its watcher.
        IAttributeInstance projected=new ServersideAttributeMap().registerAttribute(SharedMonsterAttributes.attackDamage);
        for(AttributeModifier m:live.func_111122_c()) if(!ATK.equals(m.getID())) projected.applyModifier(m);
        double strongest=0;
        for(int i=0;i<progress.available.size();i++) {
            StageStats stats=new StageStats(progress,i);
            projected.setBaseValue(stats.atk);
            modifier(projected,ATK,stats.atkFactor);
            strongest=Math.max(strongest,projected.getAttributeValue());
        }
        return strongest;
    }

    private void storyStats(int index) {
        StageStats stats=new StageStats(unlocked,index);
        double hp=stats.hp, atk=stats.atk, hpFactor=stats.hpFactor, atkFactor=stats.atkFactor;
        IAttributeInstance health=mob.getEntityAttribute(SharedMonsterAttributes.maxHealth);
        IAttributeInstance attack=mob.getEntityAttribute(SharedMonsterAttributes.attackDamage);
        if(health.getBaseValue()==hp && attack.getBaseValue()==atk &&
                matches(health,HP,hpFactor) && matches(attack,ATK,atkFactor)) return;
        float ratio=mob.getHealth()/mob.getMaxHealth();
        health.setBaseValue(hp);
        attack.setBaseValue(atk);
        modifier(health,HP,hpFactor);
        modifier(attack,ATK,atkFactor);
        mob.setHealth(mob.companion.party.downed()?1F:mob.getMaxHealth()*ratio);
    }
    private static boolean matches(IAttributeInstance attr,UUID id,double factor) {
        AttributeModifier m=attr.getModifier(id);
        return m==null?factor==1:m.getAmount()==factor-1;
    }
    private void change(String target) {
        int delta,slot;
        if(partner!=null) {
            delta=unlocked.index(target);
            slot=unlocked.available.get(delta).slot;
        } else {
            String[] line=path(original());
            int n=index(line,target);
            delta=n-index(line,original());
            slot=delta==0?0:n+1;
        }
        if(partner!=null) storyStats(delta);
        else {
            float hp=mob.getHealth()/mob.getMaxHealth();
            modifier(mob.getEntityAttribute(SharedMonsterAttributes.maxHealth),HP,Math.pow(healthStep,delta));
            modifier(mob.getEntityAttribute(SharedMonsterAttributes.attackDamage),ATK,Math.pow(attackStep,delta));
            mob.setHealth(mob.getMaxHealth()*hp);
        }
        write(EntitySync.withSlot(state(),slot,partner!=null));
        resize();
    }
    private static void modifier(IAttributeInstance attr,UUID id,double factor) {
        AttributeModifier old=attr.getModifier(id);
        if(old!=null) attr.removeModifier(old);
        if(factor!=1) attr.applyModifier(new AttributeModifier(id,"DBE form",factor-1,2));
    }
    void save(NBTTagCompound tag) {
        if(mob.companion.bound()) tag.setBoolean("DbeStoryPartner",partner!=null);
        if(EntitySync.story(state())) {
            tag.setInteger("DbeStorySlot",EntitySync.slot(state()));
            tag.setString("DbeStoryBase",savedBase);
        }
        if(EntitySync.story(state()) || EntitySync.slot(state())!=0) tag.setString("DbeForm",key());
        if(size()!=1) tag.setFloat("DbeScale",size());
        if(automatic>=0) tag.setByte("DbeAutoForm",automatic);
    }
    /** Old pending records contain only the visible form. Never assume the first
     * stage was the original one. A stale or unrelated line cannot change identity. */
    static String savedSpawn(NBTTagCompound entry) {
        String current=entry.getString("key"), origin=entry.getString("DbeSpawnKey");
        if(origin.isEmpty() || origin.equals(current)) return current;
        String[] line=path(origin);
        return line!=null && index(line,current)>=0 && SelectedRoster.get(origin)!=null ? origin : current;
    }

    static void previewCustom(NBTTagCompound entry,NBTTagCompound data,double growth) {
        String origin=savedSpawn(entry), current=entry.getString("key");
        String[] line=origin.equals(current)?null:path(origin);
        int delta=line==null?0:index(line,current)-index(line,origin);
        double hp=entry.getDouble("baseHp")*Math.pow(healthStep,delta)*growth;
        double atk=entry.getDouble("baseAtk")*Math.pow(attackStep,delta)*growth;
        data.setFloat("previewHp",(float)SharedMonsterAttributes.maxHealth.clampValue(hp));
        data.setInteger("attack",(int)SharedMonsterAttributes.attackDamage.clampValue(atk));
    }

    // Called before placement. Use the target size when looking for free space.
    void resumeCustom(NBTTagCompound entry) {
        String visible=entry.getString("key");
        if(!visible.equals(original())) {
            change(visible);
            mob.setAuraStyle(SelectedRoster.get(visible).aura);
        }
    }

    void resumeSettings(NBTTagCompound tag) {
        automatic=tag.hasKey("DbeAutoForm")?tag.getByte("DbeAutoForm"):-1;
        if(tag.hasKey("DbeScale")) scale(tag.getFloat("DbeScale"));
    }

    void load(NBTTagCompound tag) {
        if(mob.worldObj.isRemote) return;
        automatic=tag.hasKey("DbeAutoForm")?tag.getByte("DbeAutoForm"):-1;
        float size=tag.getFloat("DbeScale");
        if(size>=.5F && size<=2) scale(size);
        String key=PartyStorage.savedForm(tag, "DbeForm");
        if(mob.companion.bound() && (!tag.hasKey("DbeStoryPartner") || tag.getBoolean("DbeStoryPartner"))) {
            partner=PartnerStory.forKey(original());
            if(partner!=null) {
                PartnerStory.Node node=partner.saved(key,tag.getInteger("DbeStorySlot"));
                if(node!=null && tag.hasKey("DbeStoryBase")) {
                    // Vanilla has restored all base attributes and UUID modifiers.
                    savedBase=PartyStorage.savedForm(tag, "DbeStoryBase");
                    write(EntitySync.withSlot(EntitySync.shape(state()),node.slot,true));
                    resize();
                }
                return;
            }
        }
        String[] line=path(original());
        if(!key.isEmpty() && line!=null && index(line,key)>=0) change(key);
    }
}
