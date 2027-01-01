package com.dragonblockentities.client;

import com.dragonblockentities.entity.DbeMobEntity;
import com.dragonblockentities.entity.FighterForms;
import com.dragonblockentities.internal.gecko.geo.render.built.GeoBone;
import com.dragonblockentities.internal.gecko.util.MatrixStack;

/** Instance state belongs to the actor, never to a shared model or animation controller. */
final class GokuTransform {
    private static final float RAD=(float)Math.PI/180;
    private static final int CHANGE=FighterForms.DURATION;

    // Chest, gaze and upper arm pitch are absolute. Keep the eyes on target as
    // the back uncurls, and let the forearms follow through around the elbows.
    private static final class Pose {
        float tick, chest, gaze, turn, arm, spread, elbow, inward, bend, lead;

        Pose(float tick,float chest,float gaze,float turn,float arm,float spread,
                float elbow,float inward,float bend,float lead) {
            this.tick=tick;
            this.chest=chest;
            this.gaze=gaze;
            this.turn=turn;
            this.arm=arm;
            this.spread=spread;
            this.elbow=elbow;
            this.inward=inward;
            this.bend=bend;
            this.lead=lead;
        }

        void interpolate(Pose a,Pose b,float u) {
            chest=a.chest+(b.chest-a.chest)*u;
            gaze=a.gaze+(b.gaze-a.gaze)*u;
            turn=a.turn+(b.turn-a.turn)*u;
            arm=a.arm+(b.arm-a.arm)*u;
            spread=a.spread+(b.spread-a.spread)*u;
            elbow=a.elbow+(b.elbow-a.elbow)*u;
            inward=a.inward+(b.inward-a.inward)*u;
            bend=a.bend+(b.bend-a.bend)*u;
            lead=a.lead+(b.lead-a.lead)*u;
        }
    }

    private static final Pose REST=new Pose(0,0,0,0,5,10,21,5,4,0);
    private static final Pose[] SUPER={
        // tick, chest, gaze, turn, arm, spread, elbow, inward, knee, leading side
        new Pose( 8, -9,-22,  5,-17,18, 54,13,13, 5),
        new Pose(17,-17,-32,  2,-31,24, 92,17,23, 1),
        new Pose(20,-14, -7,  0,-29,22, 87,14,21, 0),
        new Pose(24,  8, 22,  0,-21,37, 30, 4, 8, 0),
        new Pose(29,  3,  7,  0,-16,27, 28, 4, 6, 0),
        new Pose(35,  0, -4,  0, -9,15, 23, 4, 6, 0)
    };
    private static final Pose[] SECOND={
        new Pose( 8, -6,-16,-15, -9,18, 73,17,14,-22),
        new Pose(15,-11,-21, -8, -5,24, 95,22,19,-10),
        new Pose(19, -7, -2, -3,-17,22, 85,16,16, -4),
        new Pose(24,  5, 17,  3,-34,34, 46, 6, 8,  2),
        new Pose(27,  2,  1,  2,-21,22, 35, 5, 6,  0),
        new Pose(34, -1, -6,  4, -8,15, 27, 6, 7,  3)
    };
    private static final Pose[] THIRD={
        new Pose( 8,-13,-24,  3,  6,25, 86,19,19, 4),
        new Pose(14,-25,-44,  0, 19,32,101,21,29, 0),
        new Pose(19,-22,-21,  0,-26,27, 96,15,27, 0),
        new Pose(21,-15, -4,  0,-38,25, 89,13,24, 0),
        new Pose(25,  9, 28,  0,-26,42, 42, 5,11, 0),
        new Pose(29,  4,  9,  0,-17,31, 33, 4, 8, 0),
        new Pose(35,  0, -7,  0, -6,15, 16, 3, 7, 0)
    };
    private static final Pose[] GOD={
        new Pose(10,  1,-13,  0, -4, 9, 15, 4, 4, 0),
        new Pose(18,  4, -9,  0, -6,15, 10, 2, 3, 0),
        new Pose(25,  3,  7,  0, -5,20,  8, 1, 3, 0),
        new Pose(35,  0, -2,  0, -1, 8,  8, 2, 3, 0)
    };
    private static final Pose[] BLUE={
        new Pose( 8, -4,-19,  0,-13,14, 40, 7, 9, 0),
        new Pose(16,-13,-29,  0,-30,21, 72,15,18, 0),
        new Pose(20,-10, -9,  0,-33,17, 78,13,16, 0),
        new Pose(24,  4, 15,  0,-29,27, 45, 8, 7, 0),
        new Pose(29,  0, -2,  0,-21,17, 43, 7, 7, 0),
        new Pose(35, -2, -5,  0,-14,14, 34, 6, 7, 0)
    };
    private static final Pose[] SIGN={
        new Pose( 9,-12,-24,  7,  0,14, 23, 6,13, 6),
        new Pose(18,-15,-34, 10, 10,11, 11, 2,15, 4),
        new Pose(24, -8,-24,  6,  5,11,  9, 2, 9, 3),
        new Pose(31, -4, -7,  4,  0,12,  9, 2, 6, 2),
        new Pose(35, -3, -6,  4, -1,11, 10, 2, 6, 2)
    };
    private static final Pose[] INSTINCT={
        new Pose(10, -1,-17,  3, -4,11, 12, 2, 4, 1),
        new Pose(19,  2,-15,  0, -7,16, 10, 2, 4, 0),
        new Pose(24,  2,-13,  0, -6,17,  9, 2, 4, 0),
        new Pose(30,  0, -3,  0, -3,11,  9, 2, 4, 0),
        new Pose(35,  0, -2,  0, -2, 9,  9, 2, 4, 0)
    };
    private static final Pose[] RELEASE={
        new Pose(10,  2,  3,  0, -4,13, 11, 3, 4, 0),
        new Pose(24, -6,-18,  0,  3, 8, 12, 3, 7, 0),
        new Pose(35,  0,  0,  0,  4, 9, 20, 5, 4, 0)
    };

