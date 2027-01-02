package com.dragonblockentities.client;

import javax.vecmath.Matrix3f;
import javax.vecmath.Matrix4f;
import org.lwjgl.opengl.GL11;

import com.dragonblockentities.entity.DbeMobEntity;
import com.dragonblockentities.entity.MobProfile;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.client.renderer.entity.RendererLivingEntity;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.client.event.RenderLivingEvent;
import net.minecraftforge.common.MinecraftForge;
import org.apache.commons.lang3.tuple.Pair;

import com.dragonblockentities.internal.gecko.geo.render.built.GeoBone;
import com.dragonblockentities.internal.gecko.geo.render.built.GeoCube;
import com.dragonblockentities.internal.gecko.geo.render.built.GeoModel;
import com.dragonblockentities.internal.gecko.renderers.geo.GeoEntityRenderer;
import com.dragonblockentities.internal.gecko.renderers.geo.IGeoRenderer;
import com.dragonblockentities.internal.gecko.util.MatrixStack;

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
    private final TorsoSeams torso = new TorsoSeams();
    private final CharacterActing acting = new CharacterActing();
    private final GokuHair hair = new GokuHair();
    private final FormAura aura = new FormAura();
    private final BattleWear wear = new BattleWear();
    /** renderRecursively 里拿不到 partialTicks，在 renderEarly 记一份给手上聚气点用 */
    private float lastPartialTicks;
    private MotionEcho.Pose capture;
    private boolean drawingIcon;

    // WDMla's EntityDrawable disables both name ranges around a vanilla
    // GuiInventory draw. A screen being open is not sufficient: the world
    // and the NPC editor can render in the very same frame.
    public static boolean hudIcon(double x, double y, double z) {
        return x == 0 && y == 0 && z == 0 && RenderManager.instance.playerViewY == 180F
                && RendererLivingEntity.NAME_TAG_RANGE == 0 && RendererLivingEntity.NAME_TAG_RANGE_SNEAK == 0;
    }

    @Override
    protected void bindModelTexture(ResourceLocation key) {
        StockTexture.bind(Minecraft.getMinecraft().getTextureManager(), key);
    }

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
        FlightTrack path = null;
        if (living instanceof DbeMobEntity && !hudIcon(x,y,z)) {
            path = FlightTrack.display(living, (DbeMobEntity)living, x,y,z,partialTicks);
            if (path != null) { x=path.x; y=path.y; z=path.z; }
        }
        if (MinecraftForge.EVENT_BUS.post(new RenderLivingEvent.Pre(living, this, x, y, z))) {
            return;
        }
        renderBody(living, x, y, z, yaw, partialTicks, path);
        if (!hudIcon(x, y, z) && living instanceof DbeMobEntity && ((DbeMobEntity)living).getAlwaysRenderNameTag()) {
            passSpecialRender(living, x, y + .4D, z);
        }
        MinecraftForge.EVENT_BUS.post(new RenderLivingEvent.Post(living, this, x, y, z));
    }

    /** NPC+ already owns a real Pre/Post pair. Its display model is never an independent creature. */
    public void renderBody(EntityLivingBase living, double x, double y, double z, float yaw, float partialTicks, FlightTrack path) {
        boolean icon = hudIcon(x, y, z);
        boolean tilted = !icon && living instanceof DbeMobEntity
                && ThrowOrbit.pushNpc((DbeMobEntity)living, x, y, z, partialTicks);
        // Block light is warm even at night. Keep the lift local to this
        // fighter's model and restore it before DBC's ki-sense overlay.
        float lightX = OpenGlHelper.lastBrightnessX, lightY = OpenGlHelper.lastBrightnessY;
        int shade = GL11.glGetInteger(GL11.GL_SHADE_MODEL);
        boolean previousIcon = drawingIcon;
        DbeMobEntity fighter = living instanceof DbeMobEntity ? (DbeMobEntity)living : null;
        boolean previousApproach = fighter != null && fighter.renderApproach(!icon && path != null && path.approaching);
        // Forge can enter the translucent entity pass with depth writes off.
        // The flames disable writes locally, but the fighter must still
        // occlude its own geometry and any entities farther from the camera.
        boolean late = !icon && net.minecraftforge.client.MinecraftForgeClient.getRenderPass() == 1;
        if (late) GL11.glPushAttrib(GL11.GL_DEPTH_BUFFER_BIT);
        try {
            if (late) GL11.glDepthMask(true);
            drawingIcon = icon;
            // Flat shading takes just the last vertex of each bend segment.
            // Interpolate light across the join. Ordinary cubes keep flat normals.
            if (shade != GL11.GL_SMOOTH) GL11.glShadeModel(GL11.GL_SMOOTH);
            // Gecko overrides Render.doRender(Entity). The living overload draws the vanilla dummy.
            super.doRender((Entity)living, x, y, z, yaw, partialTicks);
            if (!icon && fighter != null) BarrierFx.draw(fighter, x, y, z, partialTicks);
        } finally {
            if (late) GL11.glPopAttrib();
            if (fighter != null) fighter.renderApproach(previousApproach);
            drawingIcon = previousIcon;
            if (shade != GL11.GL_SMOOTH) GL11.glShadeModel(shade);
            if (aura.godLight() > 0) OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, lightX, lightY);
            if (tilted) org.lwjgl.opengl.GL11.glPopMatrix();
        }
        // GeckoLib skips the vanilla nameplate pass. Show the companion's synced owner tag.
    }

    @Override
    public Pair<Float, Float> calculateRotations(EntityLivingBase entity, float partialTicks, boolean seated) {
        if (drawingIcon) return Pair.of(entity.renderYawOffset, entity.rotationYawHead - entity.renderYawOffset);
        Pair<Float, Float> angles = super.calculateRotations(entity, partialTicks, seated);
        // A stationary fighter's vanilla body yaw trails its synced facing by several ticks.
        if (!seated && entity instanceof DbeMobEntity) {
            DbeMobEntity mob = (DbeMobEntity)entity;
            if (mob.holdingForHakai()) {
                Entity held = mob.gripPartner();
                if (held != null) {
                    double dx = (held.lastTickPosX - mob.lastTickPosX) * (1-partialTicks) + (held.posX - mob.posX) * partialTicks;
                    double dz = (held.lastTickPosZ - mob.lastTickPosZ) * (1-partialTicks) + (held.posZ - mob.posZ) * partialTicks;
                    // The extended hand is off the rig's centre line. Turn the right shoulder
                    // in so the palm, not the middle of the chest, points at the collar.
                    return Pair.of((float)Math.toDegrees(Math.atan2(-dx, dz)) - 15F, 0F);
                }
            }
            Float castingYaw = HakaiCamera.castingYaw(mob);
            if (castingYaw != null) return Pair.of(castingYaw, 0F);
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
            if (mob.steeringFlight()) return Pair.of(mob.flightYaw(partialTicks), 0F);
            if (mob.performingStrike()) return Pair.of(angles.getLeft() + angles.getRight(), 0F);
        }
        return angles;
    }

    @Override
    public void renderEarly(GeoModel model, T animatable, float ticks, float red, float green, float blue, float alpha) {
        this.lastPartialTicks = ticks;
        if ("broly".equals(animatable.currentTextureKey())) BrolyDetails.pose(model, animatable, ticks);
        DbeChargeRenderer.beginModel(!drawingIcon && animatable.holdingForHakai(),
                !drawingIcon && KiRainFx.releasing(animatable));
        capture = null;
        float yaw = calculateRotations(animatable, ticks, animatable.ridingEntity != null).getKey();
        acting.begin(animatable, ticks);
        hair.prepare(model, animatable, acting.motion);
        torso.begin();
        MotionEcho.Pose snapshot = drawingIcon ? null : MotionEcho.begin(animatable, yaw, ticks);
        com.dragonblockentities.roster.LookCatalog.Look damaged=BattleWear.replacement(animatable);
        float[] s = damaged==null ? animatable.currentScale() : new float[]{damaged.scale*animatable.forms.size()};
        float sx = s.length >= 3 ? s[0] : s[0];
        float sy = s.length >= 3 ? s[1] : s[0];
        float sz = s.length >= 3 ? s[2] : s[0];
        if (sx != 1.0F || sy != 1.0F || sz != 1.0F) {
            GL11.glScaled(sx, sy, sz);
        }
        // The model matrix already scales this translation. Imported soles can
        // sit on either side of the local origin.
        float minY = DbeGeoModel.modelMinY(BattleWear.model(animatable));
        if (Math.abs(minY) > 0.01F) {
            GL11.glTranslated(0.0F, -minY / 16.0F, 0.0F);
        }
        aura.prepare(animatable, ticks, acting.motion, acting.spread);
        DbeAuraRenderer.render(this, model, animatable, yaw, ticks, aura);
        float light = aura.godLight();
        if (light > 0) {
            float x = OpenGlHelper.lastBrightnessX;
            OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit,
                    x + light * Math.max(0, 208 - x), OpenGlHelper.lastBrightnessY);
        }
        // Only the opaque skin pass owns the snapshot, never an aura overlay.
        capture = snapshot;
        wear.begin(animatable);
        Minecraft.getMinecraft().getTextureManager().bindTexture(getEntityTexture(animatable));
    }

    @Override
    public void renderAfter(GeoModel model, T animatable, float ticks, float red, float green, float blue, float alpha) {
        capture = null;
        acting.portrait.draw(getEntityTexture(animatable));
        hair.draw(getEntityTexture(animatable), red, green, blue, alpha);
        wear.draw(getEntityTexture(animatable));
        acting.staff.draw();
        if (!drawingIcon && (animatable.tossing() || "grab".equals(animatable.getCurrentAction()) || animatable.carryingForDrive()))
            DbeChargeRenderer.captureGrip(animatable);
        if (!drawingIcon && animatable.isActionLocked() && "ki_absorb".equals(animatable.getCurrentAction()))
            DbeChargeRenderer.captureIntake(animatable, calculateRotations(animatable,ticks,animatable.ridingEntity!=null).getKey());
        if (aura.godLight() > 0) {
            float yaw = calculateRotations(animatable, ticks, animatable.ridingEntity != null).getKey();
            GodAura.reflectedLight(animatable, yaw, ticks, aura.godLight());
        }
        if (!drawingIcon && animatable.holdingForHakai()) {
            float yaw = calculateRotations(animatable, ticks, animatable.ridingEntity != null).getKey();
            DbeChargeRenderer.renderHakai(animatable, ticks, yaw);
        } else if (animatable.isChargingKi() || animatable.kaiokenActive()
                || !drawingIcon && KiRainFx.releasing(animatable)) {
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
        if ("hammer".equals(bone.name) && animatable.hammerAway()) return;
        if (hair.capture(bone, stack)) return;
        Matrix4f parentTransform = stack.getModelMatrix();
        Matrix3f parentNormal = stack.getNormalMatrix();
        stack.push();
        stack.translate(bone);
        stack.moveToPivot(bone);
        torso.joint(bone, parentTransform);
        acting.rotate(stack, bone);
        if ("Cloth".equals(bone.name) && "legacy_pikkon".equals(animatable.currentTextureKey())) {
            TurbanTail.orient(stack, parentNormal, animatable, lastPartialTicks, drawingIcon);
        }
        stack.scale(bone);
        stack.moveBackFromPivot(bone);

        if (isBoneRenderOverriden(animatable, bone)) {
            drawOverridenBone(animatable, bone);
            stack.pop();
            return;
        }

        // 骨骼变换刚生效：此刻的矩阵就是"这个骨骼 → 模型空间"（单位=格）
        DbeChargeRenderer.captureBone(animatable, bone, stack.getModelMatrix());
        if ("right_forearm".equals(bone.name)) acting.staff.grip(stack.getModelMatrix());

        if (!bone.isHidden()) {
            // The angled hoop catches stronger light than the flat armbands.
            // Match their gold without dimming the shared skin or changing alpha.
            if (("right_earring".equals(bone.name) || "left_earring".equals(bone.name))
                    && "broly".equals(animatable.currentTextureKey())) {
                final float goldShade = 0.75F;
                red *= goldShade;
                green *= goldShade;
                blue *= goldShade;
            }
            seams.draw(tessellator, bone, parentTransform, parentNormal, stack, red, green, blue, alpha);
            // Geometry is built at load time. The cube, seams and decal
            // transforms are all applied on the CPU before tessellation.
            for (int cubeIndex=0; cubeIndex<bone.childCubes.size(); cubeIndex++) {
                GeoCube cube=bone.childCubes.get(cubeIndex);
                if (cube == null || cube.pivot == null || cube.rotation == null) continue;
                // Most cubes inherit the bone's exact pose. Neither the
                // zero-pivot translation nor a zero rotation writes the stack.
                boolean local = cube.pivot.x != 0 || cube.pivot.y != 0 || cube.pivot.z != 0
                        || cube.rotation.x != 0 || cube.rotation.y != 0 || cube.rotation.z != 0;
                if (local) stack.push();
                try {
                    boolean pinned=torso.draw(tessellator, bone, cube, stack, red, green, blue, alpha);
                    if (!pinned)
                        renderCube(tessellator, cube, red, green, blue, alpha);
                    acting.portrait.capture(bone.name,cubeIndex,cube,stack);
                    wear.capture(bone.name,cubeIndex,cube,stack,pinned ? torso : null);
                    if (capture != null) capture.save(cube, stack.getModelMatrix());
                } catch (Exception ignored) {
                    // 与 GeckoLib 默认实现一致：单个坏方块不拖垮整帧
                } finally {
                    if (local) stack.pop();
                }
            }
        }

        if (!bone.childBonesAreHiddenToo()) {
            for (int i=0; i<bone.childBones.size(); i++) {
                renderRecursively(tessellator, animatable, bone.childBones.get(i), red, green, blue, alpha);
            }
        }

        stack.pop();
    }

}
