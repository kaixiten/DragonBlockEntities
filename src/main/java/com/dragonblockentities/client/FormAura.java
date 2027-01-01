package com.dragonblockentities.client;

import com.dragonblockentities.entity.AuraStyle;
import com.dragonblockentities.entity.DbeMobEntity;
import com.dragonblockentities.entity.FighterForms;
import com.dragonblockentities.entity.MobProfile;
import com.dragonblockentities.entity.SelectedRoster;

import static com.dragonblockentities.client.CharacterActing.smooth;

/** Per-draw values only. The server commits a form after the windup, not during the visual blend. */
final class FormAura {
    AuraStyle from, to;
    float mix, scale, power, sizeFactor, flightPower;
    // Only BASE reads its tint from a costume. One BASE pass covers either
    // end of a style transition, or a continuous change between two tints.
    int tint, core;
    float white;

    // Use the active look, not the mesh (SSJ5 shares GT Gogeta's) or spawn
    // profile. SSJ4 uses exactly the SSJ emitters, colours and clocks.
    private static float sizeFor(String key, AuraStyle style) {
        if (style != AuraStyle.SUPER_SAIYAN) return 1;
        switch (key) {
            case "daima_goku":
            case "gt_goku_ssj4":
            case "gt_vegeta_ssj4":
            case "gt_gogeta_ssj4":
            case "legacy_gohanssj4":
            case "legacy_xenogohanssj4":
            case "legacy_xenogokussj4":
            case "legacy_daimavegetassj4":
            case "legacy_xenovegetassj4":
            case "legacy_bdkssj4":
            case "studio_daima_gogeta_4":
            case "studio_vegito_4":
                return 1.12f;
            default:
                return 1;
        }
    }

    void prepare(DbeMobEntity mob, float partial, GokuTransform motion, FriezaTransform finish) {
        from = to = mob.auraStyle();
        sizeFactor = sizeFor(mob.forms.key(), from);
        prepareLayers(mob, partial, motion, finish);
        scale *= sizeFactor;
        // A wake replaces the upright emitters and their reflected light.
        // Recompute on every draw: one renderer can draw several fighters per frame.
        float rush = mob.rushGlow(partial);
        flightPower = rush > .01F && mob.hasAnyAura() && !mob.gatheringKi() && !mob.isChargingKi()
                && !mob.kaiokenActive() && !mob.kaiokenWave() ? rush : 0;
    }

    private void prepareLayers(DbeMobEntity mob, float partial, GokuTransform motion, FriezaTransform finish) {
        mix = 0;
        scale = mob.auraScale();
        power = mob.isChargingKi() && !mob.empowered() ? .65f : mob.burstTicks() > 0 ? 1.15f : 1;
        tint = core = 0xFFFFFF;
        white = 0;
        if (!mob.isEntityAlive()) return;
        if (from == AuraStyle.BASE) {
            if (AuraStyle.whiteBase(mob.forms.key())) white = 1;
            else {
                tint = mob.currentAuraColor();
                core = mob.currentAuraColor2();
            }
        }
        // The pose follows through after the action lock ends. Neither phase of
        // a release should create fire, including the usual post-change glow.
        if (mob.forms.returningToBase() || motion != null && "goku".equals(motion.hairTarget)) return;

        int left = mob.forms.remaining();
        if (left > 0) {
            String key = mob.forms.auraTarget();
            if (key == null) return;
            SelectedRoster.Look target = SelectedRoster.get(key);
            if (target == null) return;
            // Follow the same interpolated clock as the hair. The atlas can also
            // preview a transformation without the character animation enabled.
            float t = motion != null ? motion.phase : 1 - (left - partial) / FighterForms.DURATION;
            to = target.aura;
            // Keep gold through the early charge, then finish changing the
            // flame before the new form spreads its hands.
            float progress = mob.forms.friezaLine()
                    ? smooth((t - .48f) / .38f) : smooth((t - .28f) / .34f);
            if (from != to) mix = progress;
            // Even SSJ3 -> SSJ4 changes size while the material stays gold.
            sizeFactor += (sizeFor(key, to) - sizeFactor) * progress;
            if (to == AuraStyle.BASE) {
                // The actor still points at the old form until the final tick.
                // A different material already fades via mix; tint its BASE
                // layer directly. Equal materials need just one tinted draw.
                MobProfile profile = DbeMobEntity.auraProfile(target.key);
                if (profile != null && profile.hasAura()) {
                    boolean plain = AuraStyle.whiteBase(target.key);
                    float blend = from == to ? progress : 1;
                    tint = blendRGB(tint, plain ? 0xFFFFFF : profile.auraRGB(), blend);
                    core = blendRGB(core, plain ? 0xFFFFFF : profile.auraRGB2(), blend);
                    white += ((plain ? 1 : 0) - white) * blend;
                }
            }
            scale = 1.05f + .45f * smooth(t);
            power = 1 + .15f * smooth((t - .60f) / .36f);
        } else if (!mob.isChargingKi() && (finish != null || motion != null && motion.phase >= 1)) {
            // Ease down from the release pose. A chain starts its next charge
            // after 13 ticks, so keep the flame alive through that hand-off.
            float age = finish != null ? finish.finishAge : (motion.phase - 1) * FighterForms.DURATION;
            float settle = smooth(age / 8);
            float idle = mob.empowered() ? 1.25f : 1.05f;
            scale = 1.5f + (idle - 1.5f) * settle;
            power = 1.15f - .15f * settle;
            if (!mob.empowered() && mob.burstTicks() == 0) {
                // Keep the colour at full strength while the arms are spread.
                float fade = finish != null ? (age - (FighterForms.FINISH_TICKS - 8)) / 8 : (age - 13) / 5;
                power *= 1 - smooth(fade);
            }
        }
    }

    static int blendRGB(int a, int b, double f) {
        if (a == b || f <= 0) return a;
        if (f >= 1) return b;
        int r = (int)((a >> 16 & 255) * (1-f) + (b >> 16 & 255) * f);
        int g = (int)((a >> 8 & 255) * (1-f) + (b >> 8 & 255) * f);
        int blue = (int)((a & 255) * (1-f) + (b & 255) * f);
        return r << 16 | g << 8 | blue;
    }

    // Adding cyan light to red or gold clips to pink/white. Keep a distinct
    // cyan flame for Blue Kaioken and Rage, fading it with the form colours.
    float coolCore() {
        int redDrop = ((tint >> 16) & 255) - ((core >> 16) & 255);
        int blueRise = (core & 255) - (tint & 255);
        return smooth((Math.min(redDrop, blueRise) - 64) / 128f);
    }

    float godLight() {
        if (flightPower > 0 || scale <= 0) return 0;
        float weight = from == AuraStyle.GOD ? 1 - mix : to == AuraStyle.GOD ? mix : 0;
        return weight * Math.min(1, power);
    }
}
