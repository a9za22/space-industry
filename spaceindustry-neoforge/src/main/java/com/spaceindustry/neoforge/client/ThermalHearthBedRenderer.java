package com.spaceindustry.neoforge.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.spaceindustry.neoforge.block.components.ThermalHearthBedBlockEntity;
import com.spaceindustry.neoforge.block.components.ThermalHearthBedBlockEntity.ProcessMode;
import com.spaceindustry.neoforge.registry.ModItems;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;

/**
 * Client-only 3D renderer for {@code thermal_hearth_bed}: lays the locked
 * in-flight batch, waiting input and output item stacks flat on the low hearth
 * slab and tints them continuously with room temperature / progress (ore: cold
 * grey -> dark red -> orange; wheat: green -> gold -> scorch brown). Scorched
 * items darken and hot active items render full-bright while particles supply
 * the smoke/heat wisps. Uses only vanilla matrices/light and vertex-color
 * tinting (no post-processing).
 */
public class ThermalHearthBedRenderer implements BlockEntityRenderer<ThermalHearthBedBlockEntity> {
    private static final float SLAB_TOP_Y = 0.27f;
    private static final float ITEM_SCALE = 0.32f;

    private static final float[] ORE_COLD = {0.62f, 0.64f, 0.68f};
    private static final float[] ORE_DARK_RED = {0.78f, 0.22f, 0.12f};
    private static final float[] ORE_ORANGE = {1.0f, 0.56f, 0.18f};
    private static final float[] WHEAT_GREEN = {0.62f, 0.82f, 0.36f};
    private static final float[] WHEAT_GOLD = {1.0f, 0.80f, 0.26f};
    private static final float[] SCORCH_BROWN = {0.28f, 0.20f, 0.12f};
    private static final float[] NEUTRAL = {1.0f, 1.0f, 1.0f};
    private static final float[] SCORCHED_OUTPUT = {0.56f, 0.50f, 0.44f};

    private final ItemRenderer itemRenderer;

    public ThermalHearthBedRenderer(BlockEntityRendererProvider.Context context) {
        this.itemRenderer = context.getItemRenderer();
    }

    @Override
    public void render(ThermalHearthBedBlockEntity bed, float partialTick, PoseStack poseStack,
                       MultiBufferSource bufferSource, int packedLight, int packedOverlay) {
        if (bed == null) {
            return;
        }
        ItemStack input = bed.getInputStack();
        ItemStack output = bed.getOutputStack();
        ItemStack inFlight = lockedBatchStack(bed);
        int visible = (inFlight.isEmpty() ? 0 : 1)
                + (input.isEmpty() ? 0 : 1)
                + (output.isEmpty() ? 0 : 1);
        if (visible == 0) {
            return;
        }
        Level level = bed.getLevel();
        long gameTime = (level == null ? 0L : level.getGameTime()) + (long) (partialTick * 20.0f);
        double tempC = bed.lastTempC();
        boolean scorched = bed.isScorched();
        int light = (bed.isActivelyProcessing() || (!scorched && tempC >= 70.0))
                ? LightTexture.FULL_BRIGHT : packedLight;
        float pulse = (float) (0.90 + 0.10 * Math.sin(gameTime * 0.25));
        int seedBase = bed.getBlockPos() == null ? 0 : bed.getBlockPos().hashCode();
        float[] xs = visible == 1
                ? new float[]{0.5f}
                : visible == 2 ? new float[]{0.32f, 0.68f} : new float[]{0.25f, 0.5f, 0.75f};

        int cursor = 0;
        if (!inFlight.isEmpty()) {
            float x = xs[cursor++];
            float[] tint = scaleTint(tintForInput(bed, inFlight), scorched ? 1.0f : pulse);
            renderLaidFlat(poseStack, bufferSource, inFlight, x, 0.5f, 200.0f, seedBase,
                    light, packedOverlay, tint, level);
        }
        if (!input.isEmpty()) {
            float x = xs[cursor++];
            float[] tint = scaleTint(tintForInput(bed, input), scorched ? 1.0f : pulse);
            renderLaidFlat(poseStack, bufferSource, input, x, 0.5f, 200.0f, seedBase + 11,
                    light, packedOverlay, tint, level);
        }
        if (!output.isEmpty()) {
            float x = xs[cursor];
            float[] base = scorched ? SCORCHED_OUTPUT : NEUTRAL;
            renderLaidFlat(poseStack, bufferSource, output, x, 0.5f, 20.0f, seedBase + 17,
                    packedLight, packedOverlay, base, level);
        }
    }

    private static ItemStack lockedBatchStack(ThermalHearthBedBlockEntity bed) {
        if (!bed.isBatchLocked() || bed.lockedInputCount() <= 0) {
            return ItemStack.EMPTY;
        }
        return bed.lockedMode() == ProcessMode.DRY
                ? new ItemStack(Items.WHEAT, bed.lockedInputCount())
                : new ItemStack(Items.RAW_IRON, bed.lockedInputCount());
    }

