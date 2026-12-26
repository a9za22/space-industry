package com.spaceindustry.neoforge.client;

import com.spaceindustry.neoforge.SpaceIndustryMod;
import com.spaceindustry.neoforge.block.components.ThermalLouverBlock;
import com.spaceindustry.neoforge.block.components.ThermalLouverBlockEntity;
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
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.state.BlockState;

import java.util.function.Consumer;

/**
 * Client-only Flywheel visual for the thermal louver: static base block plus
 * smoothly interpolated rotating slat instances whose opening follows the
 * synced {@code OPENING} blockstate.
 */
public class ThermalLouverVisual extends AbstractBlockEntityVisual<ThermalLouverBlockEntity>
        implements SimpleDynamicVisual {
    private static final PartialModel SLAT = PartialModel.of(
            ResourceLocation.fromNamespaceAndPath(SpaceIndustryMod.MOD_ID, "block/thermal_louver_slat"));
    private static final float[] SLAT_Y_OFFSETS = {-0.28f, 0.0f, 0.28f};

    private final TransformedInstance base;
    private final TransformedInstance[] slats;
    private float smoothedOpening;

    public static void initPartialModels() {
        // Static PartialModel fields are initialized when this class loads.
    }

    public ThermalLouverVisual(VisualizationContext context, ThermalLouverBlockEntity blockEntity, float partialTick) {
        super(context, blockEntity, partialTick);
        this.base = createInstance(context, Models.block(blockState));
        Model slatModel = Models.partial(SLAT);
        this.slats = new TransformedInstance[SLAT_Y_OFFSETS.length];
        for (int i = 0; i < slats.length; i++) {
            slats[i] = createInstance(context, slatModel);
        }
        this.smoothedOpening = currentTargetOpening();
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

    private float currentTargetOpening() {
        BlockState state = blockEntity.getBlockState();
        if (state.hasProperty(ThermalLouverBlock.OPENING)) {
            return state.getValue(ThermalLouverBlock.OPENING) / 100.0f;
        }
        return 0.0f;
    }

    private void updateTransform(float partialTick) {
        float target = currentTargetOpening();
        float diff = target - smoothedOpening;
        if (Math.abs(diff) < 1e-4f) {
            smoothedOpening = target;
        } else {
            smoothedOpening += diff * Math.min(1.0f, 0.22f);
        }
        float slatAngle = smoothedOpening * (float) (Math.PI / 2.0);
        BlockState state = blockEntity.getBlockState();
        Direction facing = state.hasProperty(ThermalLouverBlock.FACING)
                ? state.getValue(ThermalLouverBlock.FACING) : Direction.EAST;
        float yaw = switch (facing) {
            case NORTH -> (float) Math.PI;
            case EAST -> (float) (Math.PI / 2.0);
            case WEST -> (float) (-Math.PI / 2.0);
            default -> 0.0f;
        };
        int vx = visualPos.getX();
        int vy = visualPos.getY();
        int vz = visualPos.getZ();

        base.setIdentityTransform();
        base.translate(vx, vy, vz);
        base.setChanged();

        for (int i = 0; i < slats.length; i++) {
            TransformedInstance slat = slats[i];
            slat.setIdentityTransform();
            slat.translate(vx, vy, vz);
            slat.translate(0.5f, 0.5f, 0.5f);
            slat.rotateY(yaw);
            slat.translate(0.0f, SLAT_Y_OFFSETS[i], 0.48f);
            slat.rotateX(slatAngle);
            slat.translate(-0.5f, -0.5f, -0.5f);
            slat.color(0.92f, 0.9f, 0.84f, 1.0f);
            slat.setChanged();
        }
    }

    @Override
    public void beginFrame(DynamicVisual.Context context) {
        updateTransform(context.partialTick());
    }

    @Override
    public void updateLight(float partialTick) {
        relight(base);
        relight(slats);
    }

    @Override
    protected void _delete() {
        base.delete();
        for (TransformedInstance slat : slats) {
            slat.delete();
        }
    }

    @Override
    public void collectCrumblingInstances(Consumer<Instance> consumer) {
        consumer.accept(base);
        for (TransformedInstance slat : slats) {
            consumer.accept(slat);
        }
    }
}
