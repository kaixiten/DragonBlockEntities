package com.dragonblockentities.entity;

import net.minecraft.util.Vec3;

/** An extending channel retains its old path as the tip bends. Three immutable
 * instructions are enough for both collision and rendering, even for late trackers. */
final class WavePath {
    static final float STEP = 4.8F;
    private static final int SEGMENTS = (int)Math.ceil(DbeKiWave.MAX_RANGE / STEP);
    private final Vec3[] dir = new Vec3[SEGMENTS], point = new Vec3[SEGMENTS+1];
    private final Vec3 start;
    private int count, next;
    private final float stride;
    WavePath(Vec3 launch,float step) {
        stride=step;
        start = launch;
        point[0] = Vec3.createVectorHelper(0,0,0);
        fill(0,launch,launch);
    }
    private void fill(int at,Vec3 from,Vec3 desired) {
        for (int i=at;i<SEGMENTS;i++) {
            Vec3 v=dir[i]=i-at<KiGuidance.DURATION ? KiGuidance.sample(from,desired,i-at+1) : dir[i-1];
            point[i+1]=point[i].addVector(v.xCoord*stride,v.yCoord*stride,v.zCoord*stride);
        }
    }
    boolean available(float length) {
        return count<KiGuidance.LIMIT && length + .001 >= next*stride && length<DbeKiWave.MAX_RANGE;
    }
    // 4 bits for the starting segment, 14 each for azimuth and elevation.
    int encode(float length,Vec3 desired) {
        int index = Math.round(length/stride);
        int yaw = (int)Math.round(Math.atan2(desired.xCoord,desired.zCoord)*8192/Math.PI);
        int pitch = (int)Math.round(Math.asin(Math.max(-1,Math.min(1,desired.yCoord)))*16382/Math.PI);
        return ((index+1)<<28) | ((yaw&16383)<<14) | (pitch&16383);
    }
    int size() { return count; }
    void append(int order) {
        int idx=(order>>>28)-1;
        if(count>=KiGuidance.LIMIT || idx<next || idx>=SEGMENTS) return;
        double yaw=(order<<4>>18)*Math.PI/8192, pitch=(order<<18>>18)*Math.PI/16382;
        Vec3 aim = Vec3.createVectorHelper(Math.sin(yaw)*Math.cos(pitch),Math.sin(pitch),Math.cos(yaw)*Math.cos(pitch));
        fill(idx,idx==0?start:dir[idx-1],aim);
        count++;
        next=idx+KiGuidance.DURATION;
    }
    int index(double distance) { return Math.min(SEGMENTS-1, Math.max(0,(int)(distance/stride))); }
    Vec3 direction(int i) { return dir[i]; }
    Vec3 offset(double distance) {
        int i=index(distance);
        double t=distance-i*stride;
        Vec3 d=dir[i];
        return point[i].addVector(d.xCoord*t,d.yCoord*t,d.zCoord*t);
    }
}
