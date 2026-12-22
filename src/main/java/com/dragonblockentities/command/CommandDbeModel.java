package com.dragonblockentities.command;

import java.util.ArrayList;
import java.util.List;

import com.dragonblockentities.entity.DbeTestEntity;
import com.dragonblockentities.lib.ModVars;
import com.dragonblockentities.model.ModelAssets;

import net.minecraft.command.CommandBase;
import net.minecraft.command.ICommandSender;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.ChatComponentText;
import net.minecraft.world.World;

/**
 * {@code /dbemodel <modelKey> [skinKey] [scale]} - spawns a sandbox mob using the given model, so a
 * freshly dropped-in {@code .geo.json} can be reviewed without touching code or the roster.
 *
 * <p>Model keys are the file names (without extension) under
 * {@code assets/dragonblockentities/geo/}; skins live under {@code textures/entity/}. Tab
 * completion lists whatever is actually present in the mod's assets.</p>
 */
public class CommandDbeModel extends CommandBase {

    @Override
    public String getCommandName() {
        return "dbemodel";
    }

    @Override
    public String getCommandUsage(ICommandSender sender) {
        return "/dbemodel <modelKey> [skinKey] [scale]";
    }

    @Override
    public int getRequiredPermissionLevel() {
        return 2;
    }

    @Override
    @SuppressWarnings({ "rawtypes", "unchecked" })
    public List addTabCompletionOptions(ICommandSender sender, String[] args) {
        if (args.length == 1) return getListOfStringsMatchingLastWord(args, ModelAssets.modelKeys().toArray(new String[0]));
        if (args.length == 2) return getListOfStringsMatchingLastWord(args, ModelAssets.skinKeys().toArray(new String[0]));
        return null;
    }

    @Override
    public void processCommand(ICommandSender sender, String[] args) {
        if (args.length == 0) {
            sender.addChatMessage(new ChatComponentText("Usage: " + getCommandUsage(sender)));
            sender.addChatMessage(new ChatComponentText("Models available: " + ModelAssets.modelKeys().size()
                + ", skins: " + ModelAssets.skinKeys().size()));
            return;
        }
        String model = args[0];
        if (!ModelAssets.hasModel(model)) {
            sender.addChatMessage(new ChatComponentText("Unknown model: " + model
                + " (expected assets/" + ModVars.MOD_ID + "/geo/" + model + ".geo.json)"));
            return;
        }
        String skin = args.length > 1 ? args[1] : model;
        float scale = 1.0F;
        com.dragonblockentities.entity.SelectedRoster.Look look = com.dragonblockentities.entity.SelectedRoster.get(model);
        if (look!=null) scale=look.scale[0];
        if (args.length > 2) {
            try { scale = Float.parseFloat(args[2]); } catch (NumberFormatException ignored) {}
        }
        double x = sender.getPlayerCoordinates().posX;
        double y = sender.getPlayerCoordinates().posY;
        double z = sender.getPlayerCoordinates().posZ;
        if (sender instanceof EntityPlayer) {
            EntityPlayer p = (EntityPlayer) sender;
            double dx = -Math.sin(Math.toRadians(p.rotationYaw)) * 3.0D;
            double dz = Math.cos(Math.toRadians(p.rotationYaw)) * 3.0D;
            x += dx; z += dz;
        }
        // 预览实体只在客户端生成（它没注册成 mod 实体：注册了会被 FML 的实体同步包踢出世界）
        com.dragonblockentities.Main.proxy.spawnSandboxPreview(model, skin, scale, x, y, z, 180.0F);
        if (!ModelAssets.hasModel(model)) {
            sender.addChatMessage(new ChatComponentText("Spawned preview, but " + model
                + " is not in the mod assets yet (client needs it in the resource manager / models folder)."));
        } else {
            sender.addChatMessage(new ChatComponentText("Preview: model=" + model + " skin=" + skin + " scale=" + scale));
        }
    }
}
