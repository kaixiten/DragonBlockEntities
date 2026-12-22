package com.dragonblockentities.client;

import java.util.ArrayList;
import javax.vecmath.Matrix3f;
import javax.vecmath.Matrix4f;
import org.lwjgl.opengl.GL11;

import com.dragonblockentities.entity.AuraStyle;
import com.dragonblockentities.entity.DbeMobEntity;
import com.dragonblockentities.entity.MobProfile;

import net.geckominecraft.client.renderer.GlStateManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraftforge.client.event.RenderLivingEvent;
import net.minecraftforge.common.MinecraftForge;
import org.apache.commons.lang3.tuple.Pair;

import software.bernie.geckolib3.geo.render.built.GeoBone;
import software.bernie.geckolib3.geo.render.built.GeoCube;
import software.bernie.geckolib3.geo.render.built.GeoModel;
import software.bernie.geckolib3.renderers.geo.GeoEntityRenderer;
import software.bernie.geckolib3.renderers.geo.IGeoRenderer;
import software.bernie.geckolib3.util.MatrixStack;

/**
 * GeckoLib entity renderer shared by every mob of the mod.
 *
 * <p>The legacy mod applied its per-mob scale and its Blockbench "shrink to ground" offset inside
 * {@code ModelBase.render()}. Both are reproduced here in {@link #renderEarly(GeoModel, DbeMobEntity, float, float, float, float, float)},
 * which GeckoLib calls inside the entity transform, right before the geometry is emitted.</p>
 */
public class DbeGeoRenderer<T extends DbeMobEntity> extends GeoEntityRenderer<T> {

    private final MobProfile profile;
    private final LimbSeams seams = new LimbSeams();
    /** renderRecursively 里拿不到 partialTicks，在 renderEarly 记一份给手上聚气点用 */
    private float lastPartialTicks;
    private MotionEcho.Pose capture;

    public DbeGeoRenderer(MobProfile profile) {
        super(new DbeGeoModel<T>());
        this.profile = profile;
        this.shadowSize = profile.shadowSize;
        this.shadowOpaque = 1.0F;
    }

