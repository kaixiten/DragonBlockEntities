// Authored rotations in the same local axes as the DBE rigs. Negative root Z
// advances the model a few pixels. All world movement is still server owned.
const assert = require("node:assert/strict");

function pose(root, waist, right, left, trailing, leading, head) {
    // Shoulder xyz + elbow pitch and optional elbow yaw. Each knee has its own
    // pivot. Counter-turn the gaze while the hips move under the shoulders.
    const arm = limb => limb.slice(0,3);
    const bend = limb => [limb[3],limb[4] ?? 0,0];
    return {
        root, waist, head:head ?? waist.map((v,i)=>Math.round(-v*[.77,.87,.72][i]) || 0),
        right_arm:arm(right), left_arm:arm(left),
        right_forearm:bend(right), left_forearm:bend(left),
        right_leg:arm(trailing), left_leg:arm(leading),
        right_knee:bend(trailing), left_knee:bend(leading)
    };
}

function timeline(...frames) {
    const bones={};
    let last=-1;
    for (const [t,frame] of frames) {
        assert(t>last);
        last=t;
        for (const [bone,v] of Object.entries(frame)) {
            const kind=bone==="root"?"position":"rotation";
            const track=(bones[bone]??={})[kind]??={};
            track[t.toFixed(3)]=v;
        }
    }
    return {loop:false,animation_length:last,bones};
}

// Both feet spread before contact. The arms compress towards the brow on
// impact, then the hands separate as the defender regains the fighting stance.
const ready=pose([0,0,0],[6,-9,0],[-32,2,13,-85],[-40,12,-12,-74],[-7,0,9,18],[-16,0,-10,25]);
const raise=pose([0,-.42,-.22],[11,-20,2],[-62,-6,13,-71,-19],[-64,23,-12,-83,15],[-13,-7,12,29],[-23,6,-12,36]);
const cover=pose([0,-.68,-.38],[15,-15,1],[-91,-8,9,-84,-36],[-84,24,-7,-94,33],[-17,-8,13,35],[-29,6,-13,44],[-7,15,-3]);
const absorb=pose([0,-1.1,.81],[5,-21,4],[-86,-6,8,-100,-31],[-79,23,-6,-108,26],[-24,-11,14,47],[-34,8,-15,52],[1,19,-5]);
const steady=pose([0,-.88,.32],[11,-18,2],[-90,-9,10,-90,-34],[-82,24,-9,-98,30],[-20,-10,14,41],[-32,7,-14,49],[-3,17,-4]);
const defense={
    guard:timeline([0,ready],[.085,raise],[.215,cover],[.65,cover]),
    guard_hit:timeline([0,cover],[.052,absorb],[.091,absorb],[.16,steady],[.215,cover],[.30,ready])
};