    private static Pose[] track(String key) {
        switch(key) {
            case "goku_ssj": return SUPER;
            case "goku_ssj2": return SECOND;
            case "goku_ssj3": return THIRD;
            case "goku_god": return GOD;
            case "goku_blue": return BLUE;
            case "goku_sign": return SIGN;
            case "goku_ui": return INSTINCT;
            default: return RELEASE;
        }
    }

    private final Pose entry=new Pose(0,0,0,0,0,0,0,0,0,0);
    private final Pose current=new Pose(0,0,0,0,0,0,0,0,0,0);
    private Pose[] frames;
    private String source;
    String hairTarget;
    float phase;
    private int start,changed,lastCharge;
    private boolean charging;
    private float amount,entryWeight,stance,drop;

    boolean update(DbeMobEntity m,String key,float partial,float air) {
        if(!m.isEntityAlive() || m.isRiding()) return false;
        int tick=m.ticksExisted;
        String motion=m.forms.gokuMotion();
        float t;
        if(motion!=null) {
            int elapsed=CHANGE-m.forms.remaining();
            if(!charging || !key.equals(source) || frames!=track(motion)) {
                entry.interpolate(REST,current,amount);
                entryWeight=amount;
                start=tick-elapsed;
                source=key;
                frames=track(motion);
                charging=true;
            }
            hairTarget=m.forms.gokuTarget();
            // Watcher values commonly arrive in pairs. Interpolate between them
            // without allowing one delayed packet to replay the previous key.
            if(elapsed>tick-start+2) start=tick-elapsed;
            lastCharge=tick;
            t=Math.min(CHANGE,tick-start+partial);
            amount=entryWeight+(1-entryWeight)*CharacterActing.smooth(t/6);
        } else {
            if(frames==null || key.equals(source) || m.hurtTime>0 || m.isCasting()
                    || m.isActionLocked() && !m.gatheringKi() && !m.forms.returningToBase()) return false;
            if(charging) {
                if(tick-lastCharge>5) return false;
                charging=false;
                changed=tick;
            }
            int age=tick-changed;
            if(age<0 || age>=23 || age>2 && !m.relaxedPose()) return false;
            t=CHANGE+age+partial;
            amount=1-CharacterActing.smooth((age+partial-12)/11);
        }

        phase=t/CHANGE;
        Pose a=entry;
        for(Pose b:frames) {
            if(t<=b.tick) {
                current.interpolate(a,b,CharacterActing.smooth((t-a.tick)/(b.tick-a.tick)));
                break;
            }
            a=b;
        }
        if(a==frames[frames.length-1]) current.interpolate(a,a,0);
        stance=(frames==GOD || frames==INSTINCT || frames==RELEASE ? 4 : 7)+current.bend*.14F;
        // The thighs and shins are six model pixels each. Lower the pelvis
        // with the knees instead of stacking a second crouch on ki_focus.
        drop=(float)(12*(Math.cos(current.bend*RAD)*Math.cos(stance*RAD)-1))*(1-air);
        return true;
    }

    void root(MatrixStack stack,GeoBone bone) {
        stack.translate(0,(drop-bone.getPositionY())*amount/16,0);
    }

    void rotate(MatrixStack stack,String bone,float x,float y,float z,float air) {
        Pose p=current;
        float side=bone.startsWith("right")?1:-1;
        float rx=0,ry=0,rz=0;
        switch(bone) {
            case "head": rx=p.gaze-p.chest; ry=-p.turn*.8F; break;
            case "waist": rx=p.chest*.62F; ry=p.turn*.38F; break;
            case "UpBody": rx=p.chest*.38F; ry=p.turn*.62F; rz=p.lead*.18F; break;
            case "right_arm": case "left_arm":
                rx=p.arm-p.chest+side*p.lead;
                rz=side*p.spread;
                break;
            case "right_forearm": case "left_forearm":
                rx=p.elbow+side*p.lead*.5F;
                rz=-side*p.inward;
                break;
            case "right_leg": case "left_leg":
                rx=p.bend*(1-air)+air*(side>0?26:-7);
                rz=side*stance;
                break;
            case "right_knee": case "left_knee":
                rx=-2*p.bend*(1-air)-air*(side>0?39:15);
                break;
            default: rx=x; ry=y; rz=z;
        }
        stack.rotateZ((z+(rz-z)*amount)*RAD);
        stack.rotateY((y+(ry-y)*amount)*RAD);
        stack.rotateX((x+(rx-x)*amount)*RAD);
    }
}
