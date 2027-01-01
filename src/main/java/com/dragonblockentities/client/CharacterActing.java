package com.dragonblockentities.client;

import java.util.WeakHashMap;

import com.dragonblockentities.entity.DbeMobEntity;
import com.dragonblockentities.entity.FighterForms;
import com.dragonblockentities.roster.LookCatalog;
import com.dragonblockentities.internal.gecko.geo.render.built.GeoBone;
import com.dragonblockentities.internal.gecko.util.MatrixStack;

/** Client-only secondary animation. Never write back to the cached Gecko rig or entity rotation. */
final class CharacterActing {
    static final int GOKU=0, VEGETA=1, PICCOLO=2, FRIEZA=3, CELL=4, BROLY=5, BEERUS=6, WHIS=7, JIREN=8, HIT=9;
    static final String[] KEYS={"goku","vegeta","piccolo","frieza","cell","broly","dbchd_beerus","dbchd_whis","dbc_jiren","dbc_hit"};
    private static final String[] ACTORS={"goku","vegeta","piccolo","frieza","cell","broly","beerus","whis","jiren","hit"};
    private static final float RAD=(float)Math.PI/180;
    private static final class State {
        String skin, model;
        boolean external;
        float modelCheck;
        final KiMotion jaw=new KiMotion();
        int type, face;
        float last, weight, air;
        GokuTransform motion;
        FriezaTransform spread;
    }
    private final WeakHashMap<DbeMobEntity,State> states = new WeakHashMap<>();
    final Portrait portrait = new Portrait();
    final WhisStaff staff = new WhisStaff();
    private int who, exhaustion;
    GokuTransform motion;
    FriezaTransform spread;
    private float windup, clock;
    private boolean alert;
    private float weight, air, breath, cycle, emphasis, time;

    private static void identify(State s,String key) {
        s.skin=key;
        s.type=s.face=-1;
        for(int i=0;i<KEYS.length;i++) if(KEYS[i].equals(key)) {
            s.type=s.face=i;
            return;
        }
        LookCatalog.Look look=LookCatalog.get(key);
        if(look==null || look.giant()) return;
        for(int i=0;i<ACTORS.length;i++) {
            if(ACTORS[i].equals(look.fighterId)) {
                s.type=i;
                return;
            }
        }
    }

    void begin(DbeMobEntity m,float partial) {
        State s=states.get(m);
        if(s==null) { s=new State(); states.put(m,s); }
        String key=BattleWear.skin(m);
        clock=m.ticksExisted+partial;
        int left=m.forms.remaining();
        windup=left>0 && !m.forms.returningToBase() ? (FighterForms.DURATION-left+partial)/FighterForms.DURATION : -1;
        motion=null;
        boolean relaxed=m.relaxedPose();
        exhaustion=relaxed && m.isEntityAlive() && !m.idleDisabled() ? BattleWear.level(m) : 0;
        alert=exhaustion>=3 && m.injuryAlert();
        boolean rest=relaxed && !m.idlePaused() && !alert;
        if(m.idlePaused() && !alert) exhaustion=0;
        String model=BattleWear.model(m);
        boolean changed=!key.equals(s.skin) || !model.equals(s.model);
        if(changed || clock>=s.modelCheck || clock+12<s.modelCheck) {
            boolean external=com.dragonblockentities.model.ModelAssets.isHotSwap(model);
            changed|=s.external!=external;
            s.modelCheck=clock+10;
            s.external=external;
        }
        if(changed) {
            s.model=model;
            s.jaw.reset();
            identify(s,key);
            if(s.external) s.type=s.face=-1;
        }
        who=s.type;
        spread=null;
        if(who!=FRIEZA) s.spread=null;
        if(who!=GOKU) s.motion=null;
        portrait.clear();
        staff.clear();
        boolean ki=!s.external && portrait.selectKi(m,key,model,s.jaw,clock);
        if(who<0) return;
        float now=m.ticksExisted+partial,dt=now-s.last;
        if(dt<0 || dt>10) {
            s.weight=rest ? 1 : 0;
            s.air=m.flyingPose()?1:0;
            dt=0;
        }
        s.last=now;
        s.weight=rest ? Math.min(1,s.weight+dt/7) : 0;
        s.air=approach(s.air,m.flyingPose()?1:0,dt/6);
        weight=smooth(s.weight);
        air=smooth(s.air);
        if(who==FRIEZA && (windup>=0 || s.spread!=null || m.forms.previewFinishAge()==0)) {
            if(s.spread==null) s.spread=new FriezaTransform();
            if(s.spread.update(m,m.forms.key(),partial,windup)) spread=s.spread;
            else s.spread=null;
        }
        if(who==GOKU && (left>0 || s.motion!=null)) {
            if(s.motion==null) s.motion=new GokuTransform();
            if(s.motion.update(m,key,partial,air)) motion=s.motion;
            else s.motion=null;
        }
        int seed=(m.getEntityId()*149)&255;
        time=now+seed;
        breath=sin(time*(who==BROLY?.079F:.102F+who*.002F));
        cycle=sin(time*.049F);
        float beat=time%174;
        emphasis=smooth((beat-25)/16)*smooth((94-beat)/19);
        if(who==GOKU && ("goku_sign".equals(key) || "goku_ui".equals(key))) emphasis=0;
        if(s.face==WHIS && weight>.9F && !m.isInvisible()) staff.enable();
        if(!ki && s.face>=0) portrait.select(m,s.face,now,seed,weight,emphasis);
    }

