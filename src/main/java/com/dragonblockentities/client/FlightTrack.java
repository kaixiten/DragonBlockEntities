package com.dragonblockentities.client;

import java.util.Map;
import java.util.WeakHashMap;
import com.dragonblockentities.entity.DbeMobEntity;
import com.dragonblockentities.entity.FlightFrame;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.entity.Entity;

/** Render-only interpolation for both native fighters and NPC+ hosts.
 * No client entity position, hit box, yaw or server combat state is changed. */
public final class FlightTrack {
    private static final Map<Entity, FlightTrack> paths = new WeakHashMap<>();
    private FlightFrame latest;
    private double start, span, deadline, limit;
    private double fx, fy, fz, rx, ry, rz;
    public double x, y, z;
    boolean approaching;

    @SubscribeEvent public void frame(TickEvent.RenderTickEvent event) {
        if (event.phase != TickEvent.Phase.START) return;
        Minecraft mc = Minecraft.getMinecraft();
        Entity player = mc.thePlayer;
        if (player == null || mc.theWorld == null) {
            if (!paths.isEmpty()) paths.clear();
            while (FlightFrame.poll() != null) { /* discard the previous world */ }
            return;
        }
        double time = player.ticksExisted + (double)event.renderTickTime;
        for (FlightFrame f; (f = FlightFrame.poll()) != null; ) {
            if (f.dimension != player.dimension || f.player != player.getEntityId()) continue;
            Entity actor = mc.theWorld.getEntityByID(f.id);
            if (actor != null && !actor.isDead)
                paths.computeIfAbsent(actor, ignored -> new FlightTrack()).accept(f,time);
        }
        if (!paths.isEmpty()) paths.entrySet().removeIf(entry -> {
            Entity body = entry.getKey();
            double age = time-entry.getValue().start;
            return body == null || body.isDead || body.worldObj != mc.theWorld || age < -1 || age >= 10;
        });
    }

    private static double clamp(double d) { return Math.max(0,Math.min(1,d)); }
    private double phase(double t) {
        return Math.max(0, Math.min(limit, (t-start)/span));
    }

    private void accept(FlightFrame f, double time) {
        // Buffer up to 30 ms more only while closing from a distance. Fade it out
        // before contact so a nearby fighter still meets the player on time.
        double gap=Math.sqrt(f.dx*f.dx+f.dy*f.dy+f.dz*f.dz);
        double far=clamp((gap-3)/8);
        double delay=1+.6*far;
        int steps = latest == null ? 0 : f.tick-latest.tick;
        if (latest == null || steps < 1 || steps > 7 || time-start > 8
                || Math.abs(f.x-latest.x)+Math.abs(f.y-latest.y)+Math.abs(f.z-latest.z) > 14) {
            fx=f.x; fy=f.y; fz=f.z;
            rx=f.dx; ry=f.dy; rz=f.dz;
            deadline=time+delay;
        } else {
            double a=phase(time), b=Math.min(1,a);
            fx+=(latest.x-fx)*a; fy+=(latest.y-fy)*a; fz+=(latest.z-fz)*a;
            rx+=(latest.dx-rx)*b; ry+=(latest.dy-ry)*b; rz+=(latest.dz-rz)*b;
            // Keep a deadline per server tick. Assigning the same deadline to
            // two samples in one frame made the actor sprint, then freeze.
            double drift=deadline+steps-(time+delay);
            // Far away, absorb delivery jitter gradually. Settle back to a
            // single tick quickly at melee range. Large gaps start fresh.
            double correction=Math.abs(drift)<2.1 ? drift*(.44+.48*far) : 0;
            deadline=time+Math.max(.48, Math.min(3.1,delay+correction));
        }
        span=deadline-time;
        // Never extrapolate over a full block, even for a large stride.
        double distance=Math.sqrt((f.x-fx)*(f.x-fx)+(f.y-fy)*(f.y-fy)+(f.z-fz)*(f.z-fz));
        double carry=(.28+.18*far)/Math.max(.6,span);
        limit=1+Math.min(carry,1/Math.max(1,distance));
        start=time;
        latest=f;
    }

    public static FlightTrack display(Entity body, DbeMobEntity fighter,
                                      double x, double y, double z, float partial) {
        FlightTrack o=paths.get(body);
        if (o==null) return null;
        Entity player=Minecraft.getMinecraft().thePlayer;
        if (player==null || o.latest.player!=player.getEntityId() || !fighter.flyingPose()
                || !fighter.usesFlightTrack()) {
            paths.remove(body);
            return null;
        }
        double t=player.ticksExisted+(double)partial;
        double a=o.phase(t), b=Math.min(1,a);
        FlightFrame f=o.latest;
        double cx=o.fx+(f.x-o.fx)*a, cy=o.fy+(f.y-o.fy)*a, cz=o.fz+(f.z-o.fz)*a;
        double dx=o.rx+(f.dx-o.rx)*b, dy=o.ry+(f.dy-o.ry)*b, dz=o.rz+(f.dz-o.rz)*b;
        double weight=clamp((9-Math.sqrt(dx*dx+dy*dy+dz*dz))/5);
        if (weight>0) {
            double ex=player.lastTickPosX+(player.posX-player.lastTickPosX)*partial+dx-cx;
            double ey=player.lastTickPosY+(player.posY-player.lastTickPosY)*partial-player.yOffset+dy-cy;
            double ez=player.lastTickPosZ+(player.posZ-player.lastTickPosZ)*partial+dz-cz;
            weight *= weight*(3-2*weight);
            double error=ex*ex+ey*ey+ez*ez;
            if (error>9) weight*=3/Math.sqrt(error);
            cx+=ex*weight; cy+=ey*weight; cz+=ez*weight;
        }
        cx-=RenderManager.renderPosX; cy-=RenderManager.renderPosY; cz-=RenderManager.renderPosZ;
        if (Math.abs(cx-x)+Math.abs(cy-y)+Math.abs(cz-z)>18) return null;
        double blend=clamp((10-(t-o.start))/4);
        o.x=x+(cx-x)*blend; o.y=y+(cy-y)*blend; o.z=z+(cz-z)*blend;
        // A new punch can arrive with the endpoint while its approach is still
        // being drawn. Keep the last fraction of this step in the flight pose.
        o.approaching = t-o.start < 1.5 && dx*dx+dy*dy+dz*dz > 2.75*2.75
                && f.dx*f.dx+f.dy*f.dy+f.dz*f.dz <= 2.76*2.76;
        return o;
    }
}
