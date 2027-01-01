package com.dragonblockentities.client;

import com.dragonblockentities.entity.DbeMobEntity;
import com.dragonblockentities.entity.FighterForms;
import com.dragonblockentities.internal.gecko.geo.render.built.GeoBone;
import com.dragonblockentities.internal.gecko.util.MatrixStack;

/** Brace during the charge, then spread the arms with the model's original block hands. */
final class FriezaTransform {
    private static final float RAD=(float)Math.PI/180;
    private String source;
    private int start, expectedChange, changed;
    private boolean charging, chained;
    private float brace, spread, chin;
    float finishAge;

    boolean update(DbeMobEntity mob, String key, float partial, float windup) {
        if (!mob.isEntityAlive() || mob.isRiding() || mob.forms.returningToBase()
                || mob.hurtTime>0 || mob.isCasting()) return false;
        int tick=mob.ticksExisted;
        if (windup>=0) {
            finishAge=-1;
            int elapsed=FighterForms.DURATION-mob.forms.remaining();
            if (!charging || !key.equals(source) || tick-start+2<elapsed) start=tick-elapsed;
            charging=true;
            chained=mob.forms.followingStage();
            expectedChange=tick+mob.forms.remaining();
            source=key;
            float t=tick-start+partial;
            brace=CharacterActing.smooth(t/9);
            chin=CharacterActing.smooth(t/8);
            spread=0;
        } else {
            if (mob.isActionLocked() && !mob.gatheringKi()) return false;
            int preview=mob.forms.previewFinishAge();
            if (preview>=0) {
                changed=tick-preview;
                charging=chained=false;
            } else if (charging) {
                // A cancelled or obstructed transformation leaves the old key in place.
                // Rendering can miss the end of the windup. Age the pose from
                // the expected switch, not from the last frame we happened to draw.
                if (key.equals(source)) return false;
                charging=false;
                changed=Math.min(tick,expectedChange);
            }
            float age=tick-changed+partial;
            finishAge=age;
            // The server allows 13 ticks between chain stages. Never extend the
            // action lock for the pose, or carry the hands into the next charge.
            float end=chained ? FighterForms.CHAIN_INTERVAL : FighterForms.FINISH_TICKS;
            if (age<0 || age>=end || age>2 && !mob.relaxedPose()) return false;
            float unfold=chained ? 3.5F : 5.5F, settle=chained ? 4 : 8;
            float reach=CharacterActing.smooth(age/unfold);
            brace=1-reach;
            // Full Power goes straight from bracing to idle. Keep the same
            // finish clock for the afterglow and the start of the next charge.
            boolean fullPower="dbchd_freeza6".equals(key);
            chin=fullPower ? brace : CharacterActing.smooth((end-age)/settle);
            spread=fullPower ? 0 : reach*chin;
        }
        return true;
    }

    boolean rotate(MatrixStack stack, GeoBone bone, float air, float breath, float cycle) {
        float side=bone.name.startsWith("right") ? 1 : -1;
        float x=0, z=0, t=spread;
        switch(bone.name) {
            case "head": x=5-18*chin+4*brace; z=5*cycle*(1-chin); break;
            case "UpBody": x=1.4F*breath*(1-t)+2*t-5*brace; break;
            case "waist": x=-1-2*air*(1-t)-6*brace; z=3*cycle*(1-chin); break;
            case "right_arm": case "left_arm":
                x=.5F+1.5F*breath+4*t-9*brace;
                z=side*((6+2*breath)*(1-t)+28*t+8*brace);
                break;
            case "right_forearm": case "left_forearm":
                x=(12+2*breath)*(1-t)+7*t+47*brace;
                z=side*(4*t-16*brace);
                break;
            case "right_leg": case "left_leg":
                x=(3+air*(side>0?24:3))*(1-t)+(3-13*side)*t+7*brace;
                z=side*((4+air*3)*(1-t)+.6F*t+3*brace);
                break;
            case "right_knee": case "left_knee":
                x=(-6-air*(side>0?26:15))*(1-t)-4*t-10*brace;
                break;
            case "tail1": case "tail2":
                // The two tail sections are siblings sharing the same pivot.
                stack.rotateY(.38F*cycle*(1-t)-.93F*t);
                // Swing around the actual attachment, ten pixels below their shared pivot.
                // Keep the tip below the outstretched arm.
                stack.translate(0,-10F/16,0);
                stack.rotateX(21*RAD*t);
                stack.translate(0,10F/16,0);
                stack.rotate(bone);
                return true;
            default: return false;
        }
        stack.rotateZ(z*RAD);
        stack.rotateX(x*RAD);
        return true;
    }
}
