'use strict';
// Local DBE joint coordinates, in degrees. Each row is [root, waist, right arm,
// left arm, right leg, left leg]. Fourth limb channel bends elbow/knee.
// The mocap-free banks deliberately share the same wire actions and hit ticks.
const assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path');
const {pose:p,timeline}=require('./combat-poses.cjs');
const out=path.resolve(__dirname,'../../models/resources/assets/dragonblockentities/animations');

function mirror(frame) {
    const r={};
    for(const [name,[x,y,z]] of Object.entries(frame)){
        const other=name.replace(/^(left|right)_/,m=>m==='left_'?'right_':'left_');
        r[other]=name==='root'?[-x,y,z]:[x,-y,-z];
    }
    return r;
}

// Feet stay separated while the rear shoulder sweeps past the chest.
const heavy={
    rest:p([0,-.5,0],[10,-8,0],[-10,2,38,-44],[-16,9,-36,-50],[-17,0,19,36],[-22,0,-18,38]),
    load:p([.6,-1,.4],[19,38,9],[34,-8,56,-69],[-46,-11,-23,-53],[-30,3,18,54],[-14,6,-21,28]),
    strike:p([-.5,-.3,-2.4],[27,-42,-15],[-112,38,21,-17,-12],[27,8,-50,-40],[9,2,17,19],[-37,7,-18,63]),
    hook:p([-.9,-.87,-2],[20,-56,-21],[-90,38,49,-44,-32],[15,15,-35,-42],[-15,0,24,31],[-29,10,-18,53]),
    chamber:p([0,.2,-.3],[-9,7,1],[-149,0,35,-59],[-151,0,-35,-58],[-13,-5,17,30],[-17,4,-16,35]),
    crush:p([0,-1.7,-2.9],[39,0,0],[-104,9,11,-10],[-104,-9,-11,-10],[-38,-4,17,67],[-38,4,-17,67]),
    rise:p([-.32,1,-2.6],[1,-34,8],[-109,32,8,-55],[22,0,-40,-58],[-20,0,23,37],[10,0,-18,22]),
    release:p([0,.2,-2.9],[-16,-14,0],[24,9,43,-34],[-9,13,-30,-52],[-94,8,15,7],[-16,0,-12,31])
};
// Low spring into a tucked knee, with the free arm sweeping back on the crossing blow.
const burst={
    rest:p([0,0,0],[12,-21,1],[-54,15,11,-72],[-34,12,-15,-96],[-7,4,9,21],[-24,-5,-9,47]),
    load:p([.2,-1.3,-.24],[32,18,-7],[31,1,34,-78],[-46,-9,-18,-79],[-32,7,10,62],[-53,-4,-11,82]),
    strike:p([-.52,1.03,-3.3],[30,-40,-7],[-120,38,3,-4],[40,13,-40,-24],[18,4,11,44],[-69,-8,-12,86]),
    hook:p([.28,-.86,-2.4],[31,-36,6],[-87,35,12,-34],[-6,11,-28,-95],[-26,4,13,41],[-48,4,-8,82]),
    chamber:p([.11,.91,-1.2],[-1,23,12],[-51,-9,22,-85],[-60,-13,-16,-78],[-86,4,16,123],[15,9,-6,28]),
    crush:p([-.34,1.86,-2.95],[-14,-38,-13],[17,15,42,-63],[-46,23,-16,-75],[-132,20,11,113],[25,0,-5,32]),
    rise:p([-.43,1.95,-2.58],[-8,-33,4],[-128,30,3,-29],[25,12,-28,-30],[-43,10,10,86],[34,0,-9,12]),
    release:p([-.41,1.9,-3.6],[-25,-17,16],[44,9,46,-23],[-39,18,-14,-93],[-121,14,11,5],[34,5,-8,28])
};
// Head stays behind the supporting hip. Chamber high, change kicking leg at the hip.
const kicks={
    rest:p([0,.2,0],[2,-19,0],[-49,14,18,-79],[-32,9,-12,-86],[-9,0,10,19],[-23,6,-11,32]),
    load:p([.33,.45,-.39],[9,26,13],[9,-5,22,-90],[-68,-16,-14,-56],[-33,10,18,57],[-8,-4,-8,22]),
    strike:p([-.48,.7,-2.29],[15,-56,-5],[-107,53,9,-4],[10,22,-31,-91],[14,0,14,14],[-26,5,-9,39]),
    hook:p([-.31,.62,-1.92],[-18,-20,14],[-18,26,39,-74],[-38,7,-8,-88],[-82,12,27,8],[-9,4,-8,17]),
    chamber:p([-.19,1,-.48],[-11,25,21],[-31,-8,36,-59],[-53,9,-23,-62],[-97,27,41,119],[-3,7,-10,18]),
    crush:p([-.69,1.54,-2.44],[-23,-59,-27],[47,33,69,-21],[-58,17,-34,-56],[-117,20,17,5],[19,33,-2,12]),
    rise:p([0,1.24,-1.8],[-22,5,5],[18,1,29,-83],[-17,1,-36,-74],[-136,0,8,12],[14,5,-6,28]),
    release:p([-.69,1.38,-3.4],[-28,-34,14],[33,14,54,-34],[-25,12,-34,-74],[-105,15,6,4],[21,16,-8,19])
};
// Narrow base, shoulder slip, elbow close to ribs, then a sharp one-hand check.
const counter={
    rest:p([0,0,0],[1,25,0],[-61,-15,7,-41],[-7,0,-7,-26],[-7,0,8,15],[-4,-4,-6,10]),
    load:p([-.89,-.18,.62],[-5,41,-16],[-28,-8,9,-88],[-47,-31,-8,-54],[-12,8,6,24],[-7,0,-10,14]),
    strike:p([.2,0,-1.67],[4,-35,-4],[-94,34,3,-2],[-2,3,-5,-22],[-7,0,9,15],[-10,-6,-9,14]),
    hook:p([-.63,-.49,-1.56],[14,-45,12],[-80,38,6,-18],[-39,16,-7,-87],[-10,-3,8,19],[-21,5,-8,32]),
    chamber:p([.62,.29,.52],[-8,14,9],[-55,18,4,-86,-22],[-67,-18,-5,-71,19],[-5,0,7,11],[-15,0,-6,24]),
    crush:p([0,-.15,-2.08],[9,-3,0],[-95,14,3,-10],[-96,-14,-4,-8],[-18,0,7,33],[3,0,-9,7]),
    rise:p([-.26,.3,-1.65],[-5,-29,3],[-110,28,9,-16],[-2,8,-16,-64],[-2,1,9,8],[-7,3,-7,11]),
    release:p([.25,.32,-1.97],[-16,14,0],[-50,3,14,-85],[-39,9,-16,-76],[-101,-8,4,4],[-2,3,-5,8])
};

