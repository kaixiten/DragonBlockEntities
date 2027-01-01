package com.dragonblockentities.command;

import cpw.mods.fml.common.event.FMLServerStartingEvent;

/** Registers the mod's server commands. */
public final class DbeCommands {

    private DbeCommands() {}

    public static void register(FMLServerStartingEvent event) {
        CommandSummonDbe.refreshNames();
        event.registerServerCommand(new CommandSummonDbe());
        event.registerServerCommand(new CommandDbeAlly());
        event.registerServerCommand(new CommandDbeSquad());
        event.registerServerCommand(new CommandDbeModel());
        event.registerServerCommand(new CommandDbeForm());
    }
}
