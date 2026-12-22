import fs from 'node:fs';
import assert from 'node:assert/strict';
import {bardockPoses} from './bardock.mjs';
import {brolyRush} from './broly-rush.mjs';
import moves from './combat-poses.cjs';

const folder=new URL('../../models/resources/assets/dragonblockentities/animations/',import.meta.url);
const roles={body:'waist',head:'head',arm_r:'right_arm',arm_l:'left_arm',leg_r:'right_leg',leg_l:'left_leg'};
const templates=JSON.parse(fs.readFileSync(new URL('clips.json',import.meta.url),'utf8')
    .replace(/\{(head|body|arm_[rl]|leg_[rl])\}/g,(_,role)=>roles[role])).clips;
delete templates.tail_wag;
const readBank=key=>JSON.parse(fs.readFileSync(new URL('melee_'+key+'.animation.json',folder))).animations;
const clips={...templates,...readBank('counter'),...moves.goku(),...moves.defense,...moves.flight(),
    ...moves.throws(),...brolyRush()};
const {pose,timeline}=moves;
const ready=pose([0,0,0],[6,-10,1],[-15,4,12,-44],[-24,5,-13,-50],[-6,0,9,12],[-8,0,-9,17]);
const gather=pose([0,-1,0],[12,36,4],[-34,22,9,-86],[-52,32,-13,-76],[-22,4,17,43],[-21,0,-13,48]);
const palms=pose([0,-.6,-1],[24,-6,1],[-115,9,2,-3],[-115,-9,-2,-3],[-14,0,15,30],[-27,0,-13,48]);
const overhead=pose([0,.1,0],[-7,0,0],[-158,3,12,-15],[-158,-3,-12,-15],[-7,1,13,10],[-9,1,-12,14]);
const brace=pose([0,-.9,0],[12,-7,0],[-40,10,30,-85],[-42,1,-29,-88],[-22,0,13,39],[-25,0,-16,42]);
const cast=(end,hold=gather,release=palms)=>timeline([0,ready],[.25,hold],[end-1.2,hold],[end-1.08,release],[end-.25,release],[end,ready]);
Object.assign(clips,{
    ki_kame:cast(3),ki_galick:cast(3),ki_finalflash:cast(4,brace),ki_special_beam:cast(3,brace),
    ki_focus_cannon:cast(4.5,brace),ki_kikoho:cast(3,overhead),ki_burning:cast(3,brace),
    ki_masenko:cast(3,overhead),ki_explosion:cast(3,brace,overhead),
    ki_spiritbomb:{...timeline([0,ready],[.32,overhead],[2,overhead]),loop:'hold_on_last_frame'},
    ki_galick_release:timeline([0,palms],[.87,palms],[1.125,ready]),
    ki_masenko_release:timeline([0,palms],[.82,palms],[1,ready]),
    ki_burning_release:timeline([0,palms],[.34,palms],[.6,ready]),
    ki_focus:timeline([0,ready],[.23,brace],[1,brace],[1.2,ready]),
    ki_snap:bardockPoses().ki_snap,ki_bigbang:clips.ki_big,ki_kienzan:clips.ki_disk,ki_ball:clips.ki_big,
    frieza_finger_beam:clips.ki_laser,frieza_death_beam_burst:clips.ki_barrage,
    landing:clips.land,absorb:clips.charge,air_knee:readBank('kicks').rush_kick
});
for(const k of ['hit_left','hit_right','hit_flank_l','hit_flank_r','hit_back','hit_heavy','hit_wall','hit_floor','stagger','recover'])clips[k]=clips.hurt;
for(const k of ['dash_front','angle_step','lift_dash','air_dash','flank_dash'])clips[k]=clips.dash;
for(const k of ['air_slip_up','air_slip_down','air_recover','air_retreat','evasion_back'])clips[k]=clips.dodge;

function emit(file,animations){
    for(const [name,clip] of Object.entries(animations))assert(clip?.bones,name);
    const url=new URL(file+'.animation.json',folder);
    const bytes=JSON.stringify({format_version:'1.8.0',animations},null,1)+'\n';
    if(process.argv.includes('--check'))assert(fs.readFileSync(url,'utf8')===bytes,'Stale '+file);
    else fs.writeFileSync(url,bytes);
}
emit('selected',clips);
emit('bardock_xv',{...clips,...bardockPoses()});
