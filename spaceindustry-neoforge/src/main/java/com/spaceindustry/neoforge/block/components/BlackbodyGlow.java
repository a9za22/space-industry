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

    private static int clamp(int value) {
        return Math.max(0, Math.min(15, value));
    }
}
