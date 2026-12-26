package com.spaceindustry.neoforge.client;

import com.spaceindustry.neoforge.SpaceIndustryMod;
import com.spaceindustry.neoforge.block.components.WallThermometerBlock;
import com.spaceindustry.neoforge.block.components.WallThermometerBlockEntity;
import com.spaceindustry.neoforge.network.ClientVisualSyncHandler;
import dev.engine_room.flywheel.api.instance.Instance;
import dev.engine_room.flywheel.api.model.Model;
import dev.engine_room.flywheel.api.visual.DynamicVisual;
import dev.engine_room.flywheel.api.visualization.VisualizationContext;
import dev.engine_room.flywheel.lib.instance.InstanceTypes;
import dev.engine_room.flywheel.lib.instance.TransformedInstance;
import dev.engine_room.flywheel.lib.model.Models;
import dev.engine_room.flywheel.lib.model.baked.PartialModel;
import dev.engine_room.flywheel.lib.visual.AbstractBlockEntityVisual;
import dev.engine_room.flywheel.lib.visual.SimpleDynamicVisual;
import net.minecraft.resources.ResourceLocation;

import java.util.function.Consumer;

/**
 * Client-only Flywheel visual for the wall thermometer: static base block plus
 * a temperature needle (ambient 20 C .. 150 C) and an adjacent steam-loop
 * delta-P needle, both driven locally from the synced client cache with a
 * red-zone vibration during heat stress / surging / relief.
 */
public class WallThermometerVisual extends AbstractBlockEntityVisual<WallThermometerBlockEntity>
        implements SimpleDynamicVisual {
    private static final PartialModel NEEDLE_TEMP = PartialModel.of(
            ResourceLocation.fromNamespaceAndPath(SpaceIndustryMod.MOD_ID, "block/wall_thermometer_needle_temp"));
    private static final PartialModel NEEDLE_DP = PartialModel.of(
            ResourceLocation.fromNamespaceAndPath(SpaceIndustryMod.MOD_ID, "block/wall_thermometer_needle_dp"));

    private final TransformedInstance base;
    private final TransformedInstance tempNeedle;
    private final TransformedInstance dpNeedle;

    public static void initPartialModels() {
        // Static PartialModel fields are initialized when this class loads.
    }

    public WallThermometerVisual(VisualizationContext context, WallThermometerBlockEntity blockEntity, float partialTick) {
        super(context, blockEntity, partialTick);
        this.base = createInstance(context, Models.block(blockState));
        this.tempNeedle = createInstance(context, Models.partial(NEEDLE_TEMP));
        this.dpNeedle = createInstance(context, Models.partial(NEEDLE_DP));
        updateTransform(partialTick);
        updateLight(partialTick);
    }

    private static TransformedInstance createInstance(VisualizationContext context, Model model) {
        TransformedInstance instance = context.instancerProvider()
                .instancer(InstanceTypes.TRANSFORMED, model)
                .createInstance();
        instance.color(1.0f, 1.0f, 1.0f, 1.0f);
        return instance;
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }

    private void placeNeedle(TransformedInstance needle, float angle, float zShift, int vx, int vy, int vz) {
        needle.setIdentityTransform();
        needle.translate(vx, vy, vz);
        needle.translate(0.5f, 0.5f, 0.5f);
        needle.translate(0.0f, 0.0f, zShift);
        needle.rotateZ(angle);
        needle.translate(-0.5f, -0.5f, -0.5f);
    }

    private void updateTransform(float partialTick) {
        double tempC = level == null ? 20.0
                : ClientVisualSyncHandler.roomTempC(level.dimension(), pos, 20.0);
        ClientVisualSyncHandler.LoopSnapshot loop = level == null ? null
                : ClientVisualSyncHandler.adjacentLoop(level.dimension(), pos);
        double deltaP = loop == null ? 0.0 : Math.max(0.0, loop.pHighKpa() - loop.pLowKpa());
        boolean heatStress = tempC >= 150.0 || (loop != null && loop.heatStress());
        boolean surging = loop != null && loop.surging();
        boolean relieving = loop != null && loop.reliefActive();
        long gameTime = level == null ? 0L : level.getGameTime();
        float jitter = (heatStress || surging || relieving)
                ? 0.055f * (float) Math.sin((gameTime + partialTick) * 1.9) : 0.0f;
        float tempRatio = clamp((float) ((tempC - 20.0) / 130.0), 0.0f, 1.0f);
        float tempAngle = (tempRatio - 0.5f) * (float) (Math.PI * 4.0 / 3.0) + jitter;
        float dpRatio = clamp((float) (deltaP / 300.0), 0.0f, 1.0f);
        float dpAngle = (dpRatio - 0.5f) * (float) (Math.PI * 1.1) - jitter * 0.6f;
        int vx = visualPos.getX();
        int vy = visualPos.getY();
        int vz = visualPos.getZ();

        base.setIdentityTransform();
        base.translate(vx, vy, vz);
        base.setChanged();

        placeNeedle(tempNeedle, tempAngle, 0.52f, vx, vy, vz);
        tempNeedle.color(heatStress ? 1.0f : 0.95f, heatStress ? 0.25f : 0.85f,
                heatStress ? 0.15f : 0.55f, 1.0f);
        tempNeedle.setChanged();

        placeNeedle(dpNeedle, dpAngle, 0.535f, vx, vy, vz);
        dpNeedle.color(surging || relieving ? 1.0f : 0.45f, surging || relieving ? 0.4f : 0.85f,
                surging || relieving ? 0.25f : 1.0f, 1.0f);
        dpNeedle.setChanged();
    }

    @Override
    public void beginFrame(DynamicVisual.Context context) {
        updateTransform(context.partialTick());
    }

    @Override
    public void updateLight(float partialTick) {
        relight(base, tempNeedle, dpNeedle);
    }

    @Override
    protected void _delete() {
        base.delete();
        tempNeedle.delete();
        dpNeedle.delete();
    }

    @Override
    public void collectCrumblingInstances(Consumer<Instance> consumer) {
        consumer.accept(base);
        consumer.accept(tempNeedle);
        consumer.accept(dpNeedle);
    }
}
