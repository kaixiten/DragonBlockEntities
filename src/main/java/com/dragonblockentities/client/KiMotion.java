package com.dragonblockentities.client;

/** Per-entity jaw motion. Times are client ticks including the render fraction.
 * A repeated watcher sample must not restart an opening or a closing stroke. */
final class KiMotion {
    static final int CHARGE=1, SHOT=2, PRESS=3;
    private int mode, skill, lastAge;
    private float lastTime, cursor, aperture;

    void reset() { mode=0; aperture=0; }

    int sample(int next, int id, float time, int age, int duration, boolean quick, float pressure) {
        float dt=time-lastTime;
        boolean fresh=mode!=next || skill!=id || dt<0 || dt>6 || age+3<lastAge;
        float stamp=Math.max(0,age)+time-(float)Math.floor(time);
        if(fresh) cursor=stamp;
        else {
            // Interpolate through a two-tick packet gap. Hold if the server
            // actually stalls, then converge without reversing the animation.
            float predicted=Math.min(age+1.8F,cursor+dt);
            cursor=Math.max(cursor,Math.min(cursor+1.65F*dt,Math.max(predicted,stamp)));
        }
        float target;
        if(next==CHARGE) {
            float lead=Math.min(duration,Math.min(30,Math.max(12,duration-7)));
            float in=cursor-(duration-lead);
            target=in<0?0:1+2*smooth(in/Math.min(3,Math.max(1,duration*.35F)));
        } else if(next==SHOT) {
            float length=Math.max(4,duration);
            float peak=quick?6:10;
            float rise=quick?1.4F:Math.min(3.3F,length*.27F);
            float fall=quick?3.2F:Math.min(7.5F,length*.42F);
            float start=length-fall-1;
            if(cursor<rise) target=3+(peak-3)*smooth((cursor+.45F)/rise);
            else if(cursor<start) {
                float t=(cursor-rise)/Math.max(1,start-rise);
                target=peak-(quick?0:1.5F*smooth(t));
            } else {
                float from=quick?peak:peak-1.5F;
                target=from-(from-1)*smooth((cursor-start)/fall);
            }
        } else {
            // Action duration is frozen in a clash. Ease strain using local time.
            target=7.8F-2.6F*pressure+.8F*(float)Math.sin(time*.32F);
        }
        if(!fresh || (next==PRESS && mode!=0) || (next==SHOT && mode==CHARGE && skill==id && age<=4 && dt<=6)) {
            // A beam's first render can stall the entire client for 2-3 ticks.
            // Deliver the missing in-betweens on subsequent draws.
            float limit=Math.min(2F,Math.max(0,dt)*(next==PRESS?.95F:3.0F));
            aperture+=Math.max(-limit, Math.min(limit,target-aperture));
        } else aperture=target;
        mode=next; skill=id; lastTime=time; lastAge=age;
        return Math.max(0,Math.min(10,Math.round(aperture)));
    }

    private static float smooth(float n) {
        n=Math.min(1,Math.max(0,n));
        return n*n*(3-2*n);
    }
}
