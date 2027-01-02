package com.dragonblockentities.client;

import com.dragonblockentities.entity.DbeMobEntity;
import com.dragonblockentities.entity.MeleeBank;
import com.dragonblockentities.entity.SelectedRoster;
import com.dragonblockentities.internal.gecko.core.builder.Animation;
import com.dragonblockentities.model.ModelAssets;

/** Single contacts for the footwork style. The linked player combos have their own clips. */
final class FootworkRush {
    private static final Animation PUNCH = straight(false), AIR_PUNCH = straight(true);
    private static final Animation KICK = frontKick(false), AIR_KICK = frontKick(true);

    private FootworkRush() {}

    static boolean applies(DbeMobEntity mob, String action) {
        if (!"rush_jabs".equals(action) && !"rush_kick".equals(action)) return false;
        String key = mob.currentModelKey();
        SelectedRoster.Look look = SelectedRoster.get(key);
        return look != null && look.meleeBank.forSet(mob.basicMeleeSet()) == MeleeBank.FOOTWORK
                && !"custom".equals(ModelAssets.animationLocation(key).getResourceDomain());
    }

    static Animation get(String action, boolean flying) {
        if ("rush_kick".equals(action)) return flying ? AIR_KICK : KICK;
        return flying ? AIR_PUNCH : PUNCH;
    }

    // A short load, hip turn, fist extension and follow-through. The left fist
    // stays up. Drive off the back foot on land and trail it in the air.
    private static Animation straight(boolean air) {
        TechniquePoses p = new TechniquePoses("rush_jabs", 0, .39, .88, 1.46, 1.99, 2.96, 3.90, 5.22, 6.9, 9.1);
        p.joint("root", 0,-.64,0, -.16,-1.1,.3, -.2,-1,-1.75, .04,-.75,-5.78, .13,-.7,-6.32,
                .13,-.7,-6.25, .14,-.92,-4.32, .08,-1.08,-1.72, 0,-.7,-.33, 0,-.64,0);
        p.joint("waist", 8,14,-1, 13,25,3, 16,4,1, 16,-28,-4, 17,-34,-5,
                17,-34,-5, 15,-23,-4, 11,-3,-2, 8,11,-1, 8,14,-1);
        p.joint("head", -5,-12,1, -10,-23,2, -14,-4,0, -14,26,-3, -15,32,-4,
                -15,32,-4, -12,21,-2, -8,3,1, -6,-9,1, -5,-12,1);
        p.joint("right_arm", -33,7,17, -20,9,19, -64,21,21, -106,43,7, -111,47,4,
                -110,47,5, -76,37,17, -36,19,24, -29,8,19, -33,7,17);
        p.hinge("right_forearm", -104,-119,-68,-11,-5,-7,-47,-104,-111,-104);
        p.joint("left_arm", -50,-11,-15, -58,-21,-15, -47,-4,-17, -32,8,-18, -29,10,-18,
                -29,10,-18, -32,6,-19, -41,0,-18, -48,-9,-15, -50,-11,-15);
        p.hinge("left_forearm", -84,-73,-93,-111,-115,-115,-110,-101,-90,-84);
        if (air) {
            p.joint("right_leg", -4,6,11, -13,4,10, 6,3,11, 26,6,9, 34,7,8,
                    34,8,8, 28,7,9, 14,6,10, 2,6,11, -4,6,11);
            p.hinge("right_knee", 47,49,42,32,21,21,34,43,47,47);
            p.joint("left_leg", -41,0,-10, -49,0,-9, -44,2,-10, -34,5,-11, -30,6,-11,
                    -30,6,-11, -37,4,-10, -47,0,-10, -43,0,-10, -41,0,-10);
            p.hinge("left_knee", 64,74,66,54,49,49,59,73,66,64);
        } else {
            p.joint("right_leg", -6,4,9, -10,4,9, 2,3,9, 22,3,8, 28,4,8,
                    27,4,8, 16,4,8, 3,4,8, -5,4,9, -6,4,9);
            p.hinge("right_knee", 38,43,36,27,23,24,30,36,38,38);
            p.joint("left_leg", -37,0,-9, -44,0,-9, -36,0,-9, -11,0,-8, -5,0,-8,
                    -6,0,-8, -23,0,-8, -38,0,-9, -37,0,-9, -37,0,-9);
            p.hinge("left_knee", 35,44,50,41,35,36,50,52,37,35);
        }
        return p.clip;
    }

    // Fold the shin first and extend the heel last. The planted knee yields
    // under the hips without pulling the supporting foot forward with the root.
    private static Animation frontKick(boolean air) {
        TechniquePoses p = new TechniquePoses("rush_kick", 0, .38, .82, 1.49, 2.01, 2.94, 3.98, 5.14, 6.8, 9.1);
        p.joint("root", 0,-.64,0, .58,-1.27,-1.31, 1.21,-.88,-3.32, 1.57,-1.12,-8.1, 1.67,-1.34,-9.06,
                1.63,-1.35,-8.92, 1.43,-.85,-5.78, 1.02,-.9,-2.22, .17,-.91,-.45, 0,-.64,0);
        p.joint("waist", 8,14,-1, 13,11,0, 5,1,3, -6,-14,4, -8,-18,5,
                -8,-17,5, -1,-8,4, 7,6,1, 10,12,-1, 8,14,-1);
        p.joint("head", -5,-12,1, -9,-10,1, -2,-1,-2, 10,12,-5, 11,16,-6,
                11,15,-6, 4,6,-4, -4,-6,-1, -7,-10,1, -5,-12,1);
        p.joint("right_arm", -33,7,17, -46,11,19, -34,17,26, -20,16,32, -17,15,33,
                -17,15,33, -27,13,27, -42,10,19, -36,7,17, -33,7,17);
        p.hinge("right_forearm", -104,-92,-100,-98,-96,-96,-100,-99,-102,-104);
        p.joint("left_arm", -50,-11,-15, -47,-7,-17, -49,-2,-18, -53,3,-14, -56,4,-14,
                -56,4,-14, -51,0,-17, -47,-6,-20, -49,-10,-16, -50,-11,-15);
        p.hinge("left_forearm", -84,-98,-92,-76,-73,-73,-85,-97,-87,-84);
        p.joint("right_leg", -52,5,10, -79,5,10, -108,7,8, -118,3,5, -112,2,4,
                -112,2,4, -106,5,7, -72,7,9, -21,6,11, air?-4:-6,5,10);
        p.hinge("right_knee", 80,103,119,22,5,7,74,109,55,air?47:38);
        if (air) {
            p.joint("left_leg", -41,0,-10, -21,0,-10, -5,3,-9, 12,4,-10, 18,6,-10,
                    17,6,-10, 9,3,-10, -9,2,-10, -32,0,-10, -41,0,-10);
            p.hinge("left_knee", 64,54,49,43,38,38,44,53,61,64);
        } else {
            p.joint("left_leg", -37,0,-9, -38,0,-5, -26,-4,-2, 6,-6,0, 15,-6,0,
                    13,-6,0, -11,-3,-2, -31,0,-4, -37,0,-8, -37,0,-9);
            p.hinge("left_knee", 35,48,46,30,22,25,41,45,39,35);
        }
        return p.clip;
    }
}
