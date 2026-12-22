package com.spaceindustry.neoforge.block.components;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.IntegerProperty;

/**
 * Vanilla blockstate blackbody glow ladder shared by {@code conductive_plate},
 * {@code evaporator_casing} and {@code firebox_grate}.
 *
 * <p>Mapping: {@code <45 C -> 0}, {@code 45-60 -> 0..3},
 * {@code 60-85 -> 3..6}, {@code 85-120 -> 9..12},
 * {@code 120-150 -> 13..14}, {@code >=150 -> 15}. Using an ordinary
 * {@code IntegerProperty} (0..15) lets vanilla block lighting drive the glow
 * under Iris/SolisShader without custom post-processing.</p>
 */
public final class BlackbodyGlow {
    public static final IntegerProperty BLACKBODY_LEVEL = IntegerProperty.create("blackbody_level", 0, 15);

    private static final int[] TINT_LEVEL_POINTS = {0, 3, 6, 9, 12, 13, 15};
    private static final int[][] TINT_RGB_POINTS = {
            {150, 148, 142}, // <45 C: cold dark cast iron / terracotta
            {188, 106, 84},  // 45-60 C: faint dark red-brown
            {243, 92, 44},   // 60-85 C: warm dark red
            {255, 126, 34},  // 85-120 C: incandescent red-orange
            {255, 172, 46},  // 120-150 C: bright orange-gold
            {255, 204, 96},  // 120-150 C top
            {255, 245, 214}  // >=150 C: near white-hot pulse
    };

    private BlackbodyGlow() {
    }

    public static int levelForTempC(double tempC) {
        if (!Double.isFinite(tempC) || tempC < 45.0) {
            return 0;
        }
        if (tempC < 60.0) {
            return clamp(0 + (int) Math.round((tempC - 45.0) / 15.0 * 3.0));
        }
        if (tempC < 85.0) {
            return clamp(3 + (int) Math.round((tempC - 60.0) / 25.0 * 3.0));
        }
        if (tempC < 120.0) {
            return clamp(9 + (int) Math.round((tempC - 85.0) / 35.0 * 3.0));
        }
        if (tempC < 150.0) {
            return clamp(13 + (int) Math.round((tempC - 120.0) / 30.0));
        }
        return 15;
    }

    public static void updateIfChanged(Level level, BlockPos pos, double tempC) {
        if (!(level instanceof ServerLevel)) {
            return;
        }
        BlockState state = level.getBlockState(pos);
        if (!state.hasProperty(BLACKBODY_LEVEL)) {
            return;
        }
        int wanted = levelForTempC(tempC);
        if (state.getValue(BLACKBODY_LEVEL) != wanted) {
            // UPDATE_CLIENTS only: keeps neighbors untouched so blackbody lighting
            // refreshes never fire neighbor-notify rescans.
            level.setBlock(pos, state.setValue(BLACKBODY_LEVEL, wanted), net.minecraft.world.level.block.Block.UPDATE_CLIENTS);
        }
    }

    /**
     * Pure RGB tint (0xRRGGBB) for a blackbody glow level 0..15, aligned with
     * the {@link #levelForTempC(double)} ladder. Shared by the client-side
     * {@code BlackbodyTintProvider} block colors and the dedicated-server
     * GameTest {@code blackbodyTintLadderMatchesGlowBands}.
     */
    public static int tintRgbForLevel(int level) {
        int clamped = clamp(level);
        for (int i = 1; i < TINT_LEVEL_POINTS.length; i++) {
            if (clamped <= TINT_LEVEL_POINTS[i]) {
                int loLevel = TINT_LEVEL_POINTS[i - 1];
                int hiLevel = TINT_LEVEL_POINTS[i];
                int[] lo = TINT_RGB_POINTS[i - 1];
                int[] hi = TINT_RGB_POINTS[i];
                double f = (hiLevel == loLevel) ? 0.0 : (clamped - loLevel) / (double) (hiLevel - loLevel);
                int r = (int) Math.round(lo[0] + (hi[0] - lo[0]) * f);
                int g = (int) Math.round(lo[1] + (hi[1] - lo[1]) * f);
                int b = (int) Math.round(lo[2] + (hi[2] - lo[2]) * f);
                return (clampChannel(r) << 16) | (clampChannel(g) << 8) | clampChannel(b);
            }
        }
        int[] top = TINT_RGB_POINTS[TINT_RGB_POINTS.length - 1];
        return (top[0] << 16) | (top[1] << 8) | top[2];
    }

    /** Pure RGB tint (0xRRGGBB) for a temperature in degrees Celsius. */
    public static int tintRgbForTempC(double tempC) {
        return tintRgbForLevel(levelForTempC(tempC));
    }

    private static int clamp(int value) {
        return Math.max(0, Math.min(15, value));
    }

    private static int clampChannel(int value) {
        return Math.max(0, Math.min(255, value));
    }
}
