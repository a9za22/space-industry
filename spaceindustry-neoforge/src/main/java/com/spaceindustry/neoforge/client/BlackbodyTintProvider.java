package com.spaceindustry.neoforge.client;

import com.spaceindustry.neoforge.block.components.BlackbodyGlow;
import net.minecraft.client.color.block.BlockColor;
import net.minecraft.client.color.item.ItemColor;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Client-only {@link BlockColor} for the three blackbody blocks
 * ({@code firebox_grate}, {@code conductive_plate}, {@code evaporator_casing}).
 *
 * <p>Colors follow the {@link BlackbodyGlow} temperature ladder
 * ({@code <45 C}, {@code 60-85 C}, {@code 85-120 C}, {@code >=120 C},
 * {@code >=150 C}); the {@code >=150 C} near-white level pulses at 2 Hz using
 * only vertex color tinting — no post-processing shaders (Iris/SolisShader
 * safe).</p>
 */
public final class BlackbodyTintProvider implements BlockColor, ItemColor {
    public static final BlackbodyTintProvider INSTANCE = new BlackbodyTintProvider();
    private static final long PULSE_PERIOD_MS = 500L; // 2 Hz

    private BlackbodyTintProvider() {
    }

    @Override
    public int getColor(BlockState state, BlockAndTintGetter level, BlockPos pos, int tintIndex) {
        int glowLevel = state != null && state.hasProperty(BlackbodyGlow.BLACKBODY_LEVEL)
                ? state.getValue(BlackbodyGlow.BLACKBODY_LEVEL) : 0;
        return tintForLevel(glowLevel, System.currentTimeMillis());
    }

    /**
     * Block items carry no placed blackbody level; match the default cold
     * blockstate (level 0) so inventory/hand models use the same tint ladder
     * as an unheated placed block instead of rendering untinted white.
     */
    @Override
    public int getColor(ItemStack stack, int tintIndex) {
        return tintForLevel(0, 0L);
    }

    /**
     * Pure-ish tint helper: level 0..15 to opaque ARGB. Level 15 pulses between
     * 82% and 100% brightness at 2 Hz; all other levels return the static
     * blackbody ladder color.
     */
    public static int tintForLevel(int glowLevel, long millis) {
        int rgb = BlackbodyGlow.tintRgbForLevel(glowLevel);
        if (glowLevel >= 15) {
            double phase = ((millis % PULSE_PERIOD_MS) / (double) PULSE_PERIOD_MS) * Math.PI * 2.0;
            double pulse = 0.82 + 0.18 * Math.sin(phase);
            int r = clamp((int) Math.round(((rgb >> 16) & 0xFF) * pulse));
            int g = clamp((int) Math.round(((rgb >> 8) & 0xFF) * pulse));
            int b = clamp((int) Math.round((rgb & 0xFF) * pulse));
            rgb = (r << 16) | (g << 8) | b;
        }
        return 0xFF000000 | rgb;
    }

    public static int tintForTempC(double tempC, long millis) {
        return tintForLevel(BlackbodyGlow.levelForTempC(tempC), millis);
    }

    private static int clamp(int value) {
        return Math.max(0, Math.min(255, value));
    }
}
