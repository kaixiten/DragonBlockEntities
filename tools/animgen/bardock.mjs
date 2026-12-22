// Masked Bardock. Lean back into the raised orb, then roll the shoulder
// through contact and absorb the recoil before relaxing the guard.
import poseTools from './combat-poses.cjs';
const {pose:p,timeline}=poseTools;
const quiet=p([0,-.12,0],[5,-14,1],[-15,9,13,-39],[-28,5,-17,-56],[-7,0,11,14],[-13,3,-12,25]);
const breathe=p([.12,.10,.06],[2,-17,0],[-12,5,15,-43],[-26,4,-14,-61],[-4,1,10,10],[-10,4,-11,19]);
const brace=p([.23,-.86,.22],[14,18,8],[13,1,35,-82],[-54,0,-22,-62],[-20,2,16,40],[-19,4,-13,37]);
const lift=p([.4,-.26,.4],[-8,22,7],[-139,5,31,-29],[-33,-8,-27,-49],[-13,2,17,25],[-10,7,-14,21]);
const reach=p([.3,.05,.28],[-12,24,4],[-164,0,17,-8],[-19,4,-30,-38],[-9,0,17,21],[-5,3,-16,16]);
const pull=p([.48,-.92,.45],[3,32,14],[-141,7,44,-39],[-49,3,-19,-62],[-23,-3,21,46],[-21,7,-16,38]);
const fire=p([-.32,-.64,-1.86],[25,-27,-9],[-115,25,6,-3],[29,13,-28,-33],[-5,0,11,16],[-39,3,-16,69]);
const recoil=p([-.22,-.56,-.66],[12,-19,-5],[-105,18,13,-19],[10,8,-24,-42],[-12,3,13,28],[-26,0,-13,50]);
const settle=p([-.12,-.25,-.25],[9,-17,-3],[-72,21,10,-28],[-15,7,-21,-56],[-9,0,12,17],[-17,0,-10,34]);
const frame=(...keys)=>timeline(...keys.map(([tick,pose])=>[tick/20,pose]));
export function bardockPoses(){
    return {
        idle:{...frame([0,quiet],[11,breathe],[18,breathe],[31,quiet],[36,quiet]),loop:true},
        ki_bigbang:frame([0,quiet],[4,brace],[10,lift],[16,reach],[24,lift],[30,pull],[33,lift],
            [35,fire],[37,recoil],[41,fire],[47,recoil],[53,settle],[60,quiet]),
        ki_snap:frame([0,quiet],[4,brace],[7,brace],[9,fire],[11,recoil],[14,settle],[19,quiet])
    };
}
