package com.dragonblockentities.client;

import com.dragonblockentities.entity.DbeMobEntity;
import com.dragonblockentities.skill.Skill;
import com.dragonblockentities.skill.SkillRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.util.ResourceLocation;
import com.dragonblockentities.internal.gecko.geo.render.built.GeoCube;
import com.dragonblockentities.internal.gecko.util.MatrixStack;

/** Reuse the original face quad and its lighting. Never change the model UVs or shared skin. */
final class Portrait {
    private static final int CLOSED=0, HALF=1, TALK=4, OPEN=5, SMIRK=6, GRIT=7,
            HURT=8, ANGRY=9, SURPRISE=10, YAWN=11;
    private static final java.util.Map<ResourceLocation,Boolean> original=new java.util.HashMap<>();
    private static boolean listening;

    // A replacement skin can have different art at the same UV. Never flash our
    // stock face over it. Check once per skin per resource reload.
    static boolean stock(ResourceLocation skin) {
        net.minecraft.client.resources.IResourceManager resources=Minecraft.getMinecraft().getResourceManager();
        if (!listening && resources instanceof net.minecraft.client.resources.IReloadableResourceManager) {
            ((net.minecraft.client.resources.IReloadableResourceManager)resources)
                    .registerReloadListener(new net.minecraft.client.resources.IResourceManagerReloadListener() {
                        @Override public void onResourceManagerReload(net.minecraft.client.resources.IResourceManager manager) {
                            original.clear();
                        }
                    });
            listening=true;
        }
        Boolean ok=original.get(skin);
        if(ok!=null) return ok;
        try {
            java.util.List<net.minecraft.client.resources.IResource> list=resources.getAllResources(skin);
            ok=list.size()==1;
            for(net.minecraft.client.resources.IResource r:list) r.getInputStream().close();
        } catch(java.io.IOException missing) { ok=false; }
        original.put(skin,ok);
        return ok;
    }
    private int frame;
    private final KiAtlas atlas=new KiAtlas();
    private int kiStep;
    private float blink;

    void clear() {
        frame=-1;
        atlas.clear();
        kiStep=0;
        blink=0;
    }

    // This branch is independent of the ten idle/acting profiles. Use the
    // selected (including battle-damaged) skin and its actual geometry.
    boolean selectKi(DbeMobEntity m,String skin,String model,KiMotion motion,float time) {
        if(m.isDead || m.deathTime>0 || m.isInvisible() || m.hurtTime>3
                || ("goku".equals(skin) && m.forms.remaining()>0 && "goku_ssj".equals(m.forms.gokuMotion()))) {
            motion.reset();
            return false;
        }
        Skill charging=m.chargingKiSkill();
        Skill fired=m.releasedKiSkill();
        int step;
        // The open-mouth effort starts during the final compression. Carry the
        // same expression clock through release, then relax as the arms drop.
        if ((charging==SkillRegistry.KI_RAIN && m.castTimerTicks()<=5) || fired==SkillRegistry.KI_RAIN) {
            int age = fired==SkillRegistry.KI_RAIN ? 5+m.kiReleaseAge() : 5-m.castTimerTicks();
            int duration = SkillRegistry.RAIN_FIRE + 10;
            if (age<0 || age>=duration) { motion.reset(); return true; }
            step=motion.sample(KiMotion.SHOT,SkillRegistry.KI_RAIN.id,time,age,duration,false,0);
        } else if(charging!=null) {
            int left=m.castTimerTicks();
            step=motion.sample(KiMotion.CHARGE,charging.id,time,Math.max(0,charging.castTicks-left),charging.castTicks,false,0);
        } else if(fired!=null) {
            int age=m.kiReleaseAge();
            if(age<0) { motion.reset(); return true; }
            boolean quick=fired==SkillRegistry.QUICK_SHOT || fired==SkillRegistry.FINGER_BEAM;
            int duration=fired==SkillRegistry.SPIRIT_BOMB?12:Math.max(5,fired.animTicks-fired.castTicks);
            if(!fired.beam && fired.shots==1) duration=Math.min(duration,15);
            if(age>=duration) { motion.reset(); return true; }
            step=motion.sample(KiMotion.SHOT,fired.id,time,age,duration,quick,0);
        } else if(m.isActionLocked() && DbeMobEntity.isPressHold(m.getCurrentAction()) && !m.holdingForHakai()) {
            step=motion.sample(KiMotion.PRESS,0,time,0,0,false,m.pressLoad());
        } else if(m.isChargeVisualActive()) {
            step=motion.sample(KiMotion.CHARGE,0,time,4,5,false,0);
        } else { motion.reset(); return false; }
        if(step==0) return true;
        if (atlas.bind(skin,model)) kiStep=step;
        return true;
    }

    void select(DbeMobEntity m,int actor,float now,int seed,float weight,float emphasis) {
        if(m.isDead || m.deathTime>0 || m.isInvisible()) return;
        float blink=(now+seed)%(76+seed%36);
        String cue=m.getEntityData().getString("DbeExpression");

        if(m.hurtTime>3) frame=HURT;
        else if(actor==CharacterActing.GOKU && m.forms.remaining()>0 && "goku_ssj".equals(m.forms.gokuMotion()))
            frame=m.forms.remaining()<=5 ? ANGRY : GRIT;
        else if(m.performingStrike()) frame=GRIT;
        else if("talk".equals(cue)) {
            int syllable=(int)now%18;
            frame=syllable<3 || syllable>=14 ? -1 : syllable<6 || syllable>=10 && syllable<12 ? TALK : OPEN;
        } else if("angry".equals(cue)) frame=ANGRY;
        else if("smirk".equals(cue)) frame=SMIRK;
        else if("surprise".equals(cue)) frame=SURPRISE;
        else if("grit".equals(cue)) frame=GRIT;
        else if("hurt".equals(cue)) frame=HURT;
        else if("closed".equals(cue)) frame=CLOSED;
        else if(m.idlePaused()) return;
        else if(weight>.8F && (actor==CharacterActing.JIREN || actor==CharacterActing.PICCOLO && emphasis>.25F)) frame=CLOSED;
        else if(weight>.8F && actor==CharacterActing.BEERUS && emphasis>.16F) frame=emphasis>.65F?YAWN:OPEN;
        else if(blink<4) frame=blink<1 || blink>3?HALF:CLOSED;
        else if(weight>.8F && emphasis>.6F && (actor==CharacterActing.CELL || actor==CharacterActing.FRIEZA))
            frame=SMIRK;

        if (frame < 0 || !atlas.bind(BattleWear.skin(m),BattleWear.model(m))) return;
        switch(frame) {
            case CLOSED: this.blink=1; break;
            case HALF: this.blink=.54f; break;
            case SMIRK: case TALK: kiStep=4; break;
            case OPEN: case SURPRISE: kiStep=7; break;
            case YAWN: case ANGRY: kiStep=10; break;
            case GRIT: case HURT: kiStep=3; break;
            default: break;
        }
    }

    void capture(String name,int index,GeoCube cube,MatrixStack stack) {
        if(kiStep>0 || blink>0) atlas.capture(name,index,cube,stack);
    }

    void draw(ResourceLocation skin) {
        if(kiStep>0 || blink>0) atlas.draw(skin,kiStep,blink);
    }
}
