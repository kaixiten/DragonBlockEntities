package com.dragonblockentities.entity;

import java.util.ArrayDeque;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.nbt.NBTTagCompound;

/** Client mailbox. Netty delivers immutable payloads, only the GUI consumes them.
 * A page owns at most one read and one action. Closing invalidates both tickets. */
final class PartyInbox {
    private static final AtomicInteger NEXT = new AtomicInteger();
    private static final long TIMEOUT = TimeUnit.SECONDS.toNanos(10);
    private static final int LEGACY_LIMIT = 8;
    private final ArrayDeque<NBTTagCompound> results = new ArrayDeque<>();
    private String key;
    private int read, action;
    private long deadline;
    private NBTTagCompound latest;
    private boolean closed, dirty;

    synchronized void open(String recruitKey) {
        close();
        closed = false;
        key = recruitKey;
    }

    synchronized void close() {
        closed = true;
        read = action = 0;
        results.clear();
        latest = null;
        dirty = false;
    }

    synchronized boolean busy() {
        return action != 0 || !results.isEmpty();
    }

    synchronized int begin(boolean submit) {
        if (closed) return 0;
        long now = System.nanoTime();
        // Retry reads only. A command that timed out must never be automatically repeated.
        if (now - deadline >= 0) read = action = 0;
        if (busy() || !submit && read != 0) return 0;
        int id = NEXT.updateAndGet(n -> n == Integer.MAX_VALUE ? 1 : n + 1);
        if (submit) action = id;
        else read = id;
        deadline = now + TIMEOUT;
        return id;
    }

    synchronized void receive(NBTTagCompound packet) {
        if (closed || key != null && !key.equals(packet.getString("recruitKey"))) return;
        int id = packet.getInteger("dbeRequest");
        if (id != 0 && id != read && id != action) return;
        boolean result = id != 0 ? id == action : packet.getBoolean("joined")
                || !packet.getString("message").isEmpty() || action != 0 && packet.hasKey("recruitKey");
        if (result) {
            // A reply already includes the post-action state. Invalidate an older in-flight read.
            action = read = 0;
            if (results.size() == LEGACY_LIMIT) results.removeFirst();
            results.addLast(packet);
        } else read = 0;
        if (!packet.getBoolean("dbeBusy")) latest = packet;
        dirty = true;
    }

    synchronized NBTTagCompound poll() {
        if (!dirty && results.isEmpty()) return null;
        dirty = false;
        NBTTagCompound event = results.pollFirst();
        if (event == null) return latest;
        // Overlay only transient feedback on the freshest snapshot. Do not replace
        // newer cooldowns, balances, slot tokens or availability with an old reply.
        NBTTagCompound out = latest == null ? new NBTTagCompound() : (NBTTagCompound)latest.copy();
        out.setString("message", event.getString("message"));
        out.setBoolean("joined", event.getBoolean("joined"));
        if (event.hasKey("recruitKey")) out.setString("recruitKey", event.getString("recruitKey"));
        if (event.hasKey("status")) out.setString("dbeResult", event.getString("status"));
        return out;
    }
}