function goku() {
    // A joint pose at each boundary carries the previous follow-through into
    // the next windup, even when Gecko restarts its action controller.
    const coil=pose([.35,-.78,.1],[13,-24,-6],[-53,8,16,-81],[8,15,-24,-69],[-18,-5,9,31],[-38,7,-9,54]);
    const lunge=pose([.42,.74,-2.6],[24,44,8],[26,-24,26,-78],[-112,-44,-3,-4],[-39,4,12,67],[26,-10,-10,21]);
    const float=pose([0,1.15,-1.65],[16,28,6],[-2,-17,22,-87],[-69,-19,-13,-47],[-45,7,9,75],[18,0,-13,27]);
    const draw=pose([-.4,.85,-1.3],[17,33,9],[19,-17,28,-87],[-45,-11,-14,-76],[-12,9,10,40],[-26,-9,-10,51]);
    const cross=pose([-.52,.85,-2.75],[21,-48,-9],[-110,46,4,-4],[11,24,-24,-92],[21,10,10,18],[-50,-8,-11,72]);
    const turn=pose([-.48,.5,-1.25],[15,-28,-11],[-63,21,21,-69],[-7,13,-25,-90],[12,0,8,27],[-43,-12,-13,69]);
    const low=pose([.32,-.7,-1.65],[21,48,13],[7,-21,28,-81],[-82,-39,-29,-45,12],[-19,-8,12,36],[-37,11,-13,50]);
    const lift=pose([.55,.25,-1.15],[7,27,11],[-25,-12,25,-77],[-48,-21,-24,-73],[-33,5,12,84],[-10,-4,-9,20]);
    const knee=pose([.25,1.6,-2.6],[-12,-28,-10],[-35,12,30,-77],[-5,20,-28,-97],[-123,24,9,114],[22,4,-8,17]);
    const tuck=pose([0,.9,-1.55],[7,-21,-6],[-45,12,18,-83],[-23,14,-15,-70],[-62,11,8,87],[6,0,-10,23]);
    const sweep=pose([.38,.66,-2.05],[12,53,11],[18,-19,38,-45],[-102,-47,-16,-14,6],[-43,3,14,67],[6,0,-7,13]);
    const chamber=pose([-.32,1.27,-1.3],[-9,12,14],[4,1,35,-68],[-38,-5,-20,-82],[-85,26,32,103],[10,7,-7,20]);
    const round=pose([-.79,1.5,-2.45],[-26,-64,-20],[44,14,63,-23],[-37,15,-37,-77],[-114,19,13,5],[12,38,-4,16]);
    const pivot=pose([-.58,.81,-1.4],[-9,-43,-14],[25,4,41,-41],[-46,23,-21,-73],[-78,35,18,79],[-6,18,-8,16]);
    const upper=pose([.5,.58,-2.5],[-4,46,6],[11,-13,21,-86],[-109,-39,-11,-35,5],[-31,8,12,56],[3,0,-10,18]);
    const wind=pose([.45,-.92,-.35],[23,35,8],[29,-24,33,-52],[-60,-12,-21,-50],[-24,-13,14,41],[-37,5,-10,52]);
    const drive=pose([-.66,.95,-3.15],[27,-49,-7],[-116,49,3,-4],[33,28,-35,-66],[22,6,10,23],[-43,3,-11,65]);
    const catchStep=pose([-.5,.21,-1.45],[20,-27,-4],[-61,26,11,-51],[-6,22,-23,-87],[5,4,12,16],[-29,6,-13,43]);
    const jab=pose([.31,.22,-2.1],[14,42,6],[-8,-16,26,-105],[-103,-42,-5,-6],[-27,2,13,45],[-12,-8,-10,22]);
    const loadKick=pose([.2,.65,-.87],[-11,14,7],[-11,14,28,-67],[-36,17,-24,-89],[-97,8,11,113],[-4,-16,-8,14]);
    const kick=pose([-.48,1.5,-3.65],[-27,-22,11],[49,12,48,-29],[-34,27,-30,-84],[-111,4,5,5],[11,-27,-8,13]);
    const fold=pose([-.2,.91,-1.8],[-14,-15,7],[21,15,37,-42],[-42,19,-24,-84],[-82,9,9,79],[6,-18,-8,13]);
    const flankWind=pose([.76,-1.15,.62],[18,42,8],[43,-18,30,-46],[-53,0,-30,-51],[11,-13,20,21],[-48,3,-16,58]);
    const flankHit=pose([-.61,.1,-3.25],[15,-55,-11],[-114,51,3,-5],[23,18,-40,-49],[17,-5,19,14],[-30,6,-13,47]);
    // The short hold after each peak belongs to the animation only. The
    // opponent remains free to move, evade, block, or break this chain.
    const pair=(begin,windup,one,transition,load,two,end)=>timeline(
        [0,begin],[.032,windup],[.100,one],[.124,one],[.202,transition],
        [.266,load],[.350,two],[.383,two],[.500,end]);
    return {
        pair_straights:pair(ready,coil,lunge,float,draw,cross,turn),
        pair_hook_cross:pair(turn,coil,low,lift,lift,knee,tuck),
        pair_roundhouse:pair(tuck,turn,sweep,lift,chamber,round,pivot),
        pair_power:pair(pivot,coil,upper,lift,wind,drive,catchStep),
        pair_launch:timeline([0,catchStep],[.032,coil],[.1,jab],[.122,jab],[.211,lift],
            [.283,loadKick],[.35,kick],[.403,kick],[.482,fold],[.6,ready]),
        flank_punch:timeline([0,flankWind],[.051,wind],[.15,flankHit],[.192,flankHit],
            [.27,turn],[.375,catchStep],[.475,ready])
    };
}

// Flight is independent of the melee timings. Keep the silhouette asymmetric
// even at cruising speed, then draw one fist and bend the opposite knee on boost.
// The opener is a left straight. Keep the left elbow back and the right
// fist forward while the hips are still travelling toward the target.
const approach=pose([0,1.12,-.44],[44,-32,-9],
    [-103,28,15,-76,-9],[24,13,-36,-110,13],
    [12,0,13,63],[56,-9,-12,11],[-40,29,6]);

