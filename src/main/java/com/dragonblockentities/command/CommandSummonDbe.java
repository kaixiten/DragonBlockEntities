package com.dragonblockentities.command;

import java.util.ArrayList;
import java.util.List;

import com.dragonblockentities.entity.DbeEntities;
import com.dragonblockentities.entity.SelectedRoster;
import com.dragonblockentities.entity.DbeMobEntity;
import net.minecraft.command.WrongUsageException;

import net.minecraft.command.CommandBase;
import net.minecraft.command.ICommandSender;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.world.World;

/**
 * {@code /dbesummon <name> [count] [team]} - spawns one of our mobs at the sender, with tab completion
 * over the roster. The vanilla {@code /summon dragonblockentities.<name>} keeps working too.
 */
public class CommandSummonDbe extends CommandBase {

    private static final List<String> NAMES = new ArrayList<String>();

    public static void refreshNames() {
        NAMES.clear();
        for (DbeEntities.Entry e : DbeEntities.entries()) NAMES.add(e.profile.registryName);
        for (String key : SelectedRoster.keys()) if (SelectedRoster.isVariant(key)) NAMES.add(key);
    }

    @Override
    public String getCommandName() {
        return "dbesummon";
    }

    @Override
    public String getCommandUsage(ICommandSender sender) {
        return "command.dbesummon.usage";
    }

    @Override
    public int getRequiredPermissionLevel() {
        return 2;
    }

    @Override
    @SuppressWarnings({ "rawtypes", "unchecked" })
    public List addTabCompletionOptions(ICommandSender sender, String[] args) {
        if (args.length == 1) return getListOfStringsMatchingLastWord(args, NAMES.toArray(new String[0]));
        if (args.length == 3) return getListOfStringsMatchingLastWord(args, "red", "blue");
        return null;
    }

    @Override
    public void processCommand(ICommandSender sender, String[] args) {
        if (args.length == 0) {
            sender.addChatMessage(new ChatComponentTranslation(getCommandUsage(sender)));
            return;
        }
        if (SelectedRoster.get(args[0]) == null) {
            sender.addChatMessage(new ChatComponentTranslation("command.dbesummon.unknown",args[0],NAMES.size()));
            return;
        }
        if (args.length > 3 && args.length != 6 || args.length >= 3 && !args[2].matches("[A-Za-z0-9_-]{1,24}")) {
            throw new WrongUsageException(getCommandUsage(sender));
        }
        int count = args.length > 1 ? parseIntBounded(sender, args[1], 1, 20) : 1;
        String team = args.length >= 3 ? args[2] : "";
        World world = sender.getEntityWorld();
        int spawned = 0;
        net.minecraft.util.ChunkCoordinates centre = SpawnOptions.center(sender, world);
        double radius = count == 1 ? 2 : Math.max(6, count * .6);
        for (int i = 0; i < count; i++) {
            DbeMobEntity mob = SelectedRoster.create(args[0], world);
            if (mob == null) break;
            if (args.length == 6) SpawnOptions.apply(mob,args,2);
            else mob.setCombatTeam(team);
            // Check other slots on the ring before raising a fighter above an obstacle.
            boolean placed = false;
            for (int up = 0; up < 5 && !placed; up++) {
                for (int slot = 0; slot < 4; slot++) {
                    double angle = 2 * Math.PI * (i + (slot % 2) * .5 + slot / 2 * .25) / count;
                    mob.setPosition(centre.posX + .5 + Math.cos(angle) * radius, centre.posY + up,
                        centre.posZ + .5 + Math.sin(angle) * radius);
                    if (!world.getCollidingBoundingBoxes(mob, mob.boundingBox).isEmpty()
                            || !world.checkNoEntityCollision(mob.boundingBox) || world.isAnyLiquid(mob.boundingBox)) continue;
                    placed = world.spawnEntityInWorld(mob);
                    if (placed) { spawned++; break; }
                }
            }
        }
        sender.addChatMessage(new ChatComponentTranslation("command.dbesummon.spawned",spawned,count,args[0])
                .appendText(team.isEmpty() ? "" : " [" + team + "]"));
    }
}