    static float smooth(float v) { v=Math.max(0,Math.min(1,v)); return v*v*(3-2*v); }
    private static float sin(float v) { return (float)Math.sin(v); }
    private static float clamp(float v,float max) { return Math.max(-max,Math.min(max,v)); }
    private static float approach(float a,float b,float step) { return a+clamp(b-a,step); }

    private boolean special(MatrixStack stack,String part) {
        float sign=part.startsWith("right")?1:-1;
        float x=0,z=0;
        if(windup>=0) {
            float t=smooth((windup-.53F)*4.3F);
            float tremor=sin(clock*2.5F)*(1-t);
            switch(part) {
                case "head": x=-20+48*t+2*tremor; break;
                case "waist": x=-12+18*t; break;
                case "UpBody": x=-5+9*t; z=tremor*1.5F; break;
                case "left_arm": case "right_arm":
                    x=23-43*t; z=sign*(18+20*t+2*tremor); break;
                case "left_forearm": case "right_forearm": x=64-51*t; z=-sign*(26-23*t); break;
                case "left_leg": case "right_leg": x=12-7*t; z=sign*9; break;
                case "left_knee": case "right_knee": x=-17+13*t; break;
                default: return false;
            }
        } else {
            float fatigue=exhaustion==4?1:.47F;
            float pant=sin(clock*(exhaustion==4?.31F:.245F));
            float shake=exhaustion==4?sin(clock*2.36F)*1.6F:0;
            switch(part) {
                case "head":
                    if(alert) return false; // Keep the ordinary target-facing rotation.
                    x=-(10+3*pant)*fatigue; z=shake; break;
                case "waist": x=alert ? 0 : -(8+3*pant)*fatigue; break;
                case "UpBody": x=alert ? 1.4F*pant*fatigue : -(5+4*pant)*fatigue; z=shake; break;
                case "left_arm": case "right_arm": x=(17+8*pant)*fatigue; z=sign*(8+shake+3*pant); break;
                case "left_forearm": case "right_forearm": x=9+4*pant+shake; break;
                default: return false;
            }
        }
        stack.rotateZ(z*RAD);
        stack.rotateX(x*RAD);
        return true;
    }

