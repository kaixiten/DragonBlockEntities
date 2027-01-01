package com.dragonblockentities.client;

import com.dragonblockentities.entity.DbeMobEntity;
import com.dragonblockentities.skill.Skill;
import java.time.LocalDate;
import java.util.Map;
import java.util.WeakHashMap;
import javax.vecmath.Matrix3f;
import javax.vecmath.Vector3f;
import com.dragonblockentities.internal.gecko.geo.render.built.GeoBone;
import com.dragonblockentities.internal.gecko.geo.render.built.GeoModel;

/** Local animation channels on the selected Z Broly rig. Never rotate the wrist or cuff. */
final class BrolyDetails {
    static final String LEFT = "left_broly_palm", RIGHT = "right_broly_palm";
    private static final String[] UNDER_CAP = {
        "MainHairMain", "FrontHairMain", "LeftHair", "RightHair", "LeftHair11", "RightHair11",
        "BackHair1", "Hair43", "Hair45"
    };
    private static final float RAD = (float)(Math.PI / 180);
    // The same baked skeleton can be drawn for multiple entities in one frame.
    private static final Map<DbeMobEntity, Fingers> POSES = new WeakHashMap<>();

    private static final class Fingers {
        float time = Float.NEGATIVE_INFINITY;
        float left, right;
    }

    static void pose(GeoModel model, DbeMobEntity mob, float partial) {
        if (mob.isActionLocked() && "ki_bigbang".equals(mob.getCurrentAction())) {
            faceShot(model.getBone("head").orElse(null));
        }
        // The complete forearms already include the square fists. No
        // gameplay action currently opts into the alternate hands.
        selectHands(model, mob, partial, false);
        GeoBone cap = model.getBone("broly_christmas").orElse(null);
        if (cap == null) return; // an older resource pack can supply the original rig
        float time = mob.ticksExisted + partial;
        LocalDate date = LocalDate.now();
        boolean christmas = date.getMonthValue() == 12 && date.getDayOfMonth() == 25;
        cap.setHidden(!christmas);
        for (String name : UNDER_CAP) {
            GeoBone lock = model.getBone(name).orElse(null);
            if (lock != null) lock.setHidden(christmas);
        }
        if (christmas) {
            GeoBone tip = model.getBone("broly_christmas_tip").orElse(null);
            if (tip != null) tip.setRotationZ((float)Math.sin(time * .15F) * .05F);
        }
    }

    // DbeGeoModel supplies the interpolated aim relative to the entity.
    // The one-handed shot winds the waist through 75 degrees and then rolls
    // it on release. Convert that same aim into the neck's moving frame.
    private static void faceShot(GeoBone head) {
        if (head == null || head.parent == null) return;
        float pitch = head.getRotationX(), yaw = head.getRotationY();
        double flat = Math.cos(pitch);
        Vector3f aim = new Vector3f((float)(flat * Math.sin(yaw)), (float)-Math.sin(pitch),
                                  (float)(flat * Math.cos(yaw)));
        toParentSpace(head.parent, aim, new Matrix3f());
        head.setRotationY((float)Math.atan2(aim.x, aim.z));
        head.setRotationX((float)Math.atan2(-aim.y, Math.hypot(aim.x, aim.z)));
        head.setRotationZ(0);
    }

    private static void toParentSpace(GeoBone bone, Vector3f aim, Matrix3f rotation) {
        if (bone == null) return;
        toParentSpace(bone.parent, aim, rotation);
        // Undo GeckoLib's local Z-Y-X matrix, starting at the root.
        rotation.rotZ(-bone.getRotationZ());
        rotation.transform(aim);
        rotation.rotY(-bone.getRotationY());
        rotation.transform(aim);
        rotation.rotX(-bone.getRotationX());
        rotation.transform(aim);
    }

    private static void selectHands(GeoModel model, DbeMobEntity mob, float partial, boolean articulated) {
        GeoBone leftCuff = model.getBone("left_broly_cuff").orElse(null);
        GeoBone rightCuff = model.getBone("right_broly_cuff").orElse(null);
        if (leftCuff == null || rightCuff == null || leftCuff.parent == null || rightCuff.parent == null) return;
        // Hide the whole subtree before rendering or sampling the ki / grab
        // anchors. The full forearm remains the animated parent in both poses.
        leftCuff.setHidden(!articulated);
        rightCuff.setHidden(!articulated);
        leftCuff.parent.setHidden(articulated, false);
        rightCuff.parent.setHidden(articulated, false);
        if (!articulated) return;

        float time = mob.ticksExisted + partial;
        String action = mob.isActionLocked() ? mob.getCurrentAction() : "";
        Skill skill = mob.chargingKiSkill();
        boolean two = skill != null ? skill.bothHands : "ki_barrage".equals(action)
            || "ki_kame".equals(action) || "ki_spiritbomb".equals(action)
            || "ki_press_wave".equals(action) || "ki_press_ball".equals(action);
        boolean cast = two || skill != null || "ki_bigbang".equals(action)
            || "ki_kienzan".equals(action) || "ki_press_single".equals(action);
        boolean catchLeft = "broly_catch".equals(action) || "grab".equals(action);
        boolean grip = mob.carryingForDrive() || "broly_carry".equals(action);
        float rest = mob.isActionLocked() || mob.chaseFlight() ? 1F : .76F;
        float left = two || catchLeft ? 0F : grip ? .38F : rest;
        float right = cast ? 0F : rest;

        Fingers pose = POSES.computeIfAbsent(mob, ignored -> new Fingers());
        float delta = time - pose.time;
        float step = delta < 0 ? 1 : Math.min(1, delta * .48F);
        pose.left += Math.max(-step, Math.min(step, left - pose.left));
        pose.right += Math.max(-step, Math.min(step, right - pose.right));
        pose.time = time;
        curl(model.getBone(LEFT).orElse(null), 1, pose.left);
        curl(model.getBone(RIGHT).orElse(null), -1, pose.right);
    }

    private static void curl(GeoBone palm, int side, float closed) {
        if (palm == null) return;
        for (GeoBone digit : palm.childBones) {
            if (digit.childBones.isEmpty()) continue;
            GeoBone middle = digit.childBones.get(0);
            if (digit.name.endsWith("_thumb")) {
                // Opposition across the index finger, outside the curled fingertips.
                digit.setRotationX(RAD * (36 - 14 * closed));
                digit.setRotationZ(RAD * side * (16 + 39 * closed));
                middle.setRotationX(RAD * (-21 - 42 * closed));
                middle.setRotationZ(RAD * side * (6 + 21 * closed));
            } else if (!middle.childBones.isEmpty()) {
                digit.setRotationZ(RAD * side * (6 + 63 * closed));
                middle.setRotationZ(RAD * side * (11 + 69 * closed));
                middle.childBones.get(0).setRotationZ(RAD * side * (8 + 35 * closed));
            }
        }
    }
}
