// Broly's hip and shoulder pivots are on separate chains from his legs.
// Key poses are in local degrees, with elbows and knees following the joint XYZ.
function pose(root,waist,head,grabbing,free,rear,lead) {
    // Mirror the entire lead-side chain across the sagittal plane. Pitch
    // and elbow flexion stay fixed, while yaw and roll change sign.
    const turn=([x,y,z])=>[x,-y,-z], hinge=v=>[v[3],0,0];
    return {
        root:[-root[0],root[1],root[2]], waist:turn(waist), head:turn(head),
        left_arm:turn(grabbing), left_forearm:hinge(grabbing),
        right_arm:turn(free), right_forearm:hinge(free),
        left_leg:turn(rear), left_knee:hinge(rear),
        right_leg:turn(lead), right_knee:hinge(lead)
    };
}

// Times are server ticks. World-space travel and the impact choice remain server-side.
function clip(...frames) {
    const bones={};
    for (const [tick,frame] of frames) for (const [name,v] of Object.entries(frame)) {
        const track=(bones[name]??={})[name==='root'?'position':'rotation']??={};
        track[(tick/20).toFixed(3)]=v;
    }
    return {loop:false,animation_length:frames.at(-1)[0]/20,bones};
}

export function brolyRush() {
    const ready=pose([0,0,0],[6,-9,0],[-5,8,0],
        [-32,2,13,-85],[-40,12,-12,-74],[-7,0,9,18],[-16,0,-10,25]);
    const load=pose([0,-1.65,.65],[19,24,9],[-16,-23,-7],
        [-9,-22,32,-107],[-69,-18,-19,-63],[-19,-11,16,57],[-40,10,-14,56]);
    const drive=pose([0,-.65,.12],[38,12,6],[-33,-6,-6],
        [-55,-7,24,-86],[-44,-9,-25,-65],[24,-3,10,35],[-42,13,-13,63]);
    const reach=pose([0,.15,-.7],[26,-12,-3],[-21,14,-3],
        [-104,7,5,-17],[16,8,-20,-27],[31,-4,9,18],[-13,-7,-14,48]);

    // Carry the head in the left palm. Lean from the waist while the
    // shoulder counter-rotates so the wrist stays level throughout the dash.
    const grip=pose([0,-.3,-.8],[18,-17,-5],[-16,21,-6],
        [-103,7,6,-8],[13,9,-21,-22],[29,0,10,19],[-12,-7,-14,35]);
    const extend=pose([0,-.16,-1],[21,-17,-4],[-19,20,-5],
        [-107,7,6,-5],[20,12,-25,-20],[36,-2,8,15],[4,-7,-12,29]);
    const tuck=pose([0,-.43,-.9],[17,-16,-6],[-14,20,-5],
        [-101,8,5,-10],[10,10,-20,-27],[26,0,9,21],[-15,-8,-13,45]);
    const brace=pose([0,-.55,-1],[24,-15,-5],[-19,20,-4],
        [-106,9,8,-11],[9,11,-18,-30],[27,0,12,18],[-12,-8,-11,41]);

    // Curl to the ribs, open the left shoulder out behind the hip, then
    // whip the forearm through. Keep the opposite fist high as a counterweight.
    const curl=pose([0,2.25,-.18],[45,12,6],[-39,-8,-6],
        [20,-16,30,-125],[-82,4,-13,-98],[54,1,10,8],[-8,-9,-14,56]);
    const draw=pose([0,2.65,.24],[41,20,4],[-34,-18,-4],
        [53,7,19,-6],[-84,8,-9,-97],[61,1,11,7],[-18,-8,-14,68]);
    const whip=pose([0,2.63,-.24],[36,2,5],[-30,2,-4],
        [-26,-7,62,-62],[-72,10,-12,-94],[54,1,9,14],[-18,-9,-11,66]);
    const snap=pose([0,2.18,-1.04],[35,-26,-7],[-30,27,-2],
        [-132,9,9,-3],[-60,12,-17,-106],[48,-2,11,9],[-17,-13,-12,60]);
    // Against a wall the elbow instead compresses and the trailing knee folds.
    const push=pose([0,2.05,-1.5],[42,-35,-11],[-34,38,-8],
        [-136,22,5,-3],[-19,13,-26,-92],[53,-2,12,15],[-10,-18,-16,55]);
    const sweep=pose([0,.56,-1.2],[49,-39,-14],[-40,48,-20],
        [-113,30,5,-8],[19,19,-37,-75],[49,-5,11,16],[-34,0,-16,46]);
    const impact=pose([0,1.2,-1.08],[33,-24,-10],[-29,29,-12],
        [-119,16,4,-4],[17,8,-25,-40],[61,-5,11,23],[-21,-14,-19,61]);
    const absorb=pose([0,.76,-1.42],[34,-20,-11],[-29,26,-14],
        [-97,14,12,-31],[0,14,-33,-45],[43,-6,13,31],[-34,-14,-15,60]);
    const recover=pose([0,-.96,-.38],[25,-14,-4],[-20,17,2],
        [-53,12,19,-51],[-11,7,-18,-84],[19,-8,14,27],[-37,9,-12,48]);
    return {
        broly_catch:clip([0,ready],[2.75,load],[4,drive],[5.5,reach],[7,grip],[8,grip]),
        broly_carry:clip([0,grip],[4,extend],[9,tuck],[14,extend],[17,grip],[20,brace]),
        broly_windup:clip([0,tuck],[2,curl],[2.6,curl],[4.8,draw],[5.25,draw],[6.25,whip],[7.5,snap],[8,snap]),
        broly_throw:clip([0,snap],[1,push],[2.25,push],[3.6,sweep],[6,recover],[8,ready]),
        broly_slam:clip([0,grip],[.7,impact],[1.8,absorb],[2.6,absorb],[5,recover],[7,ready])
    };
}
