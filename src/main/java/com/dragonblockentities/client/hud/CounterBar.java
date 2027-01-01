package com.dragonblockentities.client.hud;

import com.dragonblockentities.entity.CounterEnergy;

/** Dimensions in scaled DBC pixels. The first fill row shares the stamina frame's divider. */
final class CounterBar {
    static final int GAP = 2;
    final int x, y, cell, height;
    final boolean joined;

    private CounterBar(int x, int y, int cell, int height, boolean joined) {
        this.x = x;
        this.y = y;
        this.cell = cell;
        this.height = height;
        this.joined = joined;
    }

    int width() {
        return (cell + GAP) * CounterEnergy.BARS - GAP;
    }

    static int fill(int energy, int slot, int width) {
        int amount = energy - slot * CounterEnergy.BAR;
        if (amount <= 0) return 0;
        if (amount >= CounterEnergy.BAR) return width;
        return Math.max(1, width * amount / CounterEnergy.BAR);
    }

    static CounterBar classic(int x, int y, int width, int height) {
        // Classic DBC places status icons immediately below the ki bar.
        return new CounterBar(x + width + 9, y + (height - 4) / 2, 14, 4, false);
    }

    static CounterBar custom(String properties) {
        // Rows 0, 3 and 6 describe the housing, stamina and status icons.
        // Read only when the profile changes, never modify JRMCore's live config.
        if (properties == null) return classic(0, 10, 154, 10);
        try {
            String[] rows = properties.split(";", 8);
            String[] background = rows[0].split(",", 5);
            String[] stamina = rows[3].split(",", 7);
            String[] status = rows[6].split(",", 3);
            int x = integer(stamina[0]), y = integer(stamina[1]);
            int width = integer(stamina[2]), height = integer(stamina[3]);
            int top = y + height + 1;
            int statusY = integer(status[1]) + 2;
            int fillHeight = Math.min(4, statusY - top - 3);
            if (width >= 30 && width <= 255 && height >= 4 && height < 64 && fillHeight >= 3
                    && (stamina.length < 6 || integer(stamina[5]) == 0)) {
                return new CounterBar(x - 2, top, Math.min(20, width / 4), fillHeight, true);
            }
            return classic(integer(background[0]), integer(background[1]) + 10,
                    Math.max(0, Math.min(255, integer(background[2]))), 10);
        } catch (NumberFormatException | IndexOutOfBoundsException malformed) {
            return classic(0, 10, 154, 10);
        }
    }

    private static int integer(String value) {
        return Integer.parseInt(value.trim());
    }
}
