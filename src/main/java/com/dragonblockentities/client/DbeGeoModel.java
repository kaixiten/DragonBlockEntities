package com.dragonblockentities.client;

import com.dragonblockentities.entity.DbeMobEntity;
import com.dragonblockentities.entity.KiBarrier;
import com.dragonblockentities.entity.KiRain;
import com.dragonblockentities.entity.SelectedRoster;
import com.dragonblockentities.entity.MeleeBank;
import com.dragonblockentities.lib.ModVars;
import com.dragonblockentities.model.ModelAssets;
import com.dragonblockentities.internal.gecko.core.IAnimatable;
import com.dragonblockentities.internal.gecko.core.builder.Animation;
import com.dragonblockentities.internal.gecko.file.AnimationFile;
import com.dragonblockentities.internal.gecko.resource.GeckoLibCache;

import net.minecraft.util.ResourceLocation;

import com.dragonblockentities.internal.gecko.core.event.predicate.AnimationEvent;
import com.dragonblockentities.internal.gecko.core.processor.IBone;
import com.dragonblockentities.internal.gecko.geo.render.built.GeoBone;
import com.dragonblockentities.internal.gecko.geo.render.built.GeoCube;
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
        return ModelAssets.geoLocation(BattleWear.model(entity));
    }

    @Override
    public ResourceLocation getTextureLocation(T entity) {
        return ModelAssets.skin(BattleWear.skin(entity));
    }

    @Override
    public ResourceLocation getAnimationFileLocation(T entity) {
        return ModelAssets.animationLocation(BattleWear.model(entity));
    }

    // Ask an override for its named clip before adapting the original public banks.
    // Only authored banks go to the cache. A missing optional file would cause repeated IO
    // on every actor during combat.
    private static final java.util.Map<MeleeBank, ResourceLocation> MELEE =
        new java.util.EnumMap<>(MeleeBank.class);

    static {
        for (MeleeBank bank : MeleeBank.values()) {
            String style = AppearanceClips.bank(bank);
            if (style != null)
                MELEE.put(bank, new ResourceLocation(ModVars.MOD_ID, "animations/melee_" + style + ".animation.json"));
        }
    }

    @Override
    @SuppressWarnings("unchecked")
    public Animation getAnimation(String name, IAnimatable owner) {
        if (!(owner instanceof DbeMobEntity) || name == null) return super.getAnimation(name, owner);
        DbeMobEntity mob = (DbeMobEntity)owner;
        String key = mob.currentModelKey();
        ResourceLocation base = getAnimationFileLocation((T)mob);
        AnimationFile model = GeckoLibCache.getInstance().animation(base);
        if (model == null) return null;
        if (FootworkRush.applies(mob, name)) return FootworkRush.get(name, mob.flyingPose());
        String linked = mob.linkedMeleeClip(name);
        boolean custom = "custom".equals(base.getResourceDomain());
        if (linked != null && model.getAnimation(linked) != null)
            return custom ? model.getAnimation(linked) : segment(model, mob, name, linked);
        Animation direct = model.getAnimation(name);
        if (direct != null && custom) return direct;
        if (KiBarrier.ACTION.equals(name)) return TechniquePoses.BARRIER;
        if ("ki_rain".equals(name)) return mob.flyingPose() ? TechniquePoses.RAIN_AIR : TechniquePoses.RAIN;
        if ("wolf_fang".equals(name)) return WolfFangMotion.get(mob.flyingPose());
        if (direct != null && ("walk".equals(name) || "run".equals(name) || "jump".equals(name)))
            return fittedStride(mob, name, direct);
        SelectedRoster.Look look = SelectedRoster.get(key);
        ResourceLocation style = custom || look == null ? null : MELEE.get(look.meleeBank.forSet(mob.basicMeleeSet()));
        String alias = AppearanceClips.resolve(name, mob.flyingPose());
        if (style != null && (linked != null || AppearanceClips.isMelee(name) || AppearanceClips.isMelee(alias))) {
            AnimationFile bank = GeckoLibCache.getInstance().animation(style);
            if (bank != null) {
                Animation segment = segment(bank, mob, name, linked);
                if (segment != null) return segment;
                Animation move = bank.getAnimation(name);
                if (move == null && direct == null) move = bank.getAnimation(alias);
                if (move != null) return move;
            }
        }
        if (!custom) {
            Animation segment = segment(model, mob, name, linked);
            if (segment != null) return segment;
        }
        return direct != null ? direct : model.getAnimation(alias);
    }

    private static Animation segment(AnimationFile bank, DbeMobEntity mob, String name, String linked) {
        Animation clip = MeleeSegments.get(bank, name, linked);
        if (clip == null) return null;
        String from = "pair_link_10".equals(linked) ? mob.finisherEntry()
                : FinishingMotion.roundhouseEntry(name, linked);
        if (from == null) return clip;
        return FinishingMotion.connect(MeleeSegments.get(bank, name, from), clip, name, mob.airborneMeleePose(name));
    }

    private Animation fittedStride(DbeMobEntity mob, String name, Animation original) {
        IBone hip = getAnimationProcessor().getBone("right_leg");
        IBone knee = getAnimationProcessor().getBone("right_knee");
        if (original == null || hip == null || !(knee instanceof GeoBone)) return original;
        // Read the actual lower leg, ignoring trim and thin overlays. A
        // non-humanoid or missing joint keeps its authored motion.
        float thigh = hip.getPivotY() - knee.getPivotY();
        float shin = 0, depth = 0;
        for (GeoCube box : ((GeoBone) knee).childCubes) {
            if (box.size.y > shin && box.size.z > 0 && box.size.x > 0) {
                shin = box.size.y;
                depth = box.size.z;
            }
        }
        if (thigh <= 0 || shin < thigh * .45F || shin > thigh * 2 || depth > shin * 2) return original;
        return mob.movementClip(name, original, thigh, shin, depth);
    }

    private void tilt(String name, float slope) {
        if (name == null) return;
        IBone bone = getAnimationProcessor().getBone(name);
        if (bone != null) bone.setRotationX(bone.getRotationX() + slope);
    }

    private void settleLeg(String name, float amount) {
        if (name == null) return;
        IBone leg = getAnimationProcessor().getBone(name);
        if (leg != null) {
            leg.setRotationX(leg.getRotationX() * amount);
            leg.setRotationZ(leg.getRotationZ() * .55f);
        }
    }

    @Override
    public void setLivingAnimations(T entity, Integer uniqueID, @SuppressWarnings("rawtypes") AnimationEvent event) {
        super.setLivingAnimations(entity, uniqueID, event);
        if (event == null) return;

        RigData.RigEntry rig = RigData.get(BattleWear.model(entity));
        if (rig == null || rig.head == null) return;

        @SuppressWarnings("unchecked")
        java.util.List<EntityModelData> data = event.getExtraDataOfType(EntityModelData.class);
        if (data.isEmpty()) return;
        EntityModelData model = data.get(0);

        IBone head = getAnimationProcessor().getBone(rig.head);
        String action = entity.isActionLocked() ? entity.getCurrentAction() : null;
        if (KiBarrier.ACTION.equals(action)) {
            // The arms retain the brace as the hips drive the advance.
            float lean = entity.barrierLean((float)event.getPartialTick());
            tilt("waist", -lean);
            tilt(rig.head, lean*.65F);
            tilt(rig.legLeft, -lean*.67F);
            tilt(rig.legRight, -lean*1.22F);
            return;
        }
        if ("ki_rain".equals(action)) {
            float time = KiRain.poseTick(entity, (float)event.getPartialTick());
            float lean = (float)Math.toRadians(entity.pressPitch()) * KiRainFx.thrust(time);
            tilt("waist", lean);
            if (entity.flyingPose()) {
                tilt(rig.legLeft, lean*.85F);
                tilt(rig.legRight, lean*.85F);
            }
            return;
        }
        if (action != null && action.startsWith("ki_press_")) {
            if (!"ki_press_throw".equals(action)) {
                // Only the actual struggle moves the held pose. The palm stays
                // aimed down the shot while pressure shifts the centre of mass.
                boolean single = action.startsWith("ki_press_single");
                float load = entity.pressLoad();
                float lean = load * (load > 0 ? 7 : 4);
                float aim = -entity.pressPitch();
                float rad = (float)Math.PI / 180;
                tilt("waist", lean * rad);
                tilt(rig.head, (aim * .68f - lean) * rad);
                float shoulder = (aim - lean) * rad;
                if (entity.holdingForHakai()) {
                    // Keep a planted stance instead of the raised knee of a beam struggle.
                    settleLeg(rig.legLeft, .20f);
                    settleLeg(rig.legRight, .28f);
                    settleLeg("left_knee", .20f);
                    settleLeg("right_knee", .28f);
                    if (head != null) head.setRotationY(head.getRotationY() - 15 * rad);
                    // Curl the forearm during the lift. Counter-rotate at the shoulder
                    // to keep the hand at the collar on rigs with an elbow joint.
                    IBone elbow = getAnimationProcessor().getBone("right_forearm");
                    if (elbow != null) {
                        float bend = (12 + 65 * (float)entity.hakaiLift((float)event.getPartialTick())) * rad;
                        shoulder -= .65f * bend;
                        elbow.setRotationX(elbow.getRotationX() + bend);
                    }
                }
                if (!single) tilt(rig.armLeft, shoulder);
                tilt(rig.armRight, shoulder);
            }
            return;
        }
        if (action != null && (action.startsWith("exchange_") || FootworkRush.applies(entity, action))) return;
        if (entity.flyingPose() && (entity.steadyGlide() || entity.preparingFlyingPunch() || "dash_front".equals(action))) {
            // Waist and legs rotate around separate hip pivots on the DBE rig.
            float slope = entity.flightSlope((float)event.getPartialTick());
            tilt("waist", slope);
            tilt(rig.legRight, slope);
            tilt(rig.legLeft, slope);
            return;
        }
        // These full-body clips own the gaze and legs while changing direction.
        if ("wolf_fang".equals(action) || "time_skip".equals(action) || entity.holdingPunchPose() || entity.performingPair() || "hammer_throw".equals(action) || "hammer_catch".equals(action) || "guard".equals(action) || "guard_hit".equals(action)
                || "air_slip_up".equals(action) || "air_slip_down".equals(action)
                || "air_recover".equals(action) || "hit_floor".equals(action)
                || "lift_dash".equals(action) || "air_hammer".equals(action)
                || "grab".equals(action) || "grabbed".equals(action) || action != null && (action.startsWith("broly_") || action.startsWith("giant_") || action.startsWith("kaioken_"))
                || "low_sweep".equals(action) || "ki_snap".equals(action)
                || "burst_hook".equals(action) || "flight_punch".equals(action) || "flank_dash".equals(action) || "flank_punch".equals(action)
                || "angle_step".equals(action) || "air_knee".equals(action) || "drive_punch".equals(action)
                || "cross_punch".equals(action) || "body_hook".equals(action) || "turn_kick".equals(action) || "vanish_kick".equals(action)) return;
        // DMZ casts turn the head against the winding torso. Preserve that
        // authored counter-rotation while still following the target's gaze.
        if (head != null) {
            boolean counterTurn = "ki_kame".equals(action) || "ki_barrage".equals(action);
            float pitch = model.headPitch * ((float) Math.PI / 180F);
            float yaw = model.netHeadYaw * ((float) Math.PI / 180F);
            if (entity.flyingPose() && (!entity.isActionLocked() || "air_retreat".equals(entity.getCurrentAction()))) {
                // Keep the gaze forward as the torso leans into flight.
                IBone waist = getAnimationProcessor().getBone("waist");
                if (waist != null) pitch = Math.max(-1.25F, Math.min(1.25F, pitch - waist.getRotationX() * .85F));
            } else if (action == null && entity.groundStride()) {
                // The gaze leads the stride. Leave custom clips and skill poses alone.
                IBone waist = getAnimationProcessor().getBone("waist");
                if (waist != null) {
                    pitch -= waist.getRotationX() * .68F;
                    yaw -= waist.getRotationY() * .68F;
                }
            }
            head.setRotationX(pitch + (counterTurn ? head.getRotationX() : 0));
            head.setRotationY(yaw + (counterTurn ? head.getRotationY() : 0));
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