    private void renderLaidFlat(PoseStack poseStack, MultiBufferSource bufferSource, ItemStack stack,
                                float x, float z, float yawDegrees, int seed, int light, int overlay,
                                float[] tint, Level level) {
        poseStack.pushPose();
        poseStack.translate(x, SLAB_TOP_Y, z);
        poseStack.mulPose(Axis.YP.rotationDegrees(yawDegrees + (seed & 31)));
        // Lay the flat item model face-up on the horizontal slab surface.
        poseStack.mulPose(Axis.XP.rotationDegrees(-90.0f));
        poseStack.scale(ITEM_SCALE, ITEM_SCALE, ITEM_SCALE);
        poseStack.translate(-0.5f, -0.5f, -0.5f);
        MultiBufferSource tinted = new TintingBufferSource(bufferSource,
                toChannel(tint[0]), toChannel(tint[1]), toChannel(tint[2]), 255);
        itemRenderer.renderStatic(stack, ItemDisplayContext.NONE, light, overlay,
                poseStack, tinted, level, seed);
        poseStack.popPose();
    }

    private static float[] tintForInput(ThermalHearthBedBlockEntity bed, ItemStack stack) {
        if (bed.isScorched()) {
            return SCORCH_BROWN;
        }
        double tempC = bed.lastTempC();
        double progress = clamp(bed.progress());
        boolean dry = stack.is(Items.WHEAT) || stack.is(ModItems.BIOMASS_BRIQUETTE.get());
        if (dry) {
            double tempFactor = clamp((tempC - 35.0) / 27.0);
            double t = clamp(0.45 * tempFactor + 0.55 * progress);
            return lerp(WHEAT_GREEN, WHEAT_GOLD, t);
        }
        double tempFactor = clamp((tempC - 62.0) / 83.0);
        double t = clamp(0.45 * tempFactor + 0.55 * progress);
        if (t < 0.5) {
            return lerp(ORE_COLD, ORE_DARK_RED, t * 2.0);
        }
        return lerp(ORE_DARK_RED, ORE_ORANGE, (t - 0.5) * 2.0);
    }

    private static float clamp(double value) {
        if (!Double.isFinite(value)) {
            return 0.0f;
        }
        return (float) Math.max(0.0, Math.min(1.0, value));
    }

    private static float[] lerp(float[] from, float[] to, double t) {
        float f = (float) Math.max(0.0, Math.min(1.0, t));
        return new float[]{
                from[0] + (to[0] - from[0]) * f,
                from[1] + (to[1] - from[1]) * f,
                from[2] + (to[2] - from[2]) * f
        };
    }

    private static float[] scaleTint(float[] tint, float factor) {
        return new float[]{tint[0] * factor, tint[1] * factor, tint[2] * factor};
    }

    private static int toChannel(float value) {
        return Math.max(0, Math.min(255, Math.round(value * 255.0f)));
    }

    private static final class TintingBufferSource implements MultiBufferSource {
        private final MultiBufferSource delegate;
        private final int r;
        private final int g;
        private final int b;
        private final int a;

        TintingBufferSource(MultiBufferSource delegate, int r, int g, int b, int a) {
            this.delegate = delegate;
            this.r = r;
            this.g = g;
            this.b = b;
            this.a = a;
        }

        @Override
        public VertexConsumer getBuffer(RenderType renderType) {
            return new TintingVertexConsumer(delegate.getBuffer(renderType), r, g, b, a);
        }
    }

    private static final class TintingVertexConsumer implements VertexConsumer {
        private final VertexConsumer delegate;
        private final int r;
        private final int g;
        private final int b;
        private final int a;

        TintingVertexConsumer(VertexConsumer delegate, int r, int g, int b, int a) {
            this.delegate = delegate;
            this.r = r;
            this.g = g;
            this.b = b;
            this.a = a;
        }

        private static int multiply(int channel, int factor) {
            return Math.max(0, Math.min(255, (channel * factor) / 255));
        }

        @Override
        public VertexConsumer addVertex(float x, float y, float z) {
            delegate.addVertex(x, y, z);
            return this;
        }

        @Override
        public VertexConsumer setColor(int red, int green, int blue, int alpha) {
            delegate.setColor(multiply(red, r), multiply(green, g), multiply(blue, b), multiply(alpha, a));
            return this;
        }

        @Override
        public VertexConsumer setUv(float u, float v) {
            delegate.setUv(u, v);
            return this;
        }

        @Override
        public VertexConsumer setUv1(int u, int v) {
            delegate.setUv1(u, v);
            return this;
        }

        @Override
        public VertexConsumer setUv2(int u, int v) {
            delegate.setUv2(u, v);
            return this;
        }

        @Override
        public VertexConsumer setNormal(float x, float y, float z) {
            delegate.setNormal(x, y, z);
            return this;
        }
    }
}
