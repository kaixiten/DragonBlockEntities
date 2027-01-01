package com.dragonblockentities.party;

import com.dragonblockentities.roster.LegacyLookMapping;
import java.util.UUID;
import net.minecraft.nbt.NBTTagCompound;

/**
 * DBEParties.dat keeps the original leaders/UUID/slot layout. Version 0 had no markers.
 * Convert only known appearance IDs, never infer an absent spawn key from a visible form.
 */
public final class PartyStorage {
    public static final int SLOTS = 4;
    private static final String PARTY = "DbePartyDataVersion";
    private static final String MEMBER = "DbeCompanionDataVersion";
    private static final int PARTY_VERSION = 1, MEMBER_VERSION = 1;
    private NBTTagCompound leaders = new NBTTagCompound();
    private NBTTagCompound extra = new NBTTagCompound();
    private int version = PARTY_VERSION;

    public NBTTagCompound row(UUID owner) { return leaders.getCompoundTag(owner.toString()); }
    public void put(UUID owner, NBTTagCompound row) { leaders.setTag(owner.toString(), row); }

    public void read(NBTTagCompound input) {
        leaders = input.getCompoundTag("leaders");
        extra = new NBTTagCompound();
        for (String key : input.func_150296_c()) {
            if (!key.equals("leaders") && !key.equals(PARTY)) extra.setTag(key, input.getTag(key));
        }
        version = input.getInteger(PARTY);
        if (version < 1) {
            for (String id : leaders.func_150296_c()) {
                if (!leaders.hasKey(id, 10) || !ownerKey(id)) continue;
                NBTTagCompound party = leaders.getCompoundTag(id);
                for (int slot = 1; slot <= SLOTS; slot++) {
                    String number = Integer.toString(slot);
                    if (party.hasKey(number, 10)) migrateEntry(party.getCompoundTag(number));
                }
            }
            version = 1;
        }
    }

    private static boolean ownerKey(String key) {
        if (key.length() != 36) return false;
        try {
            return UUID.fromString(key).toString().equalsIgnoreCase(key);
        } catch (IllegalArgumentException malformed) {
            return false;
        }
    }

    private static void migrateEntry(NBTTagCompound entry) {
        if (!entry.hasKey("key", 8) || companionVersion(entry) > MEMBER_VERSION) return;
        migrateKey(entry, "key");
        migrateKey(entry, "DbeForm");
        migrateKey(entry, "DbeStoryBase");
        migrateKey(entry, "DbeSpawnKey");
        if (entry.hasKey("DbeXp", 99)) markCompanion(entry, 0);
    }

    private static void migrateKey(NBTTagCompound entry, String field) {
        if (!entry.hasKey(field, 8)) return;
        String old = entry.getString(field);
        String current = LegacyLookMapping.saved(old);
        if (!old.equals(current)) entry.setString(field, current);
    }

    public void write(NBTTagCompound output) {
        for (String key : extra.func_150296_c()) output.setTag(key, extra.getTag(key));
        output.setInteger(PARTY, version);
        output.setTag("leaders", leaders);
    }

    public static int companionVersion(NBTTagCompound tag) { return tag.getInteger(MEMBER); }

    public static void markCompanion(NBTTagCompound tag, int loadedVersion) {
        tag.setInteger(MEMBER, Math.max(loadedVersion, MEMBER_VERSION));
    }

    /** Entity NBT is loaded independently from the overworld index, including across dimensions. */
    public static String savedForm(NBTTagCompound tag, String field) {
        String value = tag.getString(field);
        return companionVersion(tag) > MEMBER_VERSION ? value : LegacyLookMapping.saved(value);
    }
}
