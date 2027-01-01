package com.dragonblockentities.client;

import com.dragonblockentities.entity.DbeMobEntity;
import com.dragonblockentities.entity.SelectedRoster;
import com.dragonblockentities.lib.ModVars;
import com.dragonblockentities.internal.gecko.core.IAnimatable;
import com.dragonblockentities.internal.gecko.core.builder.Animation;
import com.dragonblockentities.internal.gecko.file.AnimationFile;
import com.dragonblockentities.internal.gecko.resource.GeckoLibCache;

import net.minecraft.util.ResourceLocation;

import com.dragonblockentities.internal.gecko.core.event.predicate.AnimationEvent;
import com.dragonblockentities.internal.gecko.core.processor.IBone;
import com.dragonblockentities.internal.gecko.model.AnimatedTickingGeoModel;
import com.dragonblockentities.internal.gecko.model.provider.data.EntityModelData;

/**
 * GeckoLib model provider: resolves geo/animation/texture purely from the mob profile, so one
 * renderer serves every mob in the roster. Texture and model keys can be swapped at runtime
 * (resource packs override the {@code assets/dragonblockentities/...} files, and CNPC+ sets its
 * own texture path for NPCs).
 */
public class DbeGeoModel<T extends DbeMobEntity> extends AnimatedTickingGeoModel<T> {

    @Override
    public ResourceLocation getModelLocation(T entity) {
        return com.dragonblockentities.model.ModelAssets.geoLocation(entity.currentModelKey());
    }

    @Override
    public ResourceLocation getTextureLocation(T entity) {
        return com.dragonblockentities.model.ModelAssets.skin(entity.currentTextureKey());
    }

    @Override
    public ResourceLocation getAnimationFileLocation(T entity) {
        return com.dragonblockentities.model.ModelAssets.animationLocation(entity.currentModelKey());
    }

    // Choose by fighter, never by shared geometry. Keep the wire action and the
    // animation name unchanged so hit windows and same-move restarts still match.
    private static final ResourceLocation HEAVY = melee("heavy"), BURST = melee("burst"),
        KICKS = melee("kicks"), COUNTER = melee("counter"), MACHINE = melee("machine"),
        PRESS = melee("press"), TITAN = melee("titan"), APE = melee("ape"), REACH = melee("reach");

    private static ResourceLocation melee(String style) {
        return new ResourceLocation(ModVars.MOD_ID, "animations/melee_" + style + ".animation.json");
    }

    private static ResourceLocation moves(SelectedRoster.Look look) {
        if (look == null) return null;
        if ("bardock_xv".equals(look.key) || "bardock_xv_ssj".equals(look.key)) return BURST;
        String name = look.label;
        // Semantic overrides precede height. Broly (Wrathful) remains humanoid.
        if (name.contains("巨猿") && !name.contains("巨猿之力")) return APE;
        if (name.startsWith("比阿拉") || name.contains("马盖塔") || name.startsWith("莫斯可")
                || name.startsWith("纳里拉马")) return PRESS;
        if (name.contains("机器人") || name.contains("机甲") || name.startsWith("独眼卫兵")
                || name.startsWith("阿诺中尉") || name.startsWith("威洛博士")) return MACHINE;
        if (name.contains("巨大化") && (name.startsWith("比克") || name.startsWith("史拉格")
                || name.contains("那美克"))) return REACH;
        if (name.startsWith("阿尼拉扎") || name.startsWith("希尔德刚") || name.startsWith("沙鲁 MAX")
                || name.contains("巨大化") || look.height >= 3.5F) return TITAN;
        if (name.contains("布罗利") || name.startsWith("吉连")
                || name.startsWith("那巴") || name.startsWith("托破") || name.startsWith("人造人16号")
                || name.startsWith("利库姆")) return HEAVY;
        if (name.contains("悟饭") || name.startsWith("蒂斯破") || name.startsWith("巴特（")) return BURST;
        if (name.startsWith("悟空（") || name.startsWith("孙悟空")) return null;
        switch (look.fightingStyle) {
            case ASSAULT: case DISC: case BLAST: return KICKS;
            case PRODIGY: case SWORDSMAN: return BURST;
            case DESTROYER: case CONTROL: case EMPEROR: case PRECISION: case TRI_BEAM: return COUNTER;
            case BRAWLER: return look.height >= 2.25F ? HEAVY : null;
            default: return null;
        }
    }

