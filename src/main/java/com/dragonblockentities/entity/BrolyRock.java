package com.dragonblockentities.entity;

import JinRyuu.DragonBC.common.Items.ItemsDBC;
import JinRyuu.JRMCore.i.ExtendedPlayer;
import cpw.mods.fml.common.registry.GameRegistry;
import net.minecraft.block.Block;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.init.Blocks;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.MathHelper;
import net.minecraft.world.World;

/** Server-side rules for the one-off mountain finish. Never store a pending cast on a player. */
final class BrolyRock {
    private static final String USED = "DBEBrolyRockSlam";
    private BrolyRock() {}

    static boolean eligible(DbeMobEntity mob, EntityLivingBase target) {
        if (mob.worldObj.isRemote || !(target instanceof EntityPlayer)
                || !"broly".equals(mob.getProfile().registryName) || !"broly".equals(mob.currentModelKey())) return false;
        EntityPlayer player = (EntityPlayer)target;
        if (player.getEntityData().getCompoundTag(EntityPlayer.PERSISTED_NBT_TAG).getBoolean(USED)) return false;
        // Check equipped items, never the display name, held stack or backpack.
        ItemStack chest = player.inventory.armorInventory[2];
        if (chest != null && chest.stackSize > 0 && (chest.getItem() == ItemsDBC.BattleArmorChest05
                || chest.getItem() == GameRegistry.findItem("jinryuudragonblockc", "vegetasChest"))) return true;
        ExtendedPlayer dbc = ExtendedPlayer.get(player);
        if (dbc != null) {
            for (int i = 3; i < dbc.inventory.getSizeInventory(); i++) {
                ItemStack coat = dbc.inventory.getStackInSlot(i);
                if (coat != null && coat.stackSize > 0 && coat.getItem() == ItemsDBC.Coat_2) return true;
            }
        }
        return false;
    }

    static void record(EntityPlayer player) {
        NBTTagCompound data = player.getEntityData();
        NBTTagCompound saved = data.getCompoundTag(EntityPlayer.PERSISTED_NBT_TAG);
        saved.setBoolean(USED, true);
        data.setTag(EntityPlayer.PERSISTED_NBT_TAG, saved);
    }

    static boolean clear(EntityLivingBase entity, AxisAlignedBB box) {
        World w = entity.worldObj;
        return box.maxY < w.getActualHeight() && w.checkChunksExist(
                MathHelper.floor_double(box.minX)-1, MathHelper.floor_double(box.minY)-1, MathHelper.floor_double(box.minZ)-1,
                MathHelper.floor_double(box.maxX)+1, MathHelper.floor_double(box.maxY)+1, MathHelper.floor_double(box.maxZ)+1)
                && w.getCollidingBoundingBoxes(entity, box).isEmpty() && !w.isAnyLiquid(box) && !w.func_147470_e(box);
    }

    private static boolean terrain(World w, int x, int y, int z) {
        if (!w.blockExists(x,y,z)) return false;
        Block b = w.getBlock(x,y,z);
        return b == Blocks.stone || b == Blocks.grass || b == Blocks.dirt || b == Blocks.gravel
                || b == Blocks.sandstone || b == Blocks.hardened_clay || b == Blocks.stained_hardened_clay
                || b == Blocks.packed_ice || b == Blocks.snow;
    }

    // Sample the actual contact face and the hillside behind it. A one-block wall,
    // a house, a tunnel or a boulder should never spend the player's one chance.
    static boolean mountain(World w, double px, double py, double pz, double normalX, double normalZ) {
        int nx = (int)normalX, nz = (int)normalZ;
        int x = MathHelper.floor_double(px + nx*.5), y = MathHelper.floor_double(py), z = MathHelper.floor_double(pz + nz*.5);
        if (!terrain(w,x,y,z) || !terrain(w,x,y+1,z)) return false;
        int solid = 0;
        for (int side=-4; side<=4; side+=2) {
            int column = 0;
            for (int d=1; d<=5; d+=2) {
                int a=x+nx*d+nz*side, b=z+nz*d-nx*side;
                for (int h=-1; h<=5; h+=2) if (terrain(w,a,y+h,b)) column++;
            }
            if (column >= 7) solid++;
        }
        return solid >= 4 && terrain(w,x+nx*5,y+5,z+nz*5);
    }
}