    /**
     * GeckoLib renders through its own {@code doRender} and never calls the vanilla path, so the
     * {@code RenderLivingEvent.Pre/Post} pair that Forge fires around every living render was
     * <b>never dispatched</b> for these mobs. Anything listening on those events therefore could not
     * see them - DBC's ki sense (气感) hooks {@code RenderLivingEvent.Post}, which is why these mobs
     * could only be found by lock-on, and name tag / overlay mods were blind to them as well.
     *
     * <p>Firing the pair here restores the vanilla contract: same arguments, {@code Pre} stays
     * cancellable (a listener may veto the render), {@code Post} runs after the model.</p>
     */
    @Override
    public void doRender(Entity entity, double x, double y, double z, float yaw, float partialTicks) {
        if (!(entity instanceof EntityLivingBase)) {
            super.doRender(entity, x, y, z, yaw, partialTicks);
            return;
        }
        EntityLivingBase living = (EntityLivingBase)entity;
        if (MinecraftForge.EVENT_BUS.post(new RenderLivingEvent.Pre(living, this, x, y, z))) {
            return;
        }
        boolean tilted = living instanceof DbeMobEntity
                && ThrowOrbit.pushNpc((DbeMobEntity)living, x, y, z, partialTicks);
        // Block light is warm even at night. Keep the lift local to this
        // fighter's model and restore it before DBC's ki-sense overlay.
        boolean fire = living instanceof DbeMobEntity && ((DbeMobEntity)living).auraStyle() == AuraStyle.GOD
                && ((DbeMobEntity)living).auraScale() > 0;
        float lightX = OpenGlHelper.lastBrightnessX, lightY = OpenGlHelper.lastBrightnessY;
        int shade = GL11.glGetInteger(GL11.GL_SHADE_MODEL);
        try {
            // Flat shading takes just the last vertex of each bend segment.
            // Interpolate light across the join. Ordinary cubes keep flat normals.
            if (shade != GL11.GL_SMOOTH) GL11.glShadeModel(GL11.GL_SMOOTH);
            if (fire) OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, Math.max(lightX,208), lightY);
            super.doRender(entity, x, y, z, yaw, partialTicks);
        } finally {
            if (shade != GL11.GL_SMOOTH) GL11.glShadeModel(shade);
            if (fire) OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, lightX, lightY);
            if (tilted) org.lwjgl.opengl.GL11.glPopMatrix();
        }
        // GeckoLib skips the vanilla nameplate pass. Show the companion's synced owner tag.
        if (living instanceof DbeMobEntity && ((DbeMobEntity) living).getAlwaysRenderNameTag()) {
            passSpecialRender(living, x, y + .4D, z);
        }
        MinecraftForge.EVENT_BUS.post(new RenderLivingEvent.Post(living, this, x, y, z));
    }

    @Override
    public Pair<Float, Float> calculateRotations(EntityLivingBase entity, float partialTicks, boolean seated) {
        Pair<Float, Float> angles = super.calculateRotations(entity, partialTicks, seated);
        // A stationary fighter's vanilla body yaw trails its synced facing by several ticks.
        if (!seated && entity instanceof DbeMobEntity) {
            DbeMobEntity mob = (DbeMobEntity)entity;
            if (mob.isActionLocked() && ("grab".equals(mob.getCurrentAction()) || "grabbed".equals(mob.getCurrentAction()))) {
                // A local player and a tracked mob can be a frame apart. Aim at the actual
                // rendered body instead of extrapolating another 46 degrees of spin.
                Entity other = mob.gripPartner();
                if (other != null && !other.isDead) {
                    double dx = (other.lastTickPosX - mob.lastTickPosX) * (1-partialTicks)
                        + (other.posX - mob.posX) * partialTicks;
                    double dz = (other.lastTickPosZ - mob.lastTickPosZ) * (1-partialTicks)
                        + (other.posZ - mob.posZ) * partialTicks;
                    if (dx*dx+dz*dz > .01) {
                        float angle = (float)Math.toDegrees(Math.atan2(-dx,dz));
                        if (other instanceof net.minecraft.entity.player.EntityPlayer) angle += mob.grabYaw(partialTicks);
                        return Pair.of(angle, 0F);
                    }
                }
                return Pair.of(angles.getLeft() + angles.getRight() + mob.grabYaw(partialTicks), 0F);
            }
            if (mob.performingStrike()) return Pair.of(angles.getLeft() + angles.getRight(), 0F);
        }
        return angles;
    }

    // Let the hit animation carry the reaction without a full-body red overlay.
    @Override
    protected boolean setDoRenderBrightness(T entity, float partialTicks) {
        return false;
    }

    @Override
    public void renderEarly(GeoModel model, T animatable, float ticks, float red, float green, float blue, float alpha) {
        this.lastPartialTicks = ticks;
        DbeChargeRenderer.beginModel();
        capture = null;
        float yaw = calculateRotations(animatable, ticks, animatable.ridingEntity != null).getKey();
        MotionEcho.Pose snapshot = MotionEcho.begin(animatable, yaw, ticks);
        float[] s = animatable.currentScale();
        float sx = s.length >= 3 ? s[0] : s[0];
        float sy = s.length >= 3 ? s[1] : s[0];
        float sz = s.length >= 3 ? s[2] : s[0];
        if (sx != 1.0F || sy != 1.0F || sz != 1.0F) {
            GlStateManager.scale(sx, sy, sz);
        }
        // The model matrix already scales this translation. Imported soles can
        // sit on either side of the local origin.
        float minY = DbeGeoModel.modelMinY(animatable.currentModelKey());
        if (Math.abs(minY) > 0.01F) {
            GlStateManager.translate(0.0F, -minY / 16.0F, 0.0F);
        }
        DbeAuraRenderer.render(this, model, animatable, yaw, ticks);
        // Only the opaque skin pass owns the snapshot, never an aura overlay.
        capture = snapshot;
        Minecraft.getMinecraft().getTextureManager().bindTexture(getEntityTexture(animatable));
    }

    @Override
    public void renderAfter(GeoModel model, T animatable, float ticks, float red, float green, float blue, float alpha) {
        capture = null;
        if ("grab".equals(animatable.getCurrentAction()) || animatable.carryingForDrive())
            DbeChargeRenderer.captureGrip(animatable);
        if (animatable.auraStyle() == AuraStyle.GOD && animatable.auraScale() > 0) {
            float yaw = calculateRotations(animatable, ticks, animatable.ridingEntity != null).getKey();
            GodAura.reflectedLight(animatable, yaw, ticks);
        }
        if (animatable.isChargingKi()) {
            float yaw = calculateRotations(animatable, ticks, animatable.ridingEntity != null).getKey();
            DbeChargeRenderer.renderCharge(animatable, ticks, yaw);
            Minecraft.getMinecraft().getTextureManager().bindTexture(getEntityTexture(animatable));
        }
    }

    /**
     * 骨骼级渲染回调。GeckoLib 在画每根骨骼时调用，此时软件矩阵
     * （{@link IGeoRenderer#MATRIX_STACK}）恰好是"该骨骼 → 模型空间"的变换 ——
     * 手上聚气点就贴在这个矩阵算出来的手心位置上。
     *
     * <p><b>为什么整段复刻而不是调用 super：</b>本移植版骨骼变换走的是软件矩阵，
     * {@code super.renderRecursively()} 返回前已经把该骨骼的矩阵 {@code pop()} 掉了，
     * 返回后再读就只能读到父级（最终是模型根）矩阵 —— 之前球画在脚底、看起来"毛都没有"就是这个原因。
     * 所以必须在骨骼变换刚应用完、画方块之前把矩阵抄下来。逻辑与 GeckoLib 默认实现逐行一致。</p>
     */
    @Override
    public void renderRecursively(Tessellator tessellator, T animatable, GeoBone bone,
                                  float red, float green, float blue, float alpha) {
        MatrixStack stack = IGeoRenderer.MATRIX_STACK;
        Matrix4f parentTransform = stack.getModelMatrix();
        Matrix3f parentNormal = stack.getNormalMatrix();
        stack.push();
        stack.translate(bone);
        stack.moveToPivot(bone);
        stack.rotate(bone);
        stack.scale(bone);
        stack.moveBackFromPivot(bone);

        if (isBoneRenderOverriden(animatable, bone)) {
            drawOverridenBone(animatable, bone);
            stack.pop();
            return;
        }

        // 骨骼变换刚生效：此刻的矩阵就是"这个骨骼 → 模型空间"（单位=格）
        DbeChargeRenderer.captureBone(animatable, bone, stack.getModelMatrix());

        if (!bone.isHidden()) {
            seams.draw(tessellator, bone, parentTransform, parentNormal, stack, red, green, blue, alpha);
            for (GeoCube cube : new ArrayList<GeoCube>(bone.childCubes)) {
                stack.push();
                GlStateManager.pushMatrix();
                try {
                    renderCube(tessellator, cube, red, green, blue, alpha);
                    if (capture != null) capture.save(cube, stack.getModelMatrix());
                } catch (Exception ignored) {
                    // 与 GeckoLib 默认实现一致：单个坏方块不拖垮整帧
                } finally {
                    GlStateManager.popMatrix();
                    stack.pop();
                }
            }
        }

        if (!bone.childBonesAreHiddenToo()) {
            for (GeoBone child : new ArrayList<GeoBone>(bone.childBones)) {
                renderRecursively(tessellator, animatable, child, red, green, blue, alpha);
            }
        }

        stack.pop();
    }

}