    @Override
    public Animation getAnimation(String name, IAnimatable owner) {
        if (owner instanceof DbeMobEntity) {
            String key = ((DbeMobEntity) owner).currentModelKey();
            ResourceLocation location = moves(SelectedRoster.get(key));
            if (location != null && !"custom".equals(com.dragonblockentities.model.ModelAssets
                    .animationLocation(key).getResourceDomain())) {
                AnimationFile bank = GeckoLibCache.getInstance().animation(location);
                Animation clip = bank == null ? null : bank.getAnimation(name);
                if (clip != null) return clip;
            }
        }
        return super.getAnimation(name, owner);
    }

    private void tilt(String name, float slope) {
        if (name == null) return;
        IBone bone = getAnimationProcessor().getBone(name);
        if (bone != null) bone.setRotationX(bone.getRotationX() + slope);
    }

    @Override
    public void setLivingAnimations(T entity, Integer uniqueID, @SuppressWarnings("rawtypes") AnimationEvent event) {
        super.setLivingAnimations(entity, uniqueID, event);
        if (event == null) return;

        RigData.RigEntry rig = RigData.get(entity.currentModelKey());
        if (rig == null || rig.head == null) return;

        @SuppressWarnings("unchecked")
        java.util.List<EntityModelData> data = event.getExtraDataOfType(EntityModelData.class);
        if (data.isEmpty()) return;
        EntityModelData model = data.get(0);

        IBone head = getAnimationProcessor().getBone(rig.head);
        String action = entity.isActionLocked() ? entity.getCurrentAction() : null;
        if (entity.flyingPose() && (entity.chaseFlight() || entity.preparingFlyingPunch() || "dash_front".equals(action))) {
            // Waist and legs rotate around separate hip pivots on the DBE rig.
            float slope = entity.flightSlope();
            tilt("waist", slope);
            tilt(rig.legRight, slope);
            tilt(rig.legLeft, slope);
            return;
        }
        // These full-body clips own the gaze and legs while changing direction.
        if (entity.holdingPunchPose() || entity.performingPair() || "guard".equals(action) || "guard_hit".equals(action)
                || "air_slip_up".equals(action) || "air_slip_down".equals(action)
                || "air_recover".equals(action) || "hit_floor".equals(action)
                || "lift_dash".equals(action) || "air_hammer".equals(action)
                || "grab".equals(action) || "grabbed".equals(action) || action != null && action.startsWith("broly_")
                || "low_sweep".equals(action) || "ki_snap".equals(action)
                || "burst_hook".equals(action) || "flight_punch".equals(action) || "flank_dash".equals(action) || "flank_punch".equals(action)
                || "angle_step".equals(action) || "air_knee".equals(action) || "drive_punch".equals(action)
                || "cross_punch".equals(action) || "body_hook".equals(action) || "turn_kick".equals(action)) return;
        // DMZ casts turn the head against the winding torso. Preserve that
        // authored counter-rotation while still following the target's gaze.
        if (head != null) {
            boolean counterTurn = "ki_kame".equals(action) || "ki_barrage".equals(action);
            float pitch = model.headPitch * ((float) Math.PI / 180F);
            if (entity.flyingPose() && (!entity.isActionLocked() || "air_retreat".equals(entity.getCurrentAction()))) {
                // Keep the gaze forward as the torso leans into flight.
                IBone waist = getAnimationProcessor().getBone("waist");
                if (waist != null) pitch = Math.max(-1.25F, Math.min(1.25F, pitch - waist.getRotationX() * .85F));
            }
            head.setRotationX(pitch + (counterTurn ? head.getRotationX() : 0));
            head.setRotationY(model.netHeadYaw * ((float) Math.PI / 180F) + (counterTurn ? head.getRotationY() : 0));
        }

        // The action controller owns both thigh and knee, including during recoil.
        // Locomotion resumes in mainPredicate when the action finishes.
    }

    /** Utility used by the renderer for the legacy vertical placement. */
    public static float modelMinY(String modelKey) {
        RigData.RigEntry rig = RigData.get(modelKey);
        return rig == null ? 0F : rig.boundsMinY;
    }

}