function flight() {
    const bob=(mean,amp,hz=168)=>mean+"+math.sin(query.anim_time*"+hz+")*"+amp;
    const loop=p=>({loop:true,bones:Object.fromEntries(Object.entries(p).map(
        ([bone,values])=>[bone,{[bone==="root"?"position":"rotation"]:values}]))});
    return {
        fly_brace:loop(pose([0,bob(-.48,.11,155),-.35],[14,-24,-6],
            [-70,14,14,-78,-7],[10,15,-29,-90,6],
            [-24,-5,11,36],[-8,8,-12,23],[-11,20,4])),
        fly_ready:loop({...approach,root:[0,bob(1.12,.12,218),-.44]}),
        fly_idle:loop(pose([0,bob(.5,.48,117),0],[bob(8,1.5,117),-12,-2],
            [-28,1,16,-82],[-44,22,-16,-65],[-6,-6,12,27],[-35,11,-11,49],[-6,10,0])),
        fly_fast:loop(pose([0,bob(.73,.3),0],[bob(40,1.8),-11,-3],
            [20,-7,22,-39],[-46,19,-14,-81],[bob(32,3),-1,6,11],[bob(-17,-4),7,-11,54],[-32,9,2])),
        fly_chase:loop(pose([0,bob(1.35,.25,212),0],[bob(69,1.8,212),17,8],
            [bob(-41,3,212),-29,37,-108,10],[17,14,-18,-12],
            [bob(71,2,212),1,7,8],[bob(5,-3,212),-12,-17,83],[bob(-58,-1.6,212),-14,-6]))
    };
}

// Short committed air dashes keep their existing launch and stop timings.
function dashApproach(dash) {
    const brake=pose([0,0,0],[25,-29,-7],[-79,19,16,-84],[16,12,-32,-100],
        [-13,0,14,58],[28,-6,-11,17],[-20,24,6]);
    const settle=pose([0,0,0],[14,-18,-4],[-50,10,15,-81],[0,14,-23,-79],
        [-10,4,7,31],[9,-6,-9,19],[-11,16,3]);
    for (const [bone,track] of Object.entries(dash.bones)) {
        if (!approach[bone] || !track.rotation) continue;
        for (const [time,frame] of [["0.273",approach],["0.335",brake],["0.395",settle]]) {
            assert.ok(track.rotation[time],bone+" "+time);
            track.rotation[time]=frame[bone];
        }
    }
    return dash;
}

// Spin is applied to the whole model by the renderer from the synced cast clock.
// The hands take the weight at tick 5. Elevation peaks at 12. Follow through at 50.
function throws() {
    const load = pose([0,-1.95,.7],[22,24,5],[-41,-12,27,-69],[-53,22,-21,-60],[-28,-13,17,58],[-38,6,-11,55]);
    const grip = pose([0,-1.15,-1.15],[15,0,0],[-98,-16,6,-16],[-98,16,-6,-16],[-19,-7,14,47],[-30,6,-9,39]);
    const lift = pose([0,-.35,-.5],[-6,0,0],[-109,-13,3,-22],[-109,13,-3,-22],[-8,-13,12,22],[-23,11,-12,31]);
    const turn = side => pose([0,-.74,-.85],[-13,4*side,-4*side],
        [-112,-13,5,-9],[-112,15,-5,-9],[-16+16*side,-12,14,30-11*side],[-16-16*side,9,-12,30+11*side]);
    const brace = pose([0,-1.7,-.24],[-21,-13,-9],[-121,-8,8,-12],[-119,14,-5,-11],[-12,-9,18,30],[-43,9,-11,49]);
    const fling = pose([0,-.26,-.98],[-6,14,6],[-101,12,6,-6],[-97,26,-8,-5],[21,3,8,6],[-21,-10,-19,30]);
    const sweep = pose([0,-1.06,-1.6],[26,32,11],[-93,38,34,-13],[-65,32,-52,-17],[28,4,11,9],[-34,9,-14,37]);
    const follow = pose([0,-1.9,-1.3],[34,21,10],[-42,11,28,-18],[12,22,-48,-19],[19,3,14,20],[-48,5,-12,53]);
    const grab = timeline([0,ready],[.12,load],[.25,grip],[.4,grip],[.6,lift],
        ...[.77,.965,1.16,1.355,1.55,1.745,1.94,2.135].map((t,i)=>[t,turn(i%2===0?1:-1)]),
        [2.32,brace],[2.49,fling],[2.585,sweep],[2.725,follow],[2.95,ready]);
    // The renderer tips the entire rig around the captured ankle. Keep the near leg
    // extended as the free knee folds, with a chin tuck and reaching arms like skp.grabbed.
    const struggle = n => pose([0,0,0],[5+3*n,5*n,5*n],
        [-12+11*n,8,98+20*n,-24],[-24-9*n,-9,-93+17*n,-26],
        [-3,2,3,5],[-29-8*n,-9,-17,32+8*n],[37+7*n,-3,7*n]);
    const grabbed = timeline([0,ready],[.12,cover],[.35,struggle(-1)],[.64,struggle(1)],
        [.94,struggle(-1)],[1.25,struggle(1)],[1.57,struggle(-1)],[1.87,struggle(1)],
        [2.08,struggle(-1)],[2.3,struggle(0)]);
    return {grab,grabbed};
}

module.exports={pose,timeline,defense,goku,flight,dashApproach,throws};