    void rotate(MatrixStack stack,GeoBone b) {
        if(spread!=null && spread.rotate(stack,b,air,breath,cycle)) return;
        if(motion==null) {
            if((windup>=0 || exhaustion>=3) && special(stack,b.name)) return;
            if(who<0 || weight==0) { stack.rotate(b); return; }
        } else if("root".equals(b.name)) {
            motion.root(stack,b);
            stack.rotate(b);
            return;
        }
        float x=0,y=0,z=0;
        float e=emphasis,a=air,d=breath;
        float side=b.name.startsWith("right")?1:-1;
        switch(b.name) {
            case "head":
                y=clamp(b.getRotationY()/RAD,26);
                x=clamp(b.getRotationX()/RAD,16);
                switch(who) {
                    case GOKU: x+=2*d+8*e; z=5*cycle*e; break;
                    case VEGETA: x+=7+2*d; y+=17*e; z=-4; break;
                    case PICCOLO: x-=3+9*e; break;
                    case FRIEZA: x+=5+4*e; z=5*cycle; break;
                    case CELL: x+=3+8*e; y-=10*e; break;
                    case BROLY: x-=6-3*d; break;
                    case BEERUS: x+=21*e; z-=8*e; break;
                    case WHIS: y+=18*cycle; z=4*d; break;
                    case JIREN: x=-12+d; y=0; break;
                    case HIT: x-=8; y+=11*cycle; break;
                }
                break;
            case "waist":
                x=(who==BROLY?-5+2*d:who==GOKU?5*e:who==HIT?-5:-1)-a*(who==GOKU?9:2);
                y=who==VEGETA?-9:who==CELL?12:who==HIT?14:who==WHIS?5*cycle:0;
                z=who==FRIEZA?3*cycle:who==GOKU?2*d:0;
                break;
            case "UpBody":
                x=(who==BROLY?3.5F:who==JIREN?.45F:1.4F)*d;
                y=who==GOKU?6*cycle*e:0;
                break;
            case "right_arm": case "left_arm":
                switch(who) {
                    case GOKU: x=9+6*d+e*(12+11*side)+a*13; z=side*(10+e*68+3*d); break;
                    case FRIEZA:
                        // Ground idle already has a slight swing. Avoid the raised fighting guard in hover.
                        if(a==0) { stack.rotate(b); return; }
                        x=.5F+1.5F*d; z=side*(6+2*d); break;
                    case BROLY: x=5+d*4+8*a; z=side*(16+4*d+5*e); break;
                    case WHIS: x=side>0?17:-22; z=side>0?19:-6; break;
                    case BEERUS: x=side>0?8+54*e:-8; z=side*(9+e*19); break;
                    case HIT: x=-12+1.5F*d; z=side*10; break;
                    // Keep the model's authored idle and hover rotations for other arms.
                    default: stack.rotate(b); return;
                }
                break;
            case "right_forearm": case "left_forearm":
                if(who==FRIEZA && a>0) x=12+2*d;
                else if(who==GOKU) { x=25+32*e+23*a; z=-side*(6+6*e); }
                else if(who==BROLY) { x=13+6*d+13*e; z=-side*7; }
                else if(who==HIT) { x=35; z=-side*33; }
                else if(who==WHIS) { x=side>0?56:-14; z=side>0?6:46; }
                else if(who==BEERUS) { x=15+(side>0?100*e:0); z=-side*(3+e*25); }
                else { stack.rotate(b); return; }
                break;
            case "right_leg": case "left_leg":
                float knee=who==GOKU?37:who==FRIEZA?24:who==WHIS?6:who==JIREN?9:20;
                x=3+a*(side>0?knee:who==GOKU?-10:3);
                z=side*((who==BROLY?9:who==WHIS?1:4)+a*(who==JIREN?1:3));
                break;
            case "right_knee": case "left_knee":
                x=-6-a*(side>0?(who==GOKU?47:who==WHIS?11:26):15); break;
            case "tail1": case "tail2": case "tail3": case "tail4": case "tail5":
                if(who==FRIEZA) stack.rotateY(weight*.38F*cycle);
                stack.rotate(b);
                if(who==BEERUS) stack.rotateY(weight*.18F*sin(time*.085F-(b.name.charAt(4)-49)*.6F));
                return;
            case "cape": case "cape2": case "cape3":
                stack.rotate(b);
                if(who==PICCOLO) stack.rotateX(-weight*(.06F+.10F*a+.06F*sin(time*.13F-b.rotationPointY*.13F)));
                return;
            case "bipedHead": case "Hair1":
                stack.rotate(b);
                if(who==BROLY || who==GOKU || who==WHIS) stack.rotateZ(weight*(.009F+.016F*a)*sin(time*.17F));
                return;
            default: stack.rotate(b); return;
        }
        if(motion!=null) {
            motion.rotate(stack,b.name,x,y,z,a);
            return;
        }
        stack.rotateZ(b.getRotationZ()*(1-weight)+z*RAD*weight);
        stack.rotateY(b.getRotationY()*(1-weight)+y*RAD*weight);
        stack.rotateX(b.getRotationX()*(1-weight)+x*RAD*weight);
    }
}