// The upper and lower halves of these rigs share a pivot. Load the
// shoulders over planted feet rather than raising both knees in flight.
function planted(hips,spread) {
    return (pitch,yaw,roll,r,l,drop=0,shift=0,knee=8)=>{
        const s=spread, half=Math.round(knee/2);
        return p([shift,-drop,-drop*.65],[pitch,yaw,roll],r,l,
            [-half,-3,s,knee],[-half,3,-s,knee],[-Math.round(.62*pitch)+hips,-Math.round(.78*yaw),-roll]);
    };
}
// Squared shoulders, separated hinge beats, no wrist or spine flourish.
const m=planted(1,6);
const machine={
    rest:m(0,0,0,[0,0,10,-14],[0,0,-10,-14]),
    load:m(0,23,0,[15,0,9,-90],[-59,-20,-9,-14]),
    strike:m(8,-18,0,[-90,18,6,-3],[0,0,-9,-86],.24),
    hook:m(5,-32,0,[-64,25,25,-27],[-24,0,-16,-65],.4),
    chamber:m(0,0,0,[-31,0,15,-89],[-31,0,-15,-89]),
    crush:m(14,0,0,[-82,0,9,-5],[-82,0,-9,-5],.6,0,17),
    rise:m(0,-17,0,[-112,13,6,-6],[0,0,-11,-26]),
    release:m(19,0,0,[-110,12,3,-4],[-110,-12,-3,-4],.43)
};
// Biarra: retract both pistons parallel to the chest; fire one side
// while the other slides home, then lock both elbows at full reach.
const b=planted(0,13);
const press={
    rest:b(4,0,0,[-18,4,22,-70],[-18,-4,-22,-70],.25),
    load:b(11,12,4,[13,-9,31,-99],[-77,-8,-19,-27],.64,.24,21),
    strike:b(16,-9,-4,[-105,8,10,-3],[12,0,-26,-104],.72,-.24,23),
    hook:b(20,-24,-3,[-74,21,39,-39,-21],[-24,-4,-39,-68],.92,-.6,24),
    chamber:b(4,0,0,[15,0,38,-114],[15,0,-38,-114],.62,0,22),
    crush:b(21,0,0,[-101,10,5,-4],[-101,-10,-5,-4],1.04,0,25),
    rise:b(3,-18,2,[-111,18,10,-24],[11,0,-32,-92],.2),
    release:b(3,0,0,[-113,8,14,-4],[-113,-8,-14,-4],.33)
};
// Anilaza: the arm coils above the shoulder before dropping past the
// opposite knee. Large native voxel units make translation a small accent.
const a=planted(18,13);
const titan={
    rest:a(11,0,0,[4,0,28,-17],[4,0,-28,-17],.2),
    load:a(7,38,14,[-155,0,52,-44],[-15,-27,-26,-17],.5,1,16),
    strike:a(41,-36,-21,[-78,33,6,-5],[41,16,-50,-26],1.52,-1.6,26),
    hook:a(34,-56,-18,[-82,29,44,-20,-17],[24,18,-67,-25],1.35,-1.5,23),
    chamber:a(-4,0,0,[-157,7,26,-50],[-157,-7,-26,-50],0,0,5),
    crush:a(51,0,0,[-81,12,3,-6],[-81,-12,-3,-6],2.4,0,39),
    rise:a(19,-40,12,[-93,33,16,-24],[18,0,-43,-23],.4,-1.2,15),
    release:a(26,0,0,[-94,12,10,-6],[-94,-12,-10,-6],.4,0,16)
};
// Great apes keep a low, wide crouch and rake across the centreline.
const g=planted(15,22);
const ape={
    rest:g(20,6,0,[-14,8,39,-34],[-21,-9,-40,-34],1,0,32),
    load:g(13,48,12,[21,-14,91,-27],[-43,-16,-32,-49],1.15,1.1,37),
    strike:g(34,-49,-19,[-77,42,28,-20,-18],[25,16,-58,-21],1.68,-1.4,41),
    hook:g(41,-38,-21,[-65,28,12,-21],[-8,0,-73,-16],1.89,-.92,42),
    chamber:g(8,0,0,[-117,2,78,-44],[-117,-2,-78,-44],.45,0,18),
    crush:g(43,0,0,[-73,16,10,-7],[-73,-16,-10,-7],2.11,0,47),
    rise:g(16,-37,-4,[-92,35,25,-37],[7,10,-63,-29],.57,-.75,19),
    release:g(21,0,0,[-99,26,22,-16],[-99,-26,-22,-16],.62,0,24)
};
// Giant Namekians keep the chin down, parry with the near hand, and
// extend the far palm diagonally down rather than throwing head-height kicks.
const n=planted(14,11);
const reach={
    rest:n(8,23,0,[-55,-19,19,-37],[-18,13,-16,-69],.22,0,16),
    load:n(13,40,9,[8,1,27,-100],[-60,-32,-12,-31],.48,.24,20),
    strike:n(28,-35,-9,[-83,32,4,-3],[-13,14,-21,-91],.87,-.38,26),
    hook:n(24,-51,-13,[-72,44,27,-22,-24],[-51,8,-27,-66],.6,-.43,23),
    chamber:n(9,8,0,[-43,9,17,-91,-20],[-52,-5,-18,-83,21],.52,0,21),
    crush:n(32,0,0,[-81,14,6,-4],[-81,-14,-6,-4],1.12,0,31),
    rise:n(18,-36,5,[-89,32,8,-11],[-24,5,-19,-88],.31,-.24,15),
    release:n(15,0,0,[-91,12,3,-5],[-91,-12,-3,-5],.35,0,15)
};

