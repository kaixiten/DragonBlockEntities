package com.dragonblockentities.client;

import com.dragonblockentities.entity.DbeMobEntity;

import net.minecraft.client.particle.EntityFX;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.entity.Entity;
import net.minecraft.world.World;

/**
 * CN: 元气弹汇聚小球。世界空间粒子，沿固定直线飞向球心。
 * EN: Spirit Bomb mote. World-space particle flying straight to the orb.
 */
public class DbeSpiritMoteFX extends EntityFX {

    private final Entity target;
    private final float size;
    private int age;

    public DbeSpiritMoteFX(World world, double x, double y, double z, Entity target, float size) {
        super(world, x, y, z, 0.0D, 0.0D, 0.0D);
        this.target = target;
        this.size = size;
        this.noClip = true;
        this.particleGravity = 0.0F;
        this.particleMaxAge = 240;
        this.setSize(0.1F, 0.1F);
        double bx = target.posX;
        double by = target.posY + target.height + 3.0D;
        double bz = target.posZ;
        double dx = bx - x, dy = by - y, dz = bz - z;
        double len = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (len > 1.0E-4D) {
            double speed = 0.65D;
            this.motionX = dx / len * speed;
            this.motionY = dy / len * speed;
            this.motionZ = dz / len * speed;
        }
    }

    @Override
    public void onUpdate() {
        this.prevPosX = this.posX;
        this.prevPosY = this.posY;
        this.prevPosZ = this.posZ;
        if (this.target == null || this.target.isDead || this.age++ > this.particleMaxAge) {
            this.setDead();
            return;
        }
        if (this.target instanceof DbeMobEntity) {
            DbeMobEntity mob = (DbeMobEntity) this.target;
            if (!mob.isChargingKi() || mob.getCastingSkill() != 9) {
                this.setDead();
                return;
            }
        }
        this.posX += this.motionX;
        this.posY += this.motionY;
        this.posZ += this.motionZ;
        double bx = this.target.posX;
        double by = this.target.posY + this.target.height + 3.0D;
        double bz = this.target.posZ;
        double dx = bx - this.posX, dy = by - this.posY, dz = bz - this.posZ;
        if (dx * dx + dy * dy + dz * dz < 0.25D) {
            this.setDead();
        }
    }

    @Override
    public void renderParticle(Tessellator tessellator, float partialTicks,
                               float rotationX, float rotationZ, float rotationYZ,
                               float rotationXY, float rotationXZ) {
        double x = this.prevPosX + (this.posX - this.prevPosX) * partialTicks;
        double y = this.prevPosY + (this.posY - this.prevPosY) * partialTicks;
        double z = this.prevPosZ + (this.posZ - this.prevPosZ) * partialTicks;
        KiGlow.draw(x, y, z, this.size, 0.35F, 0.75F, 1.0F, 0.85F);
    }

    @Override
    public int getBrightnessForRender(float partialTicks) {
        return 0xF000F0;
    }

    @Override
    public float getBrightness(float partialTicks) {
        return 1.0F;
    }

    @Override
    public int getFXLayer() {
        return 0;
    }
}