const banks={
 // Each word is one contact. Capitals use the opposite side. Rush chains
 // carry the recovery of pair N into the first pose of pair N+1.
 // S straight, H hook, C signature, R rising, F finisher.
 heavy:   [heavy,  'Hs Sh hC Hr SF',.046,.055],
 burst:   [burst,  'sH hc Sr Cs hF',.033,.021],
 kicks:   [kicks,  'Sh cS Hc rS HF',.037,.029],
 counter: [counter,'sS hR Sc sH rF',.047,.032],
 machine: [machine,'Ss Hs SH sC SF',.060,.062],
 press:   [press,  'sS sC Hh Cs CF',.055,.047],
 titan:   [titan,  'Sh sC hH Sr CF',.038,.064],
 ape:     [ape,    'Hh Sh HC hR SF',.034,.058],
 reach:   [reach,  'sH hS Ss rC hF',.043,.042]
};
const ids=['pair_straights','pair_hook_cross','pair_roundhouse','pair_power','pair_launch'];
function clips([set,order,tell,hold]) {
    const {rest,load,chamber,strike,hook,rise,crush,release}=set;
    const hits={s:strike,h:hook,r:rise,c:crush,f:release};
    const pose=(code,wind=false)=>{
        const k=code.toLowerCase();
        const side=wind?(k==='c'||k==='f'?chamber:load):hits[k];
        return k===code?side:mirror(side);
    };
    const data={};
    let start=rest;
    order.split(' ').forEach(([one,two],i)=>{
        const last=i===4, hit1=pose(one), hit2=pose(two), prep=pose(two,true);
        // Stagger the shoulder switch. The machine holds its fully indexed
        // angles while the living fighters pass through a moving guard.
        const recover=last?rest:pose(one,true);
        const passing=set===machine?prep:rest;
        data[ids[i]]=timeline([0,start],[tell,pose(one,true)],[.10,hit1],[.10+hold,hit1],
            [.207,passing],[.226+tell,prep],[.35,hit2],[.35+hold,hit2],
            ...last?[[.49,chamber],[.60,rest]]:[[.5,recover]]);
        start=recover;
    });
    const single=(code,contact=.15,end=.45)=>timeline([0,rest],[tell,pose(code,true)],
        [contact,pose(code)],[contact+hold,pose(code)],[end,rest]);
    Object.assign(data,{
        lead_jab:single('S'), cross_punch:single('s'), rush_jabs:single(order[0]),
        rush_kick:single('f'), push_kick:single('f',.25,.58), flank_punch:single('h'),
        combo1:single(order[1],.20,.39), combo2:single('c',.20,.44),
        body_hook:single('H'),burst_hook:single('h'),drive_punch:single('s',.25,.56),
        turn_kick:single('F',.20),uppercut:single('r',.25,.62),power_punch:single('c',.30,.62),
        air_hammer:single('C',.30,.7)
    });
    // Low Sweep (5 ticks) and Flying Punch (8) are also dispatched by
    // SkillRegistry. Avoid a switch to a humanoid kick during a giant combo.
    const planted = [machine,press,titan,ape,reach].includes(set);
    const sweep = structuredClone(hook);
    sweep.root[1]-=planted?.7:1.9;
    sweep.waist[0]+=planted?14:9;
    if(planted){
        sweep.right_arm[0]+=19;
        sweep.left_knee[0]+=10;
    }else{
        sweep.right_leg=[-62,35,58];
        sweep.right_knee=[7,0,0];
        sweep.left_leg=[-29,4,-13];
        sweep.left_knee=[55,0,0];
    }
    const flying=structuredClone(set===press||set===titan?release:strike);
    flying.waist[0]+=planted?7:16;
    flying.root[2]-=.82;
    flying.right_arm[0]-=planted?7:16;
    if(!planted){
        flying.right_leg=[21,-8,14];
        flying.left_leg=[-15,12,-16];
        flying.left_knee=[56,0,0];
    }
    data.low_sweep=timeline([0,rest],[.12,load],[.25,sweep],[.25+hold,sweep],[.45,mirror(chamber)],[.65,rest]);
    data.flight_punch=timeline([0,rest],[.12,chamber],[.28,load],[.4,flying],[.4+hold,flying],[.63,chamber],[.86,rest]);
    return data;
}
const samples=new Map();
for(const [style,bank] of Object.entries(banks)) {
    const animations=clips(bank);
    for(const [name,{bones,animation_length:len}] of Object.entries(animations)) {
        assert.equal(Object.keys(bones).length,11);
        for(const [bone,track] of Object.entries(bones)){
            const keys=track.rotation||track.position;
            assert(keys['0.000'] && keys[len.toFixed(3)]);
            for(const v of Object.values(keys))assert(v.length===3 && v.every(Number.isFinite));
            const index=ids.indexOf(name);
            if(index<0)continue;
            assert(keys['0.100'] && keys['0.350']);
            const next=animations[ids[(index+1)%5]].bones[bone];
            assert.deepEqual(keys[len.toFixed(3)],(next.rotation||next.position)['0.000']);
        }
        if(ids.includes(name)){
            if(!samples.has(name))samples.set(name,new Set());
            samples.get(name).add(JSON.stringify(Object.values(bones).map(t=>(t.rotation||t.position)['0.350'])));
        }
    }
    const f=path.join(out,'melee_'+style+'.animation.json');
    const bytes=JSON.stringify({format_version:'1.8.0',animations})+'\n';
    if(process.argv.includes('--check')) assert.equal(fs.readFileSync(f,'utf8'),bytes,f);
    else if(!fs.existsSync(f)||fs.readFileSync(f,'utf8')!==bytes)fs.writeFileSync(f,bytes);
}
for(const [name,poses] of samples)assert.equal(poses.size,Object.keys(banks).length,name);
console.log(Object.keys(banks).length+' melee sets checked, all pair contacts distinct and linked.');
